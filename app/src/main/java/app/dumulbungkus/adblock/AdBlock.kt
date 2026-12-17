package app.dumulbungkus.adblock

import android.content.Context
import android.net.Uri
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import androidx.webkit.ServiceWorkerClientCompat
import androidx.webkit.ServiceWorkerControllerCompat
import androidx.webkit.WebViewFeature
import app.dumulbungkus.adblock.AdScripts.DIAG_JS
import app.dumulbungkus.browser.MediaSniffer
import app.dumulbungkus.browser.NetLog
import app.dumulbungkus.R
import app.dumulbungkus.extract.SourceRouter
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
 * Saklar dan izin situs disimpan [AdPrefs]; [shouldBlock] aman dipanggil dari utas WebView karena hanya membaca nilai yang `@Volatile`.
 */
object AdBlock {
    @Volatile
    private var hosts: Set<String> = emptySet()

    /** Jumlah host dari daftar unduhan ([ExtraLists]). */
    val extraCount: Int get() = ExtraLists.hosts.size

    // ---------- saklar dan izin situs; pemiliknya [AdPrefs] (v0.36.303) ----------

    val enabled: Boolean get() = AdPrefs.enabled
    val cosmetic: Boolean get() = AdPrefs.cosmetic
    val sweep: Boolean get() = AdPrefs.sweep
    val emptyMode: Int get() = AdPrefs.emptyMode
    val strictVideo: Boolean get() = AdPrefs.strictVideo
    val diagNet: Boolean get() = AdPrefs.diagNet
    val workerGuard: Boolean get() = AdPrefs.workerGuard
    val navGuard: Boolean get() = AdPrefs.navGuard

    fun setEnabled(ctx: Context, on: Boolean) = AdPrefs.setEnabled(ctx, on)
    fun isAllowed(host: String): Boolean = AdPrefs.isAllowed(host)
    fun setAllowed(ctx: Context, host: String, on: Boolean) = AdPrefs.setAllowed(ctx, host, on)
    fun setCosmetic(ctx: Context, on: Boolean) = AdPrefs.setCosmetic(ctx, on)
    fun setSweep(ctx: Context, on: Boolean) = AdPrefs.setSweep(ctx, on)
    fun setEmptyMode(ctx: Context, mode: Int) = AdPrefs.setEmptyMode(ctx, mode)
    fun setStrictVideo(ctx: Context, on: Boolean) = AdPrefs.setStrictVideo(ctx, on)
    fun setDiagNet(ctx: Context, on: Boolean) = AdPrefs.setDiagNet(ctx, on)
    fun setWorkerGuard(ctx: Context, on: Boolean) = AdPrefs.setWorkerGuard(ctx, on)
    fun setNavGuard(ctx: Context, on: Boolean) = AdPrefs.setNavGuard(ctx, on)

    /** Jumlah permintaan yang diblokir di halaman yang sedang dibuka (diset ulang tiap halaman mulai dimuat). */
    val blockedOnPage = AtomicInteger(0)

    fun load(ctx: Context) {
        AdPrefs.load(ctx)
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
        override fun allowed(): Set<String> = AdPrefs.allow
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
