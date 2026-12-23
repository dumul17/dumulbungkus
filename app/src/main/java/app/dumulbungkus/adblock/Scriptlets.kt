package app.dumulbungkus.adblock

/**
 * v0.36.442: mesin scriptlet kecil (gaya uBlock Origin, tanpa daftar): potongan JS bernama yang menjinakkan skrip iklan dari dalam halaman.
 * Bawaan nol aturan situs. v0.36.447: satu-satunya aturan yang dibawa app adalah [adaptive] = [WOD] (satu ketukan paling banyak satu
 * `window.open`, sisanya dijawab jendela tiruan) HANYA di situs yang sudah terbukti membuka popup berlebih ([AdPrefs.activeWod]), bukan
 * lagi semua situs; situs bersih menjalankan mesin tanpa membungkus `window.open` sama sekali. Tetap tidak berlaku di situs yang diizinkan
 * dan pengecualian `situs#@#+js(window-open-defuser)`.
 *
 * Pembungkus API bawaan terdeteksi Cloudflare (Turnstile/"Just a moment" memeriksa keaslian `window.open` dan kawan-kawannya), jadi
 * semua scriptlet ikut aturan mode tantangan [AdNetScripts.CHALLENGE_JS]: tidak dipasang kalau tantangan sudah aktif, dan yang sudah
 * terpasang mendaftarkan pelepasnya di `window.__dumulChal.u` supaya API aslinya kembali sebelum skrip tantangan jalan.
 *
 * Murni (tanpa Android) supaya bisa diuji unit. Mesin JS dijalankan di tiap frame, ikut berkas penggagal fetch ([AdFrames.assembleNetFail]),
 * jadi tidak menambah entri skrip frame. Penyimpanan aturan pengguna (baris `situs##+js(nama, arg)`) ada di [AdRules] sejak v0.36.454.
 * v0.36.452: jalur AOPR/set-constant dipagari dua lapis ([validPath] di [parse], `path()` di JS) terhadap `__proto__`, `constructor`, `prototype`.
 * v0.36.455: nama keempat [TIMER] (`situs##+js(timer, 10)`): hanya aturan pengguna, tidak pernah ada di [adaptive] dan tidak pernah untuk semua situs.
 * v0.36.454: aturan pengguna (`situs##+js(...)` lewat Aturan iklan saya, [AdRules]) ikut dirakit bersama [adaptive] lewat [userRules]; harus menyebut situs.
 * v0.36.453: pemasang properti bertingkat tidak lagi menimpa nilai induk yang sudah ada, memulangkan atribut aslinya saat dilepas, dan jujur soal
 * pemasangan (`S.on` hanya mengaku kalau ada yang benar-benar terpasang).
 * v0.36.497: penunggu induk bersama per (objek, kunci), jadi aturan bersaudara di bawah induk yang belum ada semuanya terpasang, bukan satu.
 * v0.36.500: nama kelima [PRUNE] (`situs##+js(json-prune, adPlacements, adSlots)`): aturan pengguna; sejak v0.36.502 juga dipakai aturan
 * bawaan opt-in [youtubeAds] (saklar bawaan mati), tidak pernah adaptif dan tidak pernah untuk semua situs.
 * Jalur yang disebut dihapus dari objek hasil `JSON.parse` dan `Response.prototype.json` (respons player/next yang diambil sesudah muatan
 * awal tidak lewat objek global, jadi set-constant saja tidak menjangkaunya). Objek sebaris awal dokumen (mis. `ytInitialPlayerResponse`)
 * TIDAK disentuh scriptlet ini; itu wilayah set-constant.
 * v0.36.501: jalur json-prune boleh memuat segmen `[]` (tiap elemen larik, mis. `[].playerResponse.adPlacements` untuk respons
 * get_watch mweb yang akarnya larik); segmen itu hanya untuk json-prune, AOPR/set-constant tetap menolaknya.
 */
internal object Scriptlets {
    const val WOD = "window-open-defuser"
    const val AOPR = "abort-on-property-read"
    const val SET = "set-constant"

    /** v0.36.455: jeda timer yang dipasang SKRIP HALAMAN dibagi faktor (hitung mundur berbasis timer, mis. tombol unduh yang menunggu 10 detik). Hanya aturan pengguna. */
    const val TIMER = "timer-booster"

    /** v0.36.500: hapus jalur properti dari hasil parse JSON halaman. Aturan pengguna, plus bawaan opt-in [youtubeAds] sejak v0.36.502. */
    const val PRUNE = "json-prune"

    /** [hosts] berisi `*` (semua situs) atau domain (termasuk subdomainnya); [exception] = `#@#`, mematikan scriptlet bernama sama di situs itu. */
    class Rule(val hosts: List<String>, val name: String, val args: List<String>, val exception: Boolean)

    /**
     * v0.36.447: satu-satunya aturan yang dibawa app. [sites] = situs bertanda (eTLD+1, [AdPrefs.activeWod]); kosong = nol aturan, tidak
     * kosong = satu aturan [WOD] dengan host terurut. Tidak pernah memuat `*`: situs yang belum terbukti tidak dibungkus.
     */
    fun adaptive(sites: Collection<String>): List<Rule> {
        val hosts = sites.filter { it.isNotEmpty() && it != "*" }.distinct().sorted()
        return if (hosts.isEmpty()) emptyList() else listOf(Rule(hosts, WOD, emptyList(), false))
    }

    /**
     * v0.36.502: aturan bawaan saklar opt-in iklan YouTube, setara persis aturan pengguna yang terbukti di HP (muat penuh dan SPA
     * bersih): empat [SET] untuk objek sebaris awal dokumen + satu [PRUNE] sembilan jalur untuk respons player/next sesudahnya.
     * [on] mati = nol aturan. Host hanya youtube.com (subdomain ikut lewat pencocokan JS); tidak pernah `*`.
     */
    fun youtubeAds(on: Boolean): List<Rule> {
        if (!on) return emptyList()
        val h = listOf("youtube.com")
        return listOf(
            Rule(h, SET, listOf("ytInitialPlayerResponse.playerAds", "undefined"), false),
            Rule(h, SET, listOf("ytInitialPlayerResponse.adPlacements", "undefined"), false),
            Rule(h, SET, listOf("ytInitialPlayerResponse.adSlots", "undefined"), false),
            Rule(h, SET, listOf("playerResponse.adPlacements", "undefined"), false),
            Rule(h, PRUNE, listOf(
                "adPlacements", "adSlots", "playerAds",
                "playerResponse.adPlacements", "playerResponse.playerAds", "playerResponse.adSlots",
                "[].playerResponse.adPlacements", "[].playerResponse.playerAds", "[].playerResponse.adSlots",
            ), false),
        )
    }

    /**
     * v0.36.502: gabung aturan bawaan/adaptif [base] dengan aturan pengguna [user] tanpa menggandakan yang sudah tercakup:
     * aturan pengguna bukan pengecualian dibuang bila ada aturan [base] bernama sama yang hostnya menaungi semua host pengguna
     * dan argumennya sama persis (atau, khusus [PRUNE], argumen pengguna himpunan bagian argumen bawaan, mis. aturan manual
     * lama dua baris yang kini tercakup saklar). Aturan pengguna lain dan semua pengecualian tetap lewat apa adanya, jadi
     * Diagnosa `on`/`pruned` tidak menghitung ganda dan aturan manual tidak rusak.
     */
    fun merge(base: List<Rule>, user: List<Rule>): List<Rule> {
        if (base.isEmpty()) return user
        fun covered(u: Rule): Boolean = !u.exception && base.any { b ->
            !b.exception && b.name == u.name &&
                u.hosts.all { uh -> b.hosts.any { bh -> uh == bh || uh.endsWith(".$bh") } } &&
                (b.args == u.args || (u.name == PRUNE && b.args.containsAll(u.args)))
        }
        return base + user.filterNot { covered(it) }
    }

    private val ALIAS = mapOf("wod" to WOD, "aopr" to AOPR, "set" to SET, "timer" to TIMER, "prune" to PRUNE)
    private val ARITY = mapOf(WOD to 0, AOPR to 1, SET to 2, TIMER to 1)

    /** v0.36.500: json-prune menerima 1..[MAX_PRUNE_PATHS] jalur (v0.36.501: 12, cukup akar + playerResponse + [].playerResponse); nama lain jumlah argumennya tetap persis [ARITY]. */
    internal const val MAX_PRUNE_PATHS = 12
    private val FACTOR = Regex("^[1-9][0-9]?\$")
    internal const val MIN_FACTOR = 2
    internal const val MAX_FACTOR = 20
    private val HOST_RE = Regex("^[a-z0-9]([a-z0-9-]*[a-z0-9])?(\\.[a-z0-9]([a-z0-9-]*[a-z0-9])?)+\$")
    private val LINE = Regex("^([^#]*)(##|#@#)\\+js\\((.*)\\)\\s*\$")
    private const val MAX_HOSTS = 20
    private const val MAX_ARG = 200
    private const val MAX_SEGMENTS = 6
    private val SEGMENT = Regex("^[A-Za-z_][A-Za-z0-9_]{0,59}\$")

    /**
     * v0.36.452: nama yang tidak boleh jadi segmen jalur AOPR/set-constant di posisi mana pun: lewat `__proto__` atau `constructor.prototype`
     * aturan situs memasang deskriptor di Object.prototype dan mencemari semua objek halaman. Daftar yang sama dikunci di JS (`path()`).
     */
    internal val FORBIDDEN_SEGMENTS = listOf("__proto__", "constructor", "prototype")

    /** Bentuk jalur yang sama dengan `path()` di [JS]: 1-6 segmen, tiap segmen huruf/angka/`_`, tidak diawali angka, paling panjang 60, bukan [FORBIDDEN_SEGMENTS]. */
    internal fun validPath(s: String): Boolean {
        val p = s.split('.')
        return p.size in 1..MAX_SEGMENTS && p.all { SEGMENT.matches(it) && it !in FORBIDDEN_SEGMENTS }
    }

    /**
     * v0.36.501: jalur json-prune sama dengan [validPath], ditambah segmen `[]` (tiap elemen larik di posisi itu) bukan di ujung,
     * paling banyak dua per jalur supaya ongkos potong tidak meledak di larik bersarang. Bentuk sama dengan `ppath()` di [JS].
     */
    internal fun validPrunePath(s: String): Boolean {
        val p = s.split('.')
        return p.size in 1..MAX_SEGMENTS && p.count { it == "[]" } <= 2 && p.last() != "[]" &&
            p.all { it == "[]" || (SEGMENT.matches(it) && it !in FORBIDDEN_SEGMENTS) }
    }

    /** v0.36.455: faktor timer sah = bilangan bulat 2..20 tanpa nol di depan (di atas itu jeda 1 detik jadi di bawah 50 md dan callback menumpuk). */
    internal fun validFactor(s: String): Boolean = FACTOR.matches(s) && s.toInt() in MIN_FACTOR..MAX_FACTOR

    /**
     * `situs.com,lain.net##+js(window-open-defuser)` atau `situs.com#@#+js(wod)`; tanpa situs = semua situs. Nama panjang atau singkat
     * (`wod`, `aopr`, `set`); jumlah argumen harus pas. null = bukan baris scriptlet yang sah.
     */
    fun parse(raw: String): Rule? {
        val m = LINE.matchEntire(raw.trim()) ?: return null
        val hosts = m.groupValues[1].split(',').map { it.trim().lowercase().removePrefix("www.") }.filter { it.isNotEmpty() }
            .ifEmpty { listOf("*") }
        if (hosts.size > MAX_HOSTS || hosts.any { it != "*" && !HOST_RE.matches(it) }) return null
        val parts = m.groupValues[3].split(',').map { it.trim().removeSurrounding("\"").removeSurrounding("'") }
        val name = ALIAS[parts[0]] ?: parts[0]
        val args = parts.drop(1)
        val exception = m.groupValues[2] == "#@#"
        if (!exception) {
            val ok = if (name == PRUNE) args.size in 1..MAX_PRUNE_PATHS else args.size == (ARITY[name] ?: return null)
            if (!ok) return null
        } else if (name != PRUNE && name !in ARITY) return null
        // v0.36.452: argumen pertama AOPR/set-constant adalah jalur properti; jalur yang JS pasti tolak tidak boleh lahir sebagai aturan
        if (!exception && (name == AOPR || name == SET) && !validPath(args[0])) return null
        if (!exception && name == TIMER && !validFactor(args[0])) return null
        // v0.36.500: tiap argumen json-prune adalah jalur dari akar hasil parse; jalur rusak/prototipe ditolak di sini juga
        if (!exception && name == PRUNE && args.any { !validPrunePath(it) }) return null
        if (args.any { it.length > MAX_ARG || it.any { c -> c.isISOControl() } }) return null
        return Rule(hosts.distinct(), name, args, exception)
    }

    /**
     * v0.36.454: bentuk baku satu aturan sebagai baris (kebalikan [parse]: `parse(line(r))` memberi aturan yang sama), nama panjang tanpa tanda kutip.
     * Dipakai penyimpanan aturan pengguna ([AdRules]) supaya `wod` dan `window-open-defuser` tidak tersimpan sebagai dua aturan.
     */
    fun line(r: Rule): String {
        val h = if (r.hosts == listOf("*")) "" else r.hosts.joinToString(",")
        return h + (if (r.exception) "#@#" else "##") + "+js(" + (listOf(r.name) + r.args).joinToString(", ") + ")"
    }

    /**
     * v0.36.454: aturan pengguna yang tersimpan ([lines], baris baku dari [line]) kembali jadi [Rule]. Baris yang tidak sah atau aturan pasang
     * untuk semua situs (`*`) dibuang di sini juga, bukan hanya waktu disimpan: berkas `adrules.json` bisa diubah tangan.
     */
    fun userRules(lines: List<String>): List<Rule> = lines.mapNotNull { parse(it) }.filter { it.exception || "*" !in it.hosts }

    /** Daftar aturan sebagai larik JSON untuk `__SLET__` (pendek: h = situs, n = nama, a = argumen, x = pengecualian). */
    fun json(rules: List<Rule>): String = rules.joinToString(",", "[", "]") {
        "{\"h\":" + AdFrames.jsonList(it.hosts) + ",\"n\":\"" + it.name + "\",\"a\":" + AdFrames.jsonList(it.args) + ",\"x\":" + (if (it.exception) 1 else 0) + "}"
    }

    /** Dipasang di akhir [AdFrames.assembleNetFail]; `__SLET__` diganti [json]. Tanpa tanda dolar dan kutip tiga supaya aman di string mentah. */
    internal const val JS = """
(function () {
  try {
    if (window.__dumulSlet) return;
    var S = window.__dumulSlet = { on: [], defused: 0, boosted: 0, pruned: 0, log: [], skip: '' };
    // v0.36.442: host halaman utama (iframe: dari ancestorOrigins), sama dengan penggagal fetch
    var ph = (location.hostname || '').toLowerCase();
    try {
      if (window.top !== window) {
        var ao = location.ancestorOrigins;
        if (ao && ao.length) {
          var th = new URL(ao[ao.length - 1]).hostname.toLowerCase();
          if (th) ph = th;
        }
      }
    } catch (e) {}
    if (ph.indexOf('www.') === 0) ph = ph.slice(4);
    var m = function (d) { return d === '*' || ph === d || ph.endsWith('.' + d); };
    var allow = window.__dumulAdAllow || [];
    for (var ai = 0; ai < allow.length; ai++) {
      if (m(allow[ai])) { S.skip = 'izin'; return; }
    }
    // mode tantangan Cloudflare: API bawaan tidak boleh dibungkus; yang sudah terbungkus dilepas lewat __dumulChal.u
    var C = window.__dumulChal;
    if (C && C.on) { S.skip = 'tantangan'; return; }
    var R = __SLET__;
    var ex = {}, act = [], seen = {}, i, r;
    for (i = 0; i < R.length; i++) {
      r = R[i];
      var hit = false;
      for (var j = 0; j < r.h.length; j++) if (m(r.h[j])) { hit = true; break; }
      if (hit && r.x) ex[r.n] = 1;
    }
    for (i = 0; i < R.length; i++) {
      r = R[i];
      var on = false;
      for (var k = 0; k < r.h.length; k++) if (m(r.h[k])) { on = true; break; }
      var key = r.n + '|' + (r.a || []).join('\u0001');
      if (on && !r.x && !ex[r.n] && !seen[key]) { seen[key] = 1; act.push(r); }
    }
    if (!act.length) { S.skip = 'adaptif'; return; } // v0.36.447: mesin jalan, sengaja tidak membungkus apa pun (situs belum bertanda)
    var undo = [];
    var dead = false; // v0.36.453: diisi unwind; walk dan penunggu berhenti memasang apa pun sesudahnya
    var unwind = function () {
      var u = undo;
      undo = [];
      dead = true; // v0.36.453: penunggu yang masih tersisa tidak memasang apa pun lagi sesudah dilepas
      for (var q = u.length - 1; q >= 0; q--) { try { u[q](); } catch (e) {} }
    };
    if (C) C.u.push(unwind);
    var isObj = function (v) { return v !== null && (typeof v === 'object' || typeof v === 'function'); };

    // window-open-defuser: satu ketukan paling banyak satu window.open; sisanya dijawab jendela tiruan (bukan null, supaya
    // skrip yang menganggap popup diblokir tidak pindah halaman sendiri)
    var decoy = function () {
      try {
        var f = function () {};
        var p = new Proxy(f, {
          get: function (t, key) {
            if (key === 'closed') return false;
            if (typeof Symbol !== 'undefined' && key === Symbol.toPrimitive) return function () { return ''; };
            return p;
          },
          set: function () { return true; },
          apply: function () { return undefined; }
        });
        return p;
      } catch (e) { return {}; }
    };
    var wod = function () {
      var oo = window.open;
      if (typeof oo !== 'function') return false;
      var budget = 0, stamp = 0, last = 0;
      var arm = function (e) {
        try {
          if (!e || !e.isTrusted) return;
          var t = Date.now();
          if (last && t - last < 800) return; // satu ketukan = rentetan pointer/mouse/click; jangan diisi ulang tiap peristiwanya
          last = t; stamp = t; budget = 1;
        } catch (x) {}
      };
      var evs = ['pointerdown', 'touchstart', 'mousedown', 'click', 'keydown'];
      for (var e1 = 0; e1 < evs.length; e1++) window.addEventListener(evs[e1], arm, { capture: true, passive: true });
      var W = function () {
        try {
          var tg = arguments.length > 1 ? String(arguments[1] || '') : '';
          var self = this === undefined || this === null ? window : this;
          if (tg === '_self' || tg === '_top' || tg === '_parent') return oo.apply(self, arguments);
          var t = Date.now();
          if (budget > 0 && t - stamp <= 5000) { budget = 0; return oo.apply(self, arguments); }
          S.defused++;
          if (S.log.length < 10) S.log.push(String(arguments[0]).slice(0, 120));
          return decoy();
        } catch (e) {}
        return oo.apply(window, arguments);
      };
      window.open = W;
      undo.push(function () {
        if (window.open === W) window.open = oo;
        for (var e2 = 0; e2 < evs.length; e2++) { try { window.removeEventListener(evs[e2], arm, true); } catch (x) {} }
      });
      return true;
    };

    // pemasang properti bertingkat (a.b.c): menunggu induk yang belum ada, lalu memasang pembuat deskriptor [mk] di ujungnya.
    // v0.36.453: mengembalikan true hanya kalau sesuatu benar-benar terpasang (ujung, atau penunggu induk); nilai induk yang sudah ada tidak ditimpa
    // v0.36.497: penunggu induk BERSAMA per (objek, kunci): aturan bersaudara (a.b, a.c, a.d) di bawah induk yang belum ada dulu hanya
    // satu yang terpasang, sisanya menyerah melihat accessor penunggu pertama dan mengira accessor halaman. Sekarang saudara berikutnya
    // menumpang penunggu yang sama (dikenali dari fungsi get-nya sendiri, bukan sekadar ada accessor), jadi accessor asli halaman
    // tetap tidak diganti. Induk yang sudah berupa objek pun dipasangi penunggu supaya penggantian objek induk memasang ulang semua anak.
    var waiters = typeof WeakMap === 'function' ? new WeakMap() : null;
    var walk = function (root, parts, n, mk) {
      if (dead) return false;
      var key = parts[n], d = Object.getOwnPropertyDescriptor(root, key);
      if (d && d.configurable === false) return false;
      if (n === parts.length - 1) {
        Object.defineProperty(root, key, mk());
        undo.push(function () { try { if (d) Object.defineProperty(root, key, d); else delete root[key]; } catch (x) {} });
        return true;
      }
      var sub = { parts: parts, n: n, mk: mk, done: typeof WeakSet === 'function' ? new WeakSet() : null };
      var notify = function (w, v) {
        if (!isObj(v) || dead) return;
        // objek yang sama diisi berulang tidak dipasangi (dan tidak menumpuk pelepas) dua kali, per aturan
        if (sub.done) { if (sub.done.has(v)) return; sub.done.add(v); }
        try { walk(v, sub.parts, sub.n + 1, sub.mk); } catch (x) {}
      };
      sub.notify = notify;
      if (waiters) {
        var byKey = waiters.get(root);
        var w0 = byKey ? byKey[key] : null;
        if (w0 && d && d.get === w0.get) {
          w0.subs.push(sub);
          notify(w0, w0.val);
          return true;
        }
        if (w0) delete byKey[key]; // penunggu lama sudah diganti halaman: jangan menumpang yang mati
      }
      var cur = root[key];
      // accessor milik halaman tidak diganti pemegang nilai polos: lebih baik tidak terpasang daripada mengubah perilakunya
      if (d && (d.get || d.set)) {
        if (isObj(cur)) return walk(cur, parts, n + 1, mk);
        return false;
      }
      // nilai yang sudah ada (primitif, null, undefined, objek) dibaca dulu: bacaan halaman tetap nilai aslinya selama menunggu
      var w = { val: cur, touched: false, ro: !!d && d.writable === false, d: d, subs: [sub], get: null };
      w.get = function () { return w.val; };
      Object.defineProperty(root, key, {
        configurable: true, enumerable: d ? d.enumerable : true,
        get: w.get,
        set: function (v) {
          if (w.ro) return;
          w.val = v; w.touched = true;
          var subs = w.subs.slice();
          for (var si = 0; si < subs.length; si++) subs[si].notify(w, v);
        }
      });
      if (waiters) {
        var bk = waiters.get(root);
        if (!bk) { bk = {}; waiters.set(root, bk); }
        bk[key] = w;
      }
      // pelepasan memulangkan nilai terakhir dengan atribut aslinya (atau properti biasa kalau halaman yang mengisi); tidak pernah diisi dan tidak ada sebelumnya = dihapus
      undo.push(function () {
        try {
          if (waiters) { var b2 = waiters.get(root); if (b2 && b2[key] === w) delete b2[key]; }
          if (!w.d && !w.touched) delete root[key];
          else Object.defineProperty(root, key, { value: w.val, writable: w.d ? w.d.writable : true, configurable: w.d ? w.d.configurable : true, enumerable: w.d ? w.d.enumerable : true });
        } catch (x) {}
      });
      notify(w, cur);
      return true;
    };
    // v0.36.452: segmen yang menembus prototipe ditolak di posisi mana pun (daftar sama dengan Scriptlets.FORBIDDEN_SEGMENTS); string, bukan objek, supaya `__proto__` tidak jadi kunci
    var BAD = '|__proto__|constructor|prototype|';
    var path = function (s) {
      var p = String(s || '').split('.');
      for (var q = 0; q < p.length; q++) {
        if (!p[q] || p[q].replace(/[A-Za-z0-9_]/g, '') !== '' || /^[0-9]/.test(p[q]) || p[q].length > 60) return null;
        if (BAD.indexOf('|' + p[q] + '|') >= 0) return null;
      }
      return p.length && p.length <= 6 ? p : null;
    };
    var aopr = function (a) {
      var p = path(a[0]);
      if (!p) return false;
      var msg = 'Dumul' + Math.floor(Math.random() * 1e8);
      return walk(window, p, 0, function () {
        return { configurable: true, enumerable: false, get: function () { throw new ReferenceError(msg); }, set: function () {} };
      });
    };
    var NOPE = {};
    var cv = function (s) {
      s = String(s);
      if (s === 'true') return true;
      if (s === 'false') return false;
      if (s === 'null') return null;
      if (s === 'undefined') return undefined;
      if (s === 'noopFunc') return function () {};
      if (s === 'trueFunc') return function () { return true; };
      if (s === 'falseFunc') return function () { return false; };
      if (s === 'emptyStr') return '';
      if (s === 'emptyArr') return [];
      if (s === 'emptyObj') return {};
      if (/^-?[0-9]{1,9}/.test(s) && String(+s) === s) return +s;
      return NOPE;
    };
    var setc = function (a) {
      var p = path(a[0]), v = cv(a[1]);
      if (!p || v === NOPE) return false;
      return walk(window, p, 0, function () {
        return { configurable: true, enumerable: true, get: function () { return v; }, set: function () {} };
      });
    };
    // v0.36.455 timer-booster: jeda 1000..60000 md yang dipasang SKRIP HALAMAN dibagi faktor (2..20). Dua penjaga supaya skrip suntikan app sendiri
    // (sapuan, pindai, jaring 3 detik, AutoUnmute, dst., semuanya memakai setTimeout/setInterval global dengan jeda >= 1 detik) tidak ikut ngebut:
    // pemanggilnya harus bingkai ber-URL http(s) (skrip situs); bingkai tanpa URL (skrip suntikan, eval) atau tumpukan yang tidak terbaca lewat apa adanya.
    // ID asli dikembalikan apa adanya (clearTimeout halaman tetap bekerja), callback string dan argumen tambahan diteruskan, jeda < 1 detik tidak disentuh.
    var timer = function (a) {
      var fac = +a[0];
      if (!(fac >= 2 && fac <= 20) || Math.floor(fac) !== fac) return false;
      var ost = window.setTimeout, osi = window.setInterval;
      if (typeof ost !== 'function' || typeof osi !== 'function') return false;
      var wrap = function (orig) {
        var W = function () {
          var args = Array.prototype.slice.call(arguments);
          try {
            var d = args.length > 1 ? Number(args[1]) : 0;
            if (d >= 1000 && d <= 60000 && !dead) {
              var cs = String(new Error().stack || '').split('\n')[2] || '';
              if (/https?:\/\//.test(cs)) {
                var nd = Math.floor(d / fac);
                args[1] = nd;
                S.boosted++;
                if (S.log.length < 10) S.log.push('timer ' + d + '>' + nd);
              }
            }
          } catch (e) {}
          return orig.apply(window, args);
        };
        return W;
      };
      var WT = wrap(ost), WI = wrap(osi);
      window.setTimeout = WT;
      window.setInterval = WI;
      if (window.setTimeout !== WT || window.setInterval !== WI) {
        if (window.setTimeout === WT) window.setTimeout = ost;
        if (window.setInterval === WI) window.setInterval = osi;
        return false;
      }
      undo.push(function () {
        if (window.setTimeout === WT) window.setTimeout = ost;
        if (window.setInterval === WI) window.setInterval = osi;
      });
      return true;
    };
    // v0.36.500 json-prune: hapus jalur dari akar objek hasil parse. Dua pintu yang benar-benar dipakai halaman untuk JSON:
    // JSON.parse (XHR responseText / teks fetch yang di-parse sendiri) dan Response.prototype.json (fetch; parse bawaan browser,
    // TIDAK lewat JSON.parse halaman). XHR responseType 'json' parse-nya bawaan dan tidak terjangkau di sini (diakui, bukan ditambal
    // dengan menebak getter response). Hanya jalur yang disebut aturan, dari akar, tanpa menyapu rekursif: ongkos per parse tetap
    // sebanding jumlah jalur, bukan ukuran respons. Objek beku/tidak bisa dihapus dilewati diam-diam, konten lain tidak disentuh.
    // v0.36.501: segmen [] = tiap elemen larik di posisi itu (respons get_watch mweb akarnya larik, kunci iklan di
    // [].playerResponse.*); ppath() cermin validPrunePath di Kotlin, path() lama tetap untuk AOPR/set-constant.
    var ppath = function (s) {
      var p = String(s || '').split('.'), arr = 0;
      for (var q = 0; q < p.length; q++) {
        if (p[q] === '[]') { arr++; continue; }
        if (!p[q] || p[q].replace(/[A-Za-z0-9_]/g, '') !== '' || /^[0-9]/.test(p[q]) || p[q].length > 60) return null;
        if (BAD.indexOf('|' + p[q] + '|') >= 0) return null;
      }
      return p.length && p.length <= 6 && arr <= 2 && p[p.length - 1] !== '[]' ? p : null;
    };
    var prune = function (a) {
      var paths = [];
      for (var pi = 0; pi < a.length && pi < 12; pi++) { var pp = ppath(a[pi]); if (pp) paths.push(pp); }
      if (!paths.length) return false;
      var cutPath = function (node, segs, idx) {
        if (!isObj(node) || dead) return;
        var seg = segs[idx];
        if (seg === '[]') {
          if (!Array.isArray(node)) return;
          for (var ei = 0; ei < node.length; ei++) cutPath(node[ei], segs, idx + 1);
          return;
        }
        if (idx === segs.length - 1) {
          if (seg in node) { try { delete node[seg]; if (!(seg in node)) S.pruned++; } catch (x) {} }
          return;
        }
        cutPath(node[seg], segs, idx + 1);
      };
      var cut = function (root) {
        try {
          if (!isObj(root) || dead) return root;
          for (var ci = 0; ci < paths.length; ci++) cutPath(root, paths[ci], 0);
        } catch (e) {}
        return root;
      };
      var installed = false;
      var oParse = JSON.parse;
      if (typeof oParse === 'function') {
        var WP = function () { return cut(oParse.apply(JSON, arguments)); };
        try { JSON.parse = WP; } catch (e) {}
        if (JSON.parse === WP) {
          installed = true;
          undo.push(function () { if (JSON.parse === WP) JSON.parse = oParse; });
        }
      }
      try {
        var RP = window.Response && window.Response.prototype;
        if (RP && typeof RP.json === 'function') {
          var oJson = RP.json;
          var WJ = function () { return oJson.apply(this, arguments).then(cut); };
          RP.json = WJ;
          if (RP.json === WJ) {
            installed = true;
            undo.push(function () { if (RP.json === WJ) RP.json = oJson; });
          }
        }
      } catch (e) {}
      return installed;
    };
    var run = { 'window-open-defuser': wod, 'abort-on-property-read': aopr, 'set-constant': setc, 'timer-booster': timer, 'json-prune': prune };
    for (i = 0; i < act.length; i++) {
      var f = run[act[i].n];
      if (!f) continue;
      try { if (f(act[i].a || [])) S.on.push(act[i].n); } catch (e) {}
    }
  } catch (e) {}
})();
"""
}
