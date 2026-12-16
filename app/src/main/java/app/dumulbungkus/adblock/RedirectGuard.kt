package app.dumulbungkus.adblock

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

    /** Definisi "situs" dipakai bersama dengan adblock ([Site]): eTLD+1, IP dibandingkan utuh. */
    fun sameSite(a: String, b: String): Boolean = Site.same(a, b)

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
