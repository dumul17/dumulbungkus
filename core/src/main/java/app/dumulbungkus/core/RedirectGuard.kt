package app.dumulbungkus.core

import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Header rahasia (Cookie, Authorization) yang dipasang manual di permintaan awal tidak boleh ikut ke host lain saat server
 * mengalihkan (redirect). OkHttp hanya membuang Authorization, dan Cookie manual tetap terbawa. Pasang lewat [install] pada
 * klien yang followRedirects(true): tiap lompatan dibandingkan dengan host permintaan awal; beda situs, atau HTTPS turun
 * ke HTTP, berarti header rahasia dibuang dari lompatan itu saja.
 */
object RedirectGuard {
    /**
     * Asal permintaan awal plus [terjauh]: tingkat Sec-Fetch-Site terjauh yang pernah
     * dicapai rantai redirect ini. Tag ikut terbawa OkHttp antar hop, sedangkan ubahan
     * network interceptor tidak: request redirect berikutnya disusun dari request
     * sebelum interceptor jaringan, jadi tanpa ingatan di tag klaim same-origin/
     * same-site hidup lagi begitu rantai kembali ke situs asal (A -> B -> A).
     */
    internal class Origin(val host: String, val https: Boolean, val asalUrl: String) {
        var terjauh = 0
    }

    private val URUTAN = listOf("same-origin", "same-site", "cross-site")

    private val SECRET = listOf("Cookie", "Authorization", "Proxy-Authorization")

    /** Definisi "situs" dipakai bersama dengan adblock ([Site]): eTLD+1, IP dibandingkan utuh. */
    fun sameSite(a: String, b: String): Boolean = Site.same(a, b)

    private val mark = Interceptor { chain ->
        val r = chain.request()
        chain.proceed(r.newBuilder().tag(Origin::class.java, Origin(r.url.host, r.url.isHttps, r.url.toString())).build())
    }

    private val strip = Interceptor { chain ->
        val r = chain.request()
        val o = r.tag(Origin::class.java)
        chain.proceed(if (o == null) r else terapkan(r, o))
    }

    /**
     * Satu hop di jaringan: buang header rahasia bila berisiko ([sesudahRedirect]),
     * lalu paksa Sec-Fetch-Site ke tingkat terjauh rantai ini. Tingkat kini dihitung
     * dari Referer terhadap URL hop ini; tanpa Referer yang sah, klaim awal sendiri
     * membatasi hop berikutnya (same-origin berarti pemicu seasal dengan permintaan
     * awal, same-site berarti pemicu sesitus dengannya), jadi redirect ke subdomain
     * atau situs lain tetap menurunkan klaimnya. `none` dan ketiadaan header tidak
     * diubah. Cookie boleh kembali saat rantai pulang ke situs asal (request redirect
     * disusun sebelum interceptor jaringan), klaim same-site tidak boleh.
     */
    internal fun terapkan(r: Request, o: Origin): Request {
        var out = sesudahRedirect(r, o.host, o.https)
        val awal = URUTAN.indexOf(r.header("Sec-Fetch-Site"))
        if (awal >= 0) {
            val kini = URUTAN.indexOf(RequestSpec.secFetchSite(r.header("Referer"), r.url.toString()))
            val batasAsal = when (awal) {
                0 -> URUTAN.indexOf(RequestSpec.secFetchSite(o.asalUrl, r.url.toString()))
                1 -> if (!sameSite(o.host, r.url.host) || o.https != r.url.isHttps) 2 else -1
                else -> -1
            }
            o.terjauh = maxOf(o.terjauh, awal, kini, batasAsal)
            out = out.newBuilder().header("Sec-Fetch-Site", URUTAN[o.terjauh]).build()
        }
        return out
    }

    /**
     * v0.36.687: hop berisiko (beda situs dari asal, atau HTTPS turun ke HTTP) membuang
     * header rahasia dan membetulkan Sec-Fetch-Site jadi cross-site, supaya klaim
     * same-origin/same-site request awal tidak ikut terbawa ke situs lain. `none`
     * (navigasi tanpa pemicu) bukan klaim kedekatan, jadi tidak diubah. Ingatan antar
     * hop ada di [Origin.terjauh] lewat [terapkan], bukan di fungsi ini.
     */
    internal fun sesudahRedirect(r: Request, originHost: String, originHttps: Boolean): Request {
        val risky = !sameSite(originHost, r.url.host) || (originHttps && !r.url.isHttps)
        if (!risky) return r
        val site = r.header("Sec-Fetch-Site")
        if (SECRET.none { r.header(it) != null } && (site == null || site == "none" || site == "cross-site")) return r
        val b = r.newBuilder()
        for (n in SECRET) b.removeHeader(n)
        if (site != null && site != "none") b.header("Sec-Fetch-Site", "cross-site")
        return b.build()
    }

    fun install(b: OkHttpClient.Builder): OkHttpClient.Builder = b.addInterceptor(mark).addNetworkInterceptor(strip)
}
