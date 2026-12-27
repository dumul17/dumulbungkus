package app.dumulbungkus.media

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import app.dumulbungkus.core.BodyVerdict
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

    /** Vonis isi pindah ke [BodyVerdict.isHtmlPage] (batch refactor 4); pintu lama dipertahankan. */
    fun isHtmlPage(
        contentType: String?,
        head: ByteArray,
        subtitle: Boolean = false,
        strictText: Boolean = true,
    ): Boolean = BodyVerdict.isHtmlPage(contentType, head, subtitle, strictText)

}
