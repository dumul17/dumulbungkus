package app.dumulbungkus

import okhttp3.ResponseBody
import java.io.IOException

/**
 * Baca paling banyak [max] byte pertama body sebagai teks, lalu berhenti. Pengganti `body.string().take(n)`: yang itu membaca
 * SELURUH body ke memori dulu (server yang salah melabeli file 2 GB sebagai text/html = OutOfMemoryError) baru memotongnya.
 */
@Throws(IOException::class)
fun ResponseBody.textCapped(max: Int = 20_000): String {
    val src = source()
    src.request(max.toLong())
    val n = minOf(src.buffer.size, max.toLong())
    return src.buffer.readString(n, Charsets.UTF_8)
}
