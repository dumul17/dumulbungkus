package app.dumulbungkus.adblock

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.util.concurrent.ConcurrentHashMap

/**
 * Satu definisi "situs" (eTLD+1) untuk seluruh app: adblock ([AdBlock.sameSite], [AdBlock] trackLabel) dan penjaga redirect
 * ([RedirectGuard]) memakai ini, supaya "satu situs" berarti hal yang sama di keduanya.
 *
 * Relasinya kesetaraan (`of(a) == of(b)`), jadi transitif dan simetris: `app.example.com`, `analytics.example.com`, dan
 * `example.com` semuanya satu situs, tidak peduli subdomain mana yang jadi halamannya. Akhiran umum dua label (`co.id`,
 * `co.uk`) dan platform multi-tenant (`github.io`, `blogspot.com`) diperlakukan sebagai akhiran publik: `a.github.io` dan
 * `b.github.io` situs berbeda, dan `ads.co.id` adalah domain utuh, bukan subdomain milik `co.id`.
 *
 * Sumber akhiran: Public Suffix List bawaan OkHttp ([okhttp3.HttpUrl.topPrivateDomain], tanpa dependensi atau ukuran APK
 * tambahan), ditambah [PLATFORMS] sebagai jaring pengaman kalau daftar itu tidak memuat bagian privat.
 */
object Site {
    /** Platform tempat tiap penyewa subdomain-nya adalah situs sendiri (jaring pengaman di atas PSL). */
    private val PLATFORMS = setOf(
        "github.io", "gitlab.io", "blogspot.com", "wordpress.com", "pages.dev", "workers.dev", "vercel.app", "netlify.app",
        "herokuapp.com", "web.app", "firebaseapp.com", "appspot.com", "azurewebsites.net", "cloudfront.net", "s3.amazonaws.com",
        "fly.dev", "onrender.com", "glitch.me", "repl.co", "weebly.com", "wixsite.com", "tumblr.com",
    )

    private val IPV4 = Regex("\\d{1,3}(\\.\\d{1,3}){3}")

    private val cache = ConcurrentHashMap<String, String>()

    private fun norm(host: String): String = host.trim().lowercase().trimEnd('.')

    /** Domain situs dari [host]: eTLD+1. Kosong -> kosong; IP, host tanpa titik, dan akhiran publik itu sendiri -> host utuh. */
    fun of(host: String): String {
        val h = norm(host)
        if (h.isEmpty() || !h.contains('.') || h.contains(':') || IPV4.matches(h)) return h
        cache[h]?.let { return it }
        val r = compute(h)
        if (cache.size > 4096) cache.clear()
        cache[h] = r
        return r
    }

    private fun compute(h: String): String {
        for (p in PLATFORMS) {
            if (h == p) return h
            if (h.endsWith(".$p")) {
                // satu label di kiri platform: "x.y.github.io" -> "y.github.io"
                val left = h.removeSuffix(".$p").substringAfterLast('.')
                return "$left.$p"
            }
        }
        return try {
            "https://$h/".toHttpUrlOrNull()?.topPrivateDomain() ?: h
        } catch (_: Exception) {
            h
        }
    }

    /** [a] dan [b] satu situs (eTLD+1 sama). Dua host kosong tidak dianggap satu situs, kecuali keduanya persis sama. */
    fun same(a: String, b: String): Boolean {
        if (a == b) return true
        val sa = of(a)
        return sa.isNotEmpty() && sa == of(b)
    }

    /**
     * v0.36.107: [host] terlalu lebar untuk jadi aturan blokir: akhiran publik (`co.id`, `co.uk`) atau platform multi-tenant
     * (`github.io`, `blogspot.com`) itu sendiri. Memblokirnya mematikan semua situs di bawahnya; subdomain tenant spesifik
     * (`iklan.blogspot.com`) bukan lebar. IP literal dan host tanpa titik tidak dinilai di sini.
     */
    fun isBroad(host: String): Boolean {
        val h = norm(host)
        if (h.isEmpty() || !h.contains('.') || h.contains(':') || IPV4.matches(h)) return false
        if (h in PLATFORMS) return true
        return try {
            "https://$h/".toHttpUrlOrNull()?.topPrivateDomain() == null
        } catch (_: Exception) {
            false
        }
    }

    /** [h] sama dengan [d] atau subdomainnya (`h == d || h.endsWith(".$d")`) tanpa membuat string sambungan; dipakai di hot path. */
    fun under(h: String, d: String): Boolean {
        if (h == d) return true
        val k = h.length - d.length
        return k > 0 && h[k - 1] == '.' && h.endsWith(d)
    }

    /** [host] punya label di kiri domain situsnya (`ads.x.com` ya; `x.com`, `ads.co.id`, `a.github.io`, IP tidak). */
    fun isSub(host: String): Boolean {
        val h = norm(host)
        return h.isNotEmpty() && of(h) != h
    }
}
