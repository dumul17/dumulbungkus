package app.dumulbungkus

import android.content.Context
import android.os.Handler
import android.os.Looper
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * v0.36.60: aturan iklan tambahan di atas daftar bawaan ([AdBlock]), dari dua sumber dengan bentuk yang sama:
 *
 * 1. **Dari repo** ([URL], berkas `adrules.json`): dikurasi pembuat app, diunduh diam-diam paling sering tiap [EVERY_MS], disimpan di
 *    filesDir. Pengguna tidak perlu melakukan apa-apa; app tidak perlu dirilis ulang untuk menambal jaringan iklan yang ganti domain.
 * 2. **Dari pengguna** ("Tandai iklan" di menu Adblock): disimpan di SharedPreferences, bisa dilihat dan dihapus di "Aturan iklan saya".
 *
 * Bentuk JSON (kunci lain diabaikan): `{"v":1,"hosts":["a.com"],"paths":["/bn/alternative/"],"css":{"*":["sel"],"situs.com":["sel"]},"empty":{"situs.com":["/api/ads"]}}`.
 * `hosts` cocok juga dengan subdomainnya; `paths` = potongan path request pihak ketiga; `css` = selektor yang disembunyikan.
 * Semua isi divalidasi ketat ([cleanHost], [cleanPath], [cleanSel]) dan host penting ([AdBlock.isNever]) dibuang, jadi berkas yang
 * rusak atau salah ketik tidak bisa memblokir TeraBox, Google, dan kawan-kawannya atau menyuntik CSS berbahaya. Tidak ada skrip.
 * Berkas yang tidak sah diabaikan dan aturan lama tetap dipakai.
 */
object AdRules {
    private const val PREF = "dumulbungkus_browser"
    private const val KEY_USER = "adrules_user"
    private const val KEY_STAMP = "adrules_stamp"
    private const val FILE = "adrules.json"
    private const val URL = "https://raw.githubusercontent.com/dumul17/dumulbungkus/main/adrules.json"
    private const val EVERY_MS = 3L * 24 * 3600 * 1000
    private const val MAX_BYTES = 262_144L
    private const val MAX_HOSTS = 5000
    private const val MAX_PATHS = 500
    private const val MAX_CSS = 2000
    private const val MAX_USER = 300

    class Rules(
        val hosts: Set<String>,
        val paths: List<String>,
        val cssGlobal: List<String>,
        val cssSite: Map<String, List<String>>,
        /** v0.36.71: situs -> alamat (path persis) yang dijawab kosong oleh app, untuk permintaan iklan milik situs itu sendiri. */
        val empties: Map<String, List<String>> = emptyMap(),
    ) {
        val size: Int get() = hosts.size + paths.size + cssGlobal.size + cssSite.values.sumOf { it.size } + empties.values.sumOf { it.size }
    }

    /**
     * Satu aturan buatan pengguna untuk daftar "Aturan iklan saya": [kind] 'h' = blokir host, 'p' = blokir alamat berisi path,
     * 'e' = jawab kosong alamat itu di [site] (v0.36.71), 'c' = sembunyikan elemen di [site].
     */
    class Entry(val kind: Char, val site: String, val value: String) {
        val label: String
            get() = when (kind) {
                'h' -> "Blokir sumber: $value"
                'p' -> "Blokir alamat berisi: $value"
                'e' -> "Jawab kosong di $site: $value"
                else -> "Sembunyikan di $site: $value"
            }
    }

    private val EMPTY = Rules(emptySet(), emptyList(), emptyList(), emptyMap())

    @Volatile private var remote = EMPTY

    @Volatile private var user = EMPTY

    @Volatile private var loaded = false

    @Volatile var remoteStamp = 0L
        private set

    val remoteCount: Int get() = remote.size
    val userCount: Int get() = user.size

    private val HOST_RE = Regex("^[a-z0-9]([a-z0-9-]*[a-z0-9])?(\\.[a-z0-9]([a-z0-9-]*[a-z0-9])?)+\$")

    // ---------- validasi ----------

    fun cleanHost(raw: String): String? {
        val h = raw.trim().lowercase().removePrefix("www.")
        if (h.length > 100 || !HOST_RE.matches(h) || AdBlock.isNever(h)) return null
        return h
    }

    fun cleanPath(raw: String): String? {
        val p = raw.trim().lowercase()
        if (!p.startsWith("/") || p.length < 6 || p.length > 80) return null
        if (p.any { it.isWhitespace() || it == '?' || it == '#' }) return null
        return p
    }

    fun cleanSel(raw: String): String? {
        val s = raw.trim()
        if (s.isEmpty() || s.length > 300) return null
        if (s.any { it == '{' || it == '}' || it == ';' || it == '@' || it == '\n' || it == '\r' }) return null
        return s
    }

    private fun parse(text: String): Rules? = try {
        val o = JSONObject(text)
        val hosts = LinkedHashSet<String>()
        o.optJSONArray("hosts")?.let { a ->
            for (i in 0 until minOf(a.length(), MAX_HOSTS)) cleanHost(a.optString(i))?.let { hosts.add(it) }
        }
        val paths = ArrayList<String>()
        o.optJSONArray("paths")?.let { a ->
            for (i in 0 until minOf(a.length(), MAX_PATHS)) cleanPath(a.optString(i))?.let { if (it !in paths) paths.add(it) }
        }
        val g = ArrayList<String>()
        val s = LinkedHashMap<String, MutableList<String>>()
        o.optJSONObject("css")?.let { c ->
            var n = 0
            for (k in c.keys()) {
                val arr = c.optJSONArray(k) ?: continue
                val key = k.trim().lowercase().removePrefix("www.")
                val all = key == "*"
                if (!all && !HOST_RE.matches(key)) continue
                for (i in 0 until arr.length()) {
                    if (n++ >= MAX_CSS) break
                    val sel = cleanSel(arr.optString(i)) ?: continue
                    if (all) g.add(sel) else s.getOrPut(key) { ArrayList() }.add(sel)
                }
            }
        }
        val em = LinkedHashMap<String, MutableList<String>>()
        o.optJSONObject("empty")?.let { c ->
            var n = 0
            for (k in c.keys()) {
                val arr = c.optJSONArray(k) ?: continue
                val key = k.trim().lowercase().removePrefix("www.")
                if (!HOST_RE.matches(key)) continue
                for (i in 0 until arr.length()) {
                    if (n++ >= MAX_PATHS) break
                    val pth = cleanPath(arr.optString(i)) ?: continue
                    val l = em.getOrPut(key) { ArrayList() }
                    if (pth !in l) l.add(pth)
                }
            }
        }
        Rules(hosts, paths, g, s, em)
    } catch (_: Exception) {
        null
    }

    private fun toJson(r: Rules): String {
        val o = JSONObject()
        o.put("v", 1)
        o.put("hosts", JSONArray(r.hosts.sorted()))
        o.put("paths", JSONArray(r.paths))
        val c = JSONObject()
        if (r.cssGlobal.isNotEmpty()) c.put("*", JSONArray(r.cssGlobal))
        for ((d, l) in r.cssSite) c.put(d, JSONArray(l))
        o.put("css", c)
        if (r.empties.isNotEmpty()) {
            val e = JSONObject()
            for ((d, l) in r.empties) e.put(d, JSONArray(l))
            o.put("empty", e)
        }
        return o.toString()
    }

    private fun prefs(ctx: Context) = ctx.applicationContext.getSharedPreferences(PREF, Context.MODE_PRIVATE)

    // ---------- muat dan unduh ----------

    @Synchronized
    fun load(ctx: Context) {
        if (loaded) return
        loaded = true
        try {
            val f = File(ctx.applicationContext.filesDir, FILE)
            if (f.exists()) parse(f.readText())?.let { remote = it }
        } catch (_: Exception) {
        }
        try {
            prefs(ctx).getString(KEY_USER, null)?.let { t -> parse(t)?.let { user = it } }
        } catch (_: Exception) {
        }
        remoteStamp = prefs(ctx).getLong(KEY_STAMP, 0L)
    }

    /**
     * Unduh aturan dari repo di utas latar. Tanpa [force], dilewati kalau pembaruan terakhir kurang dari [EVERY_MS] yang lalu.
     * [onDone] (utas utama, boleh null): jumlah aturan, atau pesan galat. Aturan lama tetap dipakai kalau gagal.
     */
    fun update(ctx: Context, force: Boolean, onDone: ((Int?, String?) -> Unit)?) {
        val app = ctx.applicationContext
        load(app)
        if (!force && System.currentTimeMillis() - remoteStamp < EVERY_MS) return
        val main = Handler(Looper.getMainLooper())
        Thread {
            try {
                val client = OkHttpClient.Builder().connectTimeout(10, TimeUnit.SECONDS).readTimeout(20, TimeUnit.SECONDS).build()
                client.newCall(Request.Builder().url(URL).header("Cache-Control", "no-cache").build()).execute().use { r ->
                    if (!r.isSuccessful) throw IOException("HTTP ${r.code}")
                    val text = (r.body ?: throw IOException("kosong")).byteStream().use { s ->
                        val out = ByteArrayOutputStream()
                        val buf = ByteArray(8192)
                        var total = 0L
                        while (true) {
                            val n = s.read(buf)
                            if (n < 0) break
                            total += n
                            if (total > MAX_BYTES) throw IOException("terlalu besar")
                            out.write(buf, 0, n)
                        }
                        out.toString("UTF-8")
                    }
                    val rules = parse(text) ?: throw IOException("format tidak sah")
                    if (rules.size == 0) throw IOException("tidak ada aturan sah")
                    val tmp = File(app.filesDir, "$FILE.tmp")
                    tmp.writeText(text)
                    if (!tmp.renameTo(File(app.filesDir, FILE))) throw IOException("gagal menyimpan")
                    remote = rules
                    remoteStamp = System.currentTimeMillis()
                    prefs(app).edit().putLong(KEY_STAMP, remoteStamp).apply()
                    main.post { onDone?.invoke(rules.size, null) }
                }
            } catch (e: Exception) {
                main.post { onDone?.invoke(null, e.message ?: "gagal") }
            }
        }.start()
    }

    // ---------- pencocokan (dipanggil dari utas WebView: hanya membaca nilai @Volatile) ----------

    private fun inSet(set: Set<String>, host: String): Boolean {
        if (set.isEmpty()) return false
        var h = host
        while (true) {
            if (h in set) return true
            val i = h.indexOf('.')
            if (i < 0) return false
            h = h.substring(i + 1)
            if (!h.contains('.')) return false
        }
    }

    fun hostHit(host: String): Boolean = inSet(remote.hosts, host) || inSet(user.hosts, host)

    fun pathHit(url: String): Boolean {
        val r = remote.paths
        val u = user.paths
        if (r.isEmpty() && u.isEmpty()) return false
        val p = url.substringBefore('?').substringBefore('#').lowercase()
        return r.any { p.contains(it) } || u.any { p.contains(it) }
    }

    /** Bawaan: permintaan iklan preroll Pornhub (`/_xa/ads?...preroll_type=json`; `/_xa/ads_batch` untuk banner tidak ikut, cocoknya persis). */
    private val BUILTIN_EMPTY: Map<String, List<String>> = mapOf("pornhub.com" to listOf("/_xa/ads"))

    /**
     * v0.36.71: true kalau permintaan [url] di halaman berhost [pageHost] harus dijawab kosong. Cocok persis pada path-nya
     * (atau di bawahnya), bukan sepotong, dan hanya untuk situs yang tercantum (bawaan, repo, atau pengguna).
     */
    fun emptyHit(pageHost: String, url: String): Boolean {
        if (pageHost.isEmpty()) return false
        val p = ("/" + url.substringAfter("://").substringAfter('/', "")).substringBefore('?').substringBefore('#').lowercase()
        fun match(m: Map<String, List<String>>): Boolean {
            for ((site, l) in m) {
                if (pageHost != site && !pageHost.endsWith(".$site")) continue
                for (r in l) if (p == r || p.startsWith("$r/")) return true
            }
            return false
        }
        return match(BUILTIN_EMPTY) || match(remote.empties) || match(user.empties)
    }

    /** Selektor yang disembunyikan di situs berhost [host]: aturan semua situs ditambah aturan situs itu, dari kedua sumber. */
    fun css(host: String): List<String> {
        val out = ArrayList<String>()
        for (rs in listOf(remote, user)) {
            out.addAll(rs.cssGlobal)
            for ((d, l) in rs.cssSite) if (host == d || host.endsWith(".$d")) out.addAll(l)
        }
        return out
    }

    // ---------- aturan pengguna ----------

    fun userEntries(): List<Entry> {
        val u = user
        val out = ArrayList<Entry>()
        for (h in u.hosts.sorted()) out.add(Entry('h', "", h))
        for (p in u.paths) out.add(Entry('p', "", p)) // v0.36.69
        for ((d, l) in u.empties.toSortedMap()) for (e in l) out.add(Entry('e', d, e)) // v0.36.71
        for ((d, l) in u.cssSite.toSortedMap()) for (s in l) out.add(Entry('c', d, s))
        for (s in u.cssGlobal) out.add(Entry('c', "*", s))
        return out
    }

    /**
     * Tambah aturan pengguna: [hosts] diblokir di semua situs, [css] = (situs, selektor) disembunyikan di situs itu,
     * [paths] (v0.36.69, dari Log jaringan) = potongan path yang diblokir kalau muncul di permintaan pihak ketiga. Hasil: jumlah yang baru.
     */
    @Synchronized
    fun addUser(
        ctx: Context,
        hosts: Collection<String>,
        css: Pair<String, String>?,
        paths: Collection<String> = emptyList(),
        empty: Pair<String, String>? = null,
    ): Int {
        val cur = user
        val nh = LinkedHashSet(cur.hosts)
        val np = ArrayList(cur.paths)
        val ne = LinkedHashMap<String, MutableList<String>>()
        for ((d, l) in cur.empties) ne[d] = ArrayList(l)
        val ns = LinkedHashMap<String, MutableList<String>>()
        for ((d, l) in cur.cssSite) ns[d] = ArrayList(l)
        var added = 0
        for (raw in hosts) {
            if (cur.size + added >= MAX_USER) break
            val h = cleanHost(raw) ?: continue
            if (nh.add(h)) added++
        }
        for (raw in paths) {
            if (cur.size + added >= MAX_USER) break
            val p = cleanPath(raw) ?: continue
            if (p !in np) {
                np.add(p)
                added++
            }
        }
        if (css != null && cur.size + added < MAX_USER) {
            val d = css.first.trim().lowercase().removePrefix("www.")
            val sel = cleanSel(css.second)
            if (sel != null && HOST_RE.matches(d)) {
                val l = ns.getOrPut(d) { ArrayList() }
                if (sel !in l) {
                    l.add(sel)
                    added++
                }
            }
        }
        if (empty != null && cur.size + added < MAX_USER) {
            // v0.36.71: (situs, path persis) yang dijawab kosong
            val d = empty.first.trim().lowercase().removePrefix("www.")
            val pth = cleanPath(empty.second)
            if (pth != null && HOST_RE.matches(d) && !AdBlock.isNever(d)) {
                val l = ne.getOrPut(d) { ArrayList() }
                if (pth !in l) {
                    l.add(pth)
                    added++
                }
            }
        }
        if (added > 0) save(ctx, Rules(nh, np, cur.cssGlobal, ns, ne))
        return added
    }

    /**
     * v0.36.67: aturan pengguna dalam bentuk berkas `adrules.json` (hosts, paths, css), siap digabung ke berkas di repo
     * (skrip Termux `aturan` menggabung dari clipboard tanpa menggandakan yang sudah ada).
     */
    fun exportJson(): String = JSONObject(toJson(user)).toString(2)

    @Synchronized
    fun removeUser(ctx: Context, e: Entry) {
        val cur = user
        val nh = LinkedHashSet(cur.hosts)
        val ns = LinkedHashMap<String, MutableList<String>>()
        for ((d, l) in cur.cssSite) ns[d] = ArrayList(l)
        var g = cur.cssGlobal
        var np: List<String> = cur.paths
        val ne = LinkedHashMap<String, MutableList<String>>()
        for ((d, l) in cur.empties) ne[d] = ArrayList(l)
        if (e.kind == 'e') {
            ne[e.site]?.remove(e.value)
            if (ne[e.site]?.isEmpty() == true) ne.remove(e.site)
        } else if (e.kind == 'h') {
            nh.remove(e.value)
        } else if (e.kind == 'p') {
            np = np.filter { it != e.value }
        } else if (e.site == "*") {
            g = g.filter { it != e.value }
        } else {
            ns[e.site]?.remove(e.value)
            if (ns[e.site]?.isEmpty() == true) ns.remove(e.site)
        }
        save(ctx, Rules(nh, np, g, ns, ne))
    }

    private fun save(ctx: Context, r: Rules) {
        user = r
        prefs(ctx).edit().putString(KEY_USER, toJson(r)).apply()
    }

    // ---------- "Tandai iklan" ----------

    /**
     * v0.36.62: pemilih iklan sisi app. Ketukan ditangkap oleh app ([BrowserActivity.startPickAd]) lalu hanya koordinatnya (pecahan
     * lebar/tinggi WebView) yang dikirim ke halaman lewat `evaluateJavascript`; hasilnya kembali sebagai nilai balik skrip (teks JSON),
     * tanpa lapisan di halaman dan tanpa jembatan pesan, jadi skrip situs (pop-under, penelan ketukan) tidak bisa mengganggu.
     * Dari titik itu dicari elemen teratas (termasuk iframe lintas situs, yang hanya terlihat sebagai kotaknya), naik sampai pembungkus
     * yang tidak berisi apa-apa lagi, lalu dikumpulkan alamat di dalamnya dan satu selektor CSS yang khas. Elemen yang ditemukan diberi
     * garis merah sebentar. Hasil: `{u:[alamat], s:selektor, t:tag, w:lebar, h:tinggi}`, `{none:1}` kalau tidak ada elemen, atau `{err:..}`.
     */
    fun pickAtJs(fx: Double, fy: Double): String =
        PICK_AT_JS.replace("__FX__", String.format(java.util.Locale.US, "%.4f", fx))
            .replace("__FY__", String.format(java.util.Locale.US, "%.4f", fy))

    private const val PICK_AT_JS = """
(function () {
  try {
    var x = __FX__ * window.innerWidth, y = __FY__ * window.innerHeight;
  function esc(s) { return String(s).replace(/[^a-zA-Z0-9_-]/g, function (c) { return '\\' + c; }); }
  function uniq(s) { try { return document.querySelectorAll(s).length === 1; } catch (e) { return false; } }
  function sel(e) {
    var parts = [], cur = e, n = 0;
    while (cur && cur.nodeType === 1 && cur !== document.body && cur !== document.documentElement && n < 5) {
      var s = cur.tagName.toLowerCase();
      if (cur.id && cur.id.length < 40 && !/[0-9]{3,}/.test(cur.id)) { parts.unshift(s + '#' + esc(cur.id)); break; }
      var cls = (typeof cur.className === 'string' ? cur.className : '').trim().split(/\s+/).filter(function (c) {
        return c && c.length < 30 && !/[0-9]{3,}/.test(c);
      }).slice(0, 2);
      if (cls.length) s += '.' + cls.map(esc).join('.');
      else if (cur.parentNode) { var i = 1, sib = cur; while ((sib = sib.previousElementSibling)) i++; s += ':nth-child(' + i + ')'; }
      parts.unshift(s);
      if (uniq(parts.join('>'))) break;
      cur = cur.parentNode; n++;
    }
    var out = parts.join('>');
    return uniq(out) ? out : '';
  }
  function up(e) {
    var c = 0;
    while (c < 3 && e.parentElement && e.parentElement !== document.body && e.parentElement !== document.documentElement) {
      var p = e.parentElement;
      if (p.children.length !== 1) break;
      if ((p.innerText || '').trim() !== '') break;
      e = p; c++;
    }
    return e;
  }
  function abs(u) { try { u = new URL(String(u), location.href).href; return /^https?:/i.test(u) ? u : ''; } catch (e) { return ''; } }
  function urls(e) {
    var o = [];
    function add(u) { u = abs(u); if (u && o.indexOf(u) < 0 && o.length < 20) o.push(u); }
    function grab(r) {
      var v = r.currentSrc || r.src || (r.getAttribute && (r.getAttribute('src') || r.getAttribute('href') || r.getAttribute('data-src'))) || r.poster;
      if (v) add(v);
    }
    function scan(root, deep) {
      try {
        grab(root);
        var q = root.querySelectorAll('iframe,video,source,img,a[href],script[src],embed,object');
        for (var i = 0; i < q.length && o.length < 20; i++) {
          grab(q[i]);
          if (deep && q[i].tagName === 'IFRAME') {
            try { var d = q[i].contentDocument; if (d && d.documentElement) scan(d.documentElement, false); } catch (x) {}
          }
        }
      } catch (x) {}
    }
    scan(e, true);
    if (e.tagName === 'IFRAME') { try { var d = e.contentDocument; if (d && d.documentElement) scan(d.documentElement, true); } catch (x) {} }
    return o;
  }
    var list = document.elementsFromPoint ? document.elementsFromPoint(x, y) : [document.elementFromPoint(x, y)];
    var e = null;
    for (var i = 0; i < list.length; i++) {
      var c = list[i];
      if (c && c !== document.documentElement && c !== document.body) { e = c; break; }
    }
    if (!e) return JSON.stringify({none: 1});
    var t = up(e), r = t.getBoundingClientRect();
    var big = r.width * r.height > 0.5 * window.innerWidth * window.innerHeight;
    var out = JSON.stringify({u: urls(t), s: big ? '' : sel(t), t: t.tagName.toLowerCase(), w: Math.round(r.width), h: Math.round(r.height)});
    try {
      t.style.setProperty('outline', '3px solid #f00', 'important');
      setTimeout(function () { try { t.style.removeProperty('outline'); } catch (z) {} }, 1500);
    } catch (z) {}
    return out;
  } catch (err) {
    return JSON.stringify({err: String(err).slice(0, 80)});
  }
})()
"""
}
