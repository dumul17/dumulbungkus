package app.dumulbungkus.adblock

import android.content.Context
import android.net.Uri
import android.webkit.WebResourceResponse
import android.webkit.WebView
import app.dumulbungkus.adblock.AdDiagScripts.DIAG_JS
import app.dumulbungkus.core.Site
import app.dumulbungkus.core.SourceRouter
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
    val wsGuard: Boolean get() = AdPrefs.wsGuard
    val rumGuard: Boolean get() = AdPrefs.rumGuard
    val youtubeAds: Boolean get() = AdPrefs.youtubeAds
    val listTest: Boolean get() = AdPrefs.listTest
    val navGuard: Boolean get() = AdPrefs.navGuard

    fun setEnabled(ctx: Context, on: Boolean) = AdPrefs.setEnabled(ctx, on)
    fun isAllowed(host: String): Boolean = AdPrefs.isAllowed(host)
    fun setAllowed(ctx: Context, host: String, on: Boolean) = AdPrefs.setAllowed(ctx, host, on)

    /** v0.36.433: pengecualian sembunyi per situs (elemen yang tidak boleh disembunyikan lagi di situs itu); pemiliknya [AdPrefs]. */
    fun keepFor(host: String): List<String> = AdPrefs.keepFor(host)
    fun setKeep(ctx: Context, host: String, key: String, on: Boolean): Boolean = AdPrefs.setKeep(ctx, host, key, on)

    // ---------- WOD adaptif (v0.36.447): situs yang terbukti membuka popup berlebih; pemiliknya [AdPrefs] ----------

    /** true = tanda situs spam popup disimpan 30 hari; false = hanya selama proses app hidup. */
    val wodPersist: Boolean get() = AdPrefs.wodPersist
    fun setWodPersist(ctx: Context, on: Boolean) = AdPrefs.setWodPersist(ctx, on)
    fun wodMarked(site: String): Boolean = AdPrefs.wodMarked(site)

    /** v0.36.658: halaman pembuka [host] situs bertanda spam popup (kunci eTLD+1 yang sama dengan WOD). */
    fun spamSite(host: String): Boolean = wodSite(host).let { it.isNotEmpty() && wodMarked(it) }

    /** Tandai atau perpanjang [site] ([wodSite]); true = tanda BARU (daftar situs bertanda bertambah). */
    fun markWod(ctx: Context, site: String): Boolean = AdPrefs.markWod(ctx, site)
    fun clearWod(ctx: Context) = AdPrefs.clearWod(ctx)

    /**
     * Kunci tanda untuk halaman pembuka berhost [host]: eTLD+1 ([Site]), jadi cermin subdomain satu tanda dan tenant platform tetap
     * terpisah. Kosong (tidak layak ditandai) untuk host kosong, IP, tanpa titik, situs terlalu lebar ([Site.isBroad]), dan host NEVER.
     */
    internal fun wodSite(host: String): String {
        val h = host.trim().lowercase().trimEnd('.')
        if (h.isEmpty() || !h.contains('.') || h.contains(':') || h.all { it.isDigit() || it == '.' }) return ""
        val s = Site.of(h)
        if (s.isEmpty() || !s.contains('.') || Site.isBroad(h) || Site.isBroad(s) || isNever(h) || isNever(s)) return ""
        return s
    }

    fun setCosmetic(ctx: Context, on: Boolean) = AdPrefs.setCosmetic(ctx, on)
    fun setSweep(ctx: Context, on: Boolean) = AdPrefs.setSweep(ctx, on)
    fun setEmptyMode(ctx: Context, mode: Int) = AdPrefs.setEmptyMode(ctx, mode)
    fun setStrictVideo(ctx: Context, on: Boolean) = AdPrefs.setStrictVideo(ctx, on)
    fun setDiagNet(ctx: Context, on: Boolean) = AdPrefs.setDiagNet(ctx, on)
    fun setWorkerGuard(ctx: Context, on: Boolean) = AdPrefs.setWorkerGuard(ctx, on)
    fun setWsGuard(ctx: Context, on: Boolean) = AdPrefs.setWsGuard(ctx, on)
    fun setRumGuard(ctx: Context, on: Boolean) = AdPrefs.setRumGuard(ctx, on)
    fun setYoutubeAds(ctx: Context, on: Boolean) = AdPrefs.setYoutubeAds(ctx, on)
    fun setListTest(ctx: Context, on: Boolean) = AdPrefs.setListTest(ctx, on)
    fun setNavGuard(ctx: Context, on: Boolean) = AdPrefs.setNavGuard(ctx, on)

    /** Jumlah permintaan yang diblokir di halaman yang sedang dibuka (diset ulang tiap halaman mulai dimuat). */
    val blockedOnPage = AtomicInteger(0)

    fun load(ctx: Context) {
        AdPrefs.load(ctx)
        BundledHosts.load(ctx)
        AdRules.load(ctx)
        ExtraLists.loadAsync(ctx)
        CosmeticJs.load(ctx)
    }

    // ---------- daftar tambahan yang diunduh (v0.36.44) ----------

    /** Catatan sumber yang gagal pada pembaruan sebagian terakhir; lihat [ExtraLists.updateWarning]. */
    val updateWarning: String? get() = ExtraLists.updateWarning

    /** Unduh daftar host iklan dan pakai mulai sekarang; aturannya ada di [ExtraLists.update] (dipindah v0.36.302). */
    fun updateExtra(ctx: Context, onDone: (Int?, String?) -> Unit) = ExtraLists.update(ctx, onDone)

    /** v0.36.541: hapus daftar unduhan Peter Lowe + ABPindo (kembali ke daftar bawaan saja); aturan pengguna tidak disentuh. false = pembaruan sedang jalan. */
    fun resetExtra(ctx: Context): Boolean = ExtraLists.reset(ctx)

    /** v0.36.60: host penting yang tidak boleh diblokir aturan apa pun (daftar unduhan, repo, maupun pengguna). */
    fun isNever(host: String): Boolean = ListParser.isNever(host)

    /** Host tanpa "www." dan huruf kecil; kosong kalau alamatnya tidak punya host. */
    fun hostOf(url: String): String = hostOfUri(Uri.parse(url))

    /** v0.36.113: sama dengan [hostOf] untuk Uri yang sudah ada (mis. `WebResourceRequest.url`): tanpa Uri.parse ulang per permintaan. */
    fun hostOfUri(u: Uri): String = u.host.orEmpty().lowercase().removeSuffix(".").removePrefix("www.")

    /** v0.36.xx: satu situs = eTLD+1 yang sama ([Site]); transitif dan simetris, dan tidak tergantung nama subdomain halaman. */
    fun sameSite(a: String, b: String) = Site.same(a, b)

    /** v0.36.444: alamat ini link share yang dikenal ekstraktor ([SourceRouter]); dibaca [app.dumulbungkus.browser.page.NavGuard] (debounce). */
    fun isShare(url: String): Boolean = SourceRouter.match(url) != null


    /** v0.36.298: bacaan yang dipakai [BlockPolicy.decide]; semuanya tetap milik AdBlock. */
    private val blockEnv = object : BlockPolicy.Env {
        override fun hostOf(url: String): String = this@AdBlock.hostOf(url)
        override fun isAllowed(host: String): Boolean = this@AdBlock.isAllowed(host)
        override fun isNever(host: String): Boolean = this@AdBlock.isNever(host)
        override fun rulesPathHit(text: String, end: Int): Boolean = AdRules.pathHitLow(text, end)
        override fun ruleHosts(): Set<String> = AdRules.allHosts()
        override fun bundledHosts(): Set<String> = BlockPolicy.listOrEmpty(listTest, BundledHosts.hosts)
        override fun extraHosts(): Set<String> = BlockPolicy.listOrEmpty(listTest, ExtraLists.hosts)
        override fun scoreAktif(): Boolean = listTest
        override fun aturanTanganAktif(): Boolean = !listTest
    }

    /**
     * true kalau permintaan ke [url] dari halaman berhost [pageHost] ([hostOf]) harus diblokir. [media]: pengintai mengenali
     * permintaan ini sebagai media (video, playlist): hanya daftar bawaan yang boleh memblokirnya, supaya Temuan tidak kehilangan
     * video gara-gara daftar unduhan yang luas. [sub]: permintaan sumber daya halaman (bukan navigasi/popup); hanya itu yang kena
     * heuristik nama subdomain, supaya tautan yang diketuk ke mis. tracking.kurir.com tidak diblokir. Aturannya ada di
     * [BlockPolicy.decide] (dipindah v0.36.298). [method]: metode HTTP, dibaca vonis skor ([AdScore]) sejak v0.36.429.
     * v0.36.430: saklar [rumGuard] ikut dibaca di sini, bukan di pemanggil.
     */
    fun shouldBlock(url: String, pageHost: String, media: Boolean = false, sub: Boolean = false, host: String? = null, method: String = "GET"): Boolean =
        BlockPolicy.decide(url, pageHost, media, sub, host, enabled, strictVideo, blockEnv, method, rumGuard)

    // ---------- skor bayangan (v0.36.396); hitungannya di [AdScore], di sini hanya konteks tahap 2 ----------

    /**
     * v0.36.396: skor permintaan (terkemas, lihat [AdScore]) untuk dicatat di [NetLog] dan Diagnosa; fungsi ini sendiri tidak memutuskan apa pun.
     * Sejak v0.36.429 vonisnya dibaca [BlockPolicy.decide] lewat [AdScore] yang sama (skor >= [AdScore.BLOCK] pihak ketiga, sumber daya halaman
     * non-media); di sini tetap hanya pencatat dan sisa yang lolos (media, navigasi, halaman tidak diketahui). [AdScore.UNRATED] kalau adblock mati atau permintaannya tidak dinilai. Konteks (satu situs, izin, NEVER)
     * baru dibaca untuk skor >= [AdScore.WATCH], supaya `Site.same` tidak jalan per permintaan. [host] kosong = diturunkan dari [url]
     * (Service Worker); [pageHost] kosong = halaman tidak diketahui.
     */
    fun shadowScore(url: String, host: String, pageHost: String, method: String): Int {
        if (!enabled) return AdScore.UNRATED
        val p = AdScore.of(url, method)
        if (AdScore.scoreOf(p) < AdScore.WATCH) return p
        val h = host.ifEmpty { AdScore.hostOf(url) }
        val known = pageHost.isNotEmpty() && h.isNotEmpty()
        return AdScore.withContext(p, known, known && sameSite(h, pageHost), pageHost.isNotEmpty() && isAllowed(pageHost), h.isNotEmpty() && isNever(h))
    }

    /** Ambang ember skor bayangan (dikunci AdScoreTest): pantauan mulai di sini. */
    const val SHADOW_WATCH = AdScore.WATCH

    /** Ambang would-block skor bayangan. */
    const val SHADOW_BLOCK = AdScore.BLOCK

    /** Skor 0..100 dari hasil [shadowScore]; -1 = tidak dinilai. */
    fun shadowScoreOf(packed: Int): Int = AdScore.scoreOf(packed)

    /** true kalau skor tinggi, pihak ketiga, dan tidak ditekan satu situs/izin/NEVER. */
    fun shadowWouldBlock(packed: Int): Boolean = AdScore.wouldBlock(packed)

    /** Alasan sebagai teks `a+b`; hanya untuk panel/Diagnosa. */
    fun shadowReasons(packed: Int): String = AdScore.reasonText(packed)

    /** v0.36.511: morfem host (bayangan), untuk Diagnosa saja. */
    fun shadowMorph(host: String): String = AdMorph.match(host)

    /** v0.36.304: bacaan yang dipakai [BlockedResponses.answersEmpty]; semuanya tetap milik AdBlock. */
    private val emptyEnv = object : BlockedResponses.Env {
        override fun hostOf(url: String): String = this@AdBlock.hostOf(url)
        override fun isAllowed(host: String): Boolean = this@AdBlock.isAllowed(host)
        override fun sameSite(a: String, b: String): Boolean = this@AdBlock.sameSite(a, b)
        override fun emptyHit(pageHost: String, url: String): Boolean = AdRules.emptyHit(pageHost, url, builtin = !listTest)
    }

    // ---------- jawaban untuk permintaan yang ditahan; isinya di [BlockedResponses] (v0.36.304) ----------

    fun emptyResponse(): WebResourceResponse = BlockedResponses.empty()

    fun blockedResponse(url: String): WebResourceResponse = BlockedResponses.blocked(url)

    /** v0.36.71: permintaan milik situs sendiri yang harus dijawab kosong. */
    fun answersEmpty(url: String, pageHost: String, host: String? = null): Boolean =
        BlockedResponses.answersEmpty(url, pageHost, host, enabled, emptyMode, emptyEnv)

    /** Jawaban untuk [answersEmpty] sesuai [emptyMode]. */
    fun answerEmpty(): WebResourceResponse = BlockedResponses.answerEmpty(emptyMode)

    /** v0.36.301: bacaan yang dipakai [CosmeticJs.build]; semuanya tetap milik AdBlock. */
    private val cosmeticEnv = object : CosmeticJs.Env {
        override val enabled: Boolean get() = this@AdBlock.enabled
        override val cosmetic: Boolean get() = this@AdBlock.cosmetic
        override val sweep: Boolean get() = this@AdBlock.sweep
        override val listTest: Boolean get() = this@AdBlock.listTest
        override fun hostOf(url: String): String = this@AdBlock.hostOf(url)
        override fun isAllowed(host: String): Boolean = this@AdBlock.isAllowed(host)
        override fun isShare(url: String): Boolean = SourceRouter.match(url) != null
        override fun ruleSnapshot(): Any = AdRules.snapshotId()
        override fun ruleCss(host: String): List<String> = AdRules.css(host)
        override fun rulePaths(): List<String> = AdRules.allPaths()
    }

    /** Skrip CSS penyembunyi iklan untuk halaman [pageUrl]; aturannya ada di [CosmeticJs.build] (dipindah v0.36.301). */
    fun cosmeticJs(pageUrl: String): String? = CosmeticJs.build(pageUrl, cosmeticEnv)

    /** v0.36.578 (M5): tambah jatah pindai skrip kosmetik di [w] untuk rute SPA baru; no-op kalau belum terpasang/di-Undo. */
    fun spaCapReset(w: WebView) {
        if (enabled) w.evaluateJavascript(AdCosmeticScripts.SPA_CAP_RESET_JS, null)
    }

    // ---------- pemburu di semua frame (v0.36.48) ----------

    /** v0.36.300: bacaan yang dipakai [AdFrames]; semuanya tetap milik AdBlock. */
    private val frameEnv = object : AdFrames.Env {
        override val enabled: Boolean get() = this@AdBlock.enabled
        override val cosmetic: Boolean get() = this@AdBlock.cosmetic
        override val diagNet: Boolean get() = this@AdBlock.diagNet
        override val sweep: Boolean get() = this@AdBlock.sweep
        override val workerGuard: Boolean get() = this@AdBlock.workerGuard
        override val wsGuard: Boolean get() = this@AdBlock.wsGuard
        override val rumGuard: Boolean get() = this@AdBlock.rumGuard
        override fun allowed(): Set<String> = AdPrefs.allow
        override fun keep(): Map<String, Set<String>> = AdPrefs.keep
        override fun wod(): Set<String> = AdPrefs.activeWod()
        override fun bundledHosts(): Set<String> = BlockPolicy.listOrEmpty(listTest, BundledHosts.hosts)
        override fun extraHosts(): Set<String> = BlockPolicy.listOrEmpty(listTest, ExtraLists.hostsCermin)
        override fun ruleHosts(): Set<String> = AdRules.allHosts()
        override fun rulePaths(): List<String> = AdRules.allPaths()
        override fun scriptlets(): List<String> = AdRules.allScriptlets()
        override val youtubeAds: Boolean get() = this@AdBlock.youtubeAds && !listTest
        override val scoreAktif: Boolean get() = listTest
        override val aturanTangan: Boolean get() = !listTest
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
        NavHold.decide(url, pageHost, onLink, gesture, redirect, enabled, navGuard, navEnv, spamSite = spamSite(pageHost))

    /** v0.36.445: [host] layanan login/pembayaran tepercaya jalur tahan-pengalihan ([NavHold.trusted]); dipakai pagar konteks `AdShape`. */
    fun isTrustedNav(host: String): Boolean = NavHold.trusted(host, navEnv)

    /**
     * v0.36.524: [host] layanan login/pembayaran saja ([NavHold.trustedLogin]), tanpa NEVER utuh; pagar konteks tahan
     * bajak tab. Beda dari [isTrustedNav] yang ikut NEVER: google.com/search tujuan bajakan harus ditahan, sedangkan
     * accounts.google.com tetap lolos.
     */
    fun isTrustedLoginNav(host: String): Boolean = NavHold.trustedLogin(host)

    /** v0.36.618 r2 (M6): alamat pelempar link Facebook (l.facebook.com, facebook.com/l.php) saja. */
    fun isLinkThrower(url: String): Boolean = NavHold.linkThrower(url)

    private val navLog = NavLog()

    /** Catat satu navigasi halaman utama untuk laporan Diagnosa ([navReport]); tidak dikosongkan saat halaman berganti. */
    fun noteNav(url: String, gesture: Boolean, redirect: Boolean, onLink: Boolean, verdict: String, incognito: Boolean = false) =
        navLog.note(url, gesture, redirect, onLink, verdict, incognito = incognito)

    /** g = ada ketukan, r = lompatan server, L = ketukan pada tautan; "TAHAN" = ditahan, "BLOK" = host iklan. */
    fun navReport(): String = navLog.report()

    // ---------- diagnosa iklan melayang (v0.36.49) ----------

    /** Ping ke semua frame yang punya pemburu; mereka menjawab ke catatan `__dumulAdLog` yang dibaca [diagJs] sesudahnya. */
    fun diagPingJs(): String = "window.postMessage({__dumulAdPing:1},'*');"

    /** Skrip laporan struktur halaman (teks "typing", iframe, elemen melayang, shadow DOM, catatan pemburu); hasilnya teks. */
    fun diagJs(): String = DIAG_JS

    // ---------- daftar yang disembunyikan di halaman ini (v0.36.432) ----------

    /** Skrip daftar elemen yang disembunyikan skrip kosmetik di halaman ini; hasilnya JSON `[{s,d,t}]` (lihat [AdCosmeticScripts.HIDDEN_LIST_JS]). */
    fun hiddenListJs(): String = AdCosmeticScripts.HIDDEN_LIST_JS

    /** Kembalikan elemen ke-[i] dari daftar terakhir [hiddenListJs] (beserta leluhur yang ikut disembunyikan); hasilnya jumlah yang dikembalikan. */
    fun hiddenRestoreJs(i: Int): String = "window.__dumulHiddenRestore?window.__dumulHiddenRestore($i):0"

    /** Urungkan semua penyembunyi sekaligus; hasilnya jumlah elemen yang dikembalikan. */
    fun hiddenUndoAllJs(): String = AdCosmeticScripts.HIDDEN_UNDO_ALL_JS
}
