package app.dumulbungkus.extract

import app.dumulbungkus.core.DownloadSource
import app.dumulbungkus.core.RemoteFile
import app.dumulbungkus.core.ShareInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit
import app.dumulbungkus.core.BODY_PARSE_MAX
import app.dumulbungkus.core.textCapped

/** v0.36.130: rujukan ke sesuatu di Pixeldrain: satu file (`/u/ID`) atau satu daftar (`/l/ID`). */
data class PixeldrainRef(val id: String, val isList: Boolean)

/** Membaca link Pixeldrain. Murni (tanpa jaringan). */
object PixeldrainLinks {
    private val HOSTS = setOf("pixeldrain.com", "pixeldrain.net", "pixeldrain.dev", "pixeldra.in")
    private val ID = Regex("[A-Za-z0-9_-]{4,32}")

    /** Bentuk yang dikenal: /u/ID, /l/ID, /api/file/ID, /api/list/ID (boleh diikuti bagian lain, mis. /info atau #item=2). */
    fun parse(url: String): PixeldrainRef? {
        val u = url.trim().toHttpUrlOrNull() ?: return null
        val host = u.host.lowercase().removePrefix("www.")
        if (host !in HOSTS) return null
        val seg = u.pathSegments.filter { it.isNotEmpty() }
        val (kind, id) = when {
            seg.size >= 2 && seg[0] == "u" -> "u" to seg[1]
            seg.size >= 2 && seg[0] == "l" -> "l" to seg[1]
            seg.size >= 3 && seg[0] == "api" && seg[1] == "file" -> "u" to seg[2]
            seg.size >= 3 && seg[0] == "api" && seg[1] == "list" -> "l" to seg[2]
            else -> return null
        }
        if (!ID.matches(id)) return null // daftar ID dipisah koma di API tidak didukung
        return PixeldrainRef(id, kind == "l")
    }

    private const val API = "https://pixeldrain.com/api"

    fun downloadUrl(id: String): String = "$API/file/$id?download"
    fun thumbUrl(id: String): String = "$API/file/$id/thumbnail"
    fun infoUrl(id: String): String = "$API/file/$id/info"
    fun listUrl(id: String): String = "$API/list/$id"

    /** ID file dari alamat unduh buatan [downloadUrl]. */
    fun idOf(downloadUrl: String): String? = Regex("/api/file/([A-Za-z0-9_-]+)").find(downloadUrl)?.groupValues?.get(1)

    /** Batas entri satu daftar yang dibaca (Pixeldrain sendiri membatasi daftar sampai 10 ribu file); sisanya diabaikan. */
    const val MAX_LIST_ENTRIES = 10_000

    /** ID file/daftar yang aman dipasang ke alamat API: sama aturannya dengan ID di link ([parse]). */
    fun validId(id: String): Boolean = ID.matches(id)

    /**
     * v0.36.155 (audit #13): nama dari server dibersihkan: pemisah path dan karakter kontrol jadi `_`, panjang dibatasi, dan nama yang
     * hanya titik (`.`, `..`) dibuang (kosong, pemanggil memakai ID) supaya tidak jadi entri zip `..`.
     */
    fun safeName(raw: String): String {
        val n = raw.map { if (it == '/' || it == '\\' || it.isISOControl()) '_' else it }.joinToString("").trim().take(200).trim()
        return if (n.all { it == '.' }) "" else n
    }

    /** Lama tunggu (md) dari header `Retry-After` berbentuk detik, dibatasi 1..30 detik; selain itu 0 (pakai jeda bawaan). */
    fun retryAfterMs(header: String?): Long {
        val sec = header?.trim()?.toLongOrNull() ?: return 0L
        return if (sec <= 0L) 0L else minOf(sec, 30L) * 1000L
    }

    /**
     * v0.36.155 (audit #6): alamat unduh membalas halaman web. Pixeldrain menjawab captcha/kuota dengan halaman HTML berstatus 200;
     * tanpa penjagaan ini halaman itu ditulis ke `.part` sebagai isi file, lalu sambungan berikutnya menempelkan byte aslinya di belakangnya.
     */
    fun explainHtml(@Suppress("UNUSED_PARAMETER") page: String): String =
        "Pixeldrain membalas halaman web, bukan file (kemungkinan captcha atau kuota unduhan); buka link-nya di browser, selesaikan captcha, lalu coba lagi"

    /** Alasan yang bisa dibaca user dari kode galat Pixeldrain (`value`); kode asing dipakai apa adanya. */
    fun explain(value: String, message: String = ""): String = when (value) {
        "not_found" -> "file atau daftar tidak ditemukan (sudah dihapus atau kedaluwarsa)"
        "file_rate_limited_captcha_required" ->
            "file ini kebanyakan diunduh dibanding dilihat, jadi Pixeldrain minta captcha (buka link-nya di browser, selesaikan captcha, lalu coba lagi)"
        "ip_download_limited_captcha_required" -> "IP ini terlalu banyak mengunduh dalam 24 jam; tunggu atau selesaikan captcha di browser"
        "server_overload_captcha_required" -> "server Pixeldrain sedang padat dan minta captcha"
        "virus_detected_captcha_required" -> "file ini ditandai berbahaya, Pixeldrain minta captcha"
        "hotlink_detected" -> "Pixeldrain menolak sebagai hotlink (hanya untuk akun premium)"
        else -> message.ifEmpty { value }
    }
}

/** [LinkSource] untuk Pixeldrain: tanpa login. */
object PixeldrainSource : LinkSource {
    override val id: String = "pixeldrain"
    override val label: String = "Pixeldrain"
    override val needsLogin: Boolean = false
    override fun canHandle(url: String): Boolean = PixeldrainLinks.parse(url) != null
    override fun keyOf(url: String): String {
        val r = PixeldrainLinks.parse(url) ?: return "pixeldrain:" + url.trim().lowercase()
        return "pixeldrain:" + (if (r.isList) "l:" else "u:") + r.id
    }
}

/**
 * v0.36.130: Pixeldrain lewat API JSON resminya (https://pixeldrain.com/api): info file `/file/ID/info`, daftar `/list/ID`,
 * unduh `/file/ID?download` (mendukung Range). Tanpa login dan tanpa token. Satu koneksi per file.
 */
class PixeldrainExtractor : Extractor {
    override val id: String get() = PixeldrainSource.id
    override val label: String get() = PixeldrainSource.label
    override val needsLogin: Boolean get() = PixeldrainSource.needsLogin
    override fun canHandle(url: String): Boolean = PixeldrainSource.canHandle(url)
    override fun keyOf(url: String): String = PixeldrainSource.keyOf(url)

    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    override suspend fun fetch(url: String): ShareInfo = withContext(Dispatchers.IO) {
        // sama seperti sumber lain: Cek dibatalkan = call dan jeda retry diputus
        val scope = ExtractScope().also { it.bind(coroutineContext[Job]) }
        read(url, scope)
    }

    /** Pixeldrain tidak punya alamat unduh yang kedaluwarsa (alamat tetap), jadi [refreshFiles] bawaan (null) sudah pas. */
    override fun resolveDownload(file: RemoteFile, probe: HeadProbe): List<DownloadSource> {
        val id = PixeldrainLinks.idOf(file.dlink)
        val url = if (id != null) PixeldrainLinks.downloadUrl(id) else file.dlink
        // file yang memang .html/.htm tidak ditolak sebagai "halaman web"
        val html = file.name.endsWith(".html", ignoreCase = true) || file.name.endsWith(".htm", ignoreCase = true)
        return listOf(DownloadSource("pixeldrain", url, explainHtml = if (html) null else PixeldrainLinks::explainHtml))
    }

    private fun read(url: String, scope: ExtractScope): ShareInfo {
        val ref = PixeldrainLinks.parse(url) ?: throw FriendlyException("Bukan link Pixeldrain yang dikenali")
        return if (ref.isList) readList(ref.id, scope) else readFile(ref.id, scope)
    }

    private fun readFile(id: String, scope: ExtractScope): ShareInfo {
        val j = getJson(PixeldrainLinks.infoUrl(id), scope)
        failure(j)?.let { throw FriendlyException(it) }
        val avail = j.optString("availability")
        if (avail.isNotEmpty()) {
            throw FriendlyException("File ini belum bisa diunduh: " + PixeldrainLinks.explain(avail, j.optString("availability_message")) + ".")
        }
        val name = PixeldrainLinks.safeName(j.optString("name")).ifEmpty { id }
        val file = RemoteFile(
            path = "/$name",
            name = name,
            size = j.optLong("size", 0L).coerceAtLeast(0L),
            dlink = PixeldrainLinks.downloadUrl(id),
            thumb = thumbIf(j, id),
            source = PixeldrainSource.id,
        )
        return ShareInfo(title = "/$name", files = listOf(file), debug = "[pixeldrain: file tunggal, ukuran=${file.size}]")
    }

    private fun readList(id: String, scope: ExtractScope): ShareInfo {
        val j = getJson(PixeldrainLinks.listUrl(id), scope)
        failure(j)?.let { throw FriendlyException(it) }
        val arr = j.optJSONArray("files") ?: throw FriendlyException("Daftar ini kosong.")
        val title = PixeldrainLinks.safeName(j.optString("title")).ifEmpty { id }
        val used = HashSet<String>()
        val files = ArrayList<RemoteFile>()
        var skipped = 0
        var blocked = 0 // v0.36.155 (audit #6): entri yang belum bisa diunduh (captcha, virus, dll.) tidak ditawarkan
        var firstWhy = ""
        val count = minOf(arr.length(), PixeldrainLinks.MAX_LIST_ENTRIES)
        for (i in 0 until count) {
            val e = arr.optJSONObject(i) ?: continue
            val fid = e.optString("id")
            // v0.36.155 (audit #13): ID dari server dipasang ke alamat API, jadi harus lolos aturan ID yang sama dengan link
            if (!PixeldrainLinks.validId(fid) || e.has("success") && !e.optBoolean("success", true)) {
                skipped++ // entri yang gagal dibaca server (mis. file sudah dihapus) atau ber-ID aneh
                continue
            }
            val avail = e.optString("availability")
            if (avail.isNotEmpty()) {
                blocked++
                if (firstWhy.isEmpty()) firstWhy = PixeldrainLinks.explain(avail, e.optString("availability_message"))
                continue
            }
            val name = PixeldrainLinks.safeName(e.optString("name")).ifEmpty { fid }
            files.add(
                RemoteFile(
                    path = unique(used, "/$title/$name"),
                    name = name,
                    size = e.optLong("size", 0L).coerceAtLeast(0L),
                    dlink = PixeldrainLinks.downloadUrl(fid),
                    thumb = thumbIf(e, fid),
                    source = PixeldrainSource.id,
                ),
            )
        }
        if (files.isEmpty()) {
            if (blocked > 0) throw FriendlyException("Semua file di daftar ini belum bisa diunduh: $firstWhy.")
            throw FriendlyException("Daftar ini kosong, atau semua filenya sudah dihapus.")
        }
        return ShareInfo(
            title = "/$title",
            files = files,
            debug = "[pixeldrain: daftar, file=${files.size}, entri gagal=$skipped, ditahan captcha/virus=$blocked" +
                (if (arr.length() > count) ", dipotong dari ${arr.length()}" else "") + "]",
        )
    }

    /** Balasan 200 yang berisi `{"success":false,...}`: pesan galat untuk user, atau null kalau tidak ada. */
    private fun failure(j: JSONObject): String? {
        if (!j.has("success") || j.optBoolean("success", true)) return null
        return "Pixeldrain: " + PixeldrainLinks.explain(j.optString("value").ifEmpty { "galat tak dikenal" }, j.optString("message")) + "."
    }

    /** Thumbnail hanya untuk file yang punya (tipe gambar/video/PDF). Server mengisi `thumbnail_href`; kosong = tidak ada. */
    private fun thumbIf(j: JSONObject, id: String): String {
        val mime = j.optString("mime_type")
        return if (j.optString("thumbnail_href").isNotEmpty() || mime.startsWith("image/") || mime.startsWith("video/")) {
            PixeldrainLinks.thumbUrl(id)
        } else {
            ""
        }
    }

    private fun getJson(url: String, scope: ExtractScope): JSONObject {
        var last: IOException? = null
        var waitMs = 0L // v0.36.155 (audit #13): Retry-After dari 429 dipakai sebagai jeda sebelum mencoba lagi
        for (attempt in 0 until 3) {
            waitMs = 0L
            try {
                val req = Request.Builder().url(url).header("Accept", "application/json").build()
                scope.withCall(client.newCall(req)) { r ->
                    val body = r.body?.textCapped(BODY_PARSE_MAX).orEmpty()
                    when {
                        r.isSuccessful -> return JSONObject(body)
                        r.code == 429 || r.code >= 500 -> {
                            waitMs = PixeldrainLinks.retryAfterMs(r.header("Retry-After"))
                            throw IOException("HTTP ${r.code}") // dicoba lagi di bawah
                        }
                        else -> {
                            // galat berbentuk {"success":false,"value":"not_found","message":"..."}
                            val err = try { JSONObject(body) } catch (_: org.json.JSONException) { null }
                            val value = err?.optString("value").orEmpty()
                            val msg = err?.optString("message").orEmpty()
                            throw FriendlyException("Pixeldrain: " + PixeldrainLinks.explain(value.ifEmpty { "HTTP ${r.code}" }, msg) + ".")
                        }
                    }
                }
            } catch (e: FriendlyException) {
                throw e
            } catch (e: org.json.JSONException) {
                throw IOException("Balasan Pixeldrain tidak terbaca")
            } catch (e: IOException) {
                last = e
                scope.check() // call diputus karena dibatalkan bukan kegagalan yang perlu diulang
                if (attempt < 2) scope.sleep(if (waitMs > 0L) waitMs else 1500L * (attempt + 1))
            }
        }
        throw last ?: IOException("Gagal menghubungi Pixeldrain")
    }

    /** Nama unik di dalam satu daftar: kembar diberi " (2)", " (3)" sebelum ekstensi. */
    private fun unique(used: MutableSet<String>, path: String): String {
        if (used.add(path)) return path
        val slash = path.lastIndexOf('/')
        val dot = path.lastIndexOf('.')
        val base = if (dot > slash + 1) path.substring(0, dot) else path
        val ext = if (dot > slash + 1) path.substring(dot) else ""
        var i = 2
        while (true) {
            val candidate = "$base ($i)$ext"
            if (used.add(candidate)) return candidate
            i++
        }
    }

}
