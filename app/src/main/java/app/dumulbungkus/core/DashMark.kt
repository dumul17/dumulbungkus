package app.dumulbungkus.core

import org.json.JSONObject
import java.net.URLDecoder
import java.net.URLEncoder

/**
 * v0.36.25: penanda pada alamat file untuk DASH Facebook (video dan suara dua file terpisah, digabung jadi satu MP4).
 * Bentuknya `alamat-video#dash=<JSON di-encode>`; JSON memuat alamat suara (`a`, boleh kosong) dan judul (`t`). Alamat video
 * dipakai apa adanya sebagai kunci header titipan (`SniffHeaders.keyOf` membuang #fragment), jadi Referer dan cookie browser
 * mini ikut untuk kedua alamat. Sama seperti [HlsMark], boleh tersimpan di riwayat dan catatan Lanjutkan.
 */
object DashMark {
    private const val TAG = "dash="

    /** Ekstensi file sementara: dua MP4 berurutan, digabung jadi `.mp4` setelah utuh (`FolderRemux.afterComplete`). */
    const val EXT = "dash"

    class Parts(val video: String, val audio: String?, val title: String)

    fun make(video: String, audio: String?, title: String): String {
        val body = JSONObject().put("a", audio.orEmpty()).put("t", title).toString()
        return video.substringBefore('#') + "#" + TAG + URLEncoder.encode(body, "UTF-8")
    }

    fun isMarked(url: String): Boolean = url.substringAfter('#', "").startsWith(TAG)

    fun plain(url: String): String = url.substringBefore('#')

    fun parse(url: String): Parts? {
        val frag = url.substringAfter('#', "")
        if (!frag.startsWith(TAG)) return null
        return try {
            val o = JSONObject(URLDecoder.decode(frag.substring(TAG.length), "UTF-8"))
            Parts(plain(url), o.optString("a").ifEmpty { null }, o.optString("t"))
        } catch (_: Exception) {
            null
        }
    }
}
