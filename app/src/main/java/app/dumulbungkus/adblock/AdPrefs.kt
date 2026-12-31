package app.dumulbungkus.adblock

import android.content.Context
import app.dumulbungkus.storage.BrowserPrefs
import org.json.JSONArray
import org.json.JSONObject

/**
 * v0.36.303: saklar adblock dan daftar izin situs beserta penyimpanannya, dipindah dari [AdBlock] (pintu publik tetap di sana).
 * Kunci dan bawaannya sama persis. Berkasnya sama dengan riwayat browser; hanya diubah dari utas utama, dibaca dari utas mana pun.
 */
internal object AdPrefs {
    // v0.36.464: satu sumber bawaan, dipakai load() dan tanda "Diubah dari bawaan" di panel
    const val DEFAULT_ENABLED = true
    const val DEFAULT_COSMETIC = true
    const val DEFAULT_NAV_GUARD = true
    const val DEFAULT_SWEEP = false
    const val DEFAULT_STRICT_VIDEO = false
    const val DEFAULT_DIAG_NET = false
    const val DEFAULT_WORKER_GUARD = false
    const val DEFAULT_WS_GUARD = false
    const val DEFAULT_RUM_GUARD = false
    const val DEFAULT_YOUTUBE_ADS = false
    const val DEFAULT_LIST_TEST = false
    const val DEFAULT_WOD_PERSIST = true
    const val DEFAULT_EMPTY_MODE = 0

    private const val KEY_ON = "adblock"
    private const val KEY_ALLOW = "adblock_allow"
    private const val KEY_CSS = "adblock_css"
    private const val KEY_GUARD = "adblock_nav_guard"
    private const val KEY_SWEEP = "adblock_sweep"
    private const val KEY_EMPTY = "adblock_empty_mode"
    private const val KEY_STRICT = "adblock_strict_video"
    private const val KEY_DIAGNET = "adblock_diag_net"
    private const val KEY_WGUARD = "adblock_worker_guard"
    private const val KEY_WSGUARD = "adblock_ws_guard"
    private const val KEY_RUMGUARD = "adblock_rum_guard"
    private const val KEY_YOUTUBE_ADS = "adblock_youtube_ads"
    private const val KEY_LIST_TEST = "adblock_list_test"
    private const val KEY_KEEP = "adblock_keep"
    private const val KEEP_MAX_HOSTS = 100
    private const val KEEP_MAX_PER_HOST = 200
    private const val KEEP_MAX_LEN = 300
    private const val KEY_WOD = "adblock_wod_sites"
    private const val KEY_WOD_TES = "adblock_wod_sites_tes"
    private fun wodKey() = if (listTest) KEY_WOD_TES else KEY_WOD
    private const val KEY_WOD_PERSIST = "adblock_wod_persist"

    /** v0.36.447: tanda situs spam popup berlaku 30 hari sejak terakhir terbukti; maksimal [WOD_MAX] situs. */
    internal const val WOD_TTL_MS = 30L * 24 * 60 * 60 * 1000
    internal const val WOD_MAX = 100
    private const val WOD_RENEW_MS = 24L * 60 * 60 * 1000 // perpanjangan paling sering sekali sehari (tidak menulis prefs tiap popup buruk)

    @Volatile
    var enabled = DEFAULT_ENABLED
        private set

    /** Situs yang iklannya diizinkan; diganti utuh tiap berubah (cache [AdFrames] membandingkan identitasnya). */
    @Volatile
    var allow: Set<String> = emptySet()
        private set

    /**
     * v0.36.433 (UI Aturan iklan saya, patch B): pengecualian sembunyi per situs: host -> kunci elemen ([AdCosmeticScripts.KEEP_KEY_JS]) yang TIDAK
     * boleh disembunyikan aturan CSS/penyapu/runtuh slot/kotak FB di situs itu (dan subdomainnya). Diganti utuh tiap berubah (cache [AdFrames]
     * membandingkan identitasnya). Terpisah dari [allow] (izin seluruh situs) dan dari daftar aturan.
     */
    @Volatile
    var keep: Map<String, Set<String>> = emptyMap()
        private set

    /**
     * v0.36.447 (WOD adaptif): `window-open-defuser` hanya menyala di situs yang terbukti membuka popup berlebih ([Scriptlets.adaptive]).
     * [wodPersist] = opsi pengguna "Ingat situs spam popup 30 hari" (bawaan nyala): tanda ditulis ke prefs dan kedaluwarsa 30 hari;
     * mati = tanda hanya di memori proses (hilang saat app mati). Peta [wodMap] (situs -> kedaluwarsa epoch ms) selalu di memori;
     * prefs hanya cermin saat opsinya nyala. Diganti utuh tiap berubah; [wodSites] dipublikasikan terpisah dan identitasnya hanya berganti
     * kalau ISI himpunannya berganti (perpanjangan tidak membangun ulang skrip frame).
     */
    @Volatile
    var wodPersist = DEFAULT_WOD_PERSIST
        private set

    @Volatile
    private var wodMapStandar: Map<String, Long> = emptyMap()
    @Volatile
    private var wodMapTes: Map<String, Long> = emptyMap()
    private val wodMap: Map<String, Long> get() = if (listTest) wodMapTes else wodMapStandar

    @Volatile
    private var wodSitesStandar: Set<String> = emptySet()
    @Volatile
    private var wodSitesTes: Set<String> = emptySet()
    private val wodSites: Set<String> get() = if (listTest) wodSitesTes else wodSitesStandar

    /** v0.36.28: sembunyikan elemen iklan dengan CSS (saklar sendiri; ikut mati kalau [enabled] mati). */
    @Volatile
    var cosmetic = DEFAULT_COSMETIC
        private set

    /**
     * v0.36.67: sapu iklan otomatis ([AdCosmeticScripts.SWEEP_JS]): menyembunyikan elemen yang berciri iklan walau tidak ada di daftar mana pun
     * (iframe pihak ketiga berukuran baku iklan, penanda iklan baku, label "Ad"/"Sponsored", lapisan layar penuh tanpa isi).
     * Saklar sendiri dan BAWAANNYA MATI, karena lebih mungkin salah sembunyi daripada daftar. Hanya halaman utama, murni tampilan.
     */
    @Volatile
    var sweep = DEFAULT_SWEEP
        private set

    /**
     * v0.36.71: cara menjawab permintaan iklan milik situs itu sendiri ([AdRules.emptyHit]), mis. `pornhub.com/_xa/ads` (preroll).
     * 0 = mati (bawaan), 1 = 204, 2 = 404, 3 = JSON `[]`, 4 = JSON `{}`. Bentuk jawaban yang diterima pemutar situs berbeda-beda,
     * jadi dibuat bisa diganti dari panel Adblock.
     */
    @Volatile
    var emptyMode = DEFAULT_EMPTY_MODE
        private set

    /**
     * v0.36.84: blokir SDK iklan video Google IMA (`imasdk.googleapis.com`) di halaman pihak lain. Bawaan MATI: SDK yang sama
     * dipakai banyak pemutar video untuk memuat video itu sendiri, jadi memblokirnya bisa membuat pemutar macet. Nyalakan kalau
     * preroll yang mengganggu. Ikut mati kalau situsnya diizinkan lewat "Izinkan iklan di situs ini".
     */
    @Volatile
    var strictVideo = DEFAULT_STRICT_VIDEO
        private set

    /**
     * v0.36.85: pencatat panggilan JS untuk diagnosis ([AdDiagScripts.DIAGNET_JS]): Worker, SharedWorker, sendBeacon, XHR, fetch, WebSocket, src/href
     * yang diset skrip. Dicatat ke log jaringan sebagai baris "JS ..." (lewat console). Bawaan MATI, murni untuk mencari tahu
     * permintaan yang tidak pernah sampai ke `shouldInterceptRequest`.
     */
    @Volatile
    var diagNet = DEFAULT_DIAG_NET
        private set

    /**
     * v0.36.86: fetch di dalam Web Worker (blob:) ikut digagalkan untuk host iklan, seperti [AdNetScripts.NETFAIL_JS] untuk halaman. Permintaan
     * dari worker SUDAH diblokir di jaringan, tapi balasan 200 kosongnya membuat fetch-nya "berhasil" di mata skrip (alat tes
     * menghitungnya bocor). Cara kerja: `new Worker(blob:...)` dibungkus blob kecil yang memuat penggagal fetch lalu `importScripts`
     * blob aslinya. Worker modul dan worker non-blob tidak disentuh. Bawaan MATI (eksperimental).
     */
    @Volatile
    var workerGuard = DEFAULT_WORKER_GUARD
        private set

    /**
     * v0.36.406: `new WebSocket(...)`/`new EventSource(...)` ke host vonis kuat (daftar host, label pelacak, host-path) melempar SecurityError
     * sinkron ([AdNetScripts.NETFAIL_JS]). Dua transport ini tidak pernah lewat intercept jaringan, jadi tidak ada penahan lain. Beda semantik dari
     * gagal koneksi asli (event error + close 1006), dan live chat/skor pihak ketiga bisa kena, jadi bawaan MATI.
     */
    @Volatile
    var wsGuard = DEFAULT_WS_GUARD
        private set

    /**
     * v0.36.430 (adblock adaptif, patch 6): blokir pelaporan error, RUM/APM, rekaman sesi, dan analitik produk pihak ketiga
     * ([BlockPolicy.RUM_HOSTS]: Sentry, Datadog, New Relic, LogRocket, Hotjar, Mixpanel, dst.) untuk sumber daya halaman, fetch/XHR/beacon.
     * Keputusan produk, bukan celah mesin: situs yang memakai layanan itu untuk fitur sendiri (mis. login lewat Branch, pelacakan error yang
     * ditunggu skrip) bisa terganggu, jadi bawaan MATI. Ikut mati kalau situsnya diizinkan lewat "Izinkan iklan di situs ini".
     */
    @Volatile
    var rumGuard = DEFAULT_RUM_GUARD
        private set

    /** v0.36.50: tahan pengalihan halaman utama dari skrip tepat setelah ketukan yang bukan pada tautan ([AdBlock.shouldHoldNav]). */
    @Volatile
    var navGuard = DEFAULT_NAV_GUARD
        private set

    /**
     * v0.36.502: saklar opt-in iklan YouTube ([Scriptlets.youtubeAds]): set-constant + json-prune hanya youtube.com dan subdomainnya.
     * Bawaan MATI: membersihkan data iklan pemutar first-party bisa memicu deteksi adblock atau merusak pemutar, dan jalurnya
     * butuh perawatan mengikuti perubahan YouTube. Ikut mati kalau situsnya diizinkan lewat "Izinkan iklan di situs ini".
     */
    @Volatile
    var youtubeAds = DEFAULT_YOUTUBE_ADS
        private set

    /**
     * v0.36.541: mode tes daftar host. Bawaan MATI (perilaku lama persis). Nyala: daftar host bawaan tertanam dan daftar unduhan
     * (Peter Lowe, ABPindo, EasyList, EasyPrivacy), CSS bawaan, kotak FB, scriptlet YouTube, dan selektor collapse dan aturan jaringan tulisan tangan dan penanda baku penyapu, aturan kosong bawaan, jalur is typing, pemburu iframe kosong melayang tidak memblokir, supaya mesin adaptif bisa diukur bersih; aturan pengguna, vonis adaptif, dan
     * collapse tetap jalan. Diagnosa menandainya supaya data tes tidak ketuker data biasa.
     */
    @Volatile
    var listTest = DEFAULT_LIST_TEST
        private set

    /** Baca ulang semua saklar dan izin dari prefs; menimpa memori tiap dipanggil. */
    @Synchronized
    fun load(ctx: Context) {
        val p = BrowserPrefs.sp(ctx)
        enabled = p.getBoolean(KEY_ON, DEFAULT_ENABLED)
        cosmetic = p.getBoolean(KEY_CSS, DEFAULT_COSMETIC)
        navGuard = p.getBoolean(KEY_GUARD, DEFAULT_NAV_GUARD)
        sweep = p.getBoolean(KEY_SWEEP, DEFAULT_SWEEP)
        strictVideo = p.getBoolean(KEY_STRICT, DEFAULT_STRICT_VIDEO)
        diagNet = p.getBoolean(KEY_DIAGNET, DEFAULT_DIAG_NET)
        workerGuard = p.getBoolean(KEY_WGUARD, DEFAULT_WORKER_GUARD)
        wsGuard = p.getBoolean(KEY_WSGUARD, DEFAULT_WS_GUARD)
        rumGuard = p.getBoolean(KEY_RUMGUARD, DEFAULT_RUM_GUARD)
        youtubeAds = p.getBoolean(KEY_YOUTUBE_ADS, DEFAULT_YOUTUBE_ADS)
        listTest = p.getBoolean(KEY_LIST_TEST, DEFAULT_LIST_TEST)
        emptyMode = p.getInt(KEY_EMPTY, DEFAULT_EMPTY_MODE).coerceIn(0, 4)
        wodPersist = p.getBoolean(KEY_WOD_PERSIST, DEFAULT_WOD_PERSIST)
        // mode sesi: tanda di memori proses tidak boleh terhapus oleh pemuatan ulang prefs; yang tersimpan hanya dibaca saat mode 30 hari
        if (wodPersist) setWodMap(parseWod(p.getString(wodKey(), null), System.currentTimeMillis()))
        allow = try {
            val a = JSONArray(p.getString(KEY_ALLOW, null) ?: "[]")
            (0 until a.length()).map { a.optString(it) }.filter { it.isNotEmpty() }.toSet()
        } catch (_: Exception) {
            emptySet()
        }
        keep = try {
            val o = JSONObject(p.getString(KEY_KEEP, null) ?: "{}")
            val m = LinkedHashMap<String, Set<String>>()
            for (h in o.keys()) {
                val arr = o.optJSONArray(h) ?: continue
                val ks = (0 until arr.length()).map { arr.optString(it) }.filter { it.isNotEmpty() && it.length <= KEEP_MAX_LEN }.toSet()
                if (h.isNotEmpty() && ks.isNotEmpty()) m[h] = ks
            }
            m
        } catch (_: Exception) {
            emptyMap()
        }
    }

    fun setEnabled(ctx: Context, on: Boolean) {
        enabled = on
        BrowserPrefs.sp(ctx).edit().putBoolean(KEY_ON, on).apply()
    }

    /** Iklan diizinkan di situs [host] (atau induk domainnya yang ada di daftar izin). */
    fun isAllowed(host: String): Boolean {
        return allowedIn(allow, host)
    }

    internal fun allowedIn(allow: Set<String>, host: String): Boolean {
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
        val next = withAllowed(allow, host, on)
        allow = next
        val a = JSONArray()
        for (h in next.sorted()) a.put(h)
        BrowserPrefs.sp(ctx).edit().putString(KEY_ALLOW, a.toString()).apply()
    }

    /** Mengizinkan menambah host persis; mencabut membuang host itu DAN induk yang menaunginya (sengaja tidak simetris). */
    internal fun withAllowed(allow: Set<String>, host: String, on: Boolean): Set<String> {
        val next = allow.toMutableSet()
        if (on) next.add(host) else next.removeAll { host == it || host.endsWith(".$it") }
        return next
    }

    /** Kunci pengecualian untuk situs [host] persis (urut), untuk daftar di UI. */
    fun keepFor(host: String): List<String> = keep[host]?.sorted() ?: emptyList()

    /** Tambah ([on] = true) atau cabut pengecualian [key] di [host]; true kalau sesudahnya keadaannya sesuai permintaan (false = daftar penuh atau kunci tak sah). */
    fun setKeep(ctx: Context, host: String, key: String, on: Boolean): Boolean {
        val next = withKeep(keep, host, key, on)
        val ok = (key in (next[host] ?: emptySet())) == on
        if (next === keep) return ok
        keep = next
        val o = JSONObject()
        for ((h, ks) in next.toSortedMap()) o.put(h, JSONArray(ks.sorted()))
        BrowserPrefs.sp(ctx).edit().putString(KEY_KEEP, o.toString()).apply()
        return ok
    }

    /** Murni: peta baru, atau [m] sendiri (identitas sama) kalau tidak ada yang berubah (sudah ada/tidak ada, kunci kosong atau kepanjangan, daftar penuh). */
    internal fun withKeep(m: Map<String, Set<String>>, host: String, key: String, on: Boolean): Map<String, Set<String>> {
        if (host.isEmpty() || key.isEmpty() || key.length > KEEP_MAX_LEN) return m
        val cur = m[host] ?: emptySet()
        if (on) {
            if (key in cur) return m
            if (cur.size >= KEEP_MAX_PER_HOST || (host !in m && m.size >= KEEP_MAX_HOSTS)) return m
            return m + (host to (cur + key))
        }
        if (key !in cur) return m
        val rest = cur - key
        return if (rest.isEmpty()) m - host else m + (host to rest)
    }

    // ---------- WOD adaptif (v0.36.447) ----------

    /** Situs bertanda yang belum kedaluwarsa; himpunan yang SAMA dikembalikan selama isinya tidak berubah (dipakai [AdFrames] sebagai kunci cache). */
    @Synchronized
    fun activeWod(now: Long = System.currentTimeMillis()): Set<String> {
        val m = wodMap
        if (m.isNotEmpty() && m.values.any { it <= now }) setWodMap(m.filterValues { it > now })
        return wodSites
    }

    /** [site] ([AdBlock.wodSite]) bertanda dan belum kedaluwarsa. */
    @Synchronized
    fun wodMarked(site: String, now: Long = System.currentTimeMillis()): Boolean = (wodMap[site] ?: 0L) > now

    /** Tandai atau perpanjang [site]; true = tanda BARU (daftar situs bertanda bertambah, skrip frame perlu dipasang ulang). */
    @Synchronized
    fun markWod(ctx: Context, site: String, now: Long = System.currentTimeMillis()): Boolean {
        val before = wodMap
        val next = withWod(before, site, now)
        if (next === before) return false
        val fresh = (before[site] ?: 0L) <= now
        setWodMap(next)
        if (wodPersist) saveWod(ctx)
        return fresh
    }

    /** Hapus semua tanda, di memori dan di prefs (dipanggil lewat Hapus semua riwayat browser). */
    @Synchronized
    fun clearWod(ctx: Context) {
        wodMapStandar = emptyMap(); wodMapTes = emptyMap()
        wodSitesStandar = emptySet(); wodSitesTes = emptySet()
        BrowserPrefs.sp(ctx).edit().remove(KEY_WOD).remove(KEY_WOD_TES).apply()
    }

    /** Ganti mode ingatan. Ke mati: tanda tersimpan dihapus saat itu juga (yang di memori tetap berlaku sampai proses mati); ke nyala: tanda di memori ditulis. */
    @Synchronized
    fun setWodPersist(ctx: Context, on: Boolean) {
        wodPersist = on
        BrowserPrefs.sp(ctx).edit().putBoolean(KEY_WOD_PERSIST, on).apply()
        saveWod(ctx)
    }

    private fun setWodMap(m: Map<String, Long>) {
        if (listTest) { wodMapTes = m; if (m.keys != wodSitesTes) wodSitesTes = m.keys.toSet() }
        else { wodMapStandar = m; if (m.keys != wodSitesStandar) wodSitesStandar = m.keys.toSet() }
    }

    private fun saveWod(ctx: Context) {
        val e = BrowserPrefs.sp(ctx).edit()
        val m = wodMap
        if (wodPersist && m.isNotEmpty()) {
            val o = JSONObject()
            for ((h, t) in m.toSortedMap()) o.put(h, t)
            e.putString(wodKey(), o.toString())
        } else {
            e.remove(wodKey())
            if (!wodPersist) e.remove(KEY_WOD).remove(KEY_WOD_TES)
        }
        if (wodPersist) {
            val lain = if (listTest) wodMapStandar else wodMapTes
            if (lain.isNotEmpty()) {
                val o2 = JSONObject()
                for ((h, t) in lain.toSortedMap()) o2.put(h, t)
                e.putString(if (listTest) KEY_WOD else KEY_WOD_TES, o2.toString())
            }
        }
        e.apply()
    }

    /** Peta tersimpan (JSON {situs: kedaluwarsa}) -> situs yang belum kedaluwarsa lewat [pruneWod]; rusak = kosong. Bagian JSON sengaja tipis (stub android.jar di unit test tidak mengurai). */
    internal fun parseWod(raw: String?, now: Long): Map<String, Long> {
        if (raw.isNullOrEmpty()) return emptyMap()
        return try {
            val o = JSONObject(raw)
            val all = LinkedHashMap<String, Long>()
            for (h in o.keys()) all[h] = o.optLong(h, 0L)
            pruneWod(all, now)
        } catch (_: Exception) {
            emptyMap()
        }
    }

    /** Murni: buang kunci kosong dan yang kedaluwarsa ([now]), simpan maks [WOD_MAX] dengan kedaluwarsa paling jauh. */
    internal fun pruneWod(all: Map<String, Long>, now: Long): Map<String, Long> =
        all.entries.filter { it.key.isNotEmpty() && it.value > now }
            .sortedByDescending { it.value }.take(WOD_MAX)
            .associate { it.key to it.value }

    /**
     * Murni: peta baru dengan [site] bertanda sampai [now] + [WOD_TTL_MS], atau [m] sendiri (identitas sama) kalau tidak berarti: [site]
     * kosong, atau sudah bertanda dan sisa waktunya masih lebih dari 29 hari (perpanjangan paling sering sekali sehari). Entri kedaluwarsa
     * dibuang saat peta diganti; penuh [WOD_MAX] = buang yang paling dekat kedaluwarsa (bukan [site]).
     */
    internal fun withWod(m: Map<String, Long>, site: String, now: Long): Map<String, Long> {
        if (site.isEmpty()) return m
        val exp = now + WOD_TTL_MS
        val cur = m[site]
        if (cur != null && cur > now && exp - cur < WOD_RENEW_MS) return m
        val next = LinkedHashMap<String, Long>()
        for ((h, t) in m) if (h != site && t > now) next[h] = t
        while (next.size >= WOD_MAX) {
            val oldest = next.minByOrNull { it.value } ?: break
            next.remove(oldest.key)
        }
        next[site] = exp
        return next
    }

    fun setEmptyMode(ctx: Context, mode: Int) {
        emptyMode = mode.coerceIn(0, 4)
        BrowserPrefs.sp(ctx).edit().putInt(KEY_EMPTY, emptyMode).apply()
    }

    fun setNavGuard(ctx: Context, on: Boolean) {
        navGuard = on
        BrowserPrefs.sp(ctx).edit().putBoolean(KEY_GUARD, on).apply()
    }

    fun setSweep(ctx: Context, on: Boolean) {
        sweep = on
        BrowserPrefs.sp(ctx).edit().putBoolean(KEY_SWEEP, on).apply()
    }

    fun setStrictVideo(ctx: Context, on: Boolean) {
        strictVideo = on
        BrowserPrefs.sp(ctx).edit().putBoolean(KEY_STRICT, on).apply()
    }

    fun setWorkerGuard(ctx: Context, on: Boolean) {
        workerGuard = on
        BrowserPrefs.sp(ctx).edit().putBoolean(KEY_WGUARD, on).apply()
    }

    fun setWsGuard(ctx: Context, on: Boolean) {
        wsGuard = on
        BrowserPrefs.sp(ctx).edit().putBoolean(KEY_WSGUARD, on).apply()
    }

    fun setRumGuard(ctx: Context, on: Boolean) {
        rumGuard = on
        BrowserPrefs.sp(ctx).edit().putBoolean(KEY_RUMGUARD, on).apply()
    }

    fun setYoutubeAds(ctx: Context, on: Boolean) {
        youtubeAds = on
        BrowserPrefs.sp(ctx).edit().putBoolean(KEY_YOUTUBE_ADS, on).apply()
    }

    @Synchronized
    fun setListTest(ctx: Context, on: Boolean) {
        if (on == listTest) return
        listTest = on
        val sp = BrowserPrefs.sp(ctx)
        sp.edit().putBoolean(KEY_LIST_TEST, on).apply()
        if (wodPersist) setWodMap(parseWod(sp.getString(wodKey(), null), System.currentTimeMillis()))
    }

    fun setDiagNet(ctx: Context, on: Boolean) {
        diagNet = on
        BrowserPrefs.sp(ctx).edit().putBoolean(KEY_DIAGNET, on).apply()
    }

    fun setCosmetic(ctx: Context, on: Boolean) {
        cosmetic = on
        BrowserPrefs.sp(ctx).edit().putBoolean(KEY_CSS, on).apply()
    }
}
