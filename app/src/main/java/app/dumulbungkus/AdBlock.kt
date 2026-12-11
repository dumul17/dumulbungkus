package app.dumulbungkus

import android.content.Context
import android.net.Uri
import android.webkit.WebResourceResponse
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.util.concurrent.atomic.AtomicInteger

/**
 * v0.36.17: adblock ringan untuk browser mini ([BrowserActivity]), berdasarkan daftar host ([R.raw.adhosts]), bukan EasyList.
 *
 * - Yang diblokir: permintaan sumber daya (skrip, gambar, iframe, XHR) ke host iklan atau pelacak, dibalas kosong lewat
 *   `shouldInterceptRequest`; navigasi halaman utama yang dilempar situs ke host iklan (redirect, popunder); dan popup baru
 *   ke host iklan. Alamat yang diketik atau diketuk user sendiri ([BrowserActivity.go]) tidak pernah diblokir.
 * - Cocok juga dengan semua subdomain host di daftar. Host yang satu situs dengan halaman yang sedang dibuka tidak diblokir.
 * - v0.36.28: selain memblokir permintaan, elemen iklan yang tersisa (slot kosong, banner dari situs sendiri) disembunyikan dengan
 *   CSS `display:none` ([cosmeticJs], aturan dari [R.raw.adcss]: `##selektor` untuk semua situs, `situs.com##selektor` per situs).
 *   Punya saklar sendiri ([setCosmetic]) karena lebih mungkin salah sembunyi daripada blokir host. Halaman link share yang dikenal
 *   ekstraktor ([SourceRouter]) tidak disentuh.
 * - Bisa dimatikan total ([setEnabled]) atau per situs ([setAllowed]) lewat menu browser, untuk situs yang rusak karenanya.
 * - Iklan yang diblokir tidak pernah masuk daftar Temuan, karena pemblokiran terjadi sebelum pengintai media.
 *
 * Pengaturan disimpan di SharedPreferences yang sama dengan riwayat browser. Hanya dibaca/diubah dari utas utama; [shouldBlock]
 * aman dipanggil dari utas WebView karena hanya membaca nilai yang `@Volatile`.
 */
object AdBlock {
    private const val PREF = "dumulbungkus_browser"
    private const val KEY_ON = "adblock"
    private const val KEY_ALLOW = "adblock_allow"
    private const val KEY_CSS = "adblock_css"

    @Volatile
    private var hosts: Set<String> = emptySet()

    @Volatile
    var enabled = true
        private set

    @Volatile
    private var allow: Set<String> = emptySet()

    /** v0.36.28: sembunyikan elemen iklan dengan CSS (saklar sendiri; ikut mati kalau [enabled] mati). */
    @Volatile
    var cosmetic = true
        private set

    /** Selektor untuk semua situs dan per situs (kunci = domain, cocok juga dengan subdomainnya). */
    @Volatile
    private var cssGlobal: List<String> = emptyList()

    @Volatile
    private var cssSite: Map<String, List<String>> = emptyMap()

    /** Jumlah permintaan yang diblokir di halaman yang sedang dibuka (diset ulang tiap halaman mulai dimuat). */
    val blockedOnPage = AtomicInteger(0)

    fun load(ctx: Context) {
        val p = ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE)
        enabled = p.getBoolean(KEY_ON, true)
        cosmetic = p.getBoolean(KEY_CSS, true)
        allow = try {
            val a = JSONArray(p.getString(KEY_ALLOW, null) ?: "[]")
            (0 until a.length()).map { a.optString(it) }.filter { it.isNotEmpty() }.toSet()
        } catch (_: Exception) {
            emptySet()
        }
        if (hosts.isEmpty()) {
            hosts = try {
                ctx.resources.openRawResource(R.raw.adhosts).bufferedReader().useLines { lines ->
                    lines.map { it.trim().lowercase() }.filter { it.isNotEmpty() && !it.startsWith("#") }.toSet()
                }
            } catch (_: Exception) {
                emptySet() // daftar tidak terbaca: adblock diam, browser tetap jalan
            }
        }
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
                    val line = raw.trim()
                    if (line.isEmpty() || line.startsWith("!")) continue
                    val i = line.indexOf("##")
                    if (i < 0) continue
                    val sel = line.substring(i + 2).trim()
                    if (sel.isEmpty() || sel.contains('{') || sel.contains('}')) continue
                    if (UNSUPPORTED.any { sel.contains(it) }) continue
                    val domains = line.substring(0, i).split(',')
                        .map { it.trim().lowercase().removePrefix("www.") }
                        .filter { it.isNotEmpty() }
                    if (domains.isEmpty()) g.add(sel) else for (d in domains) s.getOrPut(d) { ArrayList<String>() }.add(sel)
                }
            }
            cssGlobal = g
            cssSite = s
        } catch (_: Exception) {
        }
    }

    private val UNSUPPORTED = listOf(":-abp-", ":has-text(", ":xpath(", ":matches-", ":style(", ":remove(", ":contains(")

    /** Host tanpa "www." dan huruf kecil; kosong kalau alamatnya tidak punya host. */
    fun hostOf(url: String): String = Uri.parse(url).host.orEmpty().lowercase().removePrefix("www.")

    /** [host] atau salah satu induk domainnya ada di daftar. Berhenti sebelum tingkat teratas (tanpa titik). */
    private fun isAdHost(host: String): Boolean {
        var h = host
        while (true) {
            if (h in hosts) return true
            val i = h.indexOf('.')
            if (i < 0) return false
            h = h.substring(i + 1)
            if (!h.contains('.')) return false
        }
    }

    private fun sameSite(a: String, b: String) = a == b || a.endsWith(".$b") || b.endsWith(".$a")

    /** true kalau permintaan ke [url] dari halaman berhost [pageHost] ([hostOf]) harus diblokir. */
    fun shouldBlock(url: String, pageHost: String): Boolean {
        if (!enabled || hosts.isEmpty()) return false
        val h = hostOf(url)
        if (h.isEmpty() || !isAdHost(h)) return false
        if (pageHost.isNotEmpty()) {
            if (sameSite(h, pageHost)) return false // situsnya sendiri
            if (isAllowed(pageHost)) return false
        }
        return true
    }

    /** Balasan kosong untuk permintaan yang diblokir (objek baru tiap kali: aliran datanya sekali pakai). */
    fun emptyResponse() = WebResourceResponse("text/plain", "UTF-8", ByteArrayInputStream(ByteArray(0)))

    fun setEnabled(ctx: Context, on: Boolean) {
        enabled = on
        ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().putBoolean(KEY_ON, on).apply()
    }

    /** Iklan diizinkan di situs [host] (atau induk domainnya yang ada di daftar izin). */
    fun isAllowed(host: String): Boolean {
        var h = host
        while (true) {
            if (h in allow) return true
            val i = h.indexOf('.')
            if (i < 0) return false
            h = h.substring(i + 1)
            if (!h.contains('.')) return false
        }
    }

    /** Izinkan ([on] = true) atau blokir lagi iklan di situs [host]. */
    fun setAllowed(ctx: Context, host: String, on: Boolean) {
        val next = allow.toMutableSet()
        if (on) next.add(host) else next.removeAll { host == it || host.endsWith(".$it") }
        allow = next
        val a = JSONArray()
        for (h in next.sorted()) a.put(h)
        ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().putString(KEY_ALLOW, a.toString()).apply()
    }

    fun setCosmetic(ctx: Context, on: Boolean) {
        cosmetic = on
        ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().putBoolean(KEY_CSS, on).apply()
    }

    /**
     * Skrip yang memasang CSS penyembunyi iklan di halaman [pageUrl], atau null kalau tidak perlu: adblock atau saklar CSS mati,
     * situs diizinkan, link share yang dikenal ekstraktor, atau tidak ada aturan untuk situs ini. Dijalankan dari
     * `evaluateJavascript` (aman dipasang berulang: sekali per dokumen). Hanya halaman utama, tidak masuk ke iframe.
     */
    fun cosmeticJs(pageUrl: String): String? {
        if (!enabled || !cosmetic || !pageUrl.startsWith("http", ignoreCase = true)) return null
        val host = hostOf(pageUrl)
        if (host.isEmpty() || isAllowed(host) || SourceRouter.match(pageUrl) != null) return null
        val sel = ArrayList<String>(cssGlobal)
        for ((d, l) in cssSite) if (host == d || host.endsWith(".$d")) sel.addAll(l)
        if (sel.isEmpty()) return null
        // satu aturan per selektor: selektor yang salah tulis hanya menggugurkan dirinya, bukan seluruh daftar
        val css = sel.joinToString("") { "$it{display:none!important}" }
        return COSMETIC_JS.replace("__CSS__", JSONObject.quote(css))
    }

    // Lembar gaya konstruktif dulu (tidak kena CSP style-src halaman), elemen <style> sebagai cadangan.
    private const val COSMETIC_JS = """
(function () {
  if (window.__dumulAdCss) return;
  var css = __CSS__;
  try {
    var sheet = new CSSStyleSheet();
    sheet.replaceSync(css);
    document.adoptedStyleSheets = document.adoptedStyleSheets.concat([sheet]);
    window.__dumulAdCss = true;
    return;
  } catch (e) {}
  var id = '__dumulAdCss';
  function put() {
    try {
      var d = document, r = d.head || d.documentElement;
      if (!r || d.getElementById(id)) return;
      var s = d.createElement('style');
      s.id = id;
      s.textContent = css;
      r.appendChild(s);
    } catch (e) {}
  }
  put();
  try {
    if (document.documentElement) {
      window.__dumulAdCss = true;
      new MutationObserver(put).observe(document.documentElement, { childList: true });
    }
  } catch (e) {}
})();
"""
}
