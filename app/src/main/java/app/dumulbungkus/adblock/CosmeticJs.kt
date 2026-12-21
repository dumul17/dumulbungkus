package app.dumulbungkus.adblock

import android.content.Context
import app.dumulbungkus.R
import app.dumulbungkus.adblock.AdScripts.COLLAPSE_JS
import app.dumulbungkus.adblock.AdScripts.COSMETIC_JS
import app.dumulbungkus.adblock.AdScripts.FB_APPBAR_JS
import app.dumulbungkus.adblock.AdScripts.FB_BOX_JS
import app.dumulbungkus.adblock.AdScripts.PUSH_JS
import app.dumulbungkus.adblock.AdScripts.SWEEP_JS
import org.json.JSONObject

/**
 * v0.36.301: CSS penyembunyi iklan untuk halaman utama (daftar bawaan [R.raw.adcss] + rakitan skripnya), dipindah dari
 * [AdBlock]. Saklar, izin situs, dan aturan pengguna tetap di pemiliknya, dibaca lewat [Env].
 */
internal object CosmeticJs {
    interface Env {
        val enabled: Boolean
        val cosmetic: Boolean
        val sweep: Boolean
        fun hostOf(url: String): String
        fun isAllowed(host: String): Boolean
        fun isShare(url: String): Boolean
        fun ruleSnapshot(): Any
        fun ruleCss(host: String): List<String>
    }

    /** Selektor untuk semua situs dan per situs (kunci = domain, cocok juga dengan subdomainnya). */
    @Volatile
    private var cssGlobal: List<String> = emptyList()

    @Volatile
    private var cssSite: Map<String, List<String>> = emptyMap()

    /** Muat daftar bawaan; dicoba lagi di panggilan berikutnya selama kedua daftar masih kosong. */
    fun load(ctx: Context) {
        if (cssGlobal.isEmpty() && cssSite.isEmpty()) loadCss(ctx)
    }

    /**
     * Baca [R.raw.adcss]: satu aturan per baris, `!` = komentar. `##selektor` berlaku di semua situs,
     * `a.com,b.com##selektor` hanya di situs itu. Hanya CSS biasa; aturan ala ABP yang butuh skrip (`:has-text`, `:xpath`, dst.)
     * dilewati. Tidak terbaca = tidak ada yang disembunyikan, browser tetap jalan.
     */
    private fun loadCss(ctx: Context) {
        try {
            val g = ArrayList<String>()
            val s = HashMap<String, MutableList<String>>()
            ctx.resources.openRawResource(R.raw.adcss).bufferedReader().useLines { lines ->
                for (raw in lines) {
                    val (domains, sel) = ListParser.parseCssLine(raw) ?: continue
                    if (domains.isEmpty()) g.add(sel) else for (d in domains) s.getOrPut(d) { ArrayList<String>() }.add(sel)
                }
            }
            cssGlobal = g
            cssSite = s
        } catch (_: Exception) {
        }
    }

    /**
     * Skrip yang memasang CSS penyembunyi iklan di halaman [pageUrl], atau null kalau tidak perlu: adblock atau saklar CSS mati,
     * situs diizinkan, link share yang dikenal ekstraktor, atau tidak ada aturan untuk situs ini. Dijalankan dari
     * `evaluateJavascript` (aman dipasang berulang: sekali per dokumen). Hanya halaman utama, tidak masuk ke iframe.
     */
    fun build(pageUrl: String, env: Env): String? {
        if (!env.enabled || !pageUrl.startsWith("http", ignoreCase = true)) return null
        val host = env.hostOf(pageUrl)
        if (host.isEmpty() || env.isAllowed(host) || env.isShare(pageUrl)) return null
        val sweepJs = if (env.sweep) SWEEP_JS else "" // v0.36.67
        if (!env.cosmetic) return sweepJs.ifEmpty { null }
        // v0.36.115: halaman yang sama minta skrip ini tiga kali berturut-turut (onPageStarted, onPageCommitVisible, onPageFinished);
        // hasil terakhir dipakai ulang selama host, saklar sapuan, dan semua sumber aturan masih objek yang sama.
        // `rid` dibaca SEBELUM aturan dipakai: kalau aturan berganti di tengah jalan, hasilnya tercatat dengan penanda lama dan
        // dibangun ulang di panggilan berikutnya (tidak pernah ada hasil lama di bawah penanda baru).
        val rid = env.ruleSnapshot()
        val g = cssGlobal
        val s = cssSite
        val c = cosmCache
        if (c != null && c.host == host && c.sweep == env.sweep && c.rules === rid && c.global === g && c.site === s) return c.out
        val sel = ArrayList<String>(g)
        for ((d, l) in s) if (host == d || host.endsWith(".$d")) sel.addAll(l)
        sel.addAll(env.ruleCss(host)) // v0.36.60: aturan dari repo dan dari "Tandai iklan"
        val out = if (sel.isEmpty()) {
            PUSH_JS + FB_BOX_JS + FB_APPBAR_JS + sweepJs // tidak ada aturan CSS untuk situs ini, pemburu tetap jalan
        } else {
            // satu aturan per selektor: selektor yang salah tulis hanya menggugurkan dirinya, bukan seluruh daftar
            val css = sel.joinToString("") { "$it{display:none!important}" }
            // v0.36.414 (adaptif 4): sweep-lite + runtuhkan slot memakai daftar selektor yang sama; bawaan nyala, ikut saklar CSS
            // v0.36.434: selektor yang sama buat pencatat CSS; v0.36.487: rangkaian ini sempat ketelan komentar sejak v434, collapse tidak pernah terpasang
            COSMETIC_JS.replace("__SEL__", sel.joinToString(",", "[", "]") { JSONObject.quote(it) }).replace("__CSS__", JSONObject.quote(css)) + collapseJs(sel) + PUSH_JS + FB_BOX_JS + FB_APPBAR_JS + sweepJs
        }
        cosmCache = CosmCache(host, env.sweep, rid, g, s, out)
        return out
    }

    /**
     * v0.36.414: [COLLAPSE_JS] dengan daftar selektor [sel] (JSON array). [quote] memberi tanda kutip JS (bawaan org.json, yang di unit test JVM
     * hanya stub, jadi test memberi pengutip sendiri). Penanda `__SEL__` hanya diganti sekali, di skrip, dan isinya tidak dipindai ulang.
     */
    internal fun collapseJs(sel: List<String>, quote: (String) -> String = { JSONObject.quote(it) }): String =
        COLLAPSE_JS.replace("__SEL__", sel.joinToString(",", "[", "]") { quote(it) })

    /** v0.36.115: hasil [build] terakhir beserta masukan yang membentuknya; objek tak berubah, diganti utuh (aman dari utas mana pun). */
    private class CosmCache(
        val host: String,
        val sweep: Boolean,
        val rules: Any,
        val global: List<String>,
        val site: Map<String, List<String>>,
        val out: String,
    )

    @Volatile
    private var cosmCache: CosmCache? = null
}
