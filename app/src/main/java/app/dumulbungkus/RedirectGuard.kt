package app.dumulbungkus

import okhttp3.Interceptor
import okhttp3.OkHttpClient

/**
 * Header rahasia (Cookie, Authorization) yang dipasang manual di permintaan awal tidak boleh ikut ke host lain saat server
 * mengalihkan (redirect). OkHttp hanya membuang Authorization, dan Cookie manual tetap terbawa. Pasang lewat [install] pada
 * klien yang followRedirects(true): tiap lompatan dibandingkan dengan host permintaan awal; beda situs, atau HTTPS turun
 * ke HTTP, berarti header rahasia dibuang dari lompatan itu saja.
 */
object RedirectGuard {
    private class Origin(val host: String, val https: Boolean)

    private val SECRET = listOf("Cookie", "Authorization", "Proxy-Authorization")

    /** Akhiran umum dua label: "a.co.id" dan "b.co.id" bukan satu situs. */
    private val TWO_LABEL = setOf("co.id", "co.uk", "com.au", "co.jp", "co.in", "com.br", "co.nz", "or.id", "go.id", "web.id", "my.id")

    private val IPV4 = Regex("\\d{1,3}(\\.\\d{1,3}){3}")

    private fun site(host: String): String {
        val h = host.lowercase().trimEnd('.')
        // alamat IP (v4 / v6) tidak punya "domain induk": bandingkan utuh, jangan potong dua oktet terakhir
        if (h.contains(':') || IPV4.matches(h)) return h
        val p = h.split('.')
        if (p.size <= 2) return h
        val last2 = p.takeLast(2).joinToString(".")
        return if (last2 in TWO_LABEL) p.takeLast(3).joinToString(".") else last2
    }

    fun sameSite(a: String, b: String): Boolean = a.equals(b, ignoreCase = true) || site(a) == site(b)

    private val mark = Interceptor { chain ->
        val r = chain.request()
        chain.proceed(r.newBuilder().tag(Origin::class.java, Origin(r.url.host, r.url.isHttps)).build())
    }

    private val strip = Interceptor { chain ->
        val r = chain.request()
        val o = r.tag(Origin::class.java)
        val risky = o != null && (!sameSite(o.host, r.url.host) || (o.https && !r.url.isHttps))
        if (!risky || SECRET.none { r.header(it) != null }) {
            chain.proceed(r)
        } else {
            val b = r.newBuilder()
            for (n in SECRET) b.removeHeader(n)
            chain.proceed(b.build())
        }
    }

    fun install(b: OkHttpClient.Builder): OkHttpClient.Builder = b.addInterceptor(mark).addNetworkInterceptor(strip)
}
