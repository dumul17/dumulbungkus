package app.dumulbungkus.browser.page

import android.os.SystemClock
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.widget.Toast
import app.dumulbungkus.R
import app.dumulbungkus.browser.shell.BrowserToast
import app.dumulbungkus.adblock.AdBlock
import app.dumulbungkus.adblock.Privacy
import app.dumulbungkus.browser.tools.AdShape
import app.dumulbungkus.browser.tools.Debounce
import app.dumulbungkus.browser.tools.HostWatch
import app.dumulbungkus.browser.tools.NavVerdict
import app.dumulbungkus.browser.tools.NetLog
import app.dumulbungkus.browser.tools.PopupBorn
import app.dumulbungkus.browser.tools.TabHijack
import app.dumulbungkus.browser.tools.TahanSusulan
import app.dumulbungkus.browser.tools.TapTarget

/**
 * v0.36.283: keputusan navigasi halaman utama ([WebViewClient.shouldOverrideUrlLoading]) dipindah dari [BrowserActivity.Client];
 * isinya tidak berubah. `true` = navigasi ditolak/ditahan di sini. Yang ditahan dititipkan ke [Host.held] (spanduk Buka).
 */
internal class NavGuard(private val host: Host, private val tabHijack: TabHijack, private val susulan: TahanSusulan) {
    interface Host {
        val pageHost: String

        /** v0.36.567: tab aktif penyamaran; alamatnya disensor di catatan Diagnosa ([AdBlock.noteNav]). */
        val incognito: Boolean

        /** Navigasi ke [url] ditahan ([AdBlock.shouldHoldNav]): simpan sebagai popup terakhir dan tampilkan spanduk Buka. */
        fun held(url: String)

        /** v0.36.437 (popup B): navigasi utama [view] ke host iklan ([url]) kena BLOK; tab popup yang baru lahir ditutup sendiri ([PopupBorn]). */
        fun adHopBlocked(view: WebView?, url: String, isRedirect: Boolean, hasGesture: Boolean)

        /** v0.36.437: bukti tab [view] sudah jadi tab beneran ([PopupBorn.settledBy]): penanda popup baru-lahir dicabut. */
        fun popupSettled(view: WebView?)

        /**
         * v0.36.521: bajakan tab asal [view] ke [url] ditahan ([TabHijack]): pindahkan jejak pembuka ke tab tujuan popup lalu
         * tutup tab asal. true = penutupan dijadwalkan (spanduk Buka tidak ditampilkan); false = pagar penutupan tidak lolos,
         * pemanggil jatuh ke spanduk Buka seperti 520.
         */
        fun hijackHeld(view: WebView?, url: String): Boolean
    }

    private var lastRescue: String? = null
    private var lastRescueAt = 0L

    fun shouldOverride(view: WebView?, request: WebResourceRequest?): Boolean {
        val epoch = HostWatch.epoch
        // skema selain http(s) (intent:, market:, dll.) tidak dibuka: situs tidak boleh melempar user keluar ke app lain
        // v0.36.365: kecuali link Telegram yang diketuk user ([AppLink]); v0.36.602: magnet yang diketuk di anchor-nya
        // sendiri dilempar ke app torrent. v0.36.614: Telegram sama ketatnya: gestur saja tidak cukup, spam klik
        // video (pola TAHAN) lalu skrip location='tg://...' bukan pilihan user, jadi tanpa bukti anchor yang sama
        // tg:// ditolak seperti skema lain.
        if (!isWebScheme(request?.url?.scheme)) {
            val raw = request?.url?.toString().orEmpty()
            val gesture = request?.hasGesture() == true
            val hit = view?.hitTestResult
            val anchorHref = if (gesture && view != null) AppLink.anchorHref(view, hit) else null // v0.36.621: juga untuk bukti ketukan skema sah (mailto/tel) di bawah
            // v0.36.671 (batch refactor 8): keputusan buka/tolak satu pintu AppLinkGate NAVIGASI;
            // anchor harus aplikasi yang sama persis: anchor A tidak memberi izin skrip melempar B
            val app = (AppLinkGate.decide(
                AppLinkGate.Pintu.NAVIGASI, raw, gesture && view != null, hit?.type, anchorHref,
            ) as? AppLinkGate.Hasil.Buka)?.target
            var label = "SKEMA-TOLAK" // v0.36.88: dicatat ke Diagnosa (dulu ditolak diam-diam)
            if (view != null && app != null) {
                if (AppLink.open(view.context, app)) {
                    label = if (app.torrent) "TORRENT" else "APP"
                } else {
                    label = if (app.torrent) "TORRENT-GAGAL" else "APP-GAGAL"
                    val back = app.fallback
                    // v0.36.599: fallback https dinilai persis navigasi https biasa (TAHAN/pola/bajak/rantai/susulan)
                    // sebelum dimuat; dulu cukup lolos daftar host, jadi jalan tikus sesudah TAHAN.
                    if (back != null && !AdBlock.shouldBlock(back, host.pageHost) &&
                        !fallbackHeld(view, back, gesture, request?.isRedirect == true, raw)) {
                        tabHijack.markAssessed(System.identityHashCode(view), back); susulan.markAssessed(System.identityHashCode(view), back) // v0.36.525/598: muat internal, bukan bajakan tak tercatat
                        view.loadUrl(back)
                    } else if (back == null || AdBlock.shouldBlock(back, host.pageHost)) {
                        // v0.36.621 (M7 sisa): fallback ke host iklan dikenal (BLOK) memasang pengawasan
                        if (back != null && AdBlock.shouldBlock(back, host.pageHost) && AdBlock.enabled && AdBlock.navGuard && !AdBlock.isAllowed(host.pageHost)) {
                            susulan.noteTahan(System.identityHashCode(view), host.pageHost)
                        }
                        val missing = if (app.torrent) R.string.br_browser_torrent_missing else R.string.br_browser_telegram_missing
                        BrowserToast.makeText(view.context, view.context.getString(missing), Toast.LENGTH_SHORT).show()
                    }
                }
            }
            // v0.36.369: FB mengalihkan halaman utama ke intent://native_post/... (app FB): ditolak di atas membuat tab kosong
            // (Halaman: null). Muat padanan web-nya, sekali per alamat dalam [RESCUE_GAP_MS] supaya tidak berputar.
            if (view != null && app == null && request?.isForMainFrame == true) {
                val web = AppLink.webFor(raw)
                val now = SystemClock.elapsedRealtime()
                // v0.36.599: penyelamatan intent:// dinilai vonis yang sama; rotasi browser_fallback_url tidak lagi
                // mengalahkan pengawasan susulan 598. Yang ditahan tidak dicatat sebagai rescue (spanduk Buka urusannya).
                if (web != null && !(web == lastRescue && now - lastRescueAt < RESCUE_GAP_MS) && !AdBlock.shouldBlock(web, host.pageHost) &&
                    !fallbackHeld(view, web, gesture, request.isRedirect, raw)) {
                    lastRescue = web
                    lastRescueAt = now
                    AdBlock.noteNav(raw, gesture, request.isRedirect, false, "SKEMA-WEB", incognito = host.incognito)
                    tabHijack.markAssessed(System.identityHashCode(view), web); susulan.markAssessed(System.identityHashCode(view), web) // v0.36.525/598: muat internal penyelamatan FB
                    view.loadUrl(web)
                    return true
                }
            }
            // v0.36.621 (M7 sisa): SKEMA-TOLAK memasang pengawasan susulan, sekelas TAHAN/BLOK/pola:
            // percobaan skema skrip pertama jangan jadi pembuka lolosnya navigasi tanpa gestur
            // berikutnya. Ketukan anchor skema yang sama persis tidak memasang apa pun; r2: teks
            // mailto/tel datang sebagai EMAIL/PHONE_TYPE dengan extra tanpa skema
            // ([TapTarget.schemeTap]). App yang benar-benar terbuka (APP/TORRENT) juga tidak.
            if (view != null && label == "SKEMA-TOLAK" && AdBlock.enabled && AdBlock.navGuard && !AdBlock.isAllowed(host.pageHost) &&
                !(gesture && hit != null && ((TapTarget.isAnchor(hit.type) && anchorHref == raw) ||
                    TapTarget.schemeTap(hit.type, hit.extra, raw)))) {
                susulan.noteTahan(System.identityHashCode(view), host.pageHost)
            }
            AdBlock.noteNav(raw, gesture, request?.isRedirect == true, false, label, incognito = host.incognito)
            return true
        }
        // v0.36.17: halaman melempar ke host iklan (redirect, popunder): ditahan. Alamat dari kolom alamat (loadUrl) tidak lewat sini
        if (request != null && request.isForMainFrame) {
            val u = request.url.toString()
            // v0.36.437: dinilai SEBELUM BLOK: ketukan user atau navigasi non-lompatan-server mencabut penanda popup (tab sudah milik user)
            if (PopupBorn.settledBy(request.isRedirect, request.hasGesture())) host.popupSettled(view)
            // v0.36.670 (batch refactor 7): urutan vonis satu pintu NavVerdict GET_AKTIF
            // (BLOK, TAHAN, pola, bajak, rantai, susulan); cek malas tepat sekali, efek di bawah.
            var onLink = false
            val hasil = NavVerdict.decide(
                NavVerdict.Urutan.GET_AKTIF,
                blok = { AdBlock.shouldBlock(u, host.pageHost) },
                tahan = {
                    // v0.36.618: tautan sungguhan hanya untuk tujuan se-situs dengan anchor yang diketuk
                    // ([TapTarget.genuineLink], href asli gambar bertautan); anchor A + skrip location B
                    // lintas situs dinilai bukan-tautan, sekelas popup sebokep -> kykay.
                    val hit = view?.hitTestResult
                    val anchorHref = if (view != null) AppLink.anchorHref(view, hit) else null
                    onLink = hit != null && TapTarget.genuineLink(hit.type, anchorHref, u, AdBlock::hostOf, AdBlock::sameSite)
                    AdBlock.shouldHoldNav(u, host.pageHost, onLink, request.hasGesture(), request.isRedirect)
                },
                // v0.36.445: bentuk redirector `/4/<hex32>` beda situs ditahan apa pun gestur/tautannya (tanpa lompatan server)
                pola = { !request.isRedirect && shapeHeld(u, host.pageHost, AdBlock.enabled && AdBlock.navGuard) },
                // v0.36.520 (bajak tab asal): tab yang membuka popup TAB lalu navigasi lintas situs tanpa gestur
                // (termasuk lompatan server) ditahan. v0.36.524: pagar tepercaya sempit login saja.
                bajak = {
                    view != null && tabHijack.held(
                        System.identityHashCode(view), u, request.hasGesture(), AdBlock.enabled && AdBlock.navGuard,
                        AdBlock::hostOf, AdBlock::sameSite, AdBlock::isAllowed,
                        AdBlock::isTrustedLoginNav, AdBlock::isShare,
                    )
                },
                // v0.36.545: rantai pendaratan tab tujuan popup, sesudah bajak tab asal.
                rantai = {
                    view != null && tabHijack.destChainHeld(
                        System.identityHashCode(view), u, request.hasGesture(), request.isRedirect,
                        AdBlock.enabled && AdBlock.navGuard, SystemClock.elapsedRealtime(),
                        AdBlock::hostOf, AdBlock::sameSite, AdBlock::isAllowed,
                        AdBlock::isTrustedLoginNav, AdBlock::isShare, AdBlock::isLinkThrower,
                    )
                },
                // v0.36.598 (tahan susulan sesudah TAHAN): lintas situs tanpa gestur dari tab yang baru kena
                // TAHAN ditahan termasuk lompatan server; pagar tepercaya isTrustedNav (ikut NEVER).
                susulan = {
                    view != null && susulan.held(
                        System.identityHashCode(view), u, request.hasGesture(), host.pageHost,
                        AdBlock.enabled && AdBlock.navGuard,
                        AdBlock::hostOf, AdBlock::sameSite, AdBlock::isAllowed,
                        AdBlock::isTrustedNav, AdBlock::isShare, AdBlock::isLinkThrower,
                    )
                },
                // v0.36.523: gestur bukan lompatan server yang tidak ditahan TAHAN/pola = user mengambil
                // alih tab pembuka lagi, pengawasan popup lama mati sebelum bajak dinilai.
                sebelumBajak = {
                    if (view != null && request.hasGesture() && !request.isRedirect) {
                        tabHijack.userTookOver(System.identityHashCode(view))
                    }
                },
            )
            val ditahan = hasil != NavVerdict.Hasil.LOLOS
            if (hasil == NavVerdict.Hasil.BLOK) {
                // v0.36.618 (M7): BLOK pertama juga memasang pengawasan susulan, bukan hanya TAHAN
                if (view != null && AdBlock.enabled && AdBlock.navGuard) susulan.noteTahan(System.identityHashCode(view), host.pageHost)
                AdBlock.noteNav(u, request.hasGesture(), request.isRedirect, false, "BLOK", incognito = host.incognito)
                AdBlock.blockedOnPage.incrementAndGet()
                host.adHopBlocked(view, u, request.isRedirect, request.hasGesture()) // v0.36.437 (popup B)
                return true
            }
            // v0.36.598/618: TAHAN/pola memasang pengawasan susulan untuk percobaan berikutnya
            if ((hasil == NavVerdict.Hasil.TAHAN || hasil == NavVerdict.Hasil.POLA) && view != null) {
                susulan.noteTahan(System.identityHashCode(view), host.pageHost)
            }
            // v0.36.598: ketukan tautan sungguhan yang tidak ditahan = user mengambil alih tab, pengawasan
            // susulan mati. Gestur bukan tautan (spam klik video) tidak membatalkan: itu pemicu TAHAN-nya.
            if (view != null && request.hasGesture() && onLink && !request.isRedirect && !ditahan) {
                susulan.userTookOver(System.identityHashCode(view))
            }
            // v0.36.444 (debounce): perantara pelacak dilompati; sesudah BLOK dan TAHAN, sebelum buang-pelacak (yang me-loadUrl perantara)
            if (!ditahan && debounce(view, request, u, onLink)) return true
            // v0.36.82: buang parameter pelacak (utm_*, fbclid, ...) dari tautan sebelum dimuat; bukan untuk situs yang diizinkan
            // v0.36.445: hanya yang tidak ditahan; dulu strip me-loadUrl alamat bersih dan melewati vonis tahan (utm_* di alamat pola lolos persis di sini)
            if (!ditahan && request.method == "GET" && !AdBlock.isAllowed(AdBlock.hostOf(u))) {
                val clean = Privacy.strip(u)
                if (clean != null) {
                    if (view != null) { tabHijack.markAssessed(System.identityHashCode(view), clean); susulan.markAssessed(System.identityHashCode(view), clean) } // v0.36.525/598: alamat bersih muat internal
                    view?.loadUrl(clean)
                    return true
                }
            }
            AdBlock.noteNav(u, request.hasGesture(), request.isRedirect, onLink, hasil.label, incognito = host.incognito)
            // v0.36.525: yang diloloskan di sini ditandai, onPageStarted-nya tidak dinilai ulang; yang ditahan tidak
            // ditandai, jadi alamat yang sama lewat POST (tak tercatat) sesudahnya tetap ditahan di PageEvents
            if (!ditahan && view != null) {
                tabHijack.markAssessed(System.identityHashCode(view), u)
                tabHijack.markChainAssessed(System.identityHashCode(view), u) // v0.36.545: hop rantai lolos tidak dihitung ulang di onPageStarted
                susulan.markAssessed(System.identityHashCode(view), u) // v0.36.598: hop susulan lolos tidak dinilai ulang di onPageStarted
            }
            // v0.36.425: tujuan ketukan sungguhan (ada gestur, bukan lompatan server, tidak ditahan) dicatat sebagai bukti sah host; hanya diamati
            if (!ditahan && request.hasGesture() && !request.isRedirect && !NetLog.off) HostWatch.noteTap(AdBlock.hostOf(u), epoch)
            if (ditahan) {
                AdBlock.blockedOnPage.incrementAndGet()
                // v0.36.521: bajakan tab asal yang tab tujuannya masih ada ditutup tab asalnya (jejaknya pindah dulu), tanpa
                // spanduk Buka; pagar penutupan tidak lolos = spanduk seperti 520
                if (!(hasil == NavVerdict.Hasil.BAJAK && host.hijackHeld(view, u))) {
                    // v0.36.47: tanpa toast (tiap ketukan di video memunculkannya); yang ditahan tetap bisa dibuka dari Menu > Adblock
                    // v0.36.80: plus spanduk Buka (hilang sendiri; X mendiamkan host itu di halaman ini)
                    host.held(u)
                }
                return true
            }
        }
        return false
    }

    /**
     * v0.36.599: alamat https hasil fallback `intent://` ([AppLink]) dinilai dengan vonis navigasi halaman utama
     * yang sama persis seperti alamat itu datang langsung: TAHAN (gestur bukan-tautan), pola redirector, bajak tab
     * asal, rantai tab tujuan, lalu susulan sesudah TAHAN. Urutan dan reset ambil-alih meniru blok http(s) di atas.
     * Ketukan tautan aplikasi sendiri ([TapTarget.onAppLink]) dihitung tautan sungguhan, jadi link Telegram yang
     * diketuk user dan app-nya tidak ada tetap memuat fallback-nya. Tujuan tepercaya/share/diizinkan/satu situs
     * lolos lewat pagar masing-masing vonis. true = ditahan (spanduk Buka sudah ditampilkan, atau tab asal ditutup
     * jalur bajak); pemanggil tidak boleh memuatnya dan tidak boleh menandainya sudah dinilai.
     */
    private fun fallbackHeld(view: WebView, url: String, gesture: Boolean, redirect: Boolean, raw: String): Boolean {
        val hit = view.hitTestResult
        // v0.36.602: bukti anchor aplikasi hanya berlaku untuk intent yang sama; anchor magnet/telegram A
        // tidak memberi izin fallback intent B yang dilempar skrip sesudah ketukan yang sama.
        val href = AppLink.anchorHref(view, hit)
        val appAnchor = hit != null && TapTarget.onAppLink(hit.type, href)
        val appLinkOk = appAnchor &&
            (href == raw || AppLink.parse(href)?.url == AppLink.parse(raw)?.url || AppLink.webFor(href) == url)
        // gambar bertautan aplikasi: extra-nya alamat gambar (http), jangan sampai itu dihitung tautan http
        val onLink = if (appAnchor) appLinkOk else hit != null && TapTarget.genuineLink(hit.type, href, url, AdBlock::hostOf, AdBlock::sameSite)
        // v0.36.670 (batch refactor 7): urutan sama GET aktif tanpa BLOK lewat NavVerdict FALLBACK
        val hasil = NavVerdict.decide(
            NavVerdict.Urutan.FALLBACK,
            tahan = { AdBlock.shouldHoldNav(url, host.pageHost, onLink, gesture, redirect) },
            pola = { !redirect && shapeHeld(url, host.pageHost, AdBlock.enabled && AdBlock.navGuard) },
            bajak = {
                tabHijack.held(
                    System.identityHashCode(view), url, gesture, AdBlock.enabled && AdBlock.navGuard,
                    AdBlock::hostOf, AdBlock::sameSite, AdBlock::isAllowed,
                    AdBlock::isTrustedLoginNav, AdBlock::isShare,
                )
            },
            rantai = {
                tabHijack.destChainHeld(
                    System.identityHashCode(view), url, gesture, redirect,
                    AdBlock.enabled && AdBlock.navGuard, SystemClock.elapsedRealtime(),
                    AdBlock::hostOf, AdBlock::sameSite, AdBlock::isAllowed,
                    AdBlock::isTrustedLoginNav, AdBlock::isShare, AdBlock::isLinkThrower,
                )
            },
            susulan = {
                susulan.held(
                    System.identityHashCode(view), url, gesture, host.pageHost,
                    AdBlock.enabled && AdBlock.navGuard,
                    AdBlock::hostOf, AdBlock::sameSite, AdBlock::isAllowed,
                    AdBlock::isTrustedNav, AdBlock::isShare, AdBlock::isLinkThrower,
                )
            },
            sebelumBajak = {
                if (gesture && !redirect) tabHijack.userTookOver(System.identityHashCode(view))
            },
        )
        if (hasil == NavVerdict.Hasil.TAHAN || hasil == NavVerdict.Hasil.POLA) {
            susulan.noteTahan(System.identityHashCode(view), host.pageHost)
        }
        if (hasil == NavVerdict.Hasil.LOLOS) {
            if (gesture && onLink && !redirect) susulan.userTookOver(System.identityHashCode(view))
            return false
        }
        AdBlock.noteNav(url, gesture, redirect, onLink, hasil.label, incognito = host.incognito)
        AdBlock.blockedOnPage.incrementAndGet()
        if (!(hasil == NavVerdict.Hasil.BAJAK && host.hijackHeld(view, url))) host.held(url)
        return true
    }

    /**
     * v0.36.444 (debounce): ketukan pada tautan ke perantara pelacak ([Debounce.candidate]) memuat tujuannya langsung. Semua pagar konteks
     * di sini: saklar buang-parameter-pelacak ([Privacy.stripParams], satu keluarga anti-pelacakan) dan adblock nyala, situs asal dan
     * perantara tidak diizinkan, ketukan sungguhan pada tautan (GET, bukan lompatan server), tujuan beda situs dari perantara, perantara
     * bukan link share ekstraktor. Tujuan kena vonis iklan: tidak ada yang dimuat (perantara juga tidak), dicatat BLOK. Tujuan dimuat lewat
     * `loadUrl` (tidak kembali ke sini, jadi satu lapis saja) sesudah [Privacy.strip]; perantara tidak masuk riwayat. `true` = sudah ditangani.
     */
    private fun debounce(view: WebView?, request: WebResourceRequest, u: String, onLink: Boolean): Boolean {
        if (view == null || !Privacy.stripParams || !AdBlock.enabled) return false
        if (request.method != "GET" || !request.hasGesture() || request.isRedirect || !onLink) return false
        val mid = AdBlock.hostOf(u)
        if (AdBlock.isAllowed(host.pageHost) || AdBlock.isAllowed(mid) || AdBlock.isShare(u)) return false
        val dest = Debounce.candidate(u) ?: return false
        val destHost = AdBlock.hostOf(dest)
        if (destHost.isEmpty() || AdBlock.sameSite(destHost, mid)) return false
        if (AdBlock.shouldBlock(dest, host.pageHost)) {
            AdBlock.noteNav(dest, true, false, onLink, "BLOK", incognito = host.incognito)
            AdBlock.blockedOnPage.incrementAndGet()
            return true
        }
        // v0.36.445: tujuan berbentuk redirector ditahan (spanduk Buka), bukan dimuat: perantara FB/DDG yang membungkus smartlink bukan jalan tikus
        if (shapeHeld(dest, host.pageHost, AdBlock.enabled && AdBlock.navGuard)) {
            AdBlock.noteNav(dest, true, false, onLink, AdShape.NAV_LABEL, incognito = host.incognito)
            AdBlock.blockedOnPage.incrementAndGet()
            host.held(dest)
            return true
        }
        AdBlock.noteNav(dest, true, false, onLink, "DEBOUNCE", incognito = host.incognito)
        val tujuan = Privacy.strip(dest) ?: dest
        tabHijack.markAssessed(System.identityHashCode(view), tujuan); susulan.markAssessed(System.identityHashCode(view), tujuan) // v0.36.525/598: tujuan debounce muat internal
        view.loadUrl(tujuan)
        return true
    }

    companion object {
        /**
         * v0.36.445: [url] ditahan karena bentuk redirector `/4/<hex32>` ([AdShape.held]) dengan bacaan [AdBlock]; [enabled] = saklar pemanggil
         * (popup: adblock; navigasi utama: adblock + navGuard). Juga dipakai [app.dumulbungkus.browser.shell.PopupWindows].
         */
        fun shapeHeld(url: String, pageHost: String, enabled: Boolean): Boolean = AdShape.held(
            url, pageHost, enabled, AdBlock::hostOf, AdBlock::sameSite, AdBlock::isAllowed, AdBlock::isNever, AdBlock::isTrustedNav,
        )

        /** v0.36.369: jeda minimal sebelum alamat pengganti yang sama dimuat lagi (anti-putar kalau FB mengalihkan lagi). */
        const val RESCUE_GAP_MS = 15_000L

        /** Hanya http(s) yang boleh dimuat; intent:, market:, dll. tidak (situs tidak boleh melempar user ke app lain). */
        fun isWebScheme(scheme: String?): Boolean {
            val s = scheme?.lowercase()
            return s == "http" || s == "https"
        }
    }
}
