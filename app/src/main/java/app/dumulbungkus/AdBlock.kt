package app.dumulbungkus

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.webkit.WebResourceResponse
import org.json.JSONArray
import org.json.JSONObject
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.ByteArrayInputStream
import java.io.File
import java.util.concurrent.TimeUnit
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
 * - v0.36.44: daftar tambahan yang diunduh di app ([updateExtra], bawaan Peter Lowe, disimpan di filesDir) dipakai bersama daftar bawaan.
 *   Aman dari bentrok: host penting ([NEVER]) dibuang dari daftar unduhan, dan permintaan yang dikenali pengintai sebagai media
 *   ([shouldBlock] parameter media) hanya diblokir oleh daftar bawaan yang disaring tangan, tidak oleh daftar unduhan.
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

    /** v0.36.44: host dari daftar unduhan ([updateExtra]); kosong kalau belum pernah diperbarui. */
    @Volatile
    private var extra: Set<String> = emptySet()

    val extraCount: Int get() = extra.size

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
        if (extra.isEmpty()) extra = readExtra(ctx)
        if (cssGlobal.isEmpty() && cssSite.isEmpty()) loadCss(ctx)
    }

    // ---------- daftar tambahan yang diunduh (v0.36.44) ----------

    private const val EXTRA_FILE = "adhosts-extra.txt"
    private const val EXTRA_URL = "https://pgl.yoyo.org/adservers/serverlist.php?hostformat=hosts&showintro=0&mimetype=plaintext"
    private const val EXTRA_MAX = 200_000

    /** Domain yang tidak boleh diblokir daftar unduhan (beserta semua subdomainnya): TeraBox, Google, dan CDN umum. */
    private val NEVER = listOf(
        "terabox.com", "1024tera.com", "teraboxapp.com", "4funbox.com", "mirrobox.com", "nephobox.com", "momerybox.com",
        "tibibox.com", "1024terabox.com", "terasharelink.com", "google.com", "googleusercontent.com", "gstatic.com",
        "googlevideo.com", "youtube.com", "ytimg.com", "facebook.com", "fbcdn.net", "github.com", "githubusercontent.com",
        "jsdelivr.net", "cloudflare.com", "cdnjs.cloudflare.com",
    )

    /** Domain induk CDN besar: hanya dirinya sendiri yang dibuang (subdomain spesifik di daftar iklan tetap dipakai). */
    private val NEVER_EXACT = setOf("cloudfront.net", "amazonaws.com", "fastly.net", "akamaihd.net", "akamaized.net", "azureedge.net")

    /** Satu baris format hosts ("0.0.0.0 host", "127.0.0.1 host", atau host saja) jadi host, atau null kalau tidak layak dipakai. */
    private fun parseHostLine(raw: String): String? {
        val line = raw.substringBefore('#').trim().lowercase()
        if (line.isEmpty()) return null
        val parts = line.split(Regex("\\s+"))
        val host = (if (parts.size >= 2 && (parts[0].first().isDigit() || parts[0].contains(':'))) parts[1] else parts[0]).removePrefix("www.")
        if (host == "localhost" || !host.contains('.') || host.contains('/') || host.contains(':')) return null
        if (host in NEVER_EXACT || NEVER.any { host == it || host.endsWith(".$it") }) return null
        return host
    }

    private fun readExtra(ctx: Context): Set<String> =
        try {
            val f = File(ctx.filesDir, EXTRA_FILE)
            if (f.exists()) f.bufferedReader().useLines { l -> l.mapNotNull { parseHostLine(it) }.toSet() } else emptySet()
        } catch (_: Exception) {
            emptySet()
        }

    /**
     * Unduh daftar host iklan ([EXTRA_URL]) dan pakai mulai sekarang. Jalan di utas latar; [onDone] dipanggil di utas utama dengan
     * jumlah host (berhasil) atau pesan galat. Daftar lama tetap dipakai kalau gagal.
     */
    fun updateExtra(ctx: Context, onDone: (Int?, String?) -> Unit) {
        val app = ctx.applicationContext
        val main = Handler(Looper.getMainLooper())
        Thread {
            try {
                val client = OkHttpClient.Builder().connectTimeout(10, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS).build()
                client.newCall(Request.Builder().url(EXTRA_URL).build()).execute().use { r ->
                    if (!r.isSuccessful) throw java.io.IOException("HTTP ${r.code}")
                    val set = HashSet<String>()
                    (r.body ?: throw java.io.IOException("kosong")).byteStream().bufferedReader().useLines { lines ->
                        for (l in lines) {
                            parseHostLine(l)?.let { set.add(it) }
                            if (set.size >= EXTRA_MAX) break
                        }
                    }
                    if (set.size < 500) throw java.io.IOException("daftar terlalu pendek (${set.size})")
                    val tmp = File(app.filesDir, "$EXTRA_FILE.tmp")
                    tmp.bufferedWriter().use { w -> for (h in set.sorted()) w.appendLine(h) }
                    if (!tmp.renameTo(File(app.filesDir, EXTRA_FILE))) throw java.io.IOException("gagal menyimpan")
                    extra = set
                    main.post { onDone(set.size, null) }
                }
            } catch (e: Exception) {
                main.post { onDone(null, e.message ?: "gagal") }
            }
        }.start()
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

    /** [host] atau salah satu induk domainnya ada di [set]. Berhenti sebelum tingkat teratas (tanpa titik). */
    private fun inSet(set: Set<String>, host: String): Boolean {
        var h = host
        while (true) {
            if (h in set) return true
            val i = h.indexOf('.')
            if (i < 0) return false
            h = h.substring(i + 1)
            if (!h.contains('.')) return false
        }
    }

    fun sameSite(a: String, b: String) = a == b || a.endsWith(".$b") || b.endsWith(".$a")

    /**
     * true kalau permintaan ke [url] dari halaman berhost [pageHost] ([hostOf]) harus diblokir. [media]: pengintai mengenali
     * permintaan ini sebagai media (video, playlist): hanya daftar bawaan yang boleh memblokirnya, supaya Temuan tidak kehilangan
     * video gara-gara daftar unduhan yang luas.
     */
    fun shouldBlock(url: String, pageHost: String, media: Boolean = false): Boolean {
        if (!enabled || (hosts.isEmpty() && extra.isEmpty())) return false
        val h = hostOf(url)
        if (h.isEmpty() || !(inSet(hosts, h) || (!media && inSet(extra, h)))) return false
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
        return COSMETIC_JS.replace("__CSS__", JSONObject.quote(css)) + PUSH_JS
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

    /**
     * v0.36.47: pemburu spanduk melayang ("in-page push" / chat palsu: "Erika is typing... Join me!" + tombol Continue + label Ad).
     * Iklan jenis ini sering datang dari skrip yang domainnya berganti-ganti atau lewat domain situs sendiri, jadi daftar host dan
     * selektor CSS tidak kena. Di sini dikenali dari isinya: elemen melayang (fixed/sticky/absolute) yang memuat teks "... is typing" dan
     * tombol/link, atau label "Ad" berdiri sendiri di elemen melayang, lalu disembunyikan. Murni tampilan (display:none), tidak
     * menyentuh jaringan, jadi tidak mempengaruhi pengintai media. Ikut saklar CSS dan izin per situs; situs chat dikecualikan.
     * Batas: hanya DOM biasa di halaman utama (bukan isi iframe lintas situs atau shadow DOM tertutup).
     */
    private const val PUSH_JS = """
(function () {
  if (window.__dumulAdPush) return;
  window.__dumulAdPush = true;
  if (/(^|\.)(whatsapp\.com|messenger\.com|facebook\.com|instagram\.com|telegram\.org|discord\.com|slack\.com|teams\.microsoft\.com|linkedin\.com|x\.com|twitter\.com|reddit\.com|twitch\.tv)$/.test(location.hostname)) return;
  var typing = /\bis typing\b/i, badge = /^\s*(ad|ads|advertisement|sponsored)\s*$/i;
  var last = 0, timer = 0;
  // elemen melayang terbesar di sekitar [n] yang teksnya masih pendek (kotak iklan, bukan pembungkus seluruh halaman)
  function box(n, absOk) {
    var root = null;
    for (; n && n !== document.body && n !== document.documentElement; n = n.parentNode || n.host) {
      if (n.nodeType !== 1) continue;
      if ((n.innerText || '').length >= 400) break;
      var p = getComputedStyle(n).position;
      if (p === 'fixed' || p === 'sticky' || (absOk && p === 'absolute')) root = n;
    }
    return root;
  }
  function scan() {
    timer = 0;
    last = Date.now();
    var b = document.body;
    if (!b) return;
    var w = document.createTreeWalker(b, NodeFilter.SHOW_TEXT), t, count = 0;
    while ((t = w.nextNode()) && count++ < 8000) {
      var s = t.nodeValue;
      if (!s || s.length > 80) continue;
      var typ = typing.test(s);
      if (!typ && !badge.test(s)) continue;
      var root = box(t.parentNode, typ);
      if (!root || root.__dumulHid) continue;
      if (typ && !root.querySelector('button,a,[role="button"]')) continue;
      root.__dumulHid = true;
      root.style.setProperty('display', 'none', 'important');
    }
  }
  function sched() {
    if (timer) return;
    timer = setTimeout(scan, Math.max(300, 1500 - (Date.now() - last)));
  }
  try {
    new MutationObserver(sched).observe(document.documentElement, { childList: true, subtree: true });
  } catch (e) {}
  sched();
})();
"""
}
