package app.dumulbungkus.browser.page

import app.dumulbungkus.storage.SniffHeaders
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * v0.36.118: penjaga laporan media dari frame ([FrameRef.onMedia]) dan temuan main-frame. Murni (tanpa Android), jadi gampang diuji.
 *
 * Laporan frame tiba lewat pesan web dan tidak membawa generasi halaman: laporan halaman lama bisa sampai setelah halaman baru
 * dimulai. Untuk frame UTAMA, pengirimnya pasti dokumen top-level, jadi origin-nya harus sama dengan halaman yang sedang
 * dimuat WebView; kalau beda, itu laporan halaman yang sudah ditinggalkan. Untuk iframe tidak ada pembanding yang sah (iframe lintas
 * situs memang beda origin), jadi tidak disaring di sini.
 */
object FrameGuard {
    /** "skema://host[:port]" huruf kecil dari [url], atau null kalau bukan alamat http(s). */
    fun originOf(url: String?): String? {
        val u: HttpUrl = url?.toHttpUrlOrNull() ?: return null
        if (u.scheme != "http" && u.scheme != "https") return null
        return u.scheme + "://" + u.host + if (u.port != HttpUrl.defaultPort(u.scheme)) ":" + u.port else ""
    }

    /**
     * Laporan dari frame utama dengan origin [origin] boleh diterima kalau halaman WebView sekarang ([currentUrl]) satu origin dengannya.
     * Alamat sekarang tak dikenal (null, about:blank, bukan http) = tidak bisa membandingkan: diterima, seperti sebelum penjaga ini.
     */
    fun mainFrameReportCurrent(origin: String, currentUrl: String?): Boolean {
        val cur = originOf(currentUrl) ?: return true
        return cur.equals(origin.trimEnd('/'), ignoreCase = true)
    }

    /**
     * Permintaan main-frame ke [requestUrl] masih halaman yang sedang dibuka WebView? [current] = url dan originalUrl-nya (yang
     * kedua penting untuk alamat yang dialihkan). Dibandingkan tanpa fragment.
     */
    fun mainRequestCurrent(requestUrl: String, current: List<String?>): Boolean {
        val k = SniffHeaders.keyOf(requestUrl)
        return current.any { it != null && SniffHeaders.keyOf(it) == k }
    }
}
