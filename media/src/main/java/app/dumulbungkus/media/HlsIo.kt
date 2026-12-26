package app.dumulbungkus.media

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import app.dumulbungkus.core.RedirectGuard
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * v0.36.145 (audit #16): balasan melebihi batas [HlsIo.readLimited]. Tetap [IOException] (pemanggil lama yang menangkap
 * IOException tidak berubah), tapi bertipe sendiri supaya pemanggil yang tahu mengulang tidak ada gunanya bisa menandainya FATAL.
 */
class ResponseTooLargeException(message: String = "balasan terlalu besar") : IOException(message)

/** Pembantu jaringan yang dipakai bersama [DirectExtractor] dan [ZipDownloader]. */
object HlsIo {
    /** Baca seluruh [input]; lebih dari [max] byte = [ResponseTooLargeException] (playlist atau kunci yang tidak masuk akal besarnya). */
    fun readLimited(input: InputStream, max: Long): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8 * 1024)
        var total = 0L
        while (true) {
            val n = input.read(buf)
            if (n == -1) break
            total += n
            if (total > max) throw ResponseTooLargeException()
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }

    /**
     * v0.36.643: header untuk [url] dari pemilik header di [base] (alamat playlist final sesudah redirect, atau host-nya saja
     * untuk pemanggil lama). Cookie/Authorization/Proxy-Authorization hanya ikut ke situs yang sama (eTLD+1, definisi
     * [RedirectGuard.sameSite]: subdomain sah tidak lagi kehilangan cookie, tenant platform lain tetap beda situs) dan tidak
     * pernah turun HTTPS ke HTTP. Base/target tidak dikenal = rahasia dibuang, bukan dikirim penuh. User-Agent dan Referer
     * tetap ikut lintas host, supaya segmen CDN yang mewajibkan Referer tidak 403.
     */
    fun headersFor(headers: Map<String, String>, base: String?, url: String): Map<String, String> {
        val target = url.toHttpUrlOrNull()
        val baseUrl = base?.toHttpUrlOrNull()
        val baseHost = baseUrl?.host ?: base?.trim()?.takeIf { it.isNotEmpty() }
        val downgrade = baseUrl?.isHttps == true && target?.isHttps == false
        if (target != null && baseHost != null && !downgrade && RedirectGuard.sameSite(baseHost, target.host)) return headers
        return headers.filterKeys {
            !it.equals("Cookie", ignoreCase = true) && !it.equals("Authorization", ignoreCase = true) &&
                !it.equals("Proxy-Authorization", ignoreCase = true)
        }
    }

    /**
     * v0.36.650 r2: balasan berlabel `text/html` belum tentu halaman web. Segmen samaran
     * bernama `.html` di static host otomatis dilabeli `text/html` dari ekstensinya, padahal
     * isinya byte media biner; menolak dari label saja membuat unduhan situs seperti itu
     * FATAL permanen. Jadi label hanya pemicu memeriksa awal isi ([head], hasil peek yang
     * tidak menghabiskan badan): halaman web dikenali dari tag di awal, isi kosong, atau —
     * bila [strictText] — teks polos/JSON galat yang hampir seluruhnya teks terbaca.
     * Byte biner media (TS/fMP4/AAC/terenkripsi) dan subtitle WebVTT ([subtitle], header
     * `WEBVTT` atau cue `-->`) bukan halaman. [strictText] dimatikan pemutar online karena
     * jalur itu juga melayani kunci AES yang kebetulan ASCII dan potongan subtitle tanpa
     * header; di sana hanya tag/kosong yang ditolak, teks polos tetap diteruskan (Low:
     * pemutar gagal terang, tidak ada berkas korup dinyatakan selesai).
     */
    fun isHtmlPage(
        contentType: String?,
        head: ByteArray,
        subtitle: Boolean = false,
        strictText: Boolean = true,
    ): Boolean {
        if (!contentType.orEmpty().substringBefore(';').trim()
                .equals("text/html", ignoreCase = true)
        ) return false
        if (head.size >= 2 &&
            ((head[0] == 0xFF.toByte() && head[1] == 0xFE.toByte()) ||
                (head[0] == 0xFE.toByte() && head[1] == 0xFF.toByte()))
        ) return true // BOM UTF-16: teks, bukan byte media
        var i = 0
        if (head.size >= 3 && head[0] == 0xEF.toByte() && head[1] == 0xBB.toByte() &&
            head[2] == 0xBF.toByte()
        ) i = 3
        while (i < head.size && head[i] in byteArrayOf(9, 10, 13, 32)) i++
        if (i >= head.size) return true // kosong/spasi saja bukan segmen
        if (startsWithAscii(head, i, "WEBVTT")) return false
        if (head[i] == '<'.code.toByte() && i + 1 < head.size) {
            val n = head[i + 1].toInt().toChar()
            if (n == '!' || n == '?' || n == '/' || n in 'a'..'z' || n in 'A'..'Z') return true
        }
        if (subtitle && containsAscii(head, "-->")) return false
        if (!strictText) return false
        var text = 0
        var control = false
        for (b in head) {
            val v = b.toInt() and 0xFF
            if (v == 9 || v == 10 || v == 13 || v in 32..126) text++
            if ((v < 32 && v != 9 && v != 10 && v != 13) || v == 127) control = true
        }
        if (text * 10 >= head.size * 9) return true // teks polos/JSON galat
        return !control && validUtf8(head) // teks non-ASCII utuh, mis. pesan galat UTF-8
    }

    private fun startsWithAscii(head: ByteArray, from: Int, ascii: String): Boolean {
        if (head.size - from < ascii.length) return false
        for (k in ascii.indices) if (head[from + k] != ascii[k].code.toByte()) return false
        return true
    }

    private fun containsAscii(head: ByteArray, ascii: String): Boolean {
        if (head.size < ascii.length) return false
        for (i in 0..head.size - ascii.length) if (startsWithAscii(head, i, ascii)) return true
        return false
    }

    /** UTF-8 struktural; urutan multibyte yang terpotong persis di ujung [head] diterima. */
    private fun validUtf8(head: ByteArray): Boolean {
        var i = 0
        while (i < head.size) {
            val v = head[i].toInt() and 0xFF
            val len = when {
                v < 0x80 -> 1
                v in 0xC2..0xDF -> 2
                v in 0xE0..0xEF -> 3
                v in 0xF0..0xF4 -> 4
                else -> return false
            }
            if (i + len > head.size) {
                // terpotong di batas peek: sisa yang ada harus awal urutan yang sah
                for (k in i + 1 until head.size) {
                    if ((head[k].toInt() and 0xC0) != 0x80) return false
                }
                return true
            }
            for (k in 1 until len) {
                if ((head[i + k].toInt() and 0xC0) != 0x80) return false
            }
            i += len
        }
        return true
    }
}
