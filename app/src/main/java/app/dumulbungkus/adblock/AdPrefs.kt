package app.dumulbungkus.adblock

import android.content.Context
import app.dumulbungkus.storage.BrowserPrefs
import org.json.JSONArray

/**
 * v0.36.303: saklar adblock dan daftar izin situs beserta penyimpanannya, dipindah dari [AdBlock] (pintu publik tetap di sana).
 * Kunci dan bawaannya sama persis. Berkasnya sama dengan riwayat browser; hanya diubah dari utas utama, dibaca dari utas mana pun.
 */
internal object AdPrefs {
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

    @Volatile
    var enabled = true
        private set

    /** Situs yang iklannya diizinkan; diganti utuh tiap berubah (cache [AdFrames] membandingkan identitasnya). */
    @Volatile
    var allow: Set<String> = emptySet()
        private set

    /** v0.36.28: sembunyikan elemen iklan dengan CSS (saklar sendiri; ikut mati kalau [enabled] mati). */
    @Volatile
    var cosmetic = true
        private set

    /**
     * v0.36.67: sapu iklan otomatis ([AdScripts.SWEEP_JS]): menyembunyikan elemen yang berciri iklan walau tidak ada di daftar mana pun
     * (iframe pihak ketiga berukuran baku iklan, penanda iklan baku, label "Ad"/"Sponsored", lapisan layar penuh tanpa isi).
     * Saklar sendiri dan BAWAANNYA MATI, karena lebih mungkin salah sembunyi daripada daftar. Hanya halaman utama, murni tampilan.
     */
    @Volatile
    var sweep = false
        private set

    /**
     * v0.36.71: cara menjawab permintaan iklan milik situs itu sendiri ([AdRules.emptyHit]), mis. `pornhub.com/_xa/ads` (preroll).
     * 0 = mati (bawaan), 1 = 204, 2 = 404, 3 = JSON `[]`, 4 = JSON `{}`. Bentuk jawaban yang diterima pemutar situs berbeda-beda,
     * jadi dibuat bisa diganti dari panel Adblock.
     */
    @Volatile
    var emptyMode = 0
        private set

    /**
     * v0.36.84: blokir SDK iklan video Google IMA (`imasdk.googleapis.com`) di halaman pihak lain. Bawaan MATI: SDK yang sama
     * dipakai banyak pemutar video untuk memuat video itu sendiri, jadi memblokirnya bisa membuat pemutar macet. Nyalakan kalau
     * preroll yang mengganggu. Ikut mati kalau situsnya diizinkan lewat "Izinkan iklan di situs ini".
     */
    @Volatile
    var strictVideo = false
        private set

    /**
     * v0.36.85: pencatat panggilan JS untuk diagnosis ([AdScripts.DIAGNET_JS]): Worker, SharedWorker, sendBeacon, XHR, fetch, WebSocket, src/href
     * yang diset skrip. Dicatat ke log jaringan sebagai baris "JS ..." (lewat console). Bawaan MATI, murni untuk mencari tahu
     * permintaan yang tidak pernah sampai ke `shouldInterceptRequest`.
     */
    @Volatile
    var diagNet = false
        private set

    /**
     * v0.36.86: fetch di dalam Web Worker (blob:) ikut digagalkan untuk host iklan, seperti [AdScripts.NETFAIL_JS] untuk halaman. Permintaan
     * dari worker SUDAH diblokir di jaringan, tapi balasan 200 kosongnya membuat fetch-nya "berhasil" di mata skrip (alat tes
     * menghitungnya bocor). Cara kerja: `new Worker(blob:...)` dibungkus blob kecil yang memuat penggagal fetch lalu `importScripts`
     * blob aslinya. Worker modul dan worker non-blob tidak disentuh. Bawaan MATI (eksperimental).
     */
    @Volatile
    var workerGuard = false
        private set

    /**
     * v0.36.406: `new WebSocket(...)`/`new EventSource(...)` ke host vonis kuat (daftar host, label pelacak, host-path) melempar SecurityError
     * sinkron ([AdScripts.NETFAIL_JS]). Dua transport ini tidak pernah lewat intercept jaringan, jadi tidak ada penahan lain. Beda semantik dari
     * gagal koneksi asli (event error + close 1006), dan live chat/skor pihak ketiga bisa kena, jadi bawaan MATI.
     */
    @Volatile
    var wsGuard = false
        private set

    /**
     * v0.36.430 (adblock adaptif, patch 6): blokir pelaporan error, RUM/APM, rekaman sesi, dan analitik produk pihak ketiga
     * ([BlockPolicy.RUM_HOSTS]: Sentry, Datadog, New Relic, LogRocket, Hotjar, Mixpanel, dst.) untuk sumber daya halaman, fetch/XHR/beacon.
     * Keputusan produk, bukan celah mesin: situs yang memakai layanan itu untuk fitur sendiri (mis. login lewat Branch, pelacakan error yang
     * ditunggu skrip) bisa terganggu, jadi bawaan MATI. Ikut mati kalau situsnya diizinkan lewat "Izinkan iklan di situs ini".
     */
    @Volatile
    var rumGuard = false
        private set

    /** v0.36.50: tahan pengalihan halaman utama dari skrip tepat setelah ketukan yang bukan pada tautan ([AdBlock.shouldHoldNav]). */
    @Volatile
    var navGuard = true
        private set

    /** Baca ulang semua saklar dan izin dari prefs; menimpa memori tiap dipanggil. */
    fun load(ctx: Context) {
        val p = BrowserPrefs.sp(ctx)
        enabled = p.getBoolean(KEY_ON, true)
        cosmetic = p.getBoolean(KEY_CSS, true)
        navGuard = p.getBoolean(KEY_GUARD, true)
        sweep = p.getBoolean(KEY_SWEEP, false)
        strictVideo = p.getBoolean(KEY_STRICT, false)
        diagNet = p.getBoolean(KEY_DIAGNET, false)
        workerGuard = p.getBoolean(KEY_WGUARD, false)
        wsGuard = p.getBoolean(KEY_WSGUARD, false)
        rumGuard = p.getBoolean(KEY_RUMGUARD, false)
        emptyMode = p.getInt(KEY_EMPTY, 0).coerceIn(0, 4)
        allow = try {
            val a = JSONArray(p.getString(KEY_ALLOW, null) ?: "[]")
            (0 until a.length()).map { a.optString(it) }.filter { it.isNotEmpty() }.toSet()
        } catch (_: Exception) {
            emptySet()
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

    fun setDiagNet(ctx: Context, on: Boolean) {
        diagNet = on
        BrowserPrefs.sp(ctx).edit().putBoolean(KEY_DIAGNET, on).apply()
    }

    fun setCosmetic(ctx: Context, on: Boolean) {
        cosmetic = on
        BrowserPrefs.sp(ctx).edit().putBoolean(KEY_CSS, on).apply()
    }
}
