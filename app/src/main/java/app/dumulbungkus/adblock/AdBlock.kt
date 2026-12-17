package app.dumulbungkus.adblock

import android.content.Context
import android.net.Uri
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import androidx.webkit.ServiceWorkerClientCompat
import androidx.webkit.ServiceWorkerControllerCompat
import androidx.webkit.WebViewFeature
import app.dumulbungkus.storage.BrowserPrefs
import app.dumulbungkus.adblock.AdScripts.DIAG_JS
import app.dumulbungkus.browser.MediaSniffer
import app.dumulbungkus.browser.NetLog
import app.dumulbungkus.R
import app.dumulbungkus.extract.SourceRouter
import org.json.JSONArray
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
 * - v0.36.44: daftar tambahan yang diunduh di app ([ExtraLists], bawaan Peter Lowe, disimpan di filesDir) dipakai bersama daftar bawaan.
 *   Aman dari bentrok: host penting ([ListParser]) dibuang dari daftar unduhan, dan permintaan yang dikenali pengintai sebagai media
 *   ([shouldBlock] parameter media) hanya diblokir oleh daftar bawaan yang disaring tangan, tidak oleh daftar unduhan.
 *
 * Pengaturan disimpan di SharedPreferences yang sama dengan riwayat browser. Hanya dibaca/diubah dari utas utama; [shouldBlock]
 * aman dipanggil dari utas WebView karena hanya membaca nilai yang `@Volatile`.
 */
object AdBlock {
    private const val KEY_ON = "adblock"
    private const val KEY_ALLOW = "adblock_allow"
    private const val KEY_CSS = "adblock_css"
    private const val KEY_GUARD = "adblock_nav_guard"
    private const val KEY_SWEEP = "adblock_sweep"
    private const val KEY_EMPTY = "adblock_empty_mode"
    private const val KEY_STRICT = "adblock_strict_video"
    private const val KEY_DIAGNET = "adblock_diag_net"
    private const val KEY_WGUARD = "adblock_worker_guard"

    @Volatile
    private var hosts: Set<String> = emptySet()

    /** Jumlah host dari daftar unduhan ([ExtraLists]). */
    val extraCount: Int get() = ExtraLists.hosts.size

    @Volatile
    var enabled = true
        private set

    @Volatile
    private var allow: Set<String> = emptySet()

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
     * permintaan yang tidak pernah sampai ke [shouldInterceptRequest].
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

    /** v0.36.50: tahan pengalihan halaman utama dari skrip tepat setelah ketukan yang bukan pada tautan ([shouldHoldNav]). */
    @Volatile
    var navGuard = true
        private set

    /** Jumlah permintaan yang diblokir di halaman yang sedang dibuka (diset ulang tiap halaman mulai dimuat). */
    val blockedOnPage = AtomicInteger(0)

    fun load(ctx: Context) {
        val p = BrowserPrefs.sp(ctx)
        enabled = p.getBoolean(KEY_ON, true)
        cosmetic = p.getBoolean(KEY_CSS, true)
        navGuard = p.getBoolean(KEY_GUARD, true)
        sweep = p.getBoolean(KEY_SWEEP, false)
        strictVideo = p.getBoolean(KEY_STRICT, false)
        diagNet = p.getBoolean(KEY_DIAGNET, false)
        workerGuard = p.getBoolean(KEY_WGUARD, false)
        emptyMode = p.getInt(KEY_EMPTY, 0).coerceIn(0, 4)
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
        AdRules.load(ctx)
        ExtraLists.loadAsync(ctx)
        CosmeticJs.load(ctx)
    }

    // ---------- daftar tambahan yang diunduh (v0.36.44) ----------

    /** Catatan sumber yang gagal pada pembaruan sebagian terakhir; lihat [ExtraLists.updateWarning]. */
    val updateWarning: String? get() = ExtraLists.updateWarning

    /** Unduh daftar host iklan dan pakai mulai sekarang; aturannya ada di [ExtraLists.update] (dipindah v0.36.302). */
    fun updateExtra(ctx: Context, onDone: (Int?, String?) -> Unit) = ExtraLists.update(ctx, onDone)

    /** v0.36.60: host penting yang tidak boleh diblokir aturan apa pun (daftar unduhan, repo, maupun pengguna). */
    fun isNever(host: String): Boolean = ListParser.isNever(host)

    /** Host tanpa "www." dan huruf kecil; kosong kalau alamatnya tidak punya host. */
    fun hostOf(url: String): String = hostOfUri(Uri.parse(url))

    /** v0.36.113: sama dengan [hostOf] untuk Uri yang sudah ada (mis. `WebResourceRequest.url`): tanpa Uri.parse ulang per permintaan. */
    fun hostOfUri(u: Uri): String = u.host.orEmpty().lowercase().removeSuffix(".").removePrefix("www.")

    /** v0.36.xx: satu situs = eTLD+1 yang sama ([Site]); transitif dan simetris, dan tidak tergantung nama subdomain halaman. */
    fun sameSite(a: String, b: String) = Site.same(a, b)


    /** v0.36.298: bacaan yang dipakai [BlockPolicy.decide]; semuanya tetap milik AdBlock. */
    private val blockEnv = object : BlockPolicy.Env {
        override fun hostOf(url: String): String = this@AdBlock.hostOf(url)
        override fun isAllowed(host: String): Boolean = this@AdBlock.isAllowed(host)
        override fun isNever(host: String): Boolean = this@AdBlock.isNever(host)
        override fun rulesPathHit(text: String, end: Int): Boolean = AdRules.pathHitLow(text, end)
        override fun ruleHosts(): Set<String> = AdRules.allHosts()
        override fun bundledHosts(): Set<String> = hosts
        override fun extraHosts(): Set<String> = ExtraLists.hosts
    }

    /**
     * true kalau permintaan ke [url] dari halaman berhost [pageHost] ([hostOf]) harus diblokir. [media]: pengintai mengenali
     * permintaan ini sebagai media (video, playlist): hanya daftar bawaan yang boleh memblokirnya, supaya Temuan tidak kehilangan
     * video gara-gara daftar unduhan yang luas. [sub]: permintaan sumber daya halaman (bukan navigasi/popup); hanya itu yang kena
     * heuristik nama subdomain, supaya tautan yang diketuk ke mis. tracking.kurir.com tidak diblokir. Aturannya ada di
     * [BlockPolicy.decide] (dipindah v0.36.298).
     */
    fun shouldBlock(url: String, pageHost: String, media: Boolean = false, sub: Boolean = false, host: String? = null): Boolean =
        BlockPolicy.decide(url, pageHost, media, sub, host, enabled, strictVideo, blockEnv)

    /** Balasan kosong untuk permintaan yang diblokir (objek baru tiap kali: aliran datanya sekali pakai). */
    fun emptyResponse() = WebResourceResponse("text/plain", "UTF-8", ByteArrayInputStream(ByteArray(0)))

    private val MEDIA_EXT = setOf("mp4", "m3u8", "mpd", "webm", "m4s", "ts", "mp3", "m4a", "aac", "mov", "mkv")

    /**
     * v0.36.70: balasan untuk permintaan yang diblokir. Media (video preroll, segmen) dibalas 404, bukan 200 kosong: pemutar situs
     * yang menunggu iklan prerollnya (mis. pre_videos di Pornhub) langsung tahu iklannya gagal dan lanjut ke video asli,
     * tidak menggantung di buffer. Selain media tetap [emptyResponse].
     */
    fun blockedResponse(url: String): WebResourceResponse {
        val ext = url.substringBefore('?').substringBefore('#').substringAfterLast('.', "").lowercase()
        if (ext !in MEDIA_EXT) return emptyResponse()
        return WebResourceResponse("text/plain", "UTF-8", 404, "Blocked", emptyMap(), ByteArrayInputStream(ByteArray(0)))
    }

    fun setEnabled(ctx: Context, on: Boolean) {
        enabled = on
        BrowserPrefs.sp(ctx).edit().putBoolean(KEY_ON, on).apply()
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
        BrowserPrefs.sp(ctx).edit().putString(KEY_ALLOW, a.toString()).apply()
    }

    fun setEmptyMode(ctx: Context, mode: Int) {
        emptyMode = mode.coerceIn(0, 4)
        BrowserPrefs.sp(ctx).edit().putInt(KEY_EMPTY, emptyMode).apply()
    }

    /** v0.36.71: permintaan milik situs sendiri yang harus dijawab kosong ([emptyMode] bukan 0, situs tidak diizinkan, aturan cocok). */
    fun answersEmpty(url: String, pageHost: String, host: String? = null): Boolean {
        if (!enabled || emptyMode == 0 || pageHost.isEmpty() || isAllowed(pageHost)) return false
        if (!sameSite(host ?: hostOf(url), pageHost)) return false
        return AdRules.emptyHit(pageHost, url)
    }

    /** Jawaban untuk [answersEmpty] sesuai [emptyMode]. */
    fun answerEmpty(): WebResourceResponse =
        when (emptyMode) {
            1 -> WebResourceResponse("text/plain", "UTF-8", 204, "No Content", emptyMap(), ByteArrayInputStream(ByteArray(0)))
            2 -> WebResourceResponse("text/plain", "UTF-8", 404, "Not Found", emptyMap(), ByteArrayInputStream(ByteArray(0)))
            3 -> WebResourceResponse("application/json", "UTF-8", 200, "OK", emptyMap(), ByteArrayInputStream("[]".toByteArray()))
            else -> WebResourceResponse("application/json", "UTF-8", 200, "OK", emptyMap(), ByteArrayInputStream("{}".toByteArray()))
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

    fun setDiagNet(ctx: Context, on: Boolean) {
        diagNet = on
        BrowserPrefs.sp(ctx).edit().putBoolean(KEY_DIAGNET, on).apply()
    }

    private var swInstalled = false

    /**
     * v0.36.85: permintaan yang dibuat Service Worker tidak lewat [WebViewClient.shouldInterceptRequest] halaman, jadi iklan
     * dan pelacak dari sana lolos dan tidak tercatat. Pencegat khusus ini memakai aturan [shouldBlock] yang sama dan mencatat
     * ke [NetLog] dengan awalan "SW". Satu kali per proses; tanpa dukungan WebView-nya tidak berbuat apa-apa.
     */
    fun installServiceWorker() {
        if (swInstalled) return
        swInstalled = true
        try {
            if (!WebViewFeature.isFeatureSupported(WebViewFeature.SERVICE_WORKER_BASIC_USAGE) ||
                !WebViewFeature.isFeatureSupported(WebViewFeature.SERVICE_WORKER_SHOULD_INTERCEPT_REQUEST)
            ) return
            ServiceWorkerControllerCompat.getInstance().setServiceWorkerClient(object : ServiceWorkerClientCompat() {
                override fun shouldInterceptRequest(request: WebResourceRequest): WebResourceResponse? {
                    val u = request.url.toString()
                    val ref = request.requestHeaders?.get("Referer").orEmpty()
                    val ph = if (ref.isNotEmpty()) hostOf(ref) else ""
                    val block = shouldBlock(u, ph, MediaSniffer.classify(u) != null, sub = true)
                    NetLog.add("SW " + request.method.orEmpty(), u, false, block)
                    return if (block) blockedResponse(u) else null
                }
            })
        } catch (_: Throwable) {
        }
    }

    fun setCosmetic(ctx: Context, on: Boolean) {
        cosmetic = on
        BrowserPrefs.sp(ctx).edit().putBoolean(KEY_CSS, on).apply()
    }

    /** v0.36.301: bacaan yang dipakai [CosmeticJs.build]; semuanya tetap milik AdBlock. */
    private val cosmeticEnv = object : CosmeticJs.Env {
        override val enabled: Boolean get() = this@AdBlock.enabled
        override val cosmetic: Boolean get() = this@AdBlock.cosmetic
        override val sweep: Boolean get() = this@AdBlock.sweep
        override fun hostOf(url: String): String = this@AdBlock.hostOf(url)
        override fun isAllowed(host: String): Boolean = this@AdBlock.isAllowed(host)
        override fun isShare(url: String): Boolean = SourceRouter.match(url) != null
        override fun ruleSnapshot(): Any = AdRules.snapshotId()
        override fun ruleCss(host: String): List<String> = AdRules.css(host)
    }

    /** Skrip CSS penyembunyi iklan untuk halaman [pageUrl]; aturannya ada di [CosmeticJs.build] (dipindah v0.36.301). */
    fun cosmeticJs(pageUrl: String): String? = CosmeticJs.build(pageUrl, cosmeticEnv)

    // ---------- pemburu di semua frame (v0.36.48) ----------

    /** v0.36.300: bacaan yang dipakai [AdFrames]; semuanya tetap milik AdBlock. */
    private val frameEnv = object : AdFrames.Env {
        override val enabled: Boolean get() = this@AdBlock.enabled
        override val cosmetic: Boolean get() = this@AdBlock.cosmetic
        override val diagNet: Boolean get() = this@AdBlock.diagNet
        override val sweep: Boolean get() = this@AdBlock.sweep
        override val workerGuard: Boolean get() = this@AdBlock.workerGuard
        override fun allowed(): Set<String> = allow
        override fun bundledHosts(): Set<String> = hosts
        override fun extraHosts(): Set<String> = ExtraLists.hosts
        override fun ruleHosts(): Set<String> = AdRules.allHosts()
    }

    /** Pasang atau segarkan pemburu di semua frame [w]; aturannya ada di [AdFrames.install] (dipindah v0.36.300). */
    fun installFrames(w: WebView) = AdFrames.install(w, frameEnv)

    // ---------- pengalihan halaman utama dari skrip (v0.36.50) ----------

    /** v0.36.297: bacaan yang dipakai [NavHold.decide]; semua tetap milik AdBlock. */
    private val navEnv = object : NavHold.Env {
        override fun hostOf(url: String): String = this@AdBlock.hostOf(url)
        override fun sameSite(a: String, b: String): Boolean = this@AdBlock.sameSite(a, b)
        override fun isAllowed(host: String): Boolean = this@AdBlock.isAllowed(host)
        override fun isShare(url: String): Boolean = SourceRouter.match(url) != null
        override fun never(host: String): Boolean = ListParser.isNeverDomain(host) // sengaja tanpa NEVER_EXACT, beda dari isNever
    }

    /**
     * v0.36.50: tahan pengalihan halaman utama dari skrip tepat setelah ketukan yang bukan pada tautan (aturan lengkap di
     * [NavHold.decide], dipindah v0.36.297).
     */
    fun shouldHoldNav(url: String, pageHost: String, onLink: Boolean, gesture: Boolean, redirect: Boolean): Boolean =
        NavHold.decide(url, pageHost, onLink, gesture, redirect, enabled, navGuard, navEnv)

    private val navLog = NavLog()

    /** Catat satu navigasi halaman utama untuk laporan Diagnosa ([navReport]); tidak dikosongkan saat halaman berganti. */
    fun noteNav(url: String, gesture: Boolean, redirect: Boolean, onLink: Boolean, verdict: String) =
        navLog.note(url, gesture, redirect, onLink, verdict)

    /** g = ada ketukan, r = lompatan server, L = ketukan pada tautan; "TAHAN" = ditahan, "BLOK" = host iklan. */
    fun navReport(): String = navLog.report()

    // ---------- diagnosa iklan melayang (v0.36.49) ----------

    /** Ping ke semua frame yang punya pemburu; mereka menjawab ke catatan `__dumulAdLog` yang dibaca [diagJs] sesudahnya. */
    fun diagPingJs(): String = "window.postMessage({__dumulAdPing:1},'*');"

    /** Skrip laporan struktur halaman (teks "typing", iframe, elemen melayang, shadow DOM, catatan pemburu); hasilnya teks. */
    fun diagJs(): String = DIAG_JS
}
