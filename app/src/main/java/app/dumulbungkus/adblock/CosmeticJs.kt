package app.dumulbungkus.adblock

import android.content.Context
import app.dumulbungkus.R
import app.dumulbungkus.adblock.AdCollapseScripts.COLLAPSE_JS
import app.dumulbungkus.adblock.AdCosmeticScripts.COSMETIC_JS
import app.dumulbungkus.adblock.AdFbScripts.FB_APPBAR_JS
import app.dumulbungkus.adblock.AdFbScripts.FB_BOX_JS
import app.dumulbungkus.adblock.AdNetScripts.PUSH_JS
import app.dumulbungkus.adblock.AdCosmeticScripts.SWEEP_JS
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
        /** v0.36.773: mode tes adaptif, CSS bawaan dan kotak FB mati. */
        val listTest: Boolean get() = false
        fun hostOf(url: String): String
        fun isAllowed(host: String): Boolean
        fun isShare(url: String): Boolean
        fun ruleSnapshot(): Any
        fun ruleCss(host: String): List<String>

        /** v0.36.507: aturan path repo+pengguna; gambar yang cocok ikut disembunyikan ([PATH_HIDE_JS]). */
        fun rulePaths(): List<String> = emptyList()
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
        val sweepJs = if (env.sweep) SWEEP_JS.replace("__PENANDA__", if (env.listTest) "false" else "true") else "" // v0.36.67
        if (!env.cosmetic) return sweepJs.ifEmpty { null }
        // v0.36.115: halaman yang sama minta skrip ini tiga kali berturut-turut (onPageStarted, onPageCommitVisible, onPageFinished);
        // hasil terakhir dipakai ulang selama host, saklar sapuan, dan semua sumber aturan masih objek yang sama.
        // `rid` dibaca SEBELUM aturan dipakai: kalau aturan berganti di tengah jalan, hasilnya tercatat dengan penanda lama dan
        // dibangun ulang di panggilan berikutnya (tidak pernah ada hasil lama di bawah penanda baru).
        val rid = env.ruleSnapshot()
        val g = cssGlobal
        val s = cssSite
        val c = cosmCache
        if (c != null && c.host == host && c.sweep == env.sweep && c.listTest == env.listTest && c.rules === rid && c.global === g && c.site === s) return c.out
        val sel = ArrayList<String>(if (env.listTest) emptyList() else g)
        if (!env.listTest) for ((d, l) in s) if (host == d || host.endsWith(".$d")) sel.addAll(l)
        sel.addAll(env.ruleCss(host)) // v0.36.60: aturan dari repo dan dari "Tandai iklan"
        // v0.36.507: gambar pihak ketiga yang diblokir lewat aturan path ditandai, lalu ikut CSS dan runtuh slot yang sama
        val paths = env.rulePaths()
        val pathJs = if (paths.isEmpty()) "" else pathHideJs(paths)
        if (paths.isNotEmpty()) sel.add(PATH_HIDE_SEL)
        val out = if (sel.isEmpty() && !env.listTest) {
            PUSH_JS.replace("__TYPING__", "true") + FB_BOX_JS + FB_APPBAR_JS + sweepJs // tidak ada aturan CSS untuk situs ini, pemburu tetap jalan
        } else {
            // satu aturan per selektor: selektor yang salah tulis hanya menggugurkan dirinya, bukan seluruh daftar
            val css = sel.joinToString("") { "$it{display:none!important}" }
            // v0.36.414 (adaptif 4): sweep-lite + runtuhkan slot memakai daftar selektor yang sama; bawaan nyala, ikut saklar CSS
            // v0.36.434: selektor yang sama buat pencatat CSS; v0.36.487: rangkaian ini sempat ketelan komentar sejak v434, collapse tidak pernah terpasang
            cosmeticJs(sel, css) + collapseJs(sel, hand = !env.listTest) + pathJs + PUSH_JS.replace("__TYPING__", if (env.listTest) "false" else "true") + (if (env.listTest) "" else FB_BOX_JS + FB_APPBAR_JS) + sweepJs
        }
        cosmCache = CosmCache(host, env.sweep, env.listTest, rid, g, s, out)
        return out
    }

    /**
     * v0.36.414: [COLLAPSE_JS] dengan daftar selektor [sel] (JSON array). [quote] memberi tanda kutip JS (bawaan org.json, yang di unit test JVM
     * hanya stub, jadi test memberi pengutip sendiri). Penanda `__SEL__` hanya diganti sekali, di skrip, dan isinya tidak dipindai ulang.
     */
    /**
     * v0.36.564 (M3): [COSMETIC_JS] dengan selektor + CSS diganti SATU lintasan. Selektor sah bisa memuat teks
     * penanda itu sendiri; penggantian berurutan memindai ulang isi selektor dan merusak seluruh bundle.
     * [quote] sama seperti di [collapseJs].
     */
    internal fun cosmeticJs(sel: List<String>, css: String, quote: (String) -> String = { JSONObject.quote(it) }): String =
        Regex("__SEL__|__CSS__").replace(COSMETIC_JS) { m ->
            if (m.value == "__SEL__") sel.joinToString(",", "[", "]") { quote(it) } else quote(css)
        }

    internal fun collapseJs(sel: List<String>, hand: Boolean = true, quote: (String) -> String = { JSONObject.quote(it) }): String =
        Regex("__SEL__|__HAND__|__PSQ__|__SLOT__").replace(COLLAPSE_JS) { m ->
            when (m.value) {
                "__SEL__" -> sel.joinToString(",", "[", "]") { quote(it) }
                "__HAND__" -> if (hand) "['[id^=\"google_ads_\"]', '[id^=\"aswift_\"]']" else "[]"
                "__PSQ__" -> if (hand) "'[class*=\"reserved\"],[class*=\"nativeads\"],[class*=\"ol_big\"],[class*=\"pushdown\"],[class*=\"anchor\"],[class~=\"adsinfo\"],[id*=\"pushdown\"],[id*=\"anchor\"]'" else "''"
                else -> if (hand) "'[class*=\"ads-slot\"]'" else "'[data-dumul-none]'"
            }
        }

    internal const val PATH_HIDE_SEL = "[data-dumul-ad]"

    /** v0.36.507: [PATH_HIDE_JS] dengan aturan path [paths]; [quote] sama seperti di [collapseJs]. */
    internal fun pathHideJs(paths: List<String>, quote: (String) -> String = { JSONObject.quote(it) }): String =
        PATH_HIDE_JS.replace("__SLD_ID__", AdFrames.jsonList(AdFrames.NF_SLD_ID))
            .replace("__SLD__", AdFrames.jsonList(AdFrames.NF_SLD))
            .replace("__PATHS__", paths.sorted().joinToString(",", "[", "]") { quote(it) })

    /**
     * v0.36.507: tandai gambar PIHAK KETIGA yang alamatnya kena aturan path (sama dengan yang diblokir jaringan), supaya kotaknya
     * tidak tersisa kosong. Pembungkus tautan ikut ditandai hanya kalau isinya gambar itu saja. Tanda dicabut kalau gambarnya berganti.
     */
    private const val PATH_HIDE_JS = """
(function () {
  if (window.top !== window || window.__dumulPathHide) return;
  window.__dumulPathHide = true;
  var PATHS = __PATHS__, SLD = __SLD__, SLD_ID = __SLD_ID__, PLAT = ['github.io','gitlab.io','blogspot.com','wordpress.com','pages.dev','workers.dev','vercel.app','netlify.app','herokuapp.com','web.app','firebaseapp.com','appspot.com','azurewebsites.net','cloudfront.net','s3.amazonaws.com','fly.dev','onrender.com','glitch.me','repl.co','weebly.com','wixsite.com','tumblr.com'], A = 'data-dumul-ad'; // v0.36.627: PLAT cermin Site.PLATFORMS
  function base(h) {
    h = (h || '').toLowerCase().replace(/\.$/, '');
    for (var i = 0; i < PLAT.length; i++) {
      if (h === PLAT[i]) return h;
      if (h.length > PLAT[i].length + 1 && h.slice(-PLAT[i].length - 1) === '.' + PLAT[i]) {
        var left = h.slice(0, h.length - PLAT[i].length - 1);
        return left.slice(left.lastIndexOf('.') + 1) + '.' + PLAT[i];
      }
    }
    var p = h.split('.'), n = p.length;
    if (n < 3) return p.join('.');
    return p.slice(p[n - 1].length === 2 && (SLD.indexOf(p[n - 2]) >= 0 || (p[n - 1] === 'id' && SLD_ID.indexOf(p[n - 2]) >= 0)) ? -3 : -2).join('.');
  }
  function hit(u) {
    if (!u) return false;
    try {
      var x = new URL(u, location.href);
      if (x.protocol.indexOf('http') !== 0 || base(x.hostname) === base(location.hostname)) return false;
      var p = x.pathname.toLowerCase();
      for (var i = 0; i < PATHS.length; i++) if (p.indexOf(PATHS[i]) >= 0) return true;
    } catch (e) {}
    return false;
  }
  function alone(box, child) {
    if ((box.textContent || '').trim()) return false;
    for (var c = box.firstElementChild; c; c = c.nextElementSibling) {
      if (c !== child && c.tagName !== 'SOURCE' && c.tagName !== 'BR') return false;
    }
    return true;
  }
  // hanya alamat yang BENAR-BENAR tampil; data-src cuma dibaca kalau src masih kosong atau placeholder data:
  function shown(img) {
    var up = img.parentElement, s = img.getAttribute('src') || '';
    if (img.currentSrc && (img.hasAttribute('srcset') || (up && up.tagName === 'PICTURE'))) return img.currentSrc;
    if (s && s.indexOf('data:') !== 0) return s;
    return img.getAttribute('data-src') || '';
  }
  // pengecualian permanen (gambar atau pembungkusnya) dan "tampilkan lagi" selalu menang
  function kept(img) {
    for (var n = img, i = 0; n && n !== document.body && i < 6; n = n.parentElement, i++) {
      if (n.__dumulCss === 2 || n.__dumulSw === 2 || n.__dumulCol === 2 || n.__dumulFb === 2 || n.__dumulHid === 2 || (window.__dumulKept && window.__dumulKept(n))) return true;
    }
    return false;
  }
  function judge(img) {
    var box = null;
    if (img.isConnected && hit(shown(img)) && !kept(img)) {
      box = img;
      var up = box.parentElement;
      if (up && up.tagName === 'PICTURE' && alone(up, box)) { box = up; up = box.parentElement; }
      if (up && up.tagName === 'A' && alone(up, box)) box = up;
    }
    var prev = img.__dumulPh;
    if (prev && prev !== box) prev.removeAttribute(A);
    img.__dumulPh = box;
    if (box && !box.hasAttribute(A)) box.setAttribute(A, '');
  }
  // hanya gambar yang baru/berubah yang dinilai, dikumpulkan lalu dicicil (HP RAM kecil)
  var queue = [], timer = 0;
  function add(img) {
    if (img.__dumulQ) return;
    img.__dumulQ = 1;
    queue.push(img);
    if (!timer) timer = setTimeout(run, 400);
  }
  function addAll(n) {
    if (n.nodeType !== 1) return;
    if (n.tagName === 'IMG') { add(n); return; }
    var l = n.getElementsByTagName('img');
    for (var i = 0; i < l.length; i++) add(l[i]);
  }
  function run() {
    timer = 0;
    var batch = queue.splice(0, 40);
    for (var i = 0; i < batch.length; i++) { batch[i].__dumulQ = 0; judge(batch[i]); }
    if (queue.length) timer = setTimeout(run, 100);
  }
  function onChange(list) {
    for (var i = 0; i < list.length; i++) {
      var r = list[i], t = r.target;
      if (r.type === 'attributes') {
        if (t.tagName === 'IMG') add(t);
        else if (t.tagName === 'SOURCE' && t.parentElement) addAll(t.parentElement);
        continue;
      }
      for (var j = 0; j < r.addedNodes.length; j++) addAll(r.addedNodes[j]);
      // isi kotak bertanda berubah: nilai ulang, cabut kalau gambar iklannya sudah tidak ada di dalamnya
      var box = t.nodeType === 1 && t.closest ? t.closest('[' + A + ']') : null;
      if (!box) continue;
      addAll(box);
      if (box.tagName !== 'IMG' && !box.querySelector('img')) box.removeAttribute(A);
    }
  }
  try {
    new MutationObserver(onChange).observe(document, { childList: true, subtree: true, attributes: true, attributeFilter: ['src', 'data-src', 'srcset'] });
  } catch (e) {}
  document.addEventListener('load', function (e) { if (e.target && e.target.tagName === 'IMG') add(e.target); }, true);
  function all() { if (document.documentElement) addAll(document.documentElement); run(); }
  document.addEventListener('DOMContentLoaded', all);
  all();
})();
"""

    /** v0.36.115: hasil [build] terakhir beserta masukan yang membentuknya; objek tak berubah, diganti utuh (aman dari utas mana pun). */
    private class CosmCache(
        val host: String,
        val sweep: Boolean,
        val listTest: Boolean,
        val rules: Any,
        val global: List<String>,
        val site: Map<String, List<String>>,
        val out: String,
    )

    @Volatile
    private var cosmCache: CosmCache? = null
}
