package app.dumulbungkus.adblock

import app.dumulbungkus.core.Site
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream


/**
 * v0.36.107: pemeriksa host dari daftar iklan yang diunduh ([ExtraLists.update]). Murni (tanpa Android), jadi gampang diuji.
 *
 * AdBlock memblokir host dan semua subdomainnya, jadi satu baris yang terlalu lebar (`co.id`, `github.io`, `blogspot.com`) atau
 * rusak dari daftar upstream bisa mematikan ribuan situs yang sah. Daftar unduhan harus lolos pemeriksaan ini; daftar bawaan
 * dan aturan buatan user tidak lewat sini.
 */
object HostList {
    /** Batas byte satu daftar unduhan (daftar sebenarnya hanya ratusan KB). */
    const val MAX_BYTES = 8L * 1024 * 1024

    private val HOST_RE = Regex("^[a-z0-9]([a-z0-9-]*[a-z0-9])?(\\.[a-z0-9]([a-z0-9-]*[a-z0-9])?)+$")

    /** [host] (huruf kecil, tanpa `www.`) layak jadi aturan: nama host sah, bukan akhiran publik atau platform ([Site.isBroad]). */
    fun valid(host: String): Boolean = host.length <= 253 && HOST_RE.matches(host) && !Site.isBroad(host)

    /**
     * [inp] yang melempar [IOException] begitu lebih dari [max] byte terbaca. [tooLargeMsg] pesan galatnya, disiapkan
     * pemanggil (v0.36.485: teks tampak pengguna datang dari resource pemanggil, berkas ini tetap murni).
     */
    fun capped(inp: InputStream, max: Long = MAX_BYTES, tooLargeMsg: String): InputStream = Capped(inp, max, tooLargeMsg)

    private class Capped(inp: InputStream, private val max: Long, private val tooLargeMsg: String) : FilterInputStream(inp) {
        private var n = 0L

        private fun count(k: Long) {
            n += k
            if (n > max) throw IOException(tooLargeMsg)
        }

        override fun read(): Int {
            val b = super.read()
            if (b >= 0) count(1L)
            return b
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            val r = super.read(b, off, len)
            if (r > 0) count(r.toLong())
            return r
        }
    }
}
