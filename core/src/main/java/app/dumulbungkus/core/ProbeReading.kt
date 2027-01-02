package app.dumulbungkus.core

import okhttp3.HttpUrl
import java.net.URLDecoder

/**
 * v0.36.664 (refactor jalur kembar batch 2): satu penafsir balasan probe `Range: bytes=0-0` dan konstanta
 * request yang dulu disalin per jalur (HitProbe, HitThumbs, Drive, Direct, SpeedTest, PlayProxy, ExternalPlay).
 * Perilaku lama dipertahankan apa adanya, kecuali tiga sel dinyatakan sengaja di bawah.
 */
object ProbeReading {
    /** UA Windows pendek untuk request unduhan/probe/play; dulu literal sama di lima berkas. UA halaman login/TeraBox beda, tidak ikut. */
    const val UA_WINDOWS = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36"

    /**
     * Total dari `Content-Range` balasan 206 ("bytes 0-0/12345"); tak terbaca (termasuk bintang) jadi [unknown].
     * Ini bacaan probe ukuran saja, bukan bukti resume — bukti sambungan tetap ResumeCheck di download.
     */
    fun total206(contentRange: String?, unknown: Long = 0L): Long =
        contentRange?.substringAfterLast('/')?.trim()?.toLongOrNull()?.takeIf { it >= 0L } ?: unknown

    /** Ukuran hasil probe: 206 dari total Content-Range, selain itu panjang badan (null/negatif jadi 0). */
    fun probeSize(code: Int, contentRange: String?, bodyLength: Long?): Long =
        if (code == 206) total206(contentRange) else bodyLength?.coerceAtLeast(0L) ?: 0L

    private val CD_STAR = Regex("""filename\*\s*=\s*([^']*)'[^']*'([^;]+)""", RegexOption.IGNORE_CASE)
    private val CD_PLAIN = Regex("""filename\s*=\s*(?:"([^"]*)"|([^;]+))""", RegexOption.IGNORE_CASE)

    /**
     * Nama file dari header Content-Disposition (filename* menang atas filename), apa adanya termasuk `/`
     * (nama Drive boleh mengandungnya; hilir Direct/Drive membersihkan pemisah jadi `_` lewat cleanName,
     * MediaSniffer memotong path di pintunya sendiri); null kalau tidak ada.
     * Satu parser untuk Direct/Drive/MediaSniffer yang dulu tiga salinan beda pinggiran. Sel berubah dinyatakan
     * sengaja: charset filename* kini dihormati di semua jalur (dulu Drive hanya menerima UTF-8 dan MediaSniffer
     * selalu decode UTF-8), filename* yang gagal di-decode kembali apa adanya (dulu Direct/Drive membuangnya
     * jadi null), dan nama kosong jadi null (dulu Direct/Drive mengembalikan "" yang hilirnya sama).
     */
    fun dispositionName(contentDisposition: String?): String? {
        val cd = contentDisposition?.takeIf { it.isNotBlank() } ?: return null
        val raw = CD_STAR.find(cd)?.let { m ->
            val encoded = m.groupValues[2].trim()
            try {
                URLDecoder.decode(encoded.replace("+", "%2B"), m.groupValues[1].ifBlank { "UTF-8" })
            } catch (_: Exception) {
                encoded
            }
        } ?: CD_PLAIN.find(cd)?.let { m -> m.groupValues[1].ifEmpty { m.groupValues[2] }.trim() }
        return raw?.takeIf { it.isNotEmpty() }
    }

    /**
     * Header `Location` balasan HEAD jadi alamat mutlak terhadap [requestUrl]; kosong jadi null, yang tidak
     * bisa di-resolve kembali apa adanya. Dulu jalur unduhan me-resolve, jalur Putar Luar tidak — sekarang sama.
     */
    fun resolveLocation(requestUrl: HttpUrl, location: String?): String? =
        location?.takeIf { it.isNotEmpty() }?.let { loc -> requestUrl.resolve(loc)?.toString() ?: loc }
}
