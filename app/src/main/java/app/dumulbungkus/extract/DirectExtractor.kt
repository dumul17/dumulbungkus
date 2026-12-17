package app.dumulbungkus.extract

import app.dumulbungkus.core.DashMark
import app.dumulbungkus.core.DownloadSource
import app.dumulbungkus.core.HlsMark
import app.dumulbungkus.core.MediaKind
import app.dumulbungkus.core.RedirectGuard
import app.dumulbungkus.core.RemoteFile
import app.dumulbungkus.core.ShareInfo
import app.dumulbungkus.download.DownloadHub
import app.dumulbungkus.media.HlsChoice
import app.dumulbungkus.core.leastBusyLane
import app.dumulbungkus.media.HlsIo
import app.dumulbungkus.media.HlsMedia
import app.dumulbungkus.media.HlsParser
import app.dumulbungkus.media.HlsVariant
import app.dumulbungkus.storage.Prefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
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
    /** Ekstensi file yang dianggap "jelas file" untuk deteksi otomatis. Tanpa html: itu halaman, bukan file. m3u8 (HLS) ikut sejak v0.36.7. */
    private val FILE_EXT = setOf(
        "zip", "rar", "7z", "tar", "gz", "tgz", "bz2", "xz", "iso", "img",
        "apk", "apks", "xapk", "aab", "exe", "msi", "dmg", "deb", "rpm", "jar",
        "pdf", "epub", "mobi", "doc", "docx", "xls", "xlsx", "ppt", "pptx",
        "mp4", "mkv", "webm", "avi", "mov", "flv", "wmv", "m4v", "3gp",
        "mp3", "m4a", "flac", "wav", "ogg", "opus", "aac",
        "jpg", "jpeg", "png", "gif", "webp", "bmp", "heic",
        "torrent",
        "m3u8", // v0.36.7: playlist HLS, diunduh dan disambung jadi satu file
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
        // v0.36.131: berkas teks tanpa ekstensi di alamatnya (mis. /export?format=csv) tetap dapat ekstensi yang benar
        "text/csv" to "csv",
        "text/tab-separated-values" to "tsv",
        "text/markdown" to "md",
        "application/json" to "json",
        "application/xml" to "xml",
        "text/xml" to "xml",
        "text/plain" to "txt",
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

    /**
     * v0.36.135: nama unik di [used] (dicatat di sana). Nomor " (n)" ditempel SEBELUM dipotong ke [MAX_NAME] dan yang dipotong
     * adalah [stem]-nya, jadi nomor tidak pernah ikut terpotong. Dulu nama penuh dipotong sesudah nomor ditempel: dua nama
     * panjang yang sama di 150 karakter pertama menghasilkan kandidat yang itu-itu juga, dan loop tidak pernah berhenti.
     * Tiap [n] menghasilkan nama berbeda, jadi loop pasti berhenti.
     */
    fun uniqueName(used: MutableSet<String>, stem: String, ext: String): String {
        val dotExt = if (ext.isEmpty()) "" else ".$ext"
        var name = cleanName(stem + dotExt)
        if (used.add(name)) return name
        var n = 2
        while (true) {
            val suffix = " ($n)"
            val room = (MAX_NAME - suffix.length - dotExt.length).coerceAtLeast(1)
            var cut = stem.take(room)
            if (cut.isNotEmpty() && Character.isHighSurrogate(cut.last())) cut = cut.dropLast(1) // jangan belah pasangan surrogate
            name = cleanName(cut.trimEnd() + suffix + dotExt)
            if (used.add(name)) return name
            n++
        }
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

    /** Jalur tambahan (tanpa yang utama). Semua didaftarkan; yang dipakai browser hanya sebanyak [chosen]. */
    val extra: List<DirectLaneSource> = (2..MAX).map { DirectLaneSource("direct$it", "Link langsung $it") }

    /** Semua id jalur, yang utama dulu. */
    val ids: List<String> = listOf(DirectSource.id) + extra.map { it.id }

    /**
     * v0.36.223 (Fase 4, P4a): pilihan user berapa file dari browser mini yang diunduh bersamaan, 1 sampai [MAX] (bawaan 3).
     * Penjepit [MAX] milik jalur, `Prefs` cuma menyimpan angkanya.
     */
    fun chosen(ctx: android.content.Context): Int = Prefs.lanesStored(ctx).coerceIn(1, MAX)

    fun choose(ctx: android.content.Context, value: Int) = Prefs.setLanesStored(ctx, value.coerceIn(1, MAX))

    /** Jalur yang dipakai untuk file baru dari browser mini: [chosen] jalur pertama. */
    fun active(ctx: android.content.Context): List<String> = ids.take(chosen(ctx))

    /**
     * Jalur link langsung dengan paling sedikit item (aktif + menunggu) di antara [active]; seri dimenangkan jalur yang
     * lebih depan. Item lama di jalur yang kini tidak terpilih tetap jalan sampai habis.
     * v0.36.120: dipakai bersama browser mini ([BrowserActivity]) dan [DownloadFlow] (Lanjutkan, coba
     * ulang, Cek link), supaya jalur ditentukan saat masuk antrean, bukan diwarisi dari catatan sesi.
     */
    fun pick(ctx: android.content.Context): String =
        leastBusyLane(active(ctx), DownloadHub.activeItems.value.keys, DownloadHub.queue.value.map { it.sourceId })
            ?: DirectSource.id

    /** Semua file [files] bersumber link langsung (jalur mana pun)? Daftar kosong = bukan. */
    fun allDirect(files: List<RemoteFile>): Boolean = files.isNotEmpty() && files.all { it.source in ids }
}

/**
 * Sumber "link langsung": satu file di alamat http(s) biasa. Cek link = satu permintaan `Range: bytes=0-0` yang memberi ukuran
 * (`Content-Range`), dukungan Range, nama (Content-Disposition atau ujung alamat) dan jenis isi. Unduhannya memakai mesin yang
 * sama dengan Drive: satu koneksi, atau beberapa potongan sekaligus kalau server mendukung Range dan user memintanya.
 *
 * v0.36.7: playlist HLS (.m3u8) juga masuk lewat sini ([fetchHls]); alamat berpenanda [HlsMark] diunduh oleh [HlsTransport.pumpHls].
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

    private val client: OkHttpClient = RedirectGuard.install(OkHttpClient.Builder())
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
        // v0.36.119: scope operasi ini, diikat ke Job pemanggil: Cek dibatalkan = call dan jeda retry di bawah diputus
        val scope = ExtractScope().also { it.bind(coroutineContext[Job]) }
        val u = DirectLinks.parse(url) ?: throw FriendlyException("Bukan alamat http atau https yang valid")
        if (u.scheme != "https") {
            throw FriendlyException("Link http:// (tanpa enkripsi) tidak didukung. Coba ganti awalannya jadi https://")
        }
        // v0.36.25: video + suara DASH Facebook (penanda #dash=) jadi satu file sementara
        if (DashMark.isMarked(url)) return@withContext fetchDash(url, scope)
        // v0.36.7: playlist HLS yang jelas (penanda #hls atau ujung .m3u8) langsung dibaca, tanpa Cek ukuran
        if (HlsMark.isMarked(url) || isPlaylistPath(u)) return@withContext fetchHls(u, null, scope)

        val p = probe(u, headersFor(u.toString()), scope)

        val type = p.type.substringBefore(';').trim().lowercase(Locale.ROOT)
        val attachment = p.disposition?.contains("attachment", ignoreCase = true) == true
        if (!attachment && type == "text/html") {
            throw FriendlyException(MSG_HTML)
        }
        // alamat playlist tanpa ekstensi dikenali dari Content-Type-nya
        if (!attachment && type.contains("mpegurl")) return@withContext fetchHls(u, null, scope)
        // jenis isi yang umum dipakai server untuk playlist yang salah label, dan kecil: intip isinya
        if (!attachment && mightBePlaylist(u, p, type)) {
            val text = try {
                getText(plainUrl(u), headersFor(u.toString()), scope)
            } catch (_: IOException) {
                scope.check() // dibatalkan bukan "bukan playlist": jangan lanjut membangun hasil Cek
                null
            }
            if (text != null && HlsParser.isPlaylist(text)) return@withContext fetchHls(u, text, scope)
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
        // v0.36.25: DASH Facebook: trek video (dan suara) diunduh berurutan ke satu file `.dash`; header browser mini dipakai untuk keduanya
        if (file.kind == MediaKind.DASH) {
            val parts = DashMark.parse(file.dlink)
            if (parts != null) {
                val hdr = headersFor(file.dlink) + mapOf("Accept-Encoding" to "identity")
                return listOf(DownloadSource("dash", parts.video, hdr, null, dash = true, dashAudio = parts.audio))
            }
        }
        // v0.36.7: playlist HLS: alamat dasar tanpa penanda, header browser mini tetap ikut (Referer dan cookie sering wajib)
        if (file.kind == MediaKind.HLS) {
            val hdr = headersFor(file.dlink) + mapOf("Accept-Encoding" to "identity")
            return listOf(DownloadSource("hls", HlsMark.plain(file.dlink), hdr, null, hls = true))
        }
        // identity: OkHttp tidak menambah gzip sendiri, jadi ukuran dan Range selalu menyangkut byte file yang asli
        // header browser mini (UA, Referer, Cookie) lebih dulu; identity tetap menang supaya ukuran dan Range menyangkut byte asli
        val headers = headersFor(file.dlink) + mapOf("Accept-Encoding" to "identity")
        // file yang memang .html tidak ditolak sebagai "halaman web"
        val html = file.name.endsWith(".html", ignoreCase = true) || file.name.endsWith(".htm", ignoreCase = true)
        return listOf(DownloadSource("langsung", file.dlink, headers, if (html) null else DirectSource::explainHtml))
    }

    // ---------- DASH Facebook (v0.36.25) ----------

    /**
     * Cek trek video (dan suara) dari [full] (alamat berpenanda [DashMark]) dengan satu permintaan Range tiap trek. Hasilnya SATU
     * file `nama.dash` (video lalu suara, berurutan); [FolderRemux.afterComplete] menggabungkannya jadi `nama.mp4` sesudah utuh.
     */
    private fun fetchDash(full: String, scope: ExtractScope): ShareInfo {
        val parts = DashMark.parse(full) ?: throw FriendlyException("Alamat video Facebook tidak valid")
        val headers = headersFor(full)
        val vUrl = DirectLinks.parse(parts.video) ?: throw FriendlyException("Alamat video Facebook tidak valid")
        if (vUrl.scheme != "https") throw FriendlyException("Link http:// (tanpa enkripsi) tidak didukung.")
        val pv = probe(vUrl, headers, scope)
        if (pv.type.substringBefore(';').trim().lowercase(Locale.ROOT) == "text/html") throw FriendlyException(MSG_HTML)
        var total = pv.size
        var unknown = pv.size <= 0L
        var audioSize = -1L
        val aRaw = parts.audio
        if (aRaw != null) {
            val aUrl = DirectLinks.parse(aRaw) ?: throw FriendlyException("Alamat suara Facebook tidak valid")
            if (aUrl.scheme != "https") throw FriendlyException("Link http:// (tanpa enkripsi) tidak didukung.")
            val pa = probe(aUrl, headers, scope)
            if (pa.type.substringBefore(';').trim().lowercase(Locale.ROOT) == "text/html") throw FriendlyException(MSG_HTML)
            audioSize = pa.size
            if (pa.size <= 0L) unknown = true else total += pa.size
        }
        val base = DirectLinks.cleanName(parts.title).ifEmpty { "facebook-video" }
        val name = DirectLinks.cleanName("$base.${DashMark.EXT}")
        val file = RemoteFile(
            path = "/$name",
            name = name,
            size = if (unknown) 0L else total,
            dlink = full,
            source = laneId,
            sizeUnknown = unknown,
        )
        return ShareInfo(
            title = "/$name",
            files = listOf(file),
            debug = "[dash: video=${pv.size}, suara=${if (aRaw == null) "tidak ada" else audioSize.toString()}, host=${vUrl.host}]",
        )
    }

    // ---------- HLS (v0.36.7) ----------

    private fun plainUrl(u: HttpUrl): String = u.newBuilder().fragment(null).build().toString()

    private fun isPlaylistPath(u: HttpUrl): Boolean {
        val last = u.pathSegments.lastOrNull().orEmpty().lowercase(Locale.ROOT)
        return last.endsWith(".m3u8") || last.endsWith(".m3u")
    }

    /** Server sering melabeli playlist sebagai teks biasa atau biner. Hanya yang kecil dan bukan file berekstensi yang diintip. */
    private fun mightBePlaylist(u: HttpUrl, p: Probe, type: String): Boolean =
        p.size in 1L..SNIFF_MAX_BYTES &&
            (type == "text/plain" || type == "application/octet-stream" || type == "binary/octet-stream") &&
            !DirectLinks.looksLikeFile(u.toString())

    /** GET sebuah playlist sebagai teks. Galat HTTP dijelaskan dengan bahasa yang sama dengan [probeOnce]. */
    private fun getText(url: String, headers: Map<String, String>, scope: ExtractScope, callTimeoutMs: Long = 0L): String {
        val httpUrl = url.toHttpUrlOrNull() ?: throw FriendlyException("Alamat playlist tidak valid")
        val req = Request.Builder().url(httpUrl)
            .header("User-Agent", UA)
            .apply { for ((n, v) in headers) header(n, v) }
            .header("Accept-Encoding", "identity")
            .build()
        val call = client.newCall(req)
        // v0.36.169 (audit #10): [callTimeoutMs] > 0 = batas keras seluruh permintaan (menghubungi + membaca isi), jadi isi yang menetes
        // pelan tidak bisa menahan Cek melewati anggarannya; habis waktu = IOException biasa ([renditionChoices] melewatinya)
        if (callTimeoutMs > 0L) call.timeout().timeout(callTimeoutMs, TimeUnit.MILLISECONDS)
        val bytes = try {
            scope.withCall(call) { r ->
                val code = r.code
                when {
                    code == 401 || code == 403 ->
                        throw FriendlyException("Server menolak playlist (HTTP $code). Link mungkin butuh login, sudah kedaluwarsa, atau hanya jalan di browser.")
                    code == 404 || code == 410 ->
                        throw FriendlyException("Playlist tidak ditemukan (HTTP $code). Link mungkin salah atau sudah dihapus.")
                    code == 429 ->
                        throw FriendlyException("Server membatasi permintaan (HTTP 429). Tunggu sebentar lalu Cek lagi.")
                    !r.isSuccessful -> throw FriendlyException("Server membalas HTTP $code")
                }
                val body = r.body ?: throw FriendlyException("Balasan playlist kosong")
                HlsIo.readLimited(body.byteStream(), MAX_PLAYLIST_BYTES)
            }
        } catch (e: UnknownServiceException) {
            throw FriendlyException("Link ini mengarah ke alamat http:// (tanpa enkripsi), yang tidak didukung.")
        }
        return String(bytes, Charsets.UTF_8)
    }

    /** Nama dasar file hasil: ujung path tanpa ekstensi, melewati nama umum (index, master, playlist...), lalu host. */
    private fun hlsBaseName(u: HttpUrl): String {
        val generic = setOf("index", "playlist", "master", "main", "manifest", "chunklist", "media", "stream", "hls", "video", "prog_index")
        val segs = u.pathSegments.filter { it.isNotEmpty() }
        for (i in segs.indices.reversed()) {
            val raw = try {
                URLDecoder.decode(segs[i].replace("+", "%2B"), "UTF-8")
            } catch (_: Exception) {
                segs[i]
            }
            val stem = raw.substringBeforeLast('.', raw).trim()
            if (stem.isNotEmpty() && stem.lowercase(Locale.ROOT) !in generic) {
                val clean = DirectLinks.cleanName(stem)
                if (clean.isNotEmpty()) return clean
            }
        }
        return DirectLinks.cleanName(u.host).ifEmpty { "video" }
    }

    private fun requirePlayable(media: HlsMedia) {
        media.problem?.let { throw FriendlyException("Playlist HLS ini tidak bisa diunduh: $it") }
        if (media.live) {
            throw FriendlyException("Ini siaran langsung (live), tidak bisa diunduh. Hanya playlist yang sudah lengkap (video biasa) yang didukung.")
        }
    }

    /**
     * Baca playlist HLS di [u] ([preloaded] = isinya kalau sudah diambil). Playlist media jadi SATU file. Playlist master jadi
     * satu file per kualitas (terbaik di depan), supaya daftar file di Beranda sekaligus menjadi pilihan kualitas;
     * [HlsMark.preselect] mencentang yang terbaik saja. Dalam kedua kasus alamat file diberi penanda [HlsMark].
     */
    private fun fetchHls(u: HttpUrl, preloaded: String?, scope: ExtractScope): ShareInfo {
        val url = plainUrl(u)
        val headers = headersFor(u.toString())
        val text = preloaded ?: getText(url, headers, scope)
        if (!HlsParser.isPlaylist(text)) throw FriendlyException("Isinya bukan playlist HLS (tidak diawali #EXTM3U)")
        val base = hlsBaseName(u)

        val variants = HlsParser.parseMaster(text, url)
        if (variants == null) {
            val media = HlsParser.parseMedia(text, url)
            requirePlayable(media)
            val name = DirectLinks.cleanName("$base.${media.ext}")
            val file = RemoteFile(
                path = "/$name",
                name = name,
                size = 0L, // playlist media tidak menyebut laju bit: ukuran baru ketahuan setelah diunduh
                dlink = HlsMark.mark(url),
                source = laneId,
                sizeUnknown = true,
            )
            return ShareInfo(
                title = "/$name",
                files = listOf(file),
                debug = "[hls: media, potongan=${media.units.size}, durasi=${media.durationSec.toInt()}s, tipe=${media.ext}]",
            )
        }

        val choices = loadChoices(variants, url, headers, scope)
        val used = HashSet<String>()
        val files = choices.mapIndexed { i, ch ->
            val v = ch.variant
            val tag = when {
                v.height > 0 -> "${v.height}p"
                v.bandwidth > 0L -> "${v.bandwidth / 1000}k"
                else -> "${i + 1}"
            }
            val ext = ch.media?.ext ?: "ts"
            val name = DirectLinks.uniqueName(used, "$base ($tag)", ext)
            RemoteFile(
                path = "/$name",
                name = name,
                size = ch.sizeEstimate,
                dlink = HlsMark.mark(v.url),
                source = laneId,
                sizeUnknown = true, // perkiraan, bukan ukuran pasti
            )
        }
        // v0.36.132: trek suara terpisah (hanya audio) dan subtitle WebVTT ikut jadi baris file; tidak tercentang bawaannya
        val extras = renditionChoices(text, url, headers, scope)
        val extraFiles = extras.map { ch ->
            val ext = if (ch.kind == "sub") "vtt" else if (ch.media?.ext == "mp4") "m4a" else (ch.media?.ext ?: "m4a")
            val tag = if (ch.kind == "sub") "sub" else "audio"
            val label = ch.extraLabel.orEmpty().substringAfter("· ", "").substringBeforeLast(" (.").trim()
            val name = DirectLinks.uniqueName(used, if (label.isEmpty()) "$base ($tag)" else "$base ($tag $label)", ext)
            RemoteFile(
                path = "/$name",
                name = name,
                size = 0L,
                dlink = HlsMark.mark(ch.variant.url),
                source = laneId,
                sizeUnknown = true,
            )
        }
        return ShareInfo(title = "/$base", files = files + extraFiles, debug = "[hls: master, kualitas=${files.size}, tambahan=${extraFiles.size}]")
    }

    /**
     * v0.36.132: trek suara terpisah (AUDIO dengan URI) dan subtitle (SUBTITLES) di playlist master [text] sebagai pilihan
     * tambahan, paling banyak [MAX_AUDIO_TRACKS] suara dan [MAX_SUBTITLES] subtitle. Suara dimuat playlistnya (jenis isi dan
     * durasi); yang DRM, live, atau gagal dimuat dilewati diam-diam, karena ini hanya tambahan. Subtitle tidak dimuat dulu
     * (isinya baru dibaca waktu diunduh). Tidak pernah melempar kecuali dibatalkan.
     */
    private fun renditionChoices(text: String, base: String, headers: Map<String, String>, scope: ExtractScope): List<HlsChoice> {
        val host = base.toHttpUrlOrNull()?.host
        val out = ArrayList<HlsChoice>()
        var audio = 0
        var subs = 0
        // v0.36.157 (audit #4): tambahan tidak boleh membuat Cek menggantung. Yang dihitung bukan hanya yang sukses: jumlah percobaan,
        // jumlah gagal, dan waktu totalnya dibatasi (dulu 100 rendition rusak dicoba semuanya, 30 dtk per biji).
        val deadline = System.nanoTime() + RENDITION_BUDGET_MS * 1_000_000L
        var tried = 0
        var failed = 0
        for ((i, r) in HlsParser.parseRenditions(text, base).withIndex()) {
            val isSub = r.type == "SUBTITLES"
            if (if (isSub) subs >= MAX_SUBTITLES else audio >= MAX_AUDIO_TRACKS) continue
            if (tried >= MAX_RENDITION_TRIES || failed >= MAX_RENDITION_FAILS || System.nanoTime() > deadline) break
            tried++
            val title = r.title().ifEmpty { "${i + 1}" }
            val variant = HlsVariant(r.url, 0L, 0, 0, "", false)
            try {
                scope.check()
                // v0.36.169 (audit #10): sisa anggaran jadi batas keras permintaan ini
                val left = ((deadline - System.nanoTime()) / 1_000_000L).coerceAtLeast(1L)
                val body = getText(r.url, HlsIo.headersFor(headers, host, r.url), scope, left)
                if (!HlsParser.isPlaylist(body)) { failed++; continue }
                val media = HlsParser.parseMedia(body, r.url)
                if (media.problem != null || media.live) { failed++; continue }
                if (isSub) {
                    // subtitle: hanya segmen WebVTT (atau tanpa ekstensi; diunduh lewat [HlsVtt] karena namanya .vtt). Segmen .ts/.mp4 dsb.
                    // akan tertulis mentah ke file .vtt, jadi ditolak sekarang
                    if (media.segExt.isNotEmpty() && media.ext != "vtt") { failed++; continue }
                    // v0.36.169 (audit #10): yang tidak bisa diunduh [HlsTransport.pumpVtt] (terenkripsi, BYTERANGE) ditolak sekarang,
                    // bukan lolos Cek lalu gagal FATAL saat diunduh
                    if (media.units.any { it.key != null || it.rangeLen >= 0L }) { failed++; continue }
                    subs++
                    out.add(HlsChoice(variant, null, "Subtitle · $title (.vtt)", "sub"))
                } else {
                    if (media.ext == "vtt") { failed++; continue }
                    audio++
                    val ext = if (media.ext == "mp4") "m4a" else media.ext
                    out.add(HlsChoice(variant, media, "Hanya audio · $title (.$ext)", "audio"))
                }
            } catch (e: IOException) {
                scope.check() // dibatalkan: berhenti; selain itu trek ini saja yang dilewati
                failed++
            }
        }
        return out
    }

    /**
     * Muat playlist media tiap kualitas (paling banyak [MAX_VARIANTS]) untuk durasi dan jenis isinya. Yang tidak bisa diunduh
     * (DRM, live, gagal dimuat) dibuang; terurut dari yang terbaik. Tidak ada yang tersisa = [FriendlyException] dengan alasannya.
     */
    private fun loadChoices(variants: List<HlsVariant>, base: String, headers: Map<String, String>, scope: ExtractScope): List<HlsChoice> {
        val host = base.toHttpUrlOrNull()?.host
        val sorted = variants.distinctBy { it.url }
            .sortedWith(compareByDescending<HlsVariant> { it.height }.thenByDescending { it.bandwidth })
            .take(MAX_VARIANTS)
        val out = ArrayList<HlsChoice>()
        var firstProblem: String? = null
        for (v in sorted) {
            try {
                val text = getText(v.url, HlsIo.headersFor(headers, host, v.url), scope)
                if (!HlsParser.isPlaylist(text)) throw IOException("bukan playlist HLS")
                val media = HlsParser.parseMedia(text, v.url)
                val why = media.problem ?: if (media.live) "siaran langsung (live)" else null
                if (why == null) out.add(HlsChoice(v, media)) else if (firstProblem == null) firstProblem = why
            } catch (e: IOException) {
                scope.check() // dibatalkan: jangan lanjut memuat kualitas berikutnya
                if (firstProblem == null) firstProblem = e.message ?: "gagal dimuat"
            }
        }
        if (out.isEmpty()) {
            throw FriendlyException("Tidak ada kualitas yang bisa diunduh" + (firstProblem?.let { ": $it" } ?: ""))
        }
        return out
    }

    /**
     * Untuk layar pilih kualitas (browser mini): daftar kualitas kalau [url] playlist master, atau null kalau playlist media
     * (cuma satu kualitas, langsung [fetch]). Playlist yang bukan HLS atau tidak bisa diunduh = [FriendlyException].
     */
    suspend fun hlsChoices(url: String): List<HlsChoice>? = withContext(Dispatchers.IO) {
        val scope = ExtractScope().also { it.bind(coroutineContext[Job]) } // v0.36.119: sama dengan fetch
        val u = DirectLinks.parse(url) ?: throw FriendlyException("Bukan alamat http atau https yang valid")
        if (u.scheme != "https") {
            throw FriendlyException("Link http:// (tanpa enkripsi) tidak didukung. Coba ganti awalannya jadi https://")
        }
        val plain = plainUrl(u)
        val headers = headersFor(u.toString())
        val text = getText(plain, headers, scope)
        if (!HlsParser.isPlaylist(text)) throw FriendlyException("Isinya bukan playlist HLS (tidak diawali #EXTM3U)")
        val variants = HlsParser.parseMaster(text, plain) ?: return@withContext null
        loadChoices(variants, plain, headers, scope) + renditionChoices(text, plain, headers, scope) // v0.36.132: hanya audio dan subtitle di bawah kualitas video
    }

    /** Satu permintaan `Range: bytes=0-0`. Server yang menolak Range (416) diulang tanpa Range; isinya tidak pernah dibaca. */
    private fun probe(u: HttpUrl, extra: Map<String, String>, scope: ExtractScope): Probe {
        var lastIo: IOException? = null
        for (attempt in 0 until 2) {
            try {
                return probeOnce(u, extra, withRange = true, scope) ?: probeOnce(u, extra, withRange = false, scope)
                    ?: throw FriendlyException("Server menolak permintaan ukuran file")
            } catch (e: FriendlyException) {
                throw e
            } catch (e: UnknownServiceException) {
                // OkHttp melarang http:// (cleartext) di Android 9+, termasuk lewat redirect dari https
                throw FriendlyException("Link ini mengarah ke alamat http:// (tanpa enkripsi), yang tidak didukung.")
            } catch (e: IOException) {
                scope.check() // call diputus karena dibatalkan bukan kegagalan yang perlu diulang
                lastIo = e
                if (attempt == 0) scope.sleep(800)
            }
        }
        throw lastIo ?: IOException("Gagal menghubungi server")
    }

    /** Null = 416 saat memakai Range (ulangi tanpa Range). Galat HTTP lain dilempar sebagai [FriendlyException]. */
    private fun probeOnce(u: HttpUrl, extra: Map<String, String>, withRange: Boolean, scope: ExtractScope): Probe? {
        val req = Request.Builder().url(u)
            .header("User-Agent", UA)
            .apply { for ((n, v) in extra) header(n, v) }
            .header("Accept-Encoding", "identity")
            .apply { if (withRange) header("Range", "bytes=0-0") }
            .build()
        scope.withCall(client.newCall(req)) { r ->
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

        /** v0.36.7: playlist yang lebih besar dari ini dianggap salah; kualitas yang dimuat paling banyak sekian (terbaik dulu). */
        private const val MAX_PLAYLIST_BYTES = 4L * 1024 * 1024
        private const val MAX_VARIANTS = 10
        private const val MAX_AUDIO_TRACKS = 3 // v0.36.132
        private const val MAX_SUBTITLES = 8 // v0.36.132
        private const val MAX_RENDITION_TRIES = 12 // v0.36.157: percobaan memuat trek tambahan, sukses atau gagal
        private const val MAX_RENDITION_FAILS = 3 // v0.36.157: berhenti setelah segini gagal/ditolak
        private const val RENDITION_BUDGET_MS = 20_000L // v0.36.157: total waktu memuat trek tambahan
        private const val SNIFF_MAX_BYTES = 2L * 1024 * 1024

        private const val MSG_HTML =
            "Link ini halaman web, bukan file langsung. Di browser, tahan tombol Unduh lalu pilih \"Salin alamat link\", dan tempel alamat itu di sini."
    }
}
