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
     * `WEBVTT`, blok `NOTE`/`STYLE`/`REGION`, atau cue `-->`) bukan halaman. [strictText]
     * dimatikan pemutar online karena jalur itu juga melayani kunci AES yang kebetulan ASCII
     * dan potongan subtitle tanpa header; di sana hanya tag/kosong yang ditolak, teks polos
     * tetap diteruskan (Low: pemutar gagal terang, tidak ada berkas korup dinyatakan selesai).
     *
     * v0.36.651: `<` + huruf saja bukan vonis. Ciphertext AES-128 dan irisan BYTERANGE
     * offset sembarang quasi-acak, jadi kepala `<a…` biner muncul ±0,087% per segmen
     * samaran dan dulu FATAL/502 permanen di segmen yang sama. Tag generik kini hanya
     * halaman bila sisa kepala yang diintip memang teks (tanpa byte kontrol, mayoritas
     * ASCII terbaca atau UTF-8 utuh); urutan tag kuat persis (`<!doctype html`, `<!--`,
     * `<html`, `<head`, `<body`, …) tetap vonis sendiri karena peluang acaknya jauh lebih
     * kecil. BOM UTF-16 juga harus terbukti pola teksnya, bukan dua byte pertama saja.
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
        ) return utf16TextPage(head) // BOM UTF-16 hanya vonis bila polanya memang teks
        var i = 0
        if (head.size >= 3 && head[0] == 0xEF.toByte() && head[1] == 0xBB.toByte() &&
            head[2] == 0xBF.toByte()
        ) i = 3
        while (i < head.size && head[i] in byteArrayOf(9, 10, 12, 13, 32)) i++
        if (i >= head.size) return true // kosong/spasi saja bukan segmen
        if (startsWithAscii(head, i, "WEBVTT")) return false
        if (subtitle && (startsWithWord(head, i, "NOTE") || startsWithWord(head, i, "STYLE") ||
                startsWithWord(head, i, "REGION"))
        ) return false // blok WebVTT panjang tanpa cue di kepala yang diintip
        if (head[i] == '<'.code.toByte() && i + 1 < head.size) {
            val n = head[i + 1].toInt().toChar()
            if (n == '!' || n == '?' || n == '/' || n in 'a'..'z' || n in 'A'..'Z') {
                if (strongHtmlStart(head, i) || textualHead(head, i)) return true
            }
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

    /**
     * Awal halaman yang urutan byte-nya cukup panjang/spesifik untuk jadi vonis sendiri:
     * peluang ciphertext acak menabraknya per segmen jauh di bawah vonis `<` + huruf lama.
     * Tag generik lain (`<div`, `<span`, tag kustom) dinilai lewat [textualHead].
     */
    private fun strongHtmlStart(head: ByteArray, from: Int): Boolean {
        if (startsWithAsciiIgnoreCase(head, from, "<!doctype html")) return true
        if (startsWithAscii(head, from, "<!--")) return true
        if (startsWithAsciiIgnoreCase(head, from, "<?xml")) return true
        var j = from + 1
        if (j < head.size && head[j] == '/'.code.toByte()) j++
        for (tag in arrayOf(
            "html", "head", "body", "title", "meta", "script", "style", "form",
            "iframe", "noscript", "link", "base", "frameset", "frame",
        )) {
            if (!startsWithAsciiIgnoreCase(head, j, tag)) continue
            val after = j + tag.length
            if (after >= head.size) return true
            val d = head[after].toInt() and 0xFF
            if (d == 9 || d == 10 || d == 12 || d == 13 || d == 32 || d == '>'.code || d == '/'.code) return true
        }
        return false
    }

    /**
     * Sisa kepala memang teks: tanpa byte kontrol (selain spasi HTML) dan mayoritas ASCII
     * terbaca atau UTF-8 utuh. Kepala biner 512 byte praktis selalu punya byte kontrol dan
     * ASCII terbacanya ±37%, jadi ciphertext `<a…` lolos; halaman `<div>…</div>` tidak.
     */
    private fun textualHead(head: ByteArray, from: Int): Boolean {
        var text = 0
        for (k in from until head.size) {
            val v = head[k].toInt() and 0xFF
            if (v == 9 || v == 10 || v == 12 || v == 13 || v in 32..126) text++
            else if (v < 32 || v == 127) return false
        }
        val len = head.size - from
        return text * 10 >= len * 6 || validUtf8(head.copyOfRange(from, head.size))
    }

    /**
     * BOM UTF-16 + pola teks: pasangan byte sesudah BOM mayoritas karakter ASCII terbaca
     * (byte tinggi nol) dan karakter bukan-spasi pertama `<` atau huruf. Dua byte BOM acak
     * di kepala ciphertext tidak lagi vonis; halaman UTF-16 asli tetap tertangkap.
     */
    private fun utf16TextPage(head: ByteArray): Boolean {
        val littleEndian = head[0] == 0xFF.toByte()
        val pairs = (head.size - 2) / 2
        if (pairs < 4) return false // terlalu pendek untuk membuktikan teks; bukan vonis
        var ascii = 0
        var first = -1
        for (p in 0 until pairs) {
            val lo = head[2 + p * 2].toInt() and 0xFF
            val hi = head[3 + p * 2].toInt() and 0xFF
            val ch = if (littleEndian) lo or (hi shl 8) else hi or (lo shl 8)
            if (ch == 9 || ch == 10 || ch == 12 || ch == 13 || ch in 32..126) ascii++
            if (first < 0 && ch != 9 && ch != 10 && ch != 12 && ch != 13 && ch != 32) first = ch
        }
        if (ascii * 10 < pairs * 8) return false
        return first == '<'.code || first in 'a'.code..'z'.code || first in 'A'.code..'Z'.code
    }

    /** Kata persis di [from] diikuti spasi/baris baru/akhir kepala (blok WebVTT). */
    private fun startsWithWord(head: ByteArray, from: Int, word: String): Boolean {
        if (!startsWithAscii(head, from, word)) return false
        val after = from + word.length
        if (after >= head.size) return true
        val d = head[after].toInt() and 0xFF
        return d == 9 || d == 10 || d == 12 || d == 13 || d == 32
    }

    private fun startsWithAsciiIgnoreCase(head: ByteArray, from: Int, ascii: String): Boolean {
        if (head.size - from < ascii.length) return false
        for (k in ascii.indices) {
            val b = head[from + k].toInt() and 0xFF
            val c = ascii[k].code
            if (b != c && !(c in 'a'.code..'z'.code && b == c - 32)) return false
        }
        return true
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
