package app.dumulbungkus.browser.sniff

import app.dumulbungkus.core.UrlFast
import app.dumulbungkus.storage.SniffHeaders
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.net.URLDecoder
import java.util.Locale

/**
 * Jenis temuan browser mini. [direct] = bisa langsung masuk alur unduh. HLS ikut sejak v0.36.7 (disambung jadi satu file,
 * kualitasnya dipilih di dialog), tapi bukan satu file: tidak diukur dengan Range dan tidak ikut "Semua". DASH belum.
 */
enum class SniffKind(val label: String, val direct: Boolean) {
    VIDEO("VIDEO", true),
    AUDIO("AUDIO", true),
    HLS("HLS", true),
    DASH("DASH", false),

    /** v0.36.25: video Facebook (DASH: video dan suara dua file terpisah), digabung jadi satu MP4 ([FbDash], [DashMark]). */
    FBDASH("FB", true),
}

/**
 * v0.36.0: penebak jenis media dari alamat request. Murni (tanpa Android), jadi gampang diuji.
 *
 * Yang dilihat hanya alamatnya (WebView tidak memberi tahu Content-Type balasan di `shouldInterceptRequest`):
 * ekstensi di ujung path, atau parameter query yang lazim di CDN (`mime=video/mp4`, `type=audio`). Potongan streaming
 * (.ts, .m4s) sengaja dibuang: itu serpihan HLS/DASH, bukan file utuh, dan jumlahnya ratusan per video.
 */
object MediaSniffer {
    private val VIDEO_EXT = setOf("mp4", "m4v", "webm", "mkv", "mov", "avi", "flv", "wmv", "3gp", "ogv")
    private val AUDIO_EXT = setOf("mp3", "m4a", "aac", "flac", "wav", "ogg", "oga", "opus", "weba", "wma")
    private val SEGMENT_EXT = setOf("ts", "m4s", "cmfv", "cmfa", "mts")

    /** v0.36.113: ekstensi yang membuat [classifyFull] bisa menghasilkan jenis; di luar ini (dan tanpa parameter mime/type) pasti null. */
    private val KNOWN_EXT: Set<String> = VIDEO_EXT + AUDIO_EXT + SEGMENT_EXT + setOf("m3u8", "m3u", "mpd")

    fun classify(url: String): SniffKind? {
        // v0.36.113: hot path (dipanggil tiap subresource halaman): alamat yang jelas bukan media ditolak tanpa parse HttpUrl
        val e = UrlFast.rawExt(url)
        if (e != null) {
            // v0.36.117: potongan streaming (.ts, .m4s, ...) ratusan per video: classifyFull selalu null untuknya (dicek sebelum parameter
            // mime/type), jadi tidak perlu parse HttpUrl sama sekali. rawExt != null berarti http(s) dengan host, dan ekstensinya sama
            // dengan yang dibaca HttpUrl (bentuk tak biasa sudah jatuh ke null di atas).
            if (e in SEGMENT_EXT) return null
            if (e !in KNOWN_EXT && !UrlFast.queryMayNameMime(url)) return null
        }
        return classifyFull(url)
    }

    /** Jalur penuh (parse HttpUrl). Terpisah supaya test bisa membandingkannya dengan [classify]. */
    internal fun classifyFull(url: String): SniffKind? {
        val u = url.toHttpUrlOrNull() ?: return null
        if (u.scheme != "http" && u.scheme != "https") return null
        val ext = u.pathSegments.lastOrNull().orEmpty().substringAfterLast('.', "").lowercase(Locale.ROOT)
        if (ext in SEGMENT_EXT) return null
        when (ext) {
            "m3u8", "m3u" -> return SniffKind.HLS
            "mpd" -> return SniffKind.DASH
            in VIDEO_EXT -> return SniffKind.VIDEO
            in AUDIO_EXT -> return SniffKind.AUDIO
        }
        // CDN tanpa ekstensi: googlevideo (`mime=video%2Fmp4`), dll. Dua-duanya sudah di-decode oleh HttpUrl.queryParameter
        for (name in arrayOf("mime", "type", "content_type", "contenttype")) {
            val v = u.queryParameter(name)?.lowercase(Locale.ROOT) ?: continue
            when {
                v.startsWith("video/") -> return if (v.contains("mpegurl")) SniffKind.HLS else SniffKind.VIDEO
                v.startsWith("audio/") -> return SniffKind.AUDIO
            }
        }
        return null
    }

    private val MEDIA_MIME = setOf(
        "application/vnd.apple.mpegurl", "application/x-mpegurl", "application/mpegurl", "application/dash+xml", "application/ogg",
    )
    private val CD_STAR = Regex("""filename\*\s*=\s*[^']*'[^']*'([^;]+)""", RegexOption.IGNORE_CASE)
    private val CD_PLAIN = Regex("""filename\s*=\s*(?:"([^"]*)"|([^;]+))""", RegexOption.IGNORE_CASE)

    /** v0.36.101: nama file dari header Content-Disposition (filename* menang atas filename), tanpa path; null kalau tidak ada. */
    fun dispositionName(contentDisposition: String?): String? {
        val cd = contentDisposition?.takeIf { it.isNotBlank() } ?: return null
        val raw = CD_STAR.find(cd)?.groupValues?.get(1)?.trim()?.let {
            try {
                URLDecoder.decode(it.replace("+", "%2B"), "UTF-8")
            } catch (_: Exception) {
                it
            }
        } ?: CD_PLAIN.find(cd)?.let { m -> m.groupValues[1].ifEmpty { m.groupValues[2] }.trim() }
        return raw?.substringAfterLast('/')?.substringAfterLast('\\')?.takeIf { it.isNotEmpty() }
    }

    /**
     * v0.36.101: apakah unduhan dari halaman ini media (video, audio, HLS/DASH), jadi boleh langsung masuk antrean tanpa
     * dialog. Dilihat dari alamat, tipe MIME yang dilaporkan server, dan ekstensi nama file di Content-Disposition.
     * APK, ZIP, PDF, `application/octet-stream` polos, dan sisanya bukan media: ditanya dulu.
     */
    fun isMediaDownload(url: String, mime: String?, contentDisposition: String?): Boolean {
        if (classify(url) != null) return true
        val m = mime?.substringBefore(';')?.trim()?.lowercase(Locale.ROOT).orEmpty()
        if (m.startsWith("video/") || m.startsWith("audio/") || m in MEDIA_MIME) return true
        val ext = dispositionName(contentDisposition)?.substringAfterLast('.', "")?.lowercase(Locale.ROOT).orEmpty()
        return ext in VIDEO_EXT || ext in AUDIO_EXT || ext == "m3u8" || ext == "m3u" || ext == "mpd"
    }

    /**
     * v0.36.602: unduhan file `.torrent` (pelempar torrent): dari MIME `application/x-bittorrent`, nama
     * Content-Disposition, atau ujung path alamat. Query/fragment tidak dihitung, jadi `x.torrent?dl=1` kena
     * dan `unduh?file=x.torrent` tidak (nama aslinya belum terbukti; server yang jujur mengirim MIME/nama).
     */
    fun isTorrentDownload(url: String, mime: String?, contentDisposition: String?): Boolean {
        val m = mime?.substringBefore(';')?.trim()?.lowercase(Locale.ROOT).orEmpty()
        if (m == "application/x-bittorrent") return true
        val ext = dispositionName(contentDisposition)?.substringAfterLast('.', "")?.lowercase(Locale.ROOT).orEmpty()
        if (ext == "torrent") return true
        val path = url.substringBefore('?').substringBefore('#').lowercase(Locale.ROOT)
        return path.endsWith(".torrent")
    }

    /** Alamat untuk kunci daftar: tanpa #fragment. */
    fun keyOf(url: String): String = SniffHeaders.keyOf(url)

    /** Nama yang enak dibaca untuk daftar: ujung path (di-decode), atau host kalau path kosong. */
    fun displayName(url: String): String {
        val u: HttpUrl = url.toHttpUrlOrNull() ?: return url.take(60)
        val seg = u.pathSegments.lastOrNull { it.isNotEmpty() }.orEmpty()
        val name = try {
            URLDecoder.decode(seg.replace("+", "%2B"), "UTF-8")
        } catch (_: Exception) {
            seg
        }
        return name.ifEmpty { u.host }.take(80)
    }
}
