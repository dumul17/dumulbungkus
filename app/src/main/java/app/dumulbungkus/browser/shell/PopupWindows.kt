package app.dumulbungkus.browser.shell

import android.graphics.Bitmap
import android.os.Message
import android.os.SystemClock
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import app.dumulbungkus.R
import app.dumulbungkus.adblock.AdBlock
import app.dumulbungkus.browser.catatBrowser
import app.dumulbungkus.browser.page.AppLink
import app.dumulbungkus.browser.page.AppLinkGate
import app.dumulbungkus.browser.page.NavGuard
import app.dumulbungkus.browser.sniff.PopupAuth
import app.dumulbungkus.browser.tab.Incognito
import app.dumulbungkus.browser.tools.AdShape
import app.dumulbungkus.browser.tools.KonteksBasi
import app.dumulbungkus.browser.tools.PopupBurst
import app.dumulbungkus.browser.tools.PopupTrail
import app.dumulbungkus.browser.tools.PopupVerdict
import app.dumulbungkus.browser.tools.PopupWrap
import app.dumulbungkus.browser.tools.TabHijack
import app.dumulbungkus.browser.tools.TahanSusulan
import app.dumulbungkus.browser.tools.TapTarget

/**
 * v0.36.274: window.open / target=_blank dari halaman: WebView sementara menangkap alamatnya, lalu diputuskan jadi tab atau
 * diblokir ([PopupVerdict]). Dipindah apa adanya dari [BrowserActivity]; spanduk dan tab tetap milik Activity.
 */
internal class PopupWindows(private val activity: AppCompatActivity, private val page: Page, private val tabHijack: TabHijack, private val susulan: TahanSusulan) {

    interface Page {
        val incognito: Boolean
        val pageHost: String
        /** v0.36.574 (BV1): generasi sesi penyamaran kini; naik tiap wipe, ditangkap saat popup lahir. */
        val incognitoGen: Int
        /** v0.36.566: [incognito] pembuka ikut disimpan, spanduk Buka tidak boleh membuka popup penyamaran di tab biasa.
         * v0.36.574: [gen] generasi sesi saat popup lahir; sesi sudah berakhir = tidak diingat. */
        fun rememberBlocked(url: String, incognito: Boolean, gen: Int)
        fun showBlocked(url: String, incognito: Boolean, gen: Int)
        /** v0.36.521: [openerKey] = identitas WebView pembuka, supaya jejak pembuka hanya ditempel kalau tab aktif masih pembukanya.
         * v0.36.566: [incognito] pembuka, bukan tab aktif saat alamat popup akhirnya tiba.
         * v0.36.574: [gen] generasi sesi saat popup lahir; sesi sudah berakhir = tidak dibuka. */
        fun openTab(url: String, openerKey: Int, incognito: Boolean, gen: Int)
    }

    /** v0.36.440: satu ketukan satu tab; jendela popup beruntun dari halaman pembuka yang sama. */
    private val burst = PopupBurst()

    /** v0.36.447: pasangan popup dari situs pembuka yang sama = bukti kelebihan; situs bertanda mendapat window-open-defuser dari dokumen berikutnya. */
    private val trail = PopupTrail()

    private fun popupOk(u: String, openerHost: String): Boolean = PopupAuth.allows(AdBlock.hostOf(u), openerHost) { a, b -> AdBlock.sameSite(a, b) }

    fun create(view: WebView?, isUserGesture: Boolean, resultMsg: Message?): Boolean {
        // popup tanpa ketukan user ditolak; yang lain: WebView sementara hanya untuk menangkap alamatnya, lalu jadi tab baru
        val msg = resultMsg ?: return false
        val transport = msg.obj as? WebView.WebViewTransport ?: return false
        if (!isUserGesture) {
            // v0.36.88: dicatat ke Diagnosa (dulu ditolak diam-diam)
            // v0.36.631: percobaan popup tanpa ketukan memasang pengawasan susulan di tab pembuka,
            // sekelas popup iklan/skrip; location= tanpa gestur berikutnya tidak lolos begitu saja.
            val openerHost0 = AdBlock.hostOf(view?.url.orEmpty()).ifEmpty { page.pageHost }
            if (view != null && AdBlock.enabled && AdBlock.navGuard && !AdBlock.isAllowed(openerHost0)) {
                susulan.noteTahan(System.identityHashCode(view), openerHost0)
            }
            AdBlock.noteNav("(window.open tanpa ketukan)", false, false, false, "POPUP-TOLAK", incognito = page.incognito)
            return false
        }
        // v0.36.44: yang diketuk user tepat sebelum popup muncul: tautan sungguhan (href http) atau bukan
        val hit = view?.hitTestResult
        val onLink = hit != null && TapTarget.onHttpLink(hit.type, hit.extra)
        // v0.36.599: ketukan tautan aplikasi sendiri (tg:/intent:) bukti user memilih keluar; fallback-nya dinilai di bawah
        val hitExtra = view?.let { AppLink.anchorHref(it, hit) } // r2: href asli, juga untuk gambar bertautan
        val onAppLink = hit != null && TapTarget.onAppLink(hit.type, hitExtra)
        val openerKey = System.identityHashCode(view) // v0.36.440: pembuka yang sama = halaman yang sama, walau tab aktif sudah berpindah
        // v0.36.447: host dan mode penyamaran pembuka ditangkap SEKARANG; di take() page.pageHost mengikuti tab aktif dan bisa sudah bergeser
        val openerHost = page.pageHost
        val openerIncognito = page.incognito
        val openerGen = page.incognitoGen // v0.36.574 (BV1): sesi penyamaran pembuka; wipe sebelum alamat tiba = popup dibuang
        val tmp = WebView(activity.applicationContext)
        tmp.settings.saveFormData = false // v0.36.397
        // popup dari tab penyamaran: WebView sementara ini memuat alamat popup (dan menerima cookie-nya), jadi harus di profil
        // penyamaran juga; kalau profilnya tidak bisa dipasang, popup ditolak daripada dimuat di profil biasa
        if (openerIncognito && !Incognito.attachTmp(tmp)) { // v0.36.661: tercatat, ikut dibuang wipe sesi ini
            // v0.36.635: popup ditolak sebelum lahir juga bukti percobaan popunder (kembar popup kosong)
            if (AdBlock.enabled && AdBlock.navGuard && !AdBlock.isAllowed(openerHost)) susulan.noteTahan(openerKey, openerHost)
            tmp.destroy()
            return false
        }
        // v0.36.526 (balapan catatan): pengawasan tab pembuka dipasang SEMENTARA sekarang, sinkron di dalam
        // window.open. Dulu catatan baru dibuat di take() yang async menunggu WebView sementara menangkap alamat,
        // jadi form POST popunder di tab pembuka bisa mulai duluan dan lolos penilaian onPageStarted 525 tanpa
        // catatan apa pun (lapangan sesudah 525: mendarat lagi di gply711, daftar navigasi berhenti di POPUP-TAB).
        val diawasi = AdBlock.enabled && AdBlock.navGuard && !AdBlock.isAllowed(openerHost)
        fun tetapkanSusulan() {
            susulan.confirmPopup(openerKey)
            if (diawasi) susulan.pastikan(openerKey, openerHost) // v0.36.635 r2: popup ganda tidak menghapus pengawasan
        }
        if (diawasi) {
            tabHijack.beginPopup(openerKey, openerHost)
            susulan.beginPopup(openerKey, openerHost) // v0.36.635: susulan sejak awal, bukan sesudah popup kosong 5 detik
        }
        var done = false
        // v0.36.103: WebView sementara ini juga bisa kehilangan proses render; tanpa penanganan sistem mematikan proses app
        var gone = false
        fun killTmp() {
            if (gone) return
            gone = true
            Incognito.forgetTmp(tmp) // v0.36.661: sudah dibuang di sini, wipe tidak perlu menunggu
            runCatching { tmp.stopLoading() }
            runCatching { tmp.destroy() }
        }
        // v0.36.661: sesi penyamaran berakhir selagi popup ditunggu = popup dibuang lewat sini (done
        // ditandai, jadi handler popup-kosong tidak mencatat/mengonfirmasi pengawasan sesudah wipe)
        if (openerIncognito) Incognito.onWipeTmp(tmp) { done = true; killTmp() }
        fun take(u: String?) {
            if (done || u.isNullOrEmpty() || !u.startsWith("http", ignoreCase = true)) return
            done = true
            // v0.36.574 (BV1): sesi penyamaran pembuka sudah berakhir selagi alamat ditunggu: buang diam-diam,
            // jangan diingat, jangan dispandukkan, jangan dibuka sebagai tab penyamaran sesi baru
            if (!KonteksBasi.sesiSegar(openerIncognito, openerGen, page.incognitoGen)) {
                tabHijack.cancelPopup(openerKey)
                susulan.cancelPopup(openerKey)
                android.os.Handler(android.os.Looper.getMainLooper()).post { killTmp() }
                return
            }
            // v0.36.435: perantara satu situs (`situs/pop?url=<tujuan>`): tujuan di query dinilai dengan mesin yang sama; tautan sungguhan tidak dibongkar
            val wrapped = PopupWrap.targets(u, onLink, openerHost.isNotEmpty() && AdBlock.sameSite(AdBlock.hostOf(u), openerHost))
            val ad = AdBlock.shouldBlock(u, openerHost) || wrapped.any { AdBlock.shouldBlock(it, openerHost) } // popup ke host iklan: dibuang, tidak jadi tab
            // popup dari skrip (ketukan bukan pada tautan) ke situs lain: hampir selalu iklan; masuk pintu masuk login dan situs sendiri tetap boleh
            // v0.36.618: onLink generik tidak cukup (sebokep -> kykay POPUP-TAB): anchor yang diketuk
            // harus se-situs dengan tujuan popup; anchor satu situs + window.open lintas situs = skrip.
            val genuine = hit != null && TapTarget.genuineLink(hit.type, hitExtra, u, AdBlock::hostOf, AdBlock::sameSite)
            val verdict = PopupVerdict.of(ad, AdBlock.enabled, genuine, { AdBlock.isAllowed(openerHost) }, { popupOk(u, openerHost) && wrapped.all { popupOk(it, openerHost) } }, { AdBlock.spamSite(openerHost) }) // v0.36.658 anchor overlay situs spam
            // v0.36.445: bentuk redirector `/4/<hex32>` beda situs (araplhn.org/4/<hex>?refer=...) ditahan jadi spanduk Buka walau ketukannya di tautan
            // (vonis TAB); dinilai sesudah vonis iklan, SEBELUM burst, dan menang atas SCRIPT supaya Diagnosa mengukur polanya
            val shapeHeld = !ad && (NavGuard.shapeHeld(u, openerHost, AdBlock.enabled) || wrapped.any { NavGuard.shapeHeld(it, openerHost, AdBlock.enabled) })
            // v0.36.440: popup susulan dari satu ketukan (tombol download sfile dst.) ditahan jadi spanduk Buka; hanya vonis TAB, hanya saat adblock
            // nyala dan situs tidak diizinkan, jadi saklar dan izin per situs tetap mematikannya
            // v0.36.445: popup yang sudah ditahan pola tidak boleh memanggil burst.admit, supaya slot satu-ketukan tidak termakan popup iklan
            val burstHeld = !shapeHeld && verdict == PopupVerdict.TAB && AdBlock.enabled && !AdBlock.isAllowed(openerHost) &&
                !burst.admit(openerKey, SystemClock.elapsedRealtime())
            val scripted = verdict == PopupVerdict.SCRIPT || burstHeld || shapeHeld
            // v0.36.447: bukti kelebihan popup -> situs pembuka ditandai (window-open-defuser dari dokumen berikutnya). Gerbang: adblock nyala, situs
            // tidak diizinkan, bukan penyamaran; di luar gerbang kunci kosong, jadi pelacak hanya melupakan peristiwa sebelumnya
            val wodSite = if (AdBlock.enabled && !openerIncognito && !AdBlock.isAllowed(openerHost)) AdBlock.wodSite(openerHost) else ""
            // v0.36.658 r2: tahanan khusus anchor asli di situs bertanda bukan bukti spam baru;
            // kalau dihitung buruk, tanda memperpanjang dirinya tiap tautan keluar diketuk.
            val wodMark = trail.note(wodSite, ad || (verdict == PopupVerdict.SCRIPT && !genuine) || shapeHeld, burstHeld, wodSite.isNotEmpty() && AdBlock.wodMarked(wodSite), SystemClock.elapsedRealtime())
            val wodFresh = wodMark && AdBlock.markWod(activity, wodSite)
            AdBlock.noteNav(u, true, false, onLink, (if (shapeHeld) AdShape.POPUP_LABEL else if (burstHeld) PopupBurst.LABEL else verdict.label) + (if (wodFresh) "+WOD-TANDA" else ""), incognito = openerIncognito) // v0.36.88
            // v0.36.447: skrip awal-dokumen hanya berlaku dokumen berikutnya; pasang ulang di tab pembuka SEKARANG supaya muat ulang pertama sudah bersenjata
            if (wodFresh && view != null) activity.runOnUiThread { AdBlock.installFrames(view) }
            if (ad || scripted) {
                catatBrowser(if (scripted) "popup_ditahan" else "popup_iklan_diblokir", u, openerIncognito)
                // v0.36.618 (M7): popup iklan/skrip/pola/susulan pertama memasang pengawasan susulan
                // di tab pembuka; navigasi lintas situs tanpa gestur berikutnya ikut ditahan.
                tetapkanSusulan() // v0.36.635: sementara jadi tetap
                AdBlock.blockedOnPage.incrementAndGet()
                if (scripted) page.rememberBlocked(u, openerIncognito, openerGen)
                activity.runOnUiThread {
                    if (scripted) {
                        page.showBlocked(u, openerIncognito, openerGen) // v0.36.80: spanduk dengan tombol Buka, bukan toast
                    } else {
                        BrowserToast.makeText(activity, activity.getString(R.string.br_browser_popup_blocked_ad), Toast.LENGTH_SHORT).show()
                    }
                }
            }
            // v0.36.520 (bajak tab asal): popup TAB yang benar-benar jadi tab memulai pengawasan tab pembuka ([TabHijack]);
            // hanya saat adblock+navGuard nyala dan situs pembuka tidak diizinkan, sekelas gerbang vonis lain di sini.
            // v0.36.526: catatannya sudah dipasang sementara di create(); di sini dikonfirmasi jadi tetap, atau
            // dibatalkan (pengawasan popup sebelumnya kembali) kalau vonisnya bukan tab.
            if (!ad && !scripted && AdBlock.enabled && AdBlock.navGuard && !AdBlock.isAllowed(openerHost)) {
                tabHijack.confirmPopup(openerKey) // v0.36.523: tanpa jam, pengawasan tidak kedaluwarsa
                susulan.cancelPopup(openerKey) // v0.36.635: popup sah jadi tab, susulan sementara batal (bajak tetap)
            } else {
                tabHijack.cancelPopup(openerKey)
                if (!ad && !scripted) susulan.cancelPopup(openerKey)
            }
            // v0.36.89: lewat Handler utama. tmp.post() tidak pernah jalan: WebView sementara tidak menempel di layar,
            // jadi runnable-nya menunggu "attach" yang tidak datang dan tab link tidak pernah dibuka
            android.os.Handler(android.os.Looper.getMainLooper()).post {
                killTmp()
                if (!ad && !scripted && !activity.isFinishing && !activity.isDestroyed) page.openTab(u, openerKey, openerIncognito, openerGen)
            }
        }
        tmp.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(v: WebView?, request: WebResourceRequest?): Boolean {
                val u = request?.url?.toString()
                // v0.36.365: tautan target=_blank ke Telegram ([create] sudah memastikan ada ketukan);
                // v0.36.602: magnet target=_blank hanya kalau ketukannya memang di anchor magnet itu;
                // v0.36.614: Telegram sama ketatnya ([AppLink.sameAnchor]): window.open('tg://...') dari
                // ketukan bukan-tautan atau anchor lain adalah popunder skrip, bukan pilihan user, dan
                // fallback-nya tidak jadi tab langsung (spanduk Buka, seperti popup skrip biasa).
                // v0.36.671 (batch refactor 8): keputusan buka/tolak skrip satu pintu AppLinkGate POPUP
                val gerbang = AppLinkGate.decide(AppLinkGate.Pintu.POPUP, u, true, hit?.type, hitExtra)
                val app = when (gerbang) {
                    is AppLinkGate.Hasil.Buka -> gerbang.target
                    is AppLinkGate.Hasil.TolakSkrip -> gerbang.target
                    AppLinkGate.Hasil.Bukan -> null
                }
                if (app == null) {
                    take(u)
                } else if (!done) {
                    done = true
                    // v0.36.574 (BV1): sesi penyamaran sudah berakhir: app link sesi lama tidak dibuka
                    if (!KonteksBasi.sesiSegar(openerIncognito, openerGen, page.incognitoGen)) {
                        tabHijack.cancelPopup(openerKey)
                        susulan.cancelPopup(openerKey)
                        android.os.Handler(android.os.Looper.getMainLooper()).post { killTmp() }
                        return true
                    }
                    if (gerbang is AppLinkGate.Hasil.TolakSkrip) {
                        tabHijack.cancelPopup(openerKey) // popup skrip bukan tab, catatan sementara batal
                        // v0.36.621 (M7 sisa): popup app-link skrip memasang pengawasan susulan di tab
                        // pembuka, sekelas popup iklan/skrip take(); percobaan berikutnya jangan lolos.
                        tetapkanSusulan()
                        val back = app.fallback
                        val backAd = back != null && AdBlock.shouldBlock(back, openerHost)
                        AdBlock.noteNav(back ?: app.url, true, false, onLink, "POPUP-SKRIP", incognito = openerIncognito)
                        AdBlock.blockedOnPage.incrementAndGet()
                        if (back != null && !backAd) {
                            catatBrowser("popup_ditahan", back, openerIncognito)
                            page.rememberBlocked(back, openerIncognito, openerGen)
                            page.showBlocked(back, openerIncognito, openerGen)
                        }
                        android.os.Handler(android.os.Looper.getMainLooper()).post { killTmp() }
                        return true
                    }
                    val opened = AppLink.open(activity, app)
                    AdBlock.noteNav(app.url, true, false, onLink, if (app.torrent) (if (opened) "TORRENT" else "TORRENT-GAGAL") else if (opened) "APP" else "APP-GAGAL", incognito = openerIncognito)
                    android.os.Handler(android.os.Looper.getMainLooper()).post {
                        killTmp()
                        if (opened || activity.isFinishing || activity.isDestroyed) {
                            tabHijack.cancelPopup(openerKey) // v0.36.526: popup app link bukan tab, catatan sementara batal
                            susulan.cancelPopup(openerKey) // v0.36.635: app sah terbuka, susulan sementara batal
                        } else {
                            val back = app.fallback
                            // v0.36.599: fallback https dinilai persis popup https biasa (iklan/pola/skrip), bukan
                            // langsung jadi tab; v0.36.614: ketukan sungguhan hanya anchor aplikasi yang sama ini
                            // (sudah dibuktikan di atas), bukan onLink/onAppLink generik dari anchor lain, dan
                            // vonis TAB-nya lewat burst + pengawasan tab pembuka sama seperti take().
                            val backAd = back != null && AdBlock.shouldBlock(back, openerHost)
                            val backShape = back != null && !backAd && NavGuard.shapeHeld(back, openerHost, AdBlock.enabled)
                            val backVerdict = if (back == null) null else PopupVerdict.of(
                                backAd, AdBlock.enabled, true,
                                { AdBlock.isAllowed(openerHost) }, { popupOk(back, openerHost) }, { AdBlock.spamSite(openerHost) },
                            )
                            val burstHeld = back != null && !backAd && !backShape && backVerdict == PopupVerdict.TAB &&
                                AdBlock.enabled && !AdBlock.isAllowed(openerHost) &&
                                !burst.admit(openerKey, SystemClock.elapsedRealtime())
                            if (back != null && !backAd && !backShape && !burstHeld && backVerdict != PopupVerdict.SCRIPT) {
                                // fallback benar jadi tab: pengawasan tab pembuka dikonfirmasi, bukan dibatalkan
                                if (AdBlock.enabled && AdBlock.navGuard && !AdBlock.isAllowed(openerHost)) {
                                    tabHijack.confirmPopup(openerKey)
                                } else {
                                    tabHijack.cancelPopup(openerKey)
                                }
                                susulan.cancelPopup(openerKey) // v0.36.635: fallback sah jadi tab
                                page.openTab(back, openerKey, openerIncognito, openerGen)
                            } else if (back != null && !backAd) {
                                tabHijack.cancelPopup(openerKey)
                                // v0.36.621 (M7 sisa): fallback popup yang ditahan pola/burst/skrip juga
                                // memasang pengawasan susulan, sekelas take().
                                tetapkanSusulan()
                                val label = if (backShape) AdShape.POPUP_LABEL else if (burstHeld) PopupBurst.LABEL else PopupVerdict.SCRIPT.label
                                AdBlock.noteNav(back, true, false, onLink, label, incognito = openerIncognito)
                                AdBlock.blockedOnPage.incrementAndGet()
                                catatBrowser("popup_ditahan", back, openerIncognito)
                                page.rememberBlocked(back, openerIncognito, openerGen)
                                page.showBlocked(back, openerIncognito, openerGen)
                            } else {
                                tabHijack.cancelPopup(openerKey)
                                // v0.36.621 (M7 sisa): fallback ke host iklan dikenal (BLOK) memasang
                                // pengawasan; tanpa fallback app tidak ada tidak memasang apa pun.
                                if (backAd) tetapkanSusulan() else susulan.cancelPopup(openerKey) // v0.36.635: tanpa fallback = anchor sah, app tidak ada
                                val missing = if (app.torrent) R.string.br_browser_torrent_missing else R.string.br_browser_telegram_missing
                                BrowserToast.makeText(activity, activity.getString(missing), Toast.LENGTH_SHORT).show()
                            }
                        }
                    }
                }
                return true
            }

            override fun onPageStarted(v: WebView?, url: String?, favicon: Bitmap?) = take(url)

            override fun onRenderProcessGone(v: WebView?, detail: RenderProcessGoneDetail?): Boolean {
                done = true
                tabHijack.cancelPopup(openerKey) // v0.36.526: popup mati sebelum jadi tab, catatan sementara batal
                tetapkanSusulan() // v0.36.635: kembar popup kosong, susulan tetap
                killTmp()
                return true
            }
        }
        transport.webView = tmp
        msg.sendToTarget()
        // v0.36.88: jendela sementara yang tidak pernah dapat alamat dicatat lalu dibuang (dulu menggantung di memori)
        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
            if (!done) {
                done = true
                tabHijack.cancelPopup(openerKey) // v0.36.526: popup tanpa alamat bukan tab, catatan sementara batal
                // v0.36.631: popup kosong juga bukti percobaan popunder; v0.36.635 susulannya sudah
                // terpasang sementara sejak create(), di sini dikonfirmasi jadi tetap.
                tetapkanSusulan()
                AdBlock.noteNav("(popup tanpa alamat)", true, false, onLink, "POPUP-KOSONG", incognito = openerIncognito)
                killTmp()
            }
        }, 5_000)
        return true
    }
}
