package app.dumulbungkus

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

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
        return listOf(DownloadSource("pixeldrain", url))
    }

    private fun read(url: String, scope: ExtractScope): ShareInfo {
        val ref = PixeldrainLinks.parse(url) ?: throw FriendlyException("Bukan link Pixeldrain yang dikenali")
        return if (ref.isList) readList(ref.id, scope) else readFile(ref.id, scope)
    }

    private fun readFile(id: String, scope: ExtractScope): ShareInfo {
        val j = getJson(PixeldrainLinks.infoUrl(id), scope)
        val avail = j.optString("availability")
        if (avail.isNotEmpty()) {
            throw FriendlyException("File ini belum bisa diunduh: " + PixeldrainLinks.explain(avail, j.optString("availability_message")) + ".")
        }
        val name = cleanName(j.optString("name")).ifEmpty { id }
        val file = RemoteFile(
            path = "/$name",
            name = name,
            size = j.optLong("size", 0L),
            dlink = PixeldrainLinks.downloadUrl(id),
            thumb = thumbIf(j, id),
            source = PixeldrainSource.id,
        )
        return ShareInfo(title = "/$name", files = listOf(file), debug = "[pixeldrain: file tunggal, ukuran=${file.size}]")
    }

    private fun readList(id: String, scope: ExtractScope): ShareInfo {
        val j = getJson(PixeldrainLinks.listUrl(id), scope)
        val arr = j.optJSONArray("files") ?: throw FriendlyException("Daftar ini kosong.")
        val title = cleanName(j.optString("title")).ifEmpty { id }
        val used = HashSet<String>()
        val files = ArrayList<RemoteFile>()
        var skipped = 0
        for (i in 0 until arr.length()) {
            val e = arr.optJSONObject(i) ?: continue
            val fid = e.optString("id")
            if (fid.isEmpty() || e.has("success") && !e.optBoolean("success", true)) {
                skipped++ // entri yang gagal dibaca server (mis. file sudah dihapus)
                continue
            }
            val name = cleanName(e.optString("name")).ifEmpty { fid }
            files.add(
                RemoteFile(
                    path = unique(used, "/$title/$name"),
                    name = name,
                    size = e.optLong("size", 0L),
                    dlink = PixeldrainLinks.downloadUrl(fid),
                    thumb = thumbIf(e, fid),
                    source = PixeldrainSource.id,
                ),
            )
        }
        if (files.isEmpty()) throw FriendlyException("Daftar ini kosong, atau semua filenya sudah dihapus.")
        return ShareInfo(
            title = "/$title",
            files = files,
            debug = "[pixeldrain: daftar, file=${files.size}, entri gagal=$skipped]",
        )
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
        for (attempt in 0 until 3) {
            try {
                val req = Request.Builder().url(url).header("Accept", "application/json").build()
                scope.withCall(client.newCall(req)) { r ->
                    val body = r.body?.textCapped(BODY_PARSE_MAX).orEmpty()
                    when {
                        r.isSuccessful -> return JSONObject(body)
                        r.code == 429 || r.code >= 500 -> throw IOException("HTTP ${r.code}") // dicoba lagi di bawah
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
                if (attempt < 2) scope.sleep(1500L * (attempt + 1))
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

    private fun cleanName(raw: String): String = raw.replace('/', '_').replace('\\', '_').trim()
}
