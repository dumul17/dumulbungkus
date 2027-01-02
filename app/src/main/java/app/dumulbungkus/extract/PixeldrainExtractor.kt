package app.dumulbungkus.extract

import app.dumulbungkus.R

import app.dumulbungkus.core.DownloadSource
import app.dumulbungkus.core.DownloadDns
import app.dumulbungkus.core.FailureKind
import app.dumulbungkus.core.FreeName
import app.dumulbungkus.core.RemoteFile
import app.dumulbungkus.core.ShareInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit
import app.dumulbungkus.core.BODY_PARSE_MAX
import app.dumulbungkus.core.textCapped
import app.dumulbungkus.core.PixeldrainLinks
import app.dumulbungkus.core.PixeldrainSource
import app.dumulbungkus.core.ExtractScope
import app.dumulbungkus.core.HeadProbe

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

    private val client: OkHttpClient = OkHttpClient.Builder().dns(DownloadDns.dns)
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
        val ref = PixeldrainLinks.parse(url) ?: throw FriendlyException(R.string.err_pixeldrain_unrecognized)
        return if (ref.isList) readList(ref.id, scope) else readFile(ref.id, scope)
    }

    private fun readFile(id: String, scope: ExtractScope): ShareInfo {
        val j = getJson(PixeldrainLinks.infoUrl(id), scope)
        failure(j)?.let { throw it }
        val avail = j.optString("availability")
        if (avail.isNotEmpty()) {
            throw FriendlyException(R.string.err_pixeldrain_file_blocked, explainArg(avail, j.optString("availability_message")))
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
        failure(j)?.let { throw it }
        val arr = j.optJSONArray("files") ?: throw FriendlyException(R.string.err_pixeldrain_list_empty)
        val title = PixeldrainLinks.safeName(j.optString("title")).ifEmpty { id }
        val used = HashSet<String>()
        val files = ArrayList<RemoteFile>()
        var skipped = 0
        var blocked = 0 // v0.36.155 (audit #6): entri yang belum bisa diunduh (captcha, virus, dll.) tidak ditawarkan
        var firstWhy = ""
        val count = minOf(arr.length(), PixeldrainLinks.MAX_LIST_ENTRIES)
        for (i in 0 until count) {
            val e = arr.optJSONObject(i)
            if (e == null) { skipped++; continue }
            val fid = e.optString("id")
            // v0.36.155 (audit #13): ID dari server dipasang ke alamat API, jadi harus lolos aturan ID yang sama dengan link
            if (!PixeldrainLinks.validId(fid) || e.has("success") && !e.optBoolean("success", true)) {
                skipped++ // entri yang gagal dibaca server (mis. file sudah dihapus) atau ber-ID aneh
                continue
            }
            val avail = e.optString("availability")
            if (avail.isNotEmpty()) {
                blocked++
                if (firstWhy.isEmpty()) firstWhy = explainArg(avail, e.optString("availability_message"))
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
            if (blocked > 0) throw FriendlyException(R.string.err_pixeldrain_all_blocked, firstWhy)
            throw FriendlyException(R.string.err_pixeldrain_list_gone)
        }
        return ShareInfo(
            title = "/$title",
            files = files,
            debug = "[pixeldrain: daftar, file=${files.size}, entri gagal=$skipped, ditahan captcha/virus=$blocked" +
                (if (arr.length() > count) ", dipotong dari ${arr.length()}" else "") + "]",
            warnings = ShareInfo.warningsOf(
                if (arr.length() > count) ShareInfo.Warning(ShareInfo.Warning.Kind.TRUNCATED, arr.length() - count) else null,
                ShareInfo.Warning(ShareInfo.Warning.Kind.SKIPPED, skipped),
                ShareInfo.Warning(ShareInfo.Warning.Kind.BLOCKED, blocked),
            ),
        )
    }

    /** Balasan 200 yang berisi `{"success":false,...}`: pesan galat untuk user, atau null kalau tidak ada. */
    private fun failure(j: JSONObject): FriendlyException? {
        if (!j.has("success") || j.optBoolean("success", true)) return null
        return FriendlyException(R.string.err_pixeldrain_prefix, explainArg(j.optString("value"), j.optString("message")))
    }

    /** Kode galat dikenal jadi penanda resource; pesan server/kode asing apa adanya. Diterjemahkan ErrorMessages. */
    private fun explainArg(value: String, message: String): String = when (value) {
        "not_found" -> "\u0001err_pixeldrain_not_found"
        "file_rate_limited_captcha_required" -> "\u0001err_pixeldrain_file_captcha"
        "ip_download_limited_captcha_required" -> "\u0001err_pixeldrain_ip_captcha"
        "server_overload_captcha_required" -> "\u0001err_pixeldrain_overload"
        "virus_detected_captcha_required" -> "\u0001err_pixeldrain_virus"
        "hotlink_detected" -> "\u0001err_pixeldrain_hotlink"
        "" -> if (message.isEmpty()) "\u0001err_unknown" else message
        else -> message.ifEmpty { value }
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
                        FailureKind.bolehUlangApi(r.code) -> {
                            waitMs = PixeldrainLinks.retryAfterMs(r.header("Retry-After"))
                            throw IOException("HTTP ${r.code}") // dicoba lagi di bawah
                        }
                        else -> {
                            // galat berbentuk {"success":false,"value":"not_found","message":"..."}
                            val err = try { JSONObject(body) } catch (_: org.json.JSONException) { null }
                            val value = err?.optString("value").orEmpty()
                            val msg = err?.optString("message").orEmpty()
                            throw FriendlyException(R.string.err_pixeldrain_prefix, explainArg(value.ifEmpty { "HTTP ${r.code}" }, msg))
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
                if (attempt < 2) scope.sleep(if (waitMs > 0L) waitMs else FailureKind.backoffMs(attempt + 1))
            }
        }
        throw last ?: IOException("Gagal menghubungi Pixeldrain")
    }

    /** Nama unik di dalam satu daftar: kembar diberi " (2)", " (3)" sebelum ekstensi. */
    private fun unique(used: MutableSet<String>, path: String): String =
        FreeName.bebas(FreeName.kandidat(path, konteks = FreeName.Konteks.PATH_LIST)) { !used.add(it) }!!

}
