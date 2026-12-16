package app.dumulbungkus.adblock

import java.util.Locale

/**
 * v0.36.113: bacaan alamat mentah yang murah untuk hot path (`shouldInterceptRequest` jalan untuk SETIAP subresource halaman,
 * di utas WebView). Tanpa parse HttpUrl, tanpa Uri.parse. Murni (tanpa Android), jadi gampang diuji.
 *
 * Aturan pakai: null = "tidak bisa dipastikan murah" (skema bukan http(s), ada backslash atau '%' sebelum query, tanpa host). Pemanggil WAJIB jatuh ke
 * jalur penuh (HttpUrl) saat itu, supaya hasilnya tidak pernah berbeda dari sebelum optimasi.
 */
object UrlFast {
    /**
     * Ekstensi (huruf kecil, tanpa titik) segmen path terakhir alamat http(s); "" kalau tidak ada; null kalau tidak bisa dipastikan.
     * Query dan fragment tidak ikut. Sama dengan `pathSegments.last().substringAfterLast('.', "").lowercase()` pada HttpUrl
     * untuk alamat baku (bentuk yang dikirim WebView).
     */
    fun rawExt(url: String): String? {
        val s = when {
            url.startsWith("https://") -> 8
            url.startsWith("http://") -> 7
            else -> return null
        }
        val n = url.length
        var end = n
        var i = s
        while (i < n) {
            val c = url[i]
            if (c == '?' || c == '#') {
                end = i
                break
            }
            if (c == '\\' || c == '%') return null // '%': HttpUrl.pathSegments MENDECODE (a%2Emp4 = a.mp4), jadi pembacaan mentah tidak sah
            i++
        }
        val slash = url.indexOf('/', s)
        if (slash < 0 || slash >= end) return if (end > s) "" else null // tanpa path: yang ada hanya host; kosong = tidak sah
        if (slash == s) return null // "https:///x": tanpa host
        val ls = url.lastIndexOf('/', end - 1)
        val dot = url.lastIndexOf('.', end - 1)
        if (dot < ls) return ""
        return url.substring(dot + 1, end).lowercase(Locale.ROOT)
    }

    /**
     * Query alamat mungkin memuat parameter jenis media (`mime`, `type`, `content_type`, `contenttype`; [MediaSniffer.classify]),
     * atau nama parameter yang disandikan (`%`). Sengaja longgar: salah "ya" hanya berarti jalur penuh, salah "tidak" tidak boleh.
     */
    fun queryMayNameMime(url: String): Boolean {
        val q = url.indexOf('?')
        if (q < 0) return false
        val f = url.indexOf('#')
        if (f in 0 until q) return false // '?' ada di dalam fragment: bukan query
        val query = if (f < 0) url.substring(q + 1) else url.substring(q + 1, f)
        return query.contains("mime") || query.contains("type") || query.contains('%')
    }
}
