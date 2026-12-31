package app.dumulbungkus.adblock

import android.content.Context
import app.dumulbungkus.R
import app.dumulbungkus.core.Site
import app.dumulbungkus.storage.BrowserPrefs
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * v0.36.60: aturan iklan tambahan di atas daftar bawaan ([AdBlock]).
 *
 * v0.36.77: SATU daftar saja, "Aturan iklan saya", disimpan di berkas `adrules.json` di filesDir. Dulu ada dua slot (hasil "Tandai iklan"
 * di SharedPreferences, dan hasil impor yang menimpa seluruhnya dan tidak bisa dilihat atau dihapus satu per satu), jadi aturan yang
 * sama bisa muncul dua kali dan yang diimpor tidak bisa dirapikan. Sekarang:
 *
 * - **Tambah**: dari "Tandai iklan", dari Log jaringan, diketik sendiri (satu aturan per baris, [addText]), atau impor.
 * - **Hapus**: satu per satu dari daftar ([removeUser]).
 * - **Impor** ([importText]): *menggabungkan* (yang sudah ada tidak digandakan), atau *mengganti semua* kalau diminta.
 * - **Ekspor** ([exportJson]): seluruh daftar sebagai adrules.json, untuk cadangan atau dirawat lewat skrip Termux `aturan`.
 * - Isi lama (slot impor di `adrules.json` + slot "Tandai iklan" di SharedPreferences) digabung otomatis sekali di [load].
 *
 * Bentuk JSON (kunci lain diabaikan): `{"v":1,"hosts":["a.com"],"paths":["/bn/alternative/"],"css":{"*":["sel"],"situs.com":["sel"]},"empty":{"situs.com":["/api/ads"]},"js":["situs.com##+js(aopr, a.b.c)"]}`.
 * v0.36.454: `js` = scriptlet bernama ([Scriptlets]: window-open-defuser/wod, abort-on-property-read/aopr, set-constant/set, v0.36.455 timer-booster/timer, v0.36.500 json-prune/prune), disimpan sebagai baris baku
 * ([Scriptlets.line]); wajib menyebut situs (bukan `*`) dan tidak boleh untuk host penting; pengecualian `#@#` boleh.
 * `hosts` cocok juga dengan subdomainnya; `paths` = potongan path request pihak ketiga; `css` = selektor yang disembunyikan.
 * Semua isi divalidasi ketat ([cleanHost], [cleanPath], [cleanSel]) dan host penting ([AdBlock.isNever]) dibuang, jadi berkas yang
 * rusak atau salah ketik tidak bisa memblokir TeraBox, Google, dan kawan-kawannya atau menyuntik CSS berbahaya. Tidak ada skrip bebas: hanya empat
 * scriptlet bernama bawaan app ([Scriptlets]), tanpa kode dari pengguna.
 * Berkas yang tidak sah diabaikan dan aturan lama tetap dipakai. Tidak ada yang diunduh dari internet.
 */
object AdRules {
    private const val KEY_USER = "adrules_user" // sebelum v0.36.77: aturan "Tandai iklan"; dimigrasi ke berkas lalu dihapus
    private const val FILE = "adrules.json"
    private const val MAX_BYTES = 800_000L
    private const val MAX_HOSTS = 5000
    private const val MAX_PATHS = 500
    private const val MAX_CSS = 2000
    private const val MAX_TOTAL = 8000
    private const val MAX_JS = 200

    class Rules(
        val hosts: Set<String>,
        val paths: List<String>,
        val cssGlobal: List<String>,
        val cssSite: Map<String, List<String>>,
        /** v0.36.71: situs -> alamat (path persis) yang dijawab kosong oleh app, untuk permintaan iklan milik situs itu sendiri. */
        val empties: Map<String, List<String>> = emptyMap(),
        /** v0.36.122: host di berkas impor yang dibuang karena terlalu lebar (akhiran publik atau platform, mis. co.id, github.io). */
        val skippedBroad: Int = 0,
        /** v0.36.454: scriptlet pengguna sebagai baris baku ([Scriptlets.line]); identitas daftar berganti tiap aturan berganti. */
        val slets: List<String> = emptyList(),
    ) {
        val size: Int get() = hosts.size + paths.size + cssGlobal.size + cssSite.values.sumOf { it.size } + empties.values.sumOf { it.size } + slets.size
    }

    /**
     * Satu aturan untuk daftar "Aturan iklan saya": [kind] 'h' = blokir host, 'p' = blokir alamat berisi path,
     * 'e' = jawab kosong alamat itu di [site] (v0.36.71), 'j' = scriptlet (v0.36.454, [value] = baris baku), 'c' = sembunyikan elemen di [site].
     */
    class Entry(val kind: Char, val site: String, val value: String) {
        fun label(text: (Int, Array<out Any>) -> String): String = when (kind) {
            'h' -> text(R.string.br_rule_label_host, arrayOf(value))
            'p' -> text(R.string.br_rule_label_path, arrayOf(value))
            'e' -> text(R.string.br_rule_label_empty, arrayOf(site, value))
            'j' -> text(R.string.br_rule_label_scriptlet, arrayOf(value))
            else -> text(
                R.string.br_rule_label_hide,
                arrayOf(if (site == "*") text(R.string.br_rule_label_all_sites, emptyArray()) else site, value),
            )
        }
    }

    /** Hasil impor atau tambah: [added] aturan baru, [dup] sudah ada, [total] isi daftar sekarang, [error] kalau gagal. */
    class Result(
        val added: Int,
        val dup: Int,
        val total: Int,
        val error: String? = null,
        /** Baris yang tidak dikenali (hanya dari [addText]), paling banyak beberapa. */
        val bad: List<String> = emptyList(),
        val full: Boolean = false,
        /** v0.36.122: host lebar dari berkas impor yang tidak dimasukkan. */
        val skipped: Int = 0,
    )

    private val EMPTY = Rules(emptySet(), emptyList(), emptyList(), emptyMap())

    @Volatile private var rules = EMPTY

    @Volatile private var loaded = false

    val userCount: Int get() = rules.size

    private val HOST_RE = Regex("^[a-z0-9]([a-z0-9-]*[a-z0-9])?(\\.[a-z0-9]([a-z0-9-]*[a-z0-9])?)+\$")

    // ---------- validasi ----------

    fun cleanHost(raw: String): String? {
        val h = raw.trim().lowercase().removePrefix("www.")
        if (h.length > 100 || !HOST_RE.matches(h) || AdBlock.isNever(h)) return null
        return h
    }

    /**
     * Saring [raw] lewat [cleanHost]. [strict] true (jalur impor) membuang host lebar ([Site.isBroad]) dan menghitungnya.
     * Hasil: (host yang masuk, jumlah host lebar yang dilewati). Dipisah dari [parse] supaya bisa diuji tanpa JSON Android.
     */
    internal fun screenHosts(raw: List<String>, strict: Boolean): Pair<LinkedHashSet<String>, Int> {
        val out = LinkedHashSet<String>()
        var skipped = 0
        for (r in raw) {
            val h = cleanHost(r) ?: continue
            if (strict && Site.isBroad(h)) skipped++ else out.add(h)
        }
        return out to skipped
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

    /**
     * v0.36.454: satu baris scriptlet pengguna (`situs.com##+js(aopr, a.b.c)`, atau `#@#` untuk pengecualian) jadi baris baku ([Scriptlets.line]),
     * atau null. Lewat [Scriptlets.parse] (bentuk, jumlah argumen, jalur properti) ditambah dua syarat khusus penyimpanan: aturan pasang harus menyebut situs
     * (tidak ada "semua situs": JS-nya tidak mengenal daftar host penting) dan tidak boleh menarget host penting ([AdBlock.isNever]),
     * kecuali youtube.com beserta subdomainnya (v0.36.498): aturan set-constant pengguna untuk membersihkan data iklan pemutar
     * memang harus menyebut situs itu; pengecualian ini hanya di penyaring scriptlet, daftar NEVER jaringan tidak disentuh.
     */
    internal fun cleanScriptlet(raw: String): String? {
        val r = Scriptlets.parse(raw) ?: return null
        if (!r.exception && "*" in r.hosts) return null
        if (r.hosts.any { it != "*" && it != "youtube.com" && !it.endsWith(".youtube.com") && AdBlock.isNever(it) }) return null
        return Scriptlets.line(r)
    }

    private val JS_MARK = Regex("(##|#@#)\\+js\\(")

    private fun MutableMap<String, MutableList<String>>.addUnique(key: String, v: String): Boolean {
        val l = getOrPut(key) { ArrayList() }
        if (v in l) return false
        l.add(v)
        return true
    }

    private fun copyMap(m: Map<String, List<String>>): LinkedHashMap<String, MutableList<String>> {
        val out = LinkedHashMap<String, MutableList<String>>()
        for ((d, l) in m) out[d] = ArrayList(l)
        return out
    }

    /**
     * [strict] true = jalur impor berkas: host lebar ([Site.isBroad], mis. co.id atau github.io) dibuang dan dihitung di
     * [Rules.skippedBroad], karena berkas dari luar tidak boleh memblokir semua subdomain satu akhiran publik. false = isi yang
     * app tulis sendiri (load): aturan yang memang diketik pengguna ([addText]) tetap dipertahankan.
     */
    private fun parse(text: String, strict: Boolean = false): Rules? = try {
        val o = JSONObject(text)
        val hosts = LinkedHashSet<String>()
        var skipped = 0
        o.optJSONArray("hosts")?.let { a ->
            val (ok, sk) = screenHosts((0 until minOf(a.length(), MAX_HOSTS)).map { a.optString(it) }, strict)
            hosts.addAll(ok)
            skipped = sk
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
                    if (all) {
                        if (sel !in g) g.add(sel)
                    } else {
                        s.addUnique(key, sel)
                    }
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
                    em.addUnique(key, pth)
                }
            }
        }
        val js = ArrayList<String>()
        o.optJSONArray("js")?.let { a ->
            for (i in 0 until minOf(a.length(), MAX_JS)) cleanScriptlet(a.optString(i))?.let { if (it !in js) js.add(it) }
        }
        Rules(hosts, paths, g, s, em, skipped, js)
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
        if (r.slets.isNotEmpty()) o.put("js", JSONArray(r.slets))
        return o.toString()
    }

    /** Gabung [add] ke [cur] tanpa menggandakan; urutan lama dipertahankan, yang baru di belakang. Hasil: (daftar baru, jumlah yang baru). */
    private fun merge(cur: Rules, add: Rules): Pair<Rules, Int> {
        val nh = LinkedHashSet(cur.hosts)
        val np = ArrayList(cur.paths)
        val ng = ArrayList(cur.cssGlobal)
        val ns = copyMap(cur.cssSite)
        val ne = copyMap(cur.empties)
        val nj = ArrayList(cur.slets)
        var n = 0
        fun room(): Boolean = cur.size + n < MAX_TOTAL
        for (h in add.hosts) {
            if (!room()) break
            if (nh.add(h)) n++
        }
        for (p in add.paths) {
            if (!room()) break
            if (p !in np) {
                np.add(p)
                n++
            }
        }
        for (s in add.cssGlobal) {
            if (!room()) break
            if (s !in ng) {
                ng.add(s)
                n++
            }
        }
        for ((d, l) in add.cssSite) for (s in l) {
            if (!room()) break
            if (ns.addUnique(d, s)) n++
        }
        for ((d, l) in add.empties) for (p in l) {
            if (!room()) break
            if (ne.addUnique(d, p)) n++
        }
        for (j in add.slets) {
            if (!room() || nj.size >= MAX_JS) break // v0.36.455: batas yang sama dengan parse, supaya yang kelihatan tersimpan tidak hilang diam-diam sesudah restart
            if (j !in nj) {
                nj.add(j)
                n++
            }
        }
        return Rules(nh, np, ng, ns, ne, slets = nj) to n
    }

    /** v0.36.455: daftar penuh = jumlah total di batas, atau scriptlet di batas [MAX_JS] (yang melewatinya tidak masuk dan dilaporkan "penuh"). */
    private fun full(r: Rules): Boolean = r.size >= MAX_TOTAL || r.slets.size >= MAX_JS

    private fun prefs(ctx: Context) = BrowserPrefs.sp(ctx)

    /** Tulis [r] ke berkas lewat berkas sementara (aman kalau app mati di tengah jalan). true kalau berhasil. */
    private fun write(ctx: Context, r: Rules): Boolean = try {
        val dir = ctx.applicationContext.filesDir
        val tmp = File(dir, "$FILE.tmp")
        tmp.writeText(toJson(r))
        tmp.renameTo(File(dir, FILE))
    } catch (_: Exception) {
        false
    }

    // ---------- muat, impor, tambah ----------

    @Synchronized
    fun load(ctx: Context) {
        if (loaded) return
        loaded = true
        val app = ctx.applicationContext
        var base = EMPTY
        try {
            val f = File(app.filesDir, FILE)
            if (f.exists()) parse(f.readText())?.let { base = it }
        } catch (_: Exception) {
        }
        // v0.36.77: gabungkan slot lama "Tandai iklan" (SharedPreferences) ke berkas, sekali saja
        val old = try {
            prefs(app).getString(KEY_USER, null)?.let { parse(it) }
        } catch (_: Exception) {
            null
        }
        if (old != null) {
            val next = merge(base, old).first
            if (write(app, next)) {
                base = next
                try {
                    prefs(app).edit().remove(KEY_USER).apply()
                } catch (_: Exception) {
                }
            } else {
                base = next // gagal menulis: tetap dipakai di memori, slot lama dibiarkan supaya dicoba lagi di muatan berikutnya
            }
        }
        rules = base
        PickSidik.load(app) // v0.36.517
    }

    /** Jumlah aturan sah di [text] (bentuk adrules.json), atau null kalau bukan adrules.json yang sah. Tidak mengubah apa pun. */
    fun preview(text: String): Int? = previewDetail(text)?.first

    /** Seperti [preview] (aturan yang benar-benar akan masuk lewat [importText]), plus jumlah host lebar yang akan dilewati. */
    fun previewDetail(text: String): Pair<Int, Int>? {
        val t = text.trim().trimStart('\uFEFF')
        if (t.isEmpty() || t.length > MAX_BYTES) return null
        val r = parse(t, strict = true) ?: return null
        return if (r.size > 0) r.size to r.skippedBroad else null
    }

    /**
     * Impor [text] (bentuk adrules.json, mis. dari clipboard). [replace] false = gabungkan (tidak menggandakan yang sudah ada),
     * true = ganti seluruh daftar dengan isi [text]. Tidak ada yang diunduh dari internet. Kalau gagal, daftar lama tetap dipakai.
     */
    @Synchronized
    fun importText(ctx: Context, text: String, replace: Boolean = false): Result {
        val app = ctx.applicationContext
        load(app)
        val t = text.trim().trimStart('\uFEFF')
        if (t.isEmpty()) return Result(0, 0, rules.size, ctx.getString(R.string.br_rules_err_clip_empty))
        if (t.length > MAX_BYTES) return Result(0, 0, rules.size, ctx.getString(R.string.br_rules_err_too_big))
        // v0.36.122: jalur impor menolak host lebar (co.id, github.io); yang diketik sendiri lewat addText tetap boleh
        val inc = parse(t, strict = true) ?: return Result(0, 0, rules.size, ctx.getString(R.string.br_rules_err_invalid))
        if (inc.size == 0) return Result(0, 0, rules.size, ctx.getString(R.string.br_rules_err_none_valid), skipped = inc.skippedBroad)
        val (next, added) = if (replace) inc to inc.size else merge(rules, inc)
        if (!write(app, next)) return Result(0, 0, rules.size, ctx.getString(R.string.br_rules_err_save))
        rules = next
        return Result(added, inc.size - added, next.size, null, emptyList(), full(next), inc.skippedBroad)
    }

    /** v0.36.423: pecah satu baris host jadi token (pemisah koma, titik koma, spasi); kata sambung "dan/and/atau/or" dilewati. */
    internal fun hostTokens(line: String): List<String> =
        line.split(Regex("[,;\\s]+")).filter { it.isNotEmpty() && it.lowercase() !in CONJ }

    private val CONJ = setOf("dan", "and", "atau", "or")

    /**
     * v0.36.77: tambah aturan yang diketik atau ditempel, satu per baris:
     * `iklan.com` (blokir sumber, alamat lengkap pun boleh; banyak host sekaligus dipisah koma/spasi), `/bn/alternative/` (blokir alamat berisi ini),
     * `situs.com##.selektor` (sembunyikan elemen; `*##.selektor` atau `##.selektor` = semua situs),
     * `situs.com|/api/ads` (jawab kosong alamat itu di situs itu), `situs.com##+js(aopr, a.b.c)` (v0.36.454: scriptlet; `#@#` = pengecualian). Kalau isinya diawali `{`, dianggap adrules.json dan digabung ([importText]).
     */
    @Synchronized
    fun addText(ctx: Context, text: String): Result {
        val app = ctx.applicationContext
        load(app)
        val t = text.trim().trimStart('\uFEFF') // BOM di depan berkas yang ditempel menggugurkan baris/kurung pertama
        if (t.isEmpty()) return Result(0, 0, rules.size, ctx.getString(R.string.br_rules_err_empty))
        if (t.startsWith("{")) return importText(app, t, replace = false)
        if (t.length > MAX_BYTES) return Result(0, 0, rules.size, ctx.getString(R.string.br_rules_err_too_big))
        val hosts = LinkedHashSet<String>()
        val paths = ArrayList<String>()
        val g = ArrayList<String>()
        val s = LinkedHashMap<String, MutableList<String>>()
        val e = LinkedHashMap<String, MutableList<String>>()
        val js = ArrayList<String>()
        val bad = ArrayList<String>()
        var valid = 0
        for (raw in t.lines()) {
            val line = raw.trim()
            if (line.isEmpty()) continue
            var ok = false
            val css = line.indexOf("##")
            if (JS_MARK.containsMatchIn(line)) {
                // v0.36.454: `situs##+js(...)` dicek lebih dulu: tanpa ini jatuh ke cabang CSS dan tersimpan sebagai selektor `+js(...)`
                cleanScriptlet(line)?.let {
                    if (it !in js) js.add(it)
                    ok = true
                }
            } else if (css >= 0) {
                val site = line.substring(0, css).trim().lowercase().removePrefix("www.").ifEmpty { "*" }
                val sel = cleanSel(line.substring(css + 2))
                if (sel != null) {
                    if (site == "*") {
                        if (sel !in g) g.add(sel)
                        ok = true
                    } else if (HOST_RE.matches(site)) {
                        s.addUnique(site, sel)
                        ok = true
                    }
                }
            } else if (line.startsWith("/")) {
                cleanPath(line)?.let {
                    if (it !in paths) paths.add(it)
                    ok = true
                }
            } else if (line.contains('|')) {
                val site = line.substringBefore('|').trim().lowercase().removePrefix("www.")
                val p = cleanPath(line.substringAfter('|'))
                if (p != null && HOST_RE.matches(site) && !AdBlock.isNever(site)) {
                    e.addUnique(site, p)
                    ok = true
                }
            } else {
                // v0.36.423: banyak host sekaligus dalam satu baris (dipisah koma, titik koma, atau spasi); tiap host dinilai sendiri
                for (tok in hostTokens(line)) {
                    val h = cleanHost(tok.substringAfter("://").substringBefore('/').substringBefore(':'))
                    if (h != null) {
                        hosts.add(h)
                        valid++
                    } else if (bad.size < 5) {
                        bad.add(tok.take(60))
                    }
                }
                continue
            }
            if (ok) valid++ else if (bad.size < 5) bad.add(line.take(60))
        }
        if (valid == 0) return Result(0, 0, rules.size, ctx.getString(R.string.br_rules_err_unrecognized), bad)
        val (next, added) = merge(rules, Rules(hosts, paths, g, s, e, slets = js))
        if (added > 0) {
            if (!write(app, next)) return Result(0, 0, rules.size, ctx.getString(R.string.br_rules_err_save), bad)
            rules = next
        }
        return Result(added, valid - added, next.size, null, bad, full(next))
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

    fun hostHit(host: String): Boolean = inSet(rules.hosts, host)

    /**
     * v0.36.115: penanda versi aturan: objek aturan yang sedang berlaku. Diganti utuh (tidak pernah diubah di tempat) tiap aturan
     * berubah, jadi pembanding `===` cukup untuk tahu cache yang dibangun darinya ([AdBlock.cosmeticJs]) masih sah.
     */
    fun snapshotId(): Any = rules

    /** v0.36.81: seluruh host aturan (repo dan pengguna), untuk skrip penggagal fetch di halaman ([AdFrames.buildFrameEntries]). */
    fun allHosts(): Set<String> = rules.hosts

    /** v0.36.454: scriptlet pengguna (baris baku) untuk mesin scriptlet di frame; daftar yang SAMA dikembalikan selama aturan tidak berganti. */
    fun allScriptlets(): List<String> = rules.slets

    /** v0.36.408 (2c): seluruh potongan path aturan (repo dan pengguna) untuk penggagal transport; daftar yang SAMA dikembalikan selama aturan tidak berganti. */
    fun allPaths(): List<String> = rules.paths

    fun pathHit(url: String): Boolean = LowPath.of(url).let { pathHitLow(it.text, it.end) }

    /**
     * v0.36.119: pencocok [Rules.paths] yang sedang berlaku, di-cache mengikuti identitas snapshot [rules]
     * (diganti utuh tiap aturan berubah, tidak pernah diubah di tempat): aturan berubah = snapshot baru =
     * pencocok dibangun ulang sekali, bukan per permintaan. Balapan dua utas membangunnya bersamaan tidak
     * masalah: yang dipakai selalu pencocok dari snapshot yang dibaca pemanggilan itu, cache hanya jalan pintas.
     */
    @Volatile private var pathMatcherCache: Pair<Rules, PathMatcher>? = null

    /**
     * v0.36.113: [text] di `[0, end)` = alamat tanpa query/fragment, huruf kecil (dihitung sekali oleh
     * [AdBlock.shouldBlock] lewat [LowPath]). v0.36.119: satu lintasan [PathMatcher], bukan contains per aturan.
     */
    fun pathHitLow(text: String, end: Int): Boolean {
        val r = rules
        if (r.paths.isEmpty()) return false
        var c = pathMatcherCache
        if (c == null || c.first !== r) {
            c = r to PathMatcher(r.paths, emptyList())
            pathMatcherCache = c
        }
        return c.second.matches(text, end)
    }

    /** Bawaan: permintaan iklan preroll Pornhub (`/_xa/ads?...preroll_type=json`; `/_xa/ads_batch` untuk banner tidak ikut, cocoknya persis). */
    private val BUILTIN_EMPTY: Map<String, List<String>> = mapOf("pornhub.com" to listOf("/_xa/ads"))

    /**
     * v0.36.71: true kalau permintaan [url] di halaman berhost [pageHost] harus dijawab kosong. Cocok persis pada path-nya
     * (atau di bawahnya), bukan sepotong, dan hanya untuk situs yang tercantum (bawaan atau daftar saya).
     */
    fun emptyHit(pageHost: String, url: String, builtin: Boolean = true, user: Map<String, List<String>> = rules.empties): Boolean {
        if (pageHost.isEmpty()) return false
        var path: String? = null // v0.36.113: dihitung hanya kalau ada situs yang cocok dengan halaman ini
        fun match(m: Map<String, List<String>>): Boolean {
            for ((site, l) in m) {
                if (!Site.under(pageHost, site)) continue
                val p = path ?: ("/" + url.substringAfter("://").substringAfter('/', "")).substringBefore('?').substringBefore('#').lowercase().also { path = it }
                for (r in l) if (p == r || p.startsWith("$r/")) return true
            }
            return false
        }
        return (builtin && match(BUILTIN_EMPTY)) || match(user)
    }

    /** Selektor yang disembunyikan di situs berhost [host]: aturan semua situs ditambah aturan situs itu. */
    fun css(host: String): List<String> {
        val rs = rules
        val out = ArrayList<String>(rs.cssGlobal)
        for ((d, l) in rs.cssSite) if (host == d || host.endsWith(".$d")) out.addAll(l)
        return out
    }

    // ---------- daftar "Aturan iklan saya" ----------

    fun userEntries(): List<Entry> {
        val u = rules
        val out = ArrayList<Entry>()
        for (h in u.hosts.sorted()) out.add(Entry('h', "", h))
        for (p in u.paths) out.add(Entry('p', "", p)) // v0.36.69
        for ((d, l) in u.empties.toSortedMap()) for (e in l) out.add(Entry('e', d, e)) // v0.36.71
        for (j in u.slets) out.add(Entry('j', "", j)) // v0.36.454
        for ((d, l) in u.cssSite.toSortedMap()) for (s in l) out.add(Entry('c', d, s))
        for (s in u.cssGlobal) out.add(Entry('c', "*", s))
        return out
    }

    /**
     * Tambah aturan dari app: [hosts] diblokir di semua situs, [css] = (situs, selektor) disembunyikan di situs itu,
     * [paths] (v0.36.69, dari Log jaringan) = potongan path yang diblokir kalau muncul di permintaan pihak ketiga,
     * [empty] (v0.36.71) = (situs, path persis) yang dijawab kosong. Hasil: jumlah yang baru.
     */
    @Synchronized
    fun addUser(
        ctx: Context,
        hosts: Collection<String>,
        css: Pair<String, String>?,
        paths: Collection<String> = emptyList(),
        empty: Pair<String, String>? = null,
    ): Int {
        load(ctx)
        val nh = LinkedHashSet<String>()
        for (raw in hosts) cleanHost(raw)?.let { nh.add(it) }
        val np = ArrayList<String>()
        for (raw in paths) cleanPath(raw)?.let { if (it !in np) np.add(it) }
        val g = ArrayList<String>()
        val ns = LinkedHashMap<String, MutableList<String>>()
        if (css != null) {
            val d = css.first.trim().lowercase().removePrefix("www.")
            val sel = cleanSel(css.second)
            if (sel != null) {
                if (d == "*") g.add(sel) else if (HOST_RE.matches(d)) ns.addUnique(d, sel)
            }
        }
        val ne = LinkedHashMap<String, MutableList<String>>()
        if (empty != null) {
            // v0.36.71: (situs, path persis) yang dijawab kosong
            val d = empty.first.trim().lowercase().removePrefix("www.")
            val pth = cleanPath(empty.second)
            if (pth != null && HOST_RE.matches(d) && !AdBlock.isNever(d)) ne.addUnique(d, pth)
        }
        val (next, added) = merge(rules, Rules(nh, np, g, ns, ne))
        if (added > 0) save(ctx, next)
        return added
    }

    /** Seluruh daftar dalam bentuk berkas `adrules.json` (rapi), untuk cadangan, atau digabung lewat skrip Termux `aturan`. */
    fun exportJson(): String = JSONObject(toJson(rules)).toString(2)

    @Synchronized
    fun removeUser(ctx: Context, e: Entry) {
        load(ctx)
        val cur = rules
        val nh = LinkedHashSet(cur.hosts)
        val ns = copyMap(cur.cssSite)
        val ne = copyMap(cur.empties)
        var g: List<String> = cur.cssGlobal
        var np: List<String> = cur.paths
        var nj: List<String> = cur.slets
        if (e.kind == 'j') {
            nj = nj.filter { it != e.value }
        } else if (e.kind == 'e') {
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
        save(ctx, Rules(nh, np, g, ns, ne, slets = nj))
    }

    /** Pakai [r] sekarang (di memori), lalu tulis ke berkas. Kalau penulisan gagal, aturan tetap berlaku sampai app ditutup. */
    private fun save(ctx: Context, r: Rules) {
        rules = r
        write(ctx, r)
        PickSidik.keepOnly(r.paths) // v0.36.517: sidik gugur bersama aturan path-nya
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
  // v0.36.422: kelas modul CSS berhash (root--b74xI) jadi [class*="root--"] supaya aturan bertahan sesudah situs rilis ulang
  function ctok(c, stable) {
    var m = stable && /^([A-Za-z][A-Za-z0-9_-]*?)--[A-Za-z0-9_-]{4,10}${'$'}/.exec(c);
    return m ? '[class*="' + m[1] + '--"]' : '.' + esc(c);
  }
  function sel(e, stable) {
    // v0.36.506: wajib ada jangkar id/kelas; rantai posisi saja (div:nth-child(4)) unik di halaman ini tapi salah sasaran di halaman lain
    var parts = [], cur = e, n = 0, anchored = false;
    while (cur && cur.nodeType === 1 && cur !== document.body && cur !== document.documentElement && (n < 5 || (!anchored && n < 8))) {
      var s = cur.tagName.toLowerCase();
      if (cur.id && cur.id.length < 40 && !/[0-9]{3,}/.test(cur.id)) { parts.unshift(s + '#' + esc(cur.id)); anchored = true; break; }
      var cls = (typeof cur.className === 'string' ? cur.className : '').trim().split(/\s+/).filter(function (c) {
        return c && c.length < 30 && !/[0-9]{3,}/.test(c);
      }).slice(0, 2);
      if (cls.length) { s += cls.map(function (c) { return ctok(c, stable); }).join(''); anchored = true; }
      else if (cur.parentNode) { var i = 1, sib = cur; while ((sib = sib.previousElementSibling)) i++; s += ':nth-child(' + i + ')'; }
      parts.unshift(s);
      if (anchored && uniq(parts.join('>'))) break;
      cur = cur.parentNode; n++;
    }
    var out = parts.join('>');
    return anchored && uniq(out) ? out : '';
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
  // v0.36.422: ketukan di dalam widget melayang kecil (fixed/sticky, bukan layar penuh) memilih widget-nya, bukan anak di dalamnya
  // (video blob, div tanpa kelas khas, dst. yang tidak punya alamat maupun selektor unik)
  function floatRoot(e) {
    var vw = window.innerWidth, vh = window.innerHeight;
    for (var n = e, i = 0; n && n.nodeType === 1 && n !== document.body && n !== document.documentElement && i < 12; n = n.parentElement, i++) {
      var p = '';
      try { p = getComputedStyle(n).position; } catch (x) {}
      if (p === 'fixed' || p === 'sticky') {
        var r = n.getBoundingClientRect();
        if (r.width * r.height <= 0.5 * vw * vh && r.width < vw * 0.95) return n;
      }
    }
    return null;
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
    var t = floatRoot(e) || up(e), r = t.getBoundingClientRect();
    var big = r.width * r.height > 0.5 * window.innerWidth * window.innerHeight;
    var imgs = []; try { var qi = document.querySelectorAll('img'); for (var k = 0; k < qi.length && imgs.length < 80; k++) { var iu = abs(qi[k].currentSrc || qi[k].src || ''); if (iu && imgs.indexOf(iu) < 0) imgs.push(iu); } } catch (x) {}
    var out = JSON.stringify({u: urls(t), imgs: imgs, s: big ? '' : (sel(t, true) || sel(t, false)), t: t.tagName.toLowerCase(), w: Math.round(r.width), h: Math.round(r.height)});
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
