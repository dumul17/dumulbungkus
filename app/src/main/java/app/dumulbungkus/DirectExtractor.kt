package app.dumulbungkus

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.net.URLDecoder
import java.net.UnknownServiceException
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * v0.35.110: membaca link langsung ke SATU file (alamat http/https biasa, mis. https://situs.com/berkas.zip). Murni, tanpa jaringan.
 *
 * Beda dengan TeraBox dan Drive, link ini tidak punya ciri alamat khusus, jadi [DirectSource] menerima alamat http(s) apa saja
 * dan didaftarkan PALING AKHIR di [Sources]. Untuk deteksi otomatis (clipboard, Bagikan) dipakai [looksLikeFile]: hanya alamat
 * yang ujungnya berekstensi file yang dikenal, supaya link halaman web biasa tidak ditawarkan terus.
 */
object DirectLinks {
    /** Ekstensi file yang dianggap "jelas file" untuk deteksi otomatis. Tanpa m3u8/html: itu halaman atau playlist, bukan file. */
    private val FILE_EXT = setOf(
        "zip", "rar", "7z", "tar", "gz", "tgz", "bz2", "xz", "iso", "img",
        "apk", "apks", "xapk", "aab", "exe", "msi", "dmg", "deb", "rpm", "jar",
        "pdf", "epub", "mobi", "doc", "docx", "xls", "xlsx", "ppt", "pptx",
        "mp4", "mkv", "webm", "avi", "mov", "flv", "wmv", "m4v", "3gp",
        "mp3", "m4a", "flac", "wav", "ogg", "opus", "aac",
        "jpg", "jpeg", "png", "gif", "webp", "bmp", "heic",
        "torrent",
    )

    /** Content-Type yang umum -> ekstensi, dipakai kalau nama file dari server tidak punya ekstensi. */
    private val TYPE_EXT = mapOf(
        "application/zip" to "zip",
        "application/x-zip-compressed" to "zip",
        "application/vnd.rar" to "rar",
        "application/x-rar-compressed" to "rar",
        "application/x-7z-compressed" to "7z",
        "application/gzip" to "gz",
        "application/x-tar" to "tar",
        "application/x-iso9660-image" to "iso",
        "application/vnd.android.package-archive" to "apk",
        "application/pdf" to "pdf",
        "video/mp4" to "mp4",
        "video/x-matroska" to "mkv",
        "video/webm" to "webm",
        "audio/mpeg" to "mp3",
        "audio/mp4" to "m4a",
        "image/jpeg" to "jpg",
        "image/png" to "png",
        "image/webp" to "webp",
        "image/gif" to "gif",
    )

    /** Alamat http/https yang valid (ada host), atau null. */
    fun parse(url: String): HttpUrl? = url.trim().toHttpUrlOrNull()

    /** Ujung alamatnya berekstensi file yang dikenal (https://x/y/berkas.zip?token=1 -> ya). */
    fun looksLikeFile(url: String): Boolean {
        val u = parse(url) ?: return false
        val last = u.pathSegments.lastOrNull().orEmpty()
        return last.substringAfterLast('.', "").lowercase(Locale.ROOT) in FILE_EXT
    }

    /** Ekstensi (tanpa titik) untuk [contentType] ("video/mp4; charset=..." boleh), atau kosong kalau tidak dikenal. */
    fun extFor(contentType: String): String =
        TYPE_EXT[contentType.substringBefore(';').trim().lowercase(Locale.ROOT)].orEmpty()

    /** Nama file dari header Content-Disposition (filename* lebih diutamakan), atau null. */
    fun filenameFrom(cd: String?): String? {
        if (cd.isNullOrBlank()) return null
        Regex("filename\\*\\s*=\\s*([^']*)'[^']*'([^;]+)", RegexOption.IGNORE_CASE).find(cd)?.let {
            return try {
                URLDecoder.decode(it.groupValues[2].trim().replace("+", "%2B"), it.groupValues[1].ifBlank { "UTF-8" })
            } catch (_: Exception) {
                null
            }
        }
        Regex("filename\\s*=\\s*\"([^\"]*)\"", RegexOption.IGNORE_CASE).find(cd)?.let { return it.groupValues[1] }
        Regex("filename\\s*=\\s*([^;]+)", RegexOption.IGNORE_CASE).find(cd)?.let { return it.groupValues[1].trim() }
        return null
    }

    /** Nama aman untuk file di zip atau folder: tanpa pemisah path dan karakter yang ditolak penyimpanan, panjangnya dibatasi. */
    fun cleanName(raw: String): String {
        var s = raw.replace(Regex("[/\\\\:*?\"<>|\\u0000-\\u001f]"), "_").trim().trimStart('.').trim()
        if (s.length > MAX_NAME) {
            val dot = s.lastIndexOf('.')
            val ext = if (dot > 0 && s.length - dot <= 10) s.substring(dot) else ""
            s = s.substring(0, MAX_NAME - ext.length).trimEnd() + ext
        }
        return s
    }

    private const val MAX_NAME = 150
}

object DirectSource : LinkSource {
    override val id: String = "direct"
    override val label: String = "Link langsung"
    override val needsLogin: Boolean = false

    // menerima alamat http(s) apa saja; aman karena didaftarkan paling akhir di Sources dan Extractors
    override fun canHandle(url: String): Boolean = DirectLinks.parse(url) != null

    // kuncinya seluruh alamat tanpa #fragment (bagian setelah # tidak sampai ke server)
    override fun keyOf(url: String): String {
        val u = DirectLinks.parse(url) ?: return "direct:" + url.trim().lowercase(Locale.ROOT)
        return "direct:" + u.newBuilder().fragment(null).build().toString()
    }

    /** Alasan yang bisa dibaca user kalau alamat unduh membalas halaman web (bukan file). */
    fun explainHtml(@Suppress("UNUSED_PARAMETER") page: String): String =
        "server membalas halaman web, bukan file (link kedaluwarsa, butuh login, atau bukan link unduhan langsung)"
}

/**
 * v0.36.5: jalur unduhan tambahan untuk link langsung. Satu jalur = satu unduhan aktif ([DownloadHub] membatasi satu item aktif
 * per sumber), jadi beberapa file dari browser mini baru jalan bersamaan kalau tiap file mendapat "sumber" sendiri. Jalur
 * tambahan tidak menerima link apa pun ([canHandle] selalu false); mereka hanya dipakai lewat [RemoteFile.source].
 * [DirectSource] tetap jalur utama (Beranda, Bagikan, Lanjutkan).
 */
class DirectLaneSource(override val id: String, override val label: String) : LinkSource {
    override val needsLogin: Boolean = false
    override fun canHandle(url: String): Boolean = false
    override fun keyOf(url: String): String = DirectSource.keyOf(url)
}

object DirectLanes {
    /** Jumlah jalur yang didaftarkan (batas atas pilihan user), termasuk jalur utama. */
    const val MAX = 6

    /** Jalur tambahan (tanpa yang utama). Semua didaftarkan; yang dipakai browser hanya sebanyak [Prefs.directLanes]. */
    val extra: List<DirectLaneSource> = (2..MAX).map { DirectLaneSource("direct$it", "Link langsung $it") }

    /** Semua id jalur, yang utama dulu. */
    val ids: List<String> = listOf(DirectSource.id) + extra.map { it.id }

    /** Jalur yang dipakai untuk file baru dari browser mini: [Prefs.directLanes] jalur pertama. */
    fun active(ctx: android.content.Context): List<String> = ids.take(Prefs.directLanes(ctx))
}

/**
 * Sumber "link langsung": satu file di alamat http(s) biasa. Cek link = satu permintaan `Range: bytes=0-0` yang memberi ukuran
 * (`Content-Range`), dukungan Range, nama (Content-Disposition atau ujung alamat) dan jenis isi. Unduhannya memakai mesin yang
 * sama dengan Drive: satu koneksi, atau beberapa potongan sekaligus kalau server mendukung Range dan user memintanya.
 *
 * Link biasa tidak membawa login, cookie, atau Referer. Link temuan browser mini ([BrowserActivity]) membawanya lewat
 * [SniffHeaders]; link bertanda tangan yang sudah kedaluwarsa tetap gagal dengan pesan jelas.
 */
class DirectExtractor(
    /** v0.36.5: jalur yang dilayani instance ini ([DirectSource.id] = jalur utama, atau salah satu [DirectLanes.extra]). */
    private val laneId: String = DirectSource.id,
    /** v0.36.0: header titipan browser mini ([SniffHeaders]) untuk sebuah alamat; kosong = tidak ada (link biasa). */
    private val headersFor: (String) -> Map<String, String> = { emptyMap() },
) : Extractor {

    override val id: String get() = laneId
    override val label: String get() = Sources.byId(laneId)?.label ?: DirectSource.label
    override val needsLogin: Boolean get() = DirectSource.needsLogin
    override val maxConnections: Int get() = MAX_CONNECTIONS
    // hanya jalur utama yang menerima link; jalur tambahan dipilih lewat RemoteFile.source
    override fun canHandle(url: String): Boolean = laneId == DirectSource.id && DirectSource.canHandle(url)
    override fun keyOf(url: String): String = DirectSource.keyOf(url)

    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    private class Probe(
        val size: Long, // 0 = tidak diketahui
        val ranges: Boolean,
        val type: String,
        val disposition: String?,
        val finalUrl: HttpUrl,
    )

    override suspend fun fetch(url: String): ShareInfo = withContext(Dispatchers.IO) {
        val u = DirectLinks.parse(url) ?: throw FriendlyException("Bukan alamat http atau https yang valid")
        if (u.scheme != "https") {
            throw FriendlyException("Link http:// (tanpa enkripsi) tidak didukung. Coba ganti awalannya jadi https://")
        }
        val p = probe(u, headersFor(u.toString()))

        val type = p.type.substringBefore(';').trim().lowercase(Locale.ROOT)
        val attachment = p.disposition?.contains("attachment", ignoreCase = true) == true
        if (!attachment && type == "text/html") {
            throw FriendlyException(MSG_HTML)
        }
        if (!attachment && (type.contains("mpegurl") || u.encodedPath.endsWith(".m3u8", ignoreCase = true))) {
            throw FriendlyException("Ini playlist streaming (HLS), bukan satu file. Link langsung ke file saja yang didukung.")
        }

        val name = pickName(u, p)
        val unknown = p.size <= 0L
        val file = RemoteFile(
            path = "/$name",
            name = name,
            size = if (unknown) 0L else p.size,
            dlink = u.toString(),
            source = laneId,
            sizeUnknown = unknown,
        )
        ShareInfo(
            title = "/$name",
            files = listOf(file),
            debug = "[langsung: ukuran=${if (unknown) "?" else p.size}, range=${p.ranges}, tipe=$type, host=${u.host}]",
        )
    }

    override fun resolveDownload(file: RemoteFile, probe: HeadProbe): List<DownloadSource> {
        // identity: OkHttp tidak menambah gzip sendiri, jadi ukuran dan Range selalu menyangkut byte file yang asli
        // header browser mini (UA, Referer, Cookie) lebih dulu; identity tetap menang supaya ukuran dan Range menyangkut byte asli
        val headers = headersFor(file.dlink) + mapOf("Accept-Encoding" to "identity")
        // file yang memang .html tidak ditolak sebagai "halaman web"
        val html = file.name.endsWith(".html", ignoreCase = true) || file.name.endsWith(".htm", ignoreCase = true)
        return listOf(DownloadSource("langsung", file.dlink, headers, if (html) null else DirectSource::explainHtml))
    }

    /** Satu permintaan `Range: bytes=0-0`. Server yang menolak Range (416) diulang tanpa Range; isinya tidak pernah dibaca. */
    private fun probe(u: HttpUrl, extra: Map<String, String>): Probe {
        var lastIo: IOException? = null
        for (attempt in 0 until 2) {
            try {
                return probeOnce(u, extra, withRange = true) ?: probeOnce(u, extra, withRange = false)
                    ?: throw FriendlyException("Server menolak permintaan ukuran file")
            } catch (e: FriendlyException) {
                throw e
            } catch (e: UnknownServiceException) {
                // OkHttp melarang http:// (cleartext) di Android 9+, termasuk lewat redirect dari https
                throw FriendlyException("Link ini mengarah ke alamat http:// (tanpa enkripsi), yang tidak didukung.")
            } catch (e: IOException) {
                lastIo = e
                if (attempt == 0) Thread.sleep(800)
            }
        }
        throw lastIo ?: IOException("Gagal menghubungi server")
    }

    /** Null = 416 saat memakai Range (ulangi tanpa Range). Galat HTTP lain dilempar sebagai [FriendlyException]. */
    private fun probeOnce(u: HttpUrl, extra: Map<String, String>, withRange: Boolean): Probe? {
        val req = Request.Builder().url(u)
            .header("User-Agent", UA)
            .apply { for ((n, v) in extra) header(n, v) }
            .header("Accept-Encoding", "identity")
            .apply { if (withRange) header("Range", "bytes=0-0") }
            .build()
        client.newCall(req).execute().use { r ->
            val code = r.code
            if (code == 416 && withRange) return null
            when {
                code == 401 || code == 403 ->
                    throw FriendlyException("Server menolak (HTTP $code). Link mungkin butuh login, sudah kedaluwarsa, atau hanya jalan di browser.")
                code == 404 || code == 410 ->
                    throw FriendlyException("File tidak ditemukan (HTTP $code). Link mungkin salah atau sudah dihapus.")
                code == 429 ->
                    throw FriendlyException("Server membatasi permintaan (HTTP 429). Tunggu sebentar lalu Cek lagi.")
                code != 200 && code != 206 ->
                    throw FriendlyException("Server membalas HTTP $code")
            }
            val ranges = code == 206
            val total = if (code == 206) {
                r.header("Content-Range")?.substringAfterLast('/')?.trim()?.toLongOrNull() ?: 0L
            } else {
                r.body?.contentLength()?.coerceAtLeast(0L) ?: 0L
            }
            return Probe(
                size = total,
                ranges = ranges,
                type = r.header("Content-Type").orEmpty(),
                disposition = r.header("Content-Disposition"),
                finalUrl = r.request.url,
            )
        }
    }

    /** Nama file: Content-Disposition, lalu ujung alamat yang berekstensi (asal, lalu setelah redirect), lalu apa adanya, lalu host. */
    private fun pickName(u: HttpUrl, p: Probe): String {
        fun seg(x: HttpUrl) = x.pathSegments.lastOrNull { it.isNotEmpty() }.orEmpty()
        fun hasExt(s: String) = s.substringAfterLast('.', "").let { it.isNotEmpty() && it.length <= 8 }
        val candidates = listOf(
            DirectLinks.filenameFrom(p.disposition).orEmpty(),
            seg(u).takeIf(::hasExt).orEmpty(),
            seg(p.finalUrl).takeIf(::hasExt).orEmpty(),
            seg(u),
            seg(p.finalUrl),
        )
        var name = candidates.map { DirectLinks.cleanName(it) }.firstOrNull { it.isNotEmpty() }.orEmpty()
        if (name.isEmpty()) name = DirectLinks.cleanName(u.host)
        if (!hasExt(name)) {
            val ext = DirectLinks.extFor(p.type)
            if (ext.isNotEmpty()) name += ".$ext"
        }
        return name
    }

    companion object {
        /** Sama dengan ZipDownloader.UA (di sana private). */
        private const val UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36"

        /** Batas atas koneksi per file; pilihan user di Lainnya tidak boleh melewatinya. Sama dengan Drive. */
        const val MAX_CONNECTIONS = 6

        private const val MSG_HTML =
            "Link ini halaman web, bukan file langsung. Di browser, tahan tombol Unduh lalu pilih \"Salin alamat link\", dan tempel alamat itu di sini."
    }
}
