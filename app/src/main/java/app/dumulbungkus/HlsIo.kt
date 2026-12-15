package app.dumulbungkus

import android.content.Context
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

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
     * Header untuk [url]. Cookie dan Authorization hanya ikut ke host yang sama dengan [baseHost] (host playlist): segmen di CDN
     * lain tidak boleh menerima cookie situs asal. User-Agent dan Referer tetap ikut.
     */
    fun headersFor(headers: Map<String, String>, baseHost: String?, url: String): Map<String, String> {
        val host = url.toHttpUrlOrNull()?.host
        if (host == null || host == baseHost) return headers
        return headers.filterKeys { !it.equals("Cookie", ignoreCase = true) && !it.equals("Authorization", ignoreCase = true) }
    }
}
