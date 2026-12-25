package app.dumulbungkus.browser.page

import android.content.Context
import android.webkit.WebView
import android.widget.Toast
import app.dumulbungkus.R
import app.dumulbungkus.browser.shell.BrowserToast
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import app.dumulbungkus.adblock.AdBlock
import app.dumulbungkus.adblock.Privacy
import app.dumulbungkus.browser.shell.UrlSuggest
import app.dumulbungkus.browser.shell.VerticalEntry
import app.dumulbungkus.browser.sniff.InlineFile
import app.dumulbungkus.browser.sniff.SniffCollector
import app.dumulbungkus.browser.tab.BrowserStore
import app.dumulbungkus.browser.tab.Incognito
import app.dumulbungkus.browser.tools.AdShape
import app.dumulbungkus.browser.tools.BackTrail
import app.dumulbungkus.browser.tools.FreshLoadGuard
import app.dumulbungkus.browser.tools.NetLog
import app.dumulbungkus.browser.tools.PageHost
import app.dumulbungkus.browser.tools.RenderDeathBrake
import app.dumulbungkus.browser.tools.SpaCapReset
import app.dumulbungkus.browser.tools.TabHijack
import app.dumulbungkus.browser.tools.TahanSusulan
import app.dumulbungkus.storage.SniffHeaders

/**
 * v0.36.286: sisa panggilan balik halaman ([WebViewClient]: onRenderProcessGone, onPageCommitVisible, onPageStarted,
 * doUpdateVisitedHistory, onPageFinished) dipindah dari [BrowserActivity.Client]; isinya tidak berubah. Ketiga yang terakhir satu
 * keluarga (urutannya: mulai, alamat SPA berganti, selesai), makanya satu kelas. Keadaan activity dibaca/diubah lewat [Host];
 * [verticalGate] dipegang activity (dipakai juga di luar sini), [verticalFresh] hanya dipakai di sini jadi ikut pindah.
 */
internal class PageEvents(
    private val ctx: Context,
    private val host: Host,
    private val collector: SniffCollector,
    private val verticalGate: VerticalEntry.Gate,
    private val tabHijack: TabHijack,
    private val susulan: TahanSusulan,
) {
    interface Host {
        val web: WebView
        val isFinishing: Boolean
        val isDestroyed: Boolean
        val onStart: Boolean
        val homeOver: Boolean
        val sniffOn: Boolean
        var pageUrl: String
        var restoreDone: Boolean
        var restoreBack: List<String>
        var wipeHistory: Boolean

        fun curTab(): BrowserStore.Tab
        fun effectiveBack(t: BrowserStore.Tab): List<String>
        fun freezeCurrent(keep: Boolean)
        fun openCurrent(url: String?)
        fun freshLoad(w: WebView)
        fun applyAutoplay(w: WebView, url: String?)
        fun updateNav()
        fun refresh()
        fun persistTabs()
        fun stopPickAd()
        fun resetPopup()
        fun keepPopupOnReset() // v0.36.619 (M8): spanduk Buka bertahan melewati reset halaman pemulihan goBack
        fun resetTranslator()
        fun armFbHome(w: WebView)
        fun updateGrabBanner(url: String?)

        /** Isi kolom alamat dengan [url] kecuali sedang diketik user (punya fokus). */
        fun showUrl(url: String?)

        /** v0.36.400 (batch 5 capture): halaman tab aktif pindah ke [url]; pending username origin lain dibatalkan. */
        fun capturePageMoved(url: String?)

        /** v0.36.525: bajakan tak tercatat di tab asal [view] ke [url] ditahan; sama seperti NavGuard.Host.hijackHeld. */
        fun hijackHeld(view: WebView?, url: String): Boolean

        /** v0.36.525: bajakan ditahan tapi tab asal tidak ditutup: spanduk Buka seperti NavGuard.Host.held. */
        fun held(url: String)
    }

    /** v0.36.241: anti-loop muat segar per tab+alamat saat masuk rute vertikal lewat SPA. */
    private val verticalFresh = FreshLoadGuard(15_000L)

    /** v0.36.370: rem lingkaran proses render mati -> muat ulang -> mati lagi (lihat [RenderDeathBrake]). */
    private val renderBrake = RenderDeathBrake()

    /** v0.36.578 (M5): rem penambah jatah pindai kosmetik per rute SPA (lihat [SpaCapReset]). */
    private val spaCapReset = SpaCapReset()

    /**
     * v0.36.19: proses render WebView mati (biasanya dimatikan sistem karena memori sempit, apalagi saat halaman berat seperti
     * verifikasi Cloudflare dibiarkan lama). Tanpa penanganan ini seluruh app ikut mati. Di sini WebView yang mati dibuang dan
     * tab aktif dimuat ulang dari alamatnya.
     */
    fun renderGone(view: WebView?): Boolean {
        if (view !== host.web) return true
        view?.post {
            if (view !== host.web || host.isFinishing) return@post
            val t = host.curTab()
            val back = host.effectiveBack(t)
            t.base.clear()
            t.base.addAll(back) // riwayat WebView yang mati diingat supaya Kembali tetap jalan di WebView baru
            // v0.36.370: rem lingkaran muat ulang. Halaman berat yang terus mati tidak dimuat ulang tanpa henti dan toast tidak
            // berulang tiap mati: toast hanya kematian pertama, lalu diam, lalu berhenti dengan satu toast.
            val verdict = renderBrake.died(t, android.os.SystemClock.elapsedRealtime())
            if (verdict == RenderDeathBrake.Verdict.STOP) {
                BackTrail.offer(t.base, t.url) // alamatnya tetap bisa dibuka dengan Kembali (sengaja, bukan otomatis)
                t.url = ""
                host.freezeCurrent(keep = false)
                host.openCurrent(null) // tab tanpa alamat = halaman awal, tidak memuat apa pun
                BrowserToast.makeText(ctx, ctx.getString(R.string.br_page_too_heavy), Toast.LENGTH_LONG).show()
                return@post
            }
            host.freezeCurrent(keep = false)
            host.openCurrent(null)
            if (verdict == RenderDeathBrake.Verdict.RELOAD_TOAST) {
                BrowserToast.makeText(ctx, ctx.getString(R.string.br_page_killed_reload), Toast.LENGTH_SHORT).show()
            }
        }
        return true
    }

    /** v0.36.28: pasang CSS penyembunyi iklan ([AdBlock.cosmeticJs]); aman dipanggil berulang, hanya sekali per dokumen. */
    private fun hideAds(view: WebView?, url: String?) {
        val js = AdBlock.cosmeticJs(url.orEmpty()) ?: return
        view?.evaluateJavascript(js, null)
    }

    /** v0.36.47: mode malam ([NightMode]) dipasang di tiap halaman yang dimuat selagi saklarnya nyala. */
    private fun applyNight(view: WebView?) {
        if (BrowserStore.nightMode(ctx)) view?.evaluateJavascript(NightMode.js(true), null)
    }

    fun commitVisible(view: WebView?, url: String?) {
        hideAds(view, url)
        applyNight(view)
    }

    fun started(view: WebView?, url: String?) {
        // v0.36.525 (bajak tab tak tercatat): navigasi POST halaman utama tidak pernah sampai ke NavGuard
        // (shouldOverrideUrlLoading tidak dipanggil untuk POST), jadi popunder form POST lolos tanpa catatan.
        // onPageStarted selalu terpanggil: tab pembuka yang diawasi dinilai di sini sebelum keadaan tab aktif
        // ditimpa alamat bajakan. Alamat yang sudah dinilai NavGuard/muat internal ditandai dan tidak dinilai ulang.
        if (view != null && url != null && url.startsWith("http") && tabHijack.startedHeld(
                System.identityHashCode(view), url, AdBlock.enabled && AdBlock.navGuard,
                AdBlock::hostOf, AdBlock::sameSite, AdBlock::isAllowed,
                AdBlock::isTrustedLoginNav, AdBlock::isShare,
            )
        ) {
            view.stopLoading()
            AdBlock.noteNav(url, false, false, false, TabHijack.LABEL, incognito = host.curTab().incognito)
            AdBlock.blockedOnPage.incrementAndGet()
            if (!host.hijackHeld(view, url)) {
                host.held(url) // spanduk Buka seperti 520
                if (view.canGoBack()) { host.keepPopupOnReset(); view.goBack() } // pulihkan halaman pembuka yang baru saja ditinggalkan POST
            }
            return
        }
        // v0.36.545: rantai tab tujuan lewat POST (tak sampai NavGuard) dinilai di onPageStarted juga.
        if (view != null && url != null && url.startsWith("http") && tabHijack.destChainStartedHeld(
                System.identityHashCode(view), url, AdBlock.enabled && AdBlock.navGuard,
                android.os.SystemClock.elapsedRealtime(),
                AdBlock::hostOf, AdBlock::sameSite, AdBlock::isAllowed,
                AdBlock::isTrustedLoginNav, AdBlock::isShare, AdBlock::isLinkThrower,
            )
        ) {
            view.stopLoading()
            AdBlock.noteNav(url, false, false, false, TabHijack.CHAIN_LABEL, incognito = host.curTab().incognito)
            AdBlock.blockedOnPage.incrementAndGet()
            host.held(url)
            if (view.canGoBack()) { host.keepPopupOnReset(); view.goBack() }
            return
        }
        // v0.36.598 (tahan susulan lewat POST): form POST susulan sesudah TAHAN tidak sampai ke NavGuard,
        // dinilai di sini sekelas 525; pageHost asal dibaca dari pageUrl sebelum ditimpa muatan ini.
        if (view != null && url != null && url.startsWith("http") && susulan.startedHeld(
                System.identityHashCode(view), url, AdBlock.hostOf(host.pageUrl), AdBlock.enabled && AdBlock.navGuard,
                AdBlock::hostOf, AdBlock::sameSite, AdBlock::isAllowed,
                AdBlock::isTrustedNav, AdBlock::isShare, AdBlock::isLinkThrower,
            )
        ) {
            view.stopLoading()
            AdBlock.noteNav(url, false, false, false, TahanSusulan.LABEL, incognito = host.curTab().incognito)
            AdBlock.blockedOnPage.incrementAndGet()
            host.held(url) // spanduk Buka seperti TAHAN
            if (view.canGoBack()) { host.keepPopupOnReset(); view.goBack() } // pulihkan halaman asal yang baru saja ditinggalkan POST
            return
        }
        // v0.36.621 (M7 sisa): form POST ke host iklan dikenal juga tidak sampai NavGuard, jadi BLOK
        // tidak dinilai sama sekali dan percobaan berikutnya lolos tanpa pengawasan. Alamat yang
        // belum dinilai jalur lain dinilai shouldBlock di sini, persis BLOK GET di NavGuard, dan
        // pengawasan susulan dipasang. Yang sudah dinilai (GET lolos/Buka/ketik/pulihkan) tidak disentuh.
        if (view != null && url != null && url.startsWith("http") &&
            !susulan.sudahDinilai(System.identityHashCode(view), url) &&
            AdBlock.shouldBlock(url, AdBlock.hostOf(host.pageUrl))
        ) {
            view.stopLoading()
            AdBlock.noteNav(url, false, false, false, "BLOK", incognito = host.curTab().incognito)
            AdBlock.blockedOnPage.incrementAndGet()
            if (AdBlock.enabled && AdBlock.navGuard) susulan.noteTahan(System.identityHashCode(view), AdBlock.hostOf(host.pageUrl))
            host.held(url)
            if (view.canGoBack()) { host.keepPopupOnReset(); view.goBack() }
            return
        }
        // v0.36.618 (M7): form POST ke pola redirector tidak pernah sampai NavGuard, jadi pola
        // tidak dinilai sama sekali. Alamat yang belum dinilai jalur lain (bukan GET yang lolos,
        // bukan Buka/alamat diketik/pulihkan tab yang ditandai assessed) dinilai pola di sini,
        // dan pengawasan susulan dipasang untuk percobaan berikutnya.
        if (view != null && url != null && url.startsWith("http") &&
            !susulan.sudahDinilai(System.identityHashCode(view), url) &&
            NavGuard.shapeHeld(url, AdBlock.hostOf(host.pageUrl), AdBlock.enabled && AdBlock.navGuard)
        ) {
            view.stopLoading()
            AdBlock.noteNav(url, false, false, false, AdShape.NAV_LABEL, incognito = host.curTab().incognito)
            AdBlock.blockedOnPage.incrementAndGet()
            susulan.noteTahan(System.identityHashCode(view), AdBlock.hostOf(host.pageUrl))
            host.held(url)
            if (view.canGoBack()) { host.keepPopupOnReset(); view.goBack() }
            return
        }
        host.stopPickAd() // v0.36.62: halaman baru: pemilih iklan batal
        view?.let { AdBlock.installFrames(it) } // pengaturan bisa berubah dari tab lain: segarkan untuk halaman berikutnya
        view?.let { v ->
            Privacy.install(v) // v0.36.82
            Incognito.cookies(host.curTab().incognito).setAcceptThirdPartyCookies(v, Privacy.accept3p(AdBlock.hostOf(url.orEmpty())))
            host.applyAutoplay(v, url) // v0.36.158
            verticalGate.pageStarted(UrlSuggest.isVerticalFeed(url), !MediaPolicy.requiresGesture(AdBlock.hostOf(url.orEmpty()), url)) // v0.36.241
        }
        hideAds(view, url)
        applyNight(view)
        if (view === host.web) spaCapReset.seed(host.curTab(), url) // v0.36.578 (M5): dokumen baru, catatan rute SPA mulai dari sini
        if (url?.startsWith("http") == true) view?.evaluateJavascript(InlineFile.HOOK_JS, null) // v0.36.132: catat Blob buatan halaman (tombol Export/Download)
        AdBlock.blockedOnPage.set(0)
        if (view === host.web) host.capturePageMoved(url) // v0.36.400: pending capture origin lain batal saat halaman baru mulai
        host.resetPopup() // v0.36.80: halaman baru: spanduk popup lama dan daftar diamnya tidak berlaku
        host.resetTranslator() // halaman baru: terjemahan halaman sebelumnya tidak berlaku
        NetLog.off = host.curTab().incognito
        NetLog.clear() // v0.36.29: log jaringan per halaman
        host.pageUrl = url.orEmpty()
        if (host.pageUrl.isNotEmpty()) host.curTab().url = host.pageUrl
        // v0.36.39: zoom tersimpan situs ini dipasang sebelum halaman digambar (100 kalau belum pernah diatur)
        view?.let { v ->
            val z = BrowserStore.zoomFor(ctx, PageHost.of(host.pageUrl))
            if (v.settings.textZoom != z) v.settings.textZoom = z
        }
        // temuan halaman sebelumnya sudah basi (link bertanda tangan, bukan video halaman ini)
        BrowserStore.hits.clear()
        collector.resetDisguised()
        BrowserStore.fbTracks.clear()
        BrowserStore.dismissed.clear()
        host.refresh()
        host.showUrl(url)
    }

    /** Halaman satu-layar (SPA) berganti alamat tanpa onPageStarted; TeraBox begitu saat membuka share. */
    fun historyUpdated(view: WebView?, url: String?, isReload: Boolean) {
        // v0.36.239: masuk/keluar rute feed vertikal itu navigasi SPA tanpa onPageStarted; kebijakan autoplay
        // harus ikut alamat baru di sini, kalau tidak pelonggaran reel tidak pernah terpasang dari feed.
        view?.let { host.applyAutoplay(it, url) }
        // v0.36.241: tapi membalik setelan di tengah dokumen terbukti tidak mempan (reel diam sesudah 2-3 video,
        // muat ulang menyembuhkan). Masuk rute vertikal dari dokumen ketat = muat segar sekali supaya setelan
        // longgar terpasang sebelum dokumen dimuat; geser antar-reel tidak memicu (lihat [VerticalEntry]).
        if (view === host.web && url != null) {
            val vertical = UrlSuggest.isVerticalFeed(url)
            val needsFresh = vertical && MediaPolicy.requiresGesture(AdBlock.hostOf(url), null) // FB/IG saja; YouTube longgar semua rute
            if (verticalGate.history(vertical, needsFresh) && !isReload && !host.onStart && !host.homeOver &&
                !host.isFinishing && !host.isDestroyed && url.startsWith("http")
            ) {
                val now = android.os.SystemClock.elapsedRealtime()
                if (verticalFresh.allow(host.curTab(), url, now)) {
                    host.curTab().url = url // alamat SPA belum tentu ada di tab; freshLoad memuat dari alamat tab
                    host.restoreBack = host.effectiveBack(host.curTab()) // jangan timpa riwayat Kembali dengan restoreBack basi
                    host.freshLoad(host.web)
                }
            }
        }
        // v0.36.578 (M5): rute SPA baru tanpa onPageStarted: cap pindai kosmetik yang sudah habis
        // ditambah jatahnya, kalau tidak runtuh slot/sapuan mati untuk rute ini. Muat ulang tidak
        // perlu (dokumen baru, cap segar) dan tab latar tidak disentuh.
        if (view === host.web && !isReload &&
            spaCapReset.allow(host.curTab(), url, host.pageUrl, android.os.SystemClock.elapsedRealtime())
        ) {
            AdBlock.spaCapReset(host.web)
        }
        if (view === host.web) host.capturePageMoved(url) // v0.36.400: navigasi SPA pindah origin membatalkan pending capture
        if (view === host.web) host.armFbHome(host.web) // v0.36.240: pintu SPA/Kembali ke beranda; rute lain membatalkan watchdog
        host.updateGrabBanner(url)
        host.updateNav()
    }

    fun finished(view: WebView?, url: String?) {
        if (view === host.web) { host.restoreDone = true; host.armFbHome(host.web) } // v0.36.98/v0.36.240
        if (view === host.web && url?.startsWith("http") == true) host.curTab().popupBornAt = 0L // v0.36.437: halaman pertama selesai = tab popup sudah jadi tab beneran
        hideAds(view, url) // cadangan kalau pemasangan lebih awal kena dokumen lama
        applyNight(view)
        if (url?.startsWith("http") == true) view?.evaluateJavascript(InlineFile.HOOK_JS, null) // v0.36.132: cadangan kalau onPageStarted kena dokumen lama
        (view?.parent as? SwipeRefreshLayout)?.isRefreshing = false
        if (host.wipeHistory && view === host.web) {
            host.wipeHistory = false
            view?.clearHistory()
        }
        host.updateNav()
        if (!url.isNullOrEmpty() && url.startsWith("http")) {
            if (!host.curTab().incognito && !ErrorPageHtml.isErrorTitle(view?.title)) { // penyamaran dan halaman galat custom (v0.36.390): tidak dicatat
                SniffHeaders.setLastPage(ctx, url)
                BrowserStore.record(ctx, url, view?.title)
            }
            host.curTab().apply {
                this.url = url
                view?.title?.takeIf { it.isNotEmpty() }?.let { title = it }
            }
            host.persistTabs()
        }
        if (host.sniffOn) collector.scanDom(null)
    }
}
