package app.dumulbungkus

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

    fun classify(url: String): SniffKind? {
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
