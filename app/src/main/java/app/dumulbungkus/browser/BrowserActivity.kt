package app.dumulbungkus.browser

import android.annotation.SuppressLint
import android.content.res.ColorStateList
import android.content.MutableContextWrapper
import android.content.Intent
import android.net.Uri
import android.graphics.Bitmap
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceError
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.Toast
import app.dumulbungkus.browser.shell.BrowserToast
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.widget.TextView
import app.dumulbungkus.R
import app.dumulbungkus.adblock.AdBlock
import app.dumulbungkus.adblock.AdRules
import app.dumulbungkus.adblock.Privacy
import app.dumulbungkus.core.HttpClients
import app.dumulbungkus.core.UrlHost
import app.dumulbungkus.browser.ads.AdPicker
import app.dumulbungkus.browser.ads.AdServiceWorker
import app.dumulbungkus.browser.ads.AdblockSheet
import app.dumulbungkus.browser.ads.PrivacySheet
import app.dumulbungkus.browser.page.AppLink
import app.dumulbungkus.browser.page.AppLinkGate
import app.dumulbungkus.browser.page.AutoUnmute
import app.dumulbungkus.core.ExternalEntry
import app.dumulbungkus.browser.page.CaptureScript
import app.dumulbungkus.browser.page.DocProbe
import app.dumulbungkus.browser.page.FbHomeWatch
import app.dumulbungkus.browser.page.FrameRef
import app.dumulbungkus.browser.page.FullscreenVideo
import app.dumulbungkus.browser.page.HeldWebs
import app.dumulbungkus.browser.page.MediaHold
import app.dumulbungkus.browser.page.MediaPolicy
import app.dumulbungkus.browser.page.NavGuard
import app.dumulbungkus.browser.page.PageActions
import app.dumulbungkus.browser.page.PageAutoplay
import app.dumulbungkus.browser.page.PageChrome
import app.dumulbungkus.browser.page.PageEvents
import app.dumulbungkus.browser.page.PageModes
import app.dumulbungkus.browser.page.PageRecovery
import app.dumulbungkus.browser.page.PageTranslate
import app.dumulbungkus.browser.page.ParkedWeb
import app.dumulbungkus.browser.page.PullRefresh
import app.dumulbungkus.browser.page.RequestTap
import app.dumulbungkus.browser.page.WebFactory
import app.dumulbungkus.browser.shell.BottomBar
import app.dumulbungkus.browser.shell.BrowserBar
import app.dumulbungkus.browser.shell.BrowserContent
import app.dumulbungkus.browser.shell.BrowserDialogs
import app.dumulbungkus.browser.shell.BrowserMenu
import app.dumulbungkus.browser.shell.BrowserPanels
import app.dumulbungkus.browser.shell.AutofillPrompt
import app.dumulbungkus.browser.shell.CapturePrompt
import app.dumulbungkus.browser.shell.VaultUnlockDialog
import app.dumulbungkus.browser.shell.FindBar
import app.dumulbungkus.browser.shell.LinkActions
import app.dumulbungkus.browser.shell.LinkPanel
import app.dumulbungkus.browser.shell.PopupBar
import app.dumulbungkus.browser.shell.PopupWindows
import app.dumulbungkus.browser.shell.StartPage
import app.dumulbungkus.browser.shell.SuggestPanel
import app.dumulbungkus.browser.shell.UrlSuggest
import app.dumulbungkus.browser.shell.VerticalEntry
import app.dumulbungkus.browser.shell.ZoomPanel
import app.dumulbungkus.browser.sniff.DownloadBanner
import app.dumulbungkus.browser.sniff.FoundButton
import app.dumulbungkus.browser.sniff.GrabBanner
import app.dumulbungkus.browser.sniff.HitDownloads
import app.dumulbungkus.browser.sniff.HitListDialog
import app.dumulbungkus.browser.sniff.PageSaver
import app.dumulbungkus.browser.sniff.SaveFolder
import app.dumulbungkus.browser.sniff.SniffCollector
import app.dumulbungkus.browser.tab.BrowserStore
import app.dumulbungkus.browser.tab.Incognito
import app.dumulbungkus.browser.tab.IncognitoTabs
import app.dumulbungkus.browser.tab.SniffHit
import app.dumulbungkus.browser.tab.TabAgent
import app.dumulbungkus.browser.tab.TabContext
import app.dumulbungkus.browser.tab.TabOps
import app.dumulbungkus.browser.tab.TabPlan
import app.dumulbungkus.browser.tools.BackJump
import app.dumulbungkus.browser.tools.BackTrail
import app.dumulbungkus.browser.tools.KonteksBasi
import app.dumulbungkus.browser.tools.NavVerdict
import app.dumulbungkus.browser.tools.NetLog
import app.dumulbungkus.browser.tools.PageHost
import app.dumulbungkus.browser.tools.RequestHeaders
import app.dumulbungkus.browser.tools.TabHijack
import app.dumulbungkus.browser.tools.TahanSusulan
import app.dumulbungkus.core.ActivePalette
import app.dumulbungkus.download.DownloadHub
import app.dumulbungkus.storage.Prefs
import app.dumulbungkus.storage.SafPerms
import app.dumulbungkus.storage.TemaStore
import app.dumulbungkus.core.ActivityTargets
import app.dumulbungkus.vault.CaptureCandidate
import app.dumulbungkus.vault.CaptureKind
import app.dumulbungkus.vaultsession.VaultClip
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.util.concurrent.Executors

private typealias Hit = SniffHit

/**
 * v0.36.0: browser mini dengan pelacak sumber daya. Hanya satu halaman (tanpa tab, bookmark, atau riwayat sendiri), tugasnya satu:
 * mengintip request halaman, mencatat yang berupa video/audio ([MediaSniffer]), lalu menyerahkan pilihan user ke alur unduh biasa.
 *
 * v0.36.4: Unduh (spanduk atau panel Temuan, boleh banyak sekaligus) langsung masuk antrean [DownloadHub] ke folder simpan
 * ([Prefs.lastFolder], ditanya sekali kalau belum ada) dan jalan di [DownloadService]; browser tetap terbuka, kendalinya lewat
 * notifikasi dan tab Antrean. Header halaman (User-Agent, Referer, Cookie) dititipkan lewat [SniffHeaders] dan dipakai
 * [DirectExtractor]. v0.36.26: daftar Temuan memakai gambar mini + durasi ([HitThumbs], [HitListAdapter]), diambil hanya saat dialog dibuka.
 * v0.36.3: ukuran tiap temuan diukur di latar (daftar terbesar dulu, yang kecil disembunyikan) dan spanduk
 * "Unduh" muncul sendiri untuk temuan terbesar. v0.36.7: stream HLS (.m3u8) bisa diunduh: playlist master memunculkan dialog
 * pilih kualitas ([HitDownloads]), hasilnya satu file. DASH terdeteksi tapi belum bisa diunduh: ketukannya menyalin alamatnya.
 *
 * v0.36.11: tombol Maju, tarik-ke-bawah untuk muat ulang, lencana pengintai pindah ke dalam kolom alamat (tombol mengambang
 * dihapus), dan tombol Minimalkan dihapus (Kembali di halaman pertama tetap meminimalkan lewat [goBackOrLeave]).
 *
 * v0.36.12: bar (kolom alamat berbentuk pil, Kembali/Maju, Tab, Menu) pindah ke bawah ala Brave, tombol Tutup pindah ke menu,
 * dan menu punya jalan ke Antrean dan layar utama.
 *
 * v0.36.18: menu, daftar tab, serta Riwayat dan Bookmark disederhanakan ala Via ([BrowserPanels]): menu berupa kisi ikon,
 * tab berupa daftar satu baris dengan X, Riwayat dan Bookmark satu panel layar penuh dengan kolom Cari.
 *
 * Cookie WebView dipakai bersama dengan layar login TeraBox (satu penyimpanan per app), jadi login situs tetap ada antar sesi.
 */
class BrowserActivity : AppCompatActivity() {

    // v0.36.478: uiMode mengikuti palet aktif (mode paksa/kustom), bukan sistem; lihat TemaStore.konteksIkutPalet.
    override fun attachBaseContext(newBase: android.content.Context) {
        super.attachBaseContext(TemaStore.konteksIkutPalet(newBase))
    }

    private lateinit var web: WebView

    /** v0.36.281: WebView tab pembuka yang ditahan hidup (dipindah ke [HeldWebs]). */
    private val heldWebs = HeldWebs { applicationContext }

    /** v0.36.284: pabrik WebView (dipindah ke [WebFactory]); cubitan dicatat di [pinching]. */
    private val webFactory = WebFactory({ applicationContext }, object : WebFactory.Host {
        override fun pinch(on: Boolean) { pinching = on }
    })

    /** v0.36.285: pengelolaan tab (dipindah ke [TabOps]); WebView-nya tetap di sini lewat Host. */
    private val tabOps: TabOps = TabOps(this, object : TabOps.Host {
        override val web: WebView get() = this@BrowserActivity.web
        override fun curTab() = this@BrowserActivity.curTab()
        override fun freezeCurrent(keep: Boolean, hold: Boolean) = this@BrowserActivity.freezeCurrent(keep, hold)
        override fun openCurrent(url: String?) = this@BrowserActivity.openCurrent(url)
        override fun persistTabs() = this@BrowserActivity.persistTabs()
        override fun updateTabCount() = this@BrowserActivity.updateTabCount()
        override fun syncTab() = this@BrowserActivity.syncTab()
        override fun effectiveBack(t: BrowserStore.Tab) = this@BrowserActivity.effectiveBack(t)
        override fun go(input: String) = this@BrowserActivity.go(input)
        override fun openIncognito() = incognitoTabs.open()
        override fun exitIncognito() = incognitoTabs.confirmExit()

        // v0.36.523: tab ditutup = pengawasan bajak tab asalnya selesai; tab tujuan popup ditutup = warisannya dicabut
        override fun tabClosed(gone: BrowserStore.Tab, goneWeb: WebView?) {
            if (goneWeb != null) { tabHijack.forget(System.identityHashCode(goneWeb)); tahanSusulan.forget(System.identityHashCode(goneWeb)) }
            tabHijack.forgetParked(gone.key); tahanSusulan.forgetParked(gone.key) // v0.36.635
            tabHijack.destinationClosed(gone.key)
        }

        override fun incognitoWiped() = forgetIncognitoPopup()
    }, heldWebs)

    /** v0.36.293: pengawas restoreState, muat segar, dan muat ulang (dipindah ke [PageRecovery]). */
    private val recovery: PageRecovery<WebView> = PageRecovery(object : PageRecovery.Host<WebView> {
        override fun shown(w: WebView): Boolean = w === web
        override fun current(w: WebView): Boolean = w === web && !isFinishing && !isDestroyed
        override fun later(w: WebView, delayMs: Long, block: () -> Unit) { w.postDelayed({ block() }, delayMs) }
        override fun probeEmpty(w: WebView, act: (Boolean) -> Unit) { DocProbe.run(w) { act(it == "empty") } }
        override fun reload(w: WebView) {
            // v0.36.618 r2: muat ulang user/internal alamat sekarang sudah dinilai, pola POST tidak menilai ulang
            w.url?.let { tabHijack.markAssessed(System.identityHashCode(w), it); tahanSusulan.markAssessed(System.identityHashCode(w), it) }
            w.reload()
        }
        override fun tabUrl(): String = curTab().url
        override fun loadFresh(w: WebView, url: String, back: List<String>) {
            val t = curTab()
            t.base.clear()
            t.base.addAll(back)
            wipeHistory = true
            w.stopLoading()
            PageAutoplay.apply(w, url) // v0.36.158
            tahanSusulan.markAssessed(System.identityHashCode(w), url) // v0.36.618: muat segar internal, bukan POST pola
            w.loadUrl(url)
        }
        override fun armFbHome(w: WebView) { fbHome.arm(w) }
    })

    /** v0.36.240: token watchdog skeleton beranda FB, sendiri supaya tidak saling membatalkan pengawas pemulihan. */
    private val fbHome = FbHomeWatch<WebView>(object : FbHomeWatch.Host<WebView> {
        override fun covered() = onStart || homeOver
        override fun current(w: WebView) = w === web && !isFinishing && !isDestroyed
        override fun tab(): Any = curTab()
        override fun url(w: WebView): String? = w.url
        override fun later(w: WebView, delayMs: Long, block: () -> Unit) { w.postDelayed(block, delayMs) }
        override fun now() = android.os.SystemClock.elapsedRealtime()
        override fun probe(w: WebView, act: (String) -> Unit) = DocProbe.run(w, act)
        override fun loadFresh(w: WebView) {
            syncTab() // alamat SPA beranda belum tentu ada di tab; freshLoad memuat dari alamat tab
            recovery.back = effectiveBack(curTab()) // jangan timpa riwayat Kembali dengan daftar basi
            recovery.freshLoad(w)
        }
    })

    /** v0.36.241: gerbang masuk rute vertikal lewat SPA (lihat [VerticalEntry]); anti-loop muat segar per tab+alamat ada di [PageEvents]. */
    private val verticalGate = VerticalEntry.Gate()
    private lateinit var content: FrameLayout // wadah halaman: WebView di indeks 0, spanduk dan tombol di atasnya
    private lateinit var tabBtn: TextView
    private var bottomBar: BottomBar? = null // v0.36.99: tombol bar bawah yang bisa disesuaikan, di kiri kolom alamat (diisi saat bar dibuat)
    private fun webReady() = ::web.isInitialized
    private val barHost = object : BottomBar.Host {
        override fun defs(bookmarked: Boolean) = browserMenu.barDefs(bookmarked)
        override fun ready() = webReady()
        override fun canGoForward() = web.canGoForward()
        override fun pageUrl(): String? = web.url
        override fun alive() = !isFinishing && !isDestroyed
    }

    /** v0.36.15: halaman tab baru ([StartPage]); [onStart] = sedang tampil menutupi WebView (tab belum punya alamat). */
    private lateinit var start: StartPage
    private var onStart = false

    /** v0.36.144: izin ketuk AutoUnmute milik activity ini (lihat [TapPermit]); dipasang di onCreate, dilepas di onDestroy. */
    private val tapOk: () -> Boolean = {
        lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED) && !onStart && !homeOver
    }

    /** v0.36.400 (password manager, batch 5 capture): prompt simpan login; keadaan tab dibaca saat pesan tiba, bukan saat install. */
    private val vaultUnlock = VaultUnlockDialog(this)
    private val capturePrompt = CapturePrompt(this, vaultUnlock) {
        if (webReady() && tapOk() && !curTab().incognito) curTab().key else null
    }
    private val autofillPrompt = AutofillPrompt(this, vaultUnlock, object : AutofillPrompt.Host {
        override val web: WebView get() = this@BrowserActivity.web
        override val tabKey: Long get() = curTab().key
        override val incognito: Boolean get() = curTab().incognito
        override fun tapOk(): Boolean = this@BrowserActivity.tapOk()
    })
    private val captureHost: (WebView, String, CaptureCandidate) -> Unit = { view, origin, candidate ->
        // hanya WebView tab aktif yang sedang tampil: bukan titipan/parkir, bukan penyamaran, bukan tertutup Beranda
        if (webReady() && view === web && tapOk() && !curTab().incognito) {
            // v0.36.407: sinyal fokus/blur field login ke bar autofill; sisanya kandidat capture seperti semula
            when (candidate.kind) {
                CaptureKind.FOCUS -> autofillPrompt.onLoginFocus(origin)
                CaptureKind.BLUR -> autofillPrompt.onLoginBlur()
                else -> capturePrompt.offer(curTab().key, origin, candidate)
            }
        }
    }

    /** v0.36.39: panel Zoom halaman ([ZoomPanel]); zoom disimpan per situs di [BrowserStore.zoomFor]. */
    private lateinit var zoomPanel: ZoomPanel

    /** v0.36.129: dua jari (atau lebih) sedang di halaman: tarik-untuk-muat-ulang ditahan supaya cubit di paling atas tidak memuat ulang halaman. */
    private var pinching = false

    private fun zoomHost(): String = hostOf(web.url.orEmpty().ifEmpty { pageUrl })

    private fun setPageZoom(pct: Int) {
        web.settings.textZoom = pct
        if (!curTab().incognito) BrowserStore.setZoom(this, zoomHost(), pct) // penyamaran: zoom tidak dicatat per situs
    }

    private fun showZoom() {
        if (onStart || web.url.isNullOrEmpty()) {
            BrowserToast.makeText(this, this.getString(R.string.br_browser_no_page), Toast.LENGTH_SHORT).show()
            return
        }
        zoomPanel.show()
    }

    // v0.36.12: cari di halaman
    private var find: FindBar? = null

    // v0.36.12: video layar penuh dan upload file dari halaman
    private val fullscreen = FullscreenVideo(this) // v0.36.280: tampilan + callback layar penuh ada di sini
    private val pickFile: ActivityResultLauncher<Intent> = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        pageChrome.picked(res.resultCode, res.data)
    }

    /** v0.36.292: konsol, kemajuan, layar penuh, pilih file, dan jendela baru dari halaman (dipindah ke [PageChrome]). */
    private val pageChrome: PageChrome = PageChrome(object : PageChrome.Host {
        override val loadBar: ProgressBar get() = this@BrowserActivity.loadBar
        override fun showFullscreen(view: View?, callback: WebChromeClient.CustomViewCallback?) { fullscreen.show(view, callback) }
        override fun exitFullscreen() { fullscreen.exit() }
        override fun launchFilePicker(intent: Intent) { pickFile.launch(intent) }
        override fun createWindow(view: WebView?, isUserGesture: Boolean, resultMsg: android.os.Message?): Boolean =
            popupWindows.create(view, isUserGesture, resultMsg)
    })

    /** v0.36.294: pembungkus tarik-ke-bawah per WebView + pelepasannya (dipindah ke [PullRefresh]). */
    private val pull: PullRefresh = PullRefresh(this, object : PullRefresh.Host {
        override fun content(): FrameLayout = this@BrowserActivity.content
        override fun fullscreenActive(): Boolean = fullscreen.active
        override fun pinchActive(): Boolean = pinching
        override fun reload(w: WebView) { recovery.reload(w) }
    })

    /** Ditutup sungguhan lewat X: WebView dibuang. Selain itu WebView dititipkan di [ParkedWeb.view] saat activity hancur. */
    private var closing = false
    private lateinit var urlBox: EditText

    /** v0.36.79: daftar saran alamat di atas bar bawah, tampil selagi mengetik di kolom alamat ([SuggestPanel]). */
    private var suggest: SuggestPanel? = null
    private lateinit var loadBar: ProgressBar

    /**
     * v0.36.16: tombol mengambang pengintai media (ikon app + lencana jumlah temuan), menggantikan tombol "Temuan (n)".
     * [sniffOn] = cermin [BrowserStore.Tab.sniff] tab aktif, supaya aman dibaca dari utas WebView (shouldInterceptRequest).
     */
    private lateinit var foundButton: FoundButton // v0.36.273: tombol pengintai di kolom alamat

    @Volatile
    private var sniffOn = false

    // diubah dari thread WebView (shouldInterceptRequest) hanya lewat runOnUiThread; dibaca di thread utama
    // v0.36.6: dipegang [BrowserStore] supaya temuan ikut hidup saat browser diminimalkan
    private val hits = BrowserStore.hits
    private val fbTracks = BrowserStore.fbTracks // v0.36.25: trek DASH Facebook yang terlihat (ikut hidup saat diminimalkan)

    @Volatile
    private var pageUrl = ""
        set(value) {
            field = value
            pageHost = AdBlock.hostOf(value)
        }

    /** v0.36.17: host halaman yang sedang dibuka ([AdBlock.hostOf]), ikut berubah bersama [pageUrl]; dibaca adblock dari utas WebView. */
    @Volatile
    private var pageHost = ""


    /** Pekerjaan Cek link + masuk antrean: sengaja tidak ikut dibatalkan saat browser ditutup (unduhan sudah diminta user). */
    private val bg = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Aksi yang menunggu folder simpan dipilih (unduhan pertama, atau izin folder lama sudah hilang). */
    private var afterFolder: (() -> Unit)? = null
    // v0.36.629 r3: penanda eksplisit pemilih folder manual (menu) vs menunggu unduhan. next==null saja
    // bukan bukti proses mati, karena menu memang memanggil choosePickFolder(null). Penanda ikut
    // savedInstanceState supaya manual tetap manual walau activity dibuat ulang selagi pemilih terbuka;
    // null = tidak ada penanda (proses mati tanpa state tersimpan) -> perlakukan sebagai aksi hilang.
    private var folderPickManual: Boolean? = null
    private val pickFolder = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        val next = afterFolder
        val manual = folderPickManual
        afterFolder = null
        folderPickManual = null
        if (uri != null) {
            // v0.36.629: SafPerms (kuota izin persisten); gagal pun izin sementara cukup untuk sesi ini
            // tujuan unduhan yang berjalan/antre (mis. tab penyamaran, tanpa catatan sesi) tidak boleh ikut terlepas
            val keep = DownloadHub.keepUris()
            SafPerms.take(this, uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION, keep)
            Prefs.setLastFolder(this, uri.toString())
            BrowserToast.makeText(this, this.getString(R.string.br_browser_folder_toast, SaveFolder.name(this, uri)), Toast.LENGTH_SHORT).show()
            // v0.36.629: proses mati selagi pemilih terbuka = aksi lanjutan hilang; folder tersimpan,
            // user mengulang unduhannya (dulu diam, klik terasa hilang). Pilihan manual dari menu
            // memang tidak punya aksi lanjutan, jadi tidak boleh kena toast ini.
            if (next == null && manual != true) {
                BrowserToast.makeText(this, getString(R.string.picker_state_lost), Toast.LENGTH_LONG).show()
            } else {
                next?.invoke()
            }
        }
    }
    /** v0.36.270: unduhan dari halaman dan temuan ke antrean (dipindah ke [HitDownloads]). */
    private val downloads: HitDownloads = HitDownloads(this, bg, object : HitDownloads.Page {
        override val web: WebView get() = this@BrowserActivity.web
        override val pageUrl: String get() = this@BrowserActivity.pageUrl
        override val context: TabContext get() = tabContext()
        override fun nextSeq(): Int = collector.nextSeq()
        override fun takeAutoStart(): Boolean = collector.takeAutoStart()
        override fun headersFor(url: String, referer: String, halaman: String) = this@BrowserActivity.headersFor(url, referer, halaman)
        override fun pickFolder(then: () -> Unit) = choosePickFolder(then)
        override fun refresh() = this@BrowserActivity.refresh()
    })

    /** v0.36.248: jalur simpan berkas blob:/data: dari halaman (dipindah ke [InlineSaver]). */
    private val pageSaver = PageSaver(
        this, { web }, { onStart }, bg,
        pickFolder = { then -> choosePickFolder(then) },
        download = { downloads.start(it) },
        incognito = { curTab().incognito },
    )

    private val adPicker = AdPicker(this, { web }, { pageUrl }, { onStart }, { tabContext() })

    private val adblockSheet = AdblockSheet(this, object : AdblockSheet.Page {
        override val web: WebView get() = this@BrowserActivity.web
        override val pageUrl: String get() = this@BrowserActivity.pageUrl
        override val pageHost: String get() = this@BrowserActivity.pageHost
        override val onStart: Boolean get() = this@BrowserActivity.onStart
        override val incognito: Boolean get() = curTab().incognito
        override var lastBlockedPopup: String?
            get() = this@BrowserActivity.lastBlockedPopup
            set(value) { this@BrowserActivity.lastBlockedPopup = value }
        override val lastBlockedPopupIncognito: Boolean get() = this@BrowserActivity.lastBlockedPopupIncognito
        override fun startPickAd() = adPicker.start()
        // v0.36.574 (BV2): mode dari pasangan yang ditangkap sheet, bukan global yang bisa sudah bergeser
        override fun openBlocked(url: String, incognito: Boolean) = tabOps.newTab(url, fromLink = true, incognito = incognito)
        override fun info(msg: String) = adPicker.info(msg)
    })

    private val privacySheet = PrivacySheet(this, object : PrivacySheet.Page {
        override val web: WebView get() = this@BrowserActivity.web
        override val pageUrl: String get() = this@BrowserActivity.pageUrl
        override val onStart: Boolean get() = this@BrowserActivity.onStart
        override val incognito: Boolean get() = curTab().incognito
    })

    private val dismissed = BrowserStore.dismissed // temuan yang spanduknya sudah ditutup user (per halaman)

    /** v0.36.273: spanduk "Unduh" dan "Ambil file" (dipindah ke [DownloadBanner] dan [GrabBanner]). */
    private lateinit var downloadBanner: DownloadBanner
    private lateinit var grabBanner: GrabBanner

    /**
     * v0.36.80: spanduk "Popup diblokir" (tombol Buka + tutup) di dasar halaman, menggantikan toast yang tidak bisa diketuk.
     * Yang dibuka = [lastBlockedPopup]. Hilang sendiri setelah beberapa detik, saat halaman baru mulai, atau saat ditutup;
     * host yang spanduknya ditutup user tidak memunculkannya lagi di halaman itu ([PopupBar]) (menu Adblock tetap bisa).
     */
    private var popup: PopupBar? = null

    // pengukuran ukuran di latar (v0.36.3): dua utas cukup, permintaannya hanya Range 0-0
    private val probePool = Executors.newFixedThreadPool(2)

    /** v0.36.43: penerjemah halaman ([PageTranslate]); keadaannya per halaman, dibuang tiap halaman atau tab berganti. */
    private val translator = PageTranslate(this) { web }
    private val probeClient = HttpClients.of(HttpClients.Preset.PRIVATE_NET_PROBE) // v0.36.102: tidak menjangkau jaringan lokal

    /** v0.36.279: Mode malam, Hapus data, dan Terjemahkan dari menu (dipindah ke [PageModes]). */
    private val pageModes = PageModes(this, web = { web }, context = { tabContext() }, onStart = { onStart }, translator = translator, applyNight = { w, on -> webFactory.applyNight(w, on) })

    /** v0.36.278: Mode desktop dan Agen pengguna per tab (dipindah ke [TabAgent]). */
    private val tabAgent = TabAgent(this, web = { web }, curTab = { curTab() }, onStart = { onStart }, chromeUa = { webFactory.chromeUa() }, persistTabs = { persistTabs() })

    /** v0.36.276: bookmark, pintasan, dan lihat sumber halaman aktif (dipindah ke [PageActions]). */
    private val pageActions = PageActions(this, web = { web }, context = { tabContext() })

    /** v0.36.282: mode penyamaran di daftar tab (dipindah ke [IncognitoTabs]); tab dan penyimpanannya tetap di sini lewat Host. */
    private val incognitoTabs = IncognitoTabs(
        this,
        object : IncognitoTabs.Host {
            override fun curTab() = this@BrowserActivity.curTab()
            override fun newTab(url: String?, fromLink: Boolean, incognito: Boolean) {
                tabOps.newTab(url, fromLink, incognito)
            }
            override fun freezeCurrent(keep: Boolean) {
                this@BrowserActivity.freezeCurrent(keep)
            }
            override fun openCurrent(url: String?) {
                this@BrowserActivity.openCurrent(url)
            }
            override fun updateTabCount() {
                this@BrowserActivity.updateTabCount()
            }
            override fun persistTabs() {
                this@BrowserActivity.persistTabs()
            }
            override fun incognitoWiped(tokens: List<Long>) {
                for (token in tokens) { tabHijack.forgetParked(token); tahanSusulan.forgetParked(token) } // v0.36.635
                forgetIncognitoPopup()
            }
        },
        heldWebs,
    )

    /** v0.36.275: tahan lama di link atau gambar (dipindah ke [LinkPanel]). */
    private val linkPanel = LinkPanel(
        this,
        web = { web },
        context = { tabContext() },
        pageUrl = { pageUrl },
        grab = { m, ctx, asal -> grabBanner.open(m, ctx, asal) },
        openTab = { url, incog -> tabOps.newTab(url, fromLink = true, incognito = incog) },
        openIncognito = { incognitoTabs.open(it) },
        download = { url, ctx, asal -> downloads.link(url, frozen = ctx, frozenPageUrl = asal) },
    )

    /** v0.36.520 (bajak tab asal): satu penjaga dipakai bersama [PopupWindows] (mencatat popup TAB) dan [NavGuard] (menahan bajakan tab pembuka). */
    private val tabHijack = TabHijack()

    /** v0.36.598 (tahan susulan sesudah TAHAN): satu penjaga dipakai bersama [NavGuard] dan [PageEvents]. */
    private val tahanSusulan = TahanSusulan()

    init {
        // v0.36.635: WebView ditahan yang dibuang (eviksi MAX_HELD, render mati, wipe penyamaran)
        // memarkir pengawasan tab-nya; tab kembali dengan WebView baru memasangnya lagi.
        heldWebs.onDrop = { h ->
            tabHijack.park(System.identityHashCode(h.web), h.tab.key)
            tahanSusulan.park(System.identityHashCode(h.web), h.tab.key)
        }
    }

    /** v0.36.274: window.open / target=_blank dari halaman (dipindah ke [PopupWindows]). */
    private val popupWindows = PopupWindows(this, object : PopupWindows.Page {
        override val incognito: Boolean get() = curTab().incognito
        override val pageHost: String get() = this@BrowserActivity.pageHost
        override val incognitoGen: Int get() = this@BrowserActivity.incognitoGen
        override fun rememberBlocked(url: String, incognito: Boolean, gen: Int) { rememberBlockedPopup(url, incognito, gen) }
        override fun showBlocked(url: String, incognito: Boolean, gen: Int) {
            if (KonteksBasi.sesiSegar(incognito, gen, incognitoGen)) popup?.show(url, incognito)
        }
        override fun openTab(url: String, openerKey: Int, incognito: Boolean, gen: Int) = openPopupTab(url, openerKey, incognito, gen)
    }, tabHijack, tahanSusulan)

    /** v0.36.272: pencatatan, pemindaian, dan pengukuran temuan (dipindah ke [SniffCollector]); dideklarasikan sesudah [probePool] dan [probeClient]. */
    private val collector: SniffCollector = SniffCollector(this, probePool, probeClient, object : SniffCollector.Page {
        override val web: WebView get() = this@BrowserActivity.web
        override val pageUrl: String get() = this@BrowserActivity.pageUrl
        override val sniffOn: Boolean get() = this@BrowserActivity.sniffOn
        override fun headersFor(url: String, referer: String, halaman: String) = this@BrowserActivity.headersFor(url, referer, halaman)
        override fun refresh() = this@BrowserActivity.refresh()
        override fun stopPickAd() = adPicker.stop()
    })

    /** v0.36.283: jalur permintaan WebView (adblock + pengintai media), dipindah dari [Client]; dideklarasikan sesudah [collector]. */
    private val requestTap = RequestTap(object : RequestTap.Host {
        override val web: WebView get() = this@BrowserActivity.web
        override val pageUrl: String get() = this@BrowserActivity.pageUrl
        override val pageHost: String get() = this@BrowserActivity.pageHost
        override val sniffOn: Boolean get() = this@BrowserActivity.sniffOn
        override fun onUi(block: () -> Unit) = runOnUiThread { block() }
    }, collector)

    /** v0.36.283: keputusan navigasi halaman utama, dipindah dari [Client]. Popup yang ditahan: [lastBlockedPopup] + spanduk [popup]. */
    private val navGuard = NavGuard(object : NavGuard.Host {
        override val pageHost: String get() = this@BrowserActivity.pageHost
        override val incognito: Boolean get() = curTab().incognito
        override fun held(url: String) {
            catatBrowser("navigasi_ditahan", url, curTab().incognito)
            rememberBlockedPopup(url)
            popup?.show(url, curTab().incognito)
        }

        // v0.36.437 (popup B): hop pertama tab popup baru-lahir kena BLOK: tab kosongnya ditutup sendiri (keputusan di PopupBorn, eksekusi di TabOps)
        override fun adHopBlocked(view: WebView?, url: String, isRedirect: Boolean, hasGesture: Boolean) {
            catatBrowser("navigasi_iklan_diblokir", url, curTab().incognito)
            tabOps.closeBornPopup(view, isRedirect, hasGesture) {
                AdBlock.noteNav(url, hasGesture, isRedirect, false, "POPUP-TUTUP", incognito = curTab().incognito)
                BrowserToast.makeText(this@BrowserActivity, this@BrowserActivity.getString(R.string.br_browser_popup_blocked_ad), Toast.LENGTH_SHORT).show()
            }
        }

        override fun popupSettled(view: WebView?) {
            if (view === web) curTab().popupBornAt = 0L
        }

        // v0.36.521: bajakan ditahan: jejak pembuka pindah ke tab tujuan, tab asal ditutup (lihat [hijackHeld])
        override fun hijackHeld(view: WebView?, url: String): Boolean = this@BrowserActivity.hijackHeld(view, url)
    }, tabHijack, tahanSusulan)

    /** v0.36.286: sisa panggilan balik halaman (render mati, mulai, alamat SPA berganti, selesai), dipindah dari [Client]; dideklarasikan sesudah [collector]. */
    private val pageEvents = PageEvents(this, object : PageEvents.Host {
        override val web: WebView get() = this@BrowserActivity.web
        override val isFinishing: Boolean get() = this@BrowserActivity.isFinishing
        override val isDestroyed: Boolean get() = this@BrowserActivity.isDestroyed
        override val onStart: Boolean get() = this@BrowserActivity.onStart
        override val homeOver: Boolean get() = this@BrowserActivity.homeOver
        override val sniffOn: Boolean get() = this@BrowserActivity.sniffOn
        override var pageUrl: String
            get() = this@BrowserActivity.pageUrl
            set(value) { this@BrowserActivity.pageUrl = value }
        override var restoreDone: Boolean
            get() = recovery.done
            set(value) { recovery.done = value }
        override var restoreBack: List<String>
            get() = recovery.back
            set(value) { recovery.back = value }
        override var wipeHistory: Boolean
            get() = this@BrowserActivity.wipeHistory
            set(value) { this@BrowserActivity.wipeHistory = value }
        override fun curTab() = this@BrowserActivity.curTab()
        override fun effectiveBack(t: BrowserStore.Tab) = this@BrowserActivity.effectiveBack(t)
        override fun freezeCurrent(keep: Boolean) = this@BrowserActivity.freezeCurrent(keep)
        override fun openCurrent(url: String?) = this@BrowserActivity.openCurrent(url)
        override fun freshLoad(w: WebView) = recovery.freshLoad(w)
        override fun applyAutoplay(w: WebView, url: String?) = PageAutoplay.apply(w, url)
        override fun updateNav() = this@BrowserActivity.updateNav()
        override fun refresh() = this@BrowserActivity.refresh()
        override fun persistTabs() = this@BrowserActivity.persistTabs()
        override fun stopPickAd() = adPicker.stop()
        override fun resetPopup() { popup?.reset() }
        override fun keepPopupOnReset() { popup?.keepOnNextReset() } // v0.36.619 (M8)
        override fun resetTranslator() = translator.reset()
        override fun armFbHome(w: WebView) = fbHome.arm(w)
        override fun updateGrabBanner(url: String?) = grabBanner.update(url)
        override fun showUrl(url: String?) { if (!urlBox.hasFocus()) urlBox.setText(url) }
        override fun capturePageMoved(url: String?) {
            capturePrompt.pageMoved(curTab().key, url)
            autofillPrompt.pageMoved(url) // v0.36.405: pemilih autofill batal kalau halaman pindah origin
        }
        override fun hijackHeld(view: WebView?, url: String): Boolean = this@BrowserActivity.hijackHeld(view, url)
        override fun held(url: String) {
            catatBrowser("navigasi_ditahan", url, curTab().incognito)
            rememberBlockedPopup(url)
            popup?.show(url, curTab().incognito)
        }
    }, collector, verticalGate, tabHijack, tahanSusulan)

    /** v0.36.287: onPause/onResume/onTrimMemory/onDestroy (dipindah ke [BrowserLifecycle]); isi layar, simpanan, dan titipan [ParkedWeb] tetap di sini lewat Host. */
    private val life = BrowserLifecycle(object : BrowserLifecycle.Host {
        override val web: WebView get() = this@BrowserActivity.web
        override val webReady: Boolean get() = this@BrowserActivity.webReady()
        override val onStart: Boolean get() = this@BrowserActivity.onStart
        override val closing: Boolean get() = this@BrowserActivity.closing
        override val forwarded: Boolean get() = this@BrowserActivity.forwarded
        override val tapOk: () -> Boolean get() = this@BrowserActivity.tapOk
        override fun syncTab() = this@BrowserActivity.syncTab()
        override fun persistTabs() = this@BrowserActivity.persistTabs()
        override fun releaseScreen() {
            fullscreen.exit()
            pageChrome.cancelPick()
            probePool.shutdownNow()
            translator.shutdown()
            popup?.release()
            downloads.dismiss()
            capturePrompt.shutdown() // v0.36.401: sekalian matikan executor IO prompt capture
            autofillPrompt.shutdown() // v0.36.405: executor IO autofill ikut mati di jalur yang sama
        }
        override fun resetStore() {
            BrowserStore.reset()
            ParkedWeb.view = null // v0.36.226: dulu bagian BrowserStore.reset()
        }
        override fun clearParkedIf(w: WebView?) { if (ParkedWeb.view === w) ParkedWeb.view = null }
        override fun park(w: WebView) { ParkedWeb.view = w }
    }, collector, heldWebs, fbHome)

    /** v0.36.271: daftar Temuan dan gambar mininya (dipindah ke [HitListDialog]); dideklarasikan sesudah [probePool] dan [probeClient]. */
    private val hitList: HitListDialog = HitListDialog(
        this, probePool, probeClient,
        web = { web },
        headersFor = { url, referer, halaman -> headersFor(url, referer, halaman) },
        context = { tabContext() },
        enqueue = { hits, ctx -> downloads.enqueue(hits, frozen = ctx) },
        inQueue = { downloads.inQueue(it) },
    )

    /** v0.36.277: menu browser + daftar tombol menu/bar (dipindah ke [BrowserMenu]); aksi dan keadaan tetap di sini lewat Host. */
    private val browserMenu = BrowserMenu(this, object : BrowserMenu.Host {
        override val web: WebView get() = this@BrowserActivity.web
        override val translatorActive: Boolean get() = translator.active
        override val desktop: Boolean get() = curTab().desktop
        override val customUa: Boolean get() = curTab().ua != 0
        override val sniffOn: Boolean get() = this@BrowserActivity.sniffOn
        override val pageHost: String get() = this@BrowserActivity.pageHost
        override fun newTab() { tabOps.newTab() }
        override fun toggleTranslate() = pageModes.toggleTranslate()
        override fun showHistory() = this@BrowserActivity.showHistory()
        override fun showBookmarks() = this@BrowserActivity.showBookmarks()
        override fun toggleBookmark() = pageActions.toggleBookmark()
        override fun showSearchEngine() = this@BrowserActivity.showSearchEngine()
        override fun toggleNight() = pageModes.toggleNight()
        override fun showClearData() = pageModes.showClearData()
        override fun savePage() = pageSaver.save()
        override fun reloadPage() = recovery.reload(web)
        override fun openFind() { find?.open() }
        override fun showZoom() = this@BrowserActivity.showZoom()
        override fun showSource() = pageActions.showSource()
        override fun toggleDesktop() = tabAgent.toggleDesktop()
        override fun showUserAgent() = tabAgent.showUserAgent()
        override fun toggleSniff() = this@BrowserActivity.toggleSniff()
        override fun showAdblock() = adblockSheet.show()
        override fun showPrivacy() = privacySheet.show()
        override fun openVault() = startActivity(Intent().setClassName(this@BrowserActivity, ActivityTargets.VAULT))
        override fun addShortcut() = pageActions.addShortcut()
        override fun choosePickFolder() = this@BrowserActivity.choosePickFolder(null)
        override fun showSettings() = this@BrowserActivity.showSettings()
        override fun openQueue() = openHost(queue = true)
        override fun goHome() = this@BrowserActivity.goHome()
        override fun shareUrl() = this@BrowserActivity.shareUrl()
        override fun copyPageUrl() = this@BrowserActivity.copyPageUrl()
        override fun closeBrowser() = this@BrowserActivity.closeBrowser()
        override fun goBackOrLeave() = this@BrowserActivity.goBackOrLeave()
        override fun goForward() {
            if (!web.canGoForward()) return
            tabHijack.userTookOver(System.identityHashCode(web)); tahanSusulan.userTookOver(System.identityHashCode(web)) // v0.36.525/598: Maju = user mengambil alih tab, sekelas Kembali
            // v0.36.618 r2: tujuan Maju sudah dinilai user, pola POST tidak menahannya lagi di onPageStarted
            web.copyBackForwardList().let { l -> l.getItemAtIndex(l.currentIndex + 1)?.url?.let { tabHijack.markAssessed(System.identityHashCode(web), it); tahanSusulan.markAssessed(System.identityHashCode(web), it) } }
            PageAutoplay.forHistory(web, 1) // v0.36.169 (audit #10)
            web.goForward()
        }
        override fun applyAutoplayForHistory(delta: Int) = PageAutoplay.forHistory(web, delta)
        override fun rebuildBar() { bottomBar?.rebuild() }
    })

    /**
     * v0.36.621 r2: alamat tab yang dipulihkan restoreState ditandai sudah dinilai, sekelas pulihkan
     * tab loadUrl: tab host terdaftar yang sengaja dibuka user tidak kena BLOK/pola POST di
     * onPageStarted. Alamat persis dari daftar Kembali/Maju hasil restore, cadangan alamat tab;
     * redirect ke alamat lain tetap dinilai seperti biasa.
     */
    private fun markRestoredAssessed(w: WebView, fallback: String) {
        val url = w.copyBackForwardList().let { it.getItemAtIndex(it.currentIndex)?.url } ?: fallback
        if (url.startsWith("http")) {
            tabHijack.markAssessed(System.identityHashCode(w), url)
            tahanSusulan.markAssessed(System.identityHashCode(w), url)
        }
    }

    /** v0.36.291: keadaan dan operasi Activity yang dipakai [BrowserStartup]; WebView titipan hanya disentuh di sini. */
    private fun startupHost(): BrowserStartup.Host = object : BrowserStartup.Host {
        override var web: WebView
            get() = this@BrowserActivity.web
            set(value) { this@BrowserActivity.web = value }
        override var pageUrl: String
            get() = this@BrowserActivity.pageUrl
            set(value) { this@BrowserActivity.pageUrl = value }

        override fun takeParked(): WebView? {
            val w = ParkedWeb.view
            ParkedWeb.view = null
            return w
        }
        override fun curTab(): BrowserStore.Tab = this@BrowserActivity.curTab()
        override fun createWeb(): WebView =
            webFactory.create(curTab().incognito, onNoProfile = { rejectStartupIncognito(curTab()) })
        override fun applyAgent() { tabAgent.applyAgent(this@BrowserActivity.web, curTab()) }
        override fun attach() {
            AutoUnmute.permit.set(tapOk) // v0.36.144: WebView titipan dari activity lama ikut memakai izin activity ini
            attachWeb(this@BrowserActivity.web)
            bottomBar?.rebuild() // v0.36.99: tombol bar bawah sesuai susunan simpanan (butuh web dan tab sudah siap)
        }
        override fun setUrlText(url: String) { urlBox.setText(url) }
        override fun showStart(on: Boolean) { this@BrowserActivity.showStart(on) }
        override fun resumeParked() {
            collector.resume()
            refresh()
        }
        override fun openGiven(url: String, forceNormal: Boolean) { this@BrowserActivity.openGiven(url, forceNormal) }
        override fun watchParkedEmpty(w: WebView) { recovery.watchParked(w) }
        override fun applyRestoredAutoplay() {
            PageAutoplay.forCurrent(this@BrowserActivity.web)
            markRestoredAssessed(this@BrowserActivity.web, curTab().url) // v0.36.621 r2: restoreState pilihan user, bukan POST BLOK/pola
        }
        override fun go(input: String) { this@BrowserActivity.go(input) }
        override fun persistTabs() { this@BrowserActivity.persistTabs() }
    }

    @SuppressLint("SetJavaScriptEnabled")
    /** v0.36.450: onCreate berhenti lebih awal karena link TeraBox dikirim ke layar utama; [BrowserLifecycle.destroyed] membacanya lewat Host dan tidak menyentuh isi yang belum dibuat (v0.36.451: bukan lagi di onDestroy, pagar siklus hidup mengunci isinya). */
    private var forwarded = false

    /**
     * v0.36.450 (peran browser): link berbagi TeraBox dari app lain (ACTION_VIEW) dikirim ke layar utama, lewat jalur yang sama dengan
     * filter TeraBox di manifest ([ComposeHostActivity.handleShare]): kolom terisi dan langsung Cek. True = sudah dikirim, jangan dibuka di sini.
     */
    private fun sendToDownloader(i: Intent): Boolean {
        // v0.36.671 (batch refactor 8): keputusan alih TeraBox satu pintu ExternalEntry ALIH
        val hasil = ExternalEntry.decide(
            ExternalEntry.Pintu.ALIH, i.action, i.dataString, null, forceNormal = false, recreate = false,
        ) as? ExternalEntry.Hasil.Alihkan ?: return false
        startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(hasil.url)).setClassName(this, ActivityTargets.COMPOSE_HOST))
        return true
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        folderPickManual = savedInstanceState
            ?.takeIf { it.containsKey(STATE_FOLDER_PICK_MANUAL) }
            ?.getBoolean(STATE_FOLDER_PICK_MANUAL)
        TemaStore.muat(this) // v0.36.476: bisa jadi layar pertama proses; kaca bar/kapsul membaca palet aktif
        if (TemaStore.stokOg447) theme.applyStyle(R.style.ThemeOverlay_DumulBungkus_Og447, true)
        if (sendToDownloader(intent)) {
            forwarded = true
            finish() // finish() di onCreate: sistem langsung memanggil onDestroy, tanpa onStart/onResume
            return
        }
        AdServiceWorker.install() // v0.36.85: permintaan Service Worker ikut disaring dan dicatat
        AdBlock.load(applicationContext) // daftar host iklan + saklar; murah, dan tidak memuat ulang daftar kalau sudah ada
        AdRules.load(applicationContext) // v0.36.74: aturan pribadi dibaca dari HP saja, tidak lagi diunduh dari GitHub
        Privacy.load(applicationContext) // v0.36.82: saklar privasi (cookie pihak ketiga, GPC, parameter pelacak, derau sidik jari)
        FrameRef.onMedia = collector.mediaFromFrame // v0.36.58: media yang dilaporkan frame (termasuk iframe lintas situs) masuk Temuan
        // v0.36.478: tinta bar dari palet aktif, bukan tema XML sistem (sumber navbar pucat saat Terang paksa di sistem malam).
        val ink = ActivePalette.current.onSurface.toInt()
        val tint = ColorStateList.valueOf(ink)
        val dp = resources.displayMetrics.density

        fun iconButton(res: Int, desc: String, pad: Int = 12, onClick: () -> Unit) = ImageButton(this).apply {
            setImageResource(res)
            imageTintList = tint
            contentDescription = desc
            background = null
            setPadding((pad * dp).toInt(), (pad * dp).toInt(), (pad * dp).toInt(), (pad * dp).toInt())
            setOnClickListener { onClick() }
        }

        // v0.36.289: bar bawah dan bilah kemajuan dibuat oleh [BrowserBar]; field-nya dipasang di sini
        val built = BrowserBar(
            this,
            object : BrowserBar.Host {
                override fun go(input: String) = this@BrowserActivity.goUser(input) // v0.36.523: kolom alamat = user mengambil alih tab
                override fun foundView(): View = foundButton.view
                override fun suggestUpdate(text: String) { suggest?.update(text) }
                override fun suggestHide() { suggest?.hide() }
            },
            tabOps, browserMenu, barHost, ink,
        ) { res, desc, pad, onClick -> iconButton(res, desc, pad, onClick) }.build()
        urlBox = built.urlBox
        tabBtn = built.tabBtn
        bottomBar = built.bottomBar
        loadBar = built.loadBar
        val urlWrap = built.urlWrap
        val bar = built.bar

        // v0.36.291: ambil WebView titipan atau buat baru ([BrowserStartup.attach])
        CaptureScript.host.set(captureHost) // v0.36.400: host capture activity ini (dilepas di onDestroy)
        capturePrompt.startAutoLockWatch()
        val startup = BrowserStartup(this, startupHost())
        val attached = startup.attach(savedInstanceState == null && intent.getBooleanExtra(ActivityTargets.EXTRA_FORCE_NORMAL_TAB, false))

        // v0.36.16: tombol bulat pengintai; ketuk = nyalakan pengintai (kalau mati) atau buka daftar temuan, tahan = nyala/mati
        // v0.36.11: tidak lagi mengambang di atas halaman, tapi di dalam kolom alamat (lihat [urlWrap])
        sniffOn = curTab().sniff
        foundButton = FoundButton(this, onTap = { onFoundTap() }, onHold = { toggleSniff() })
        urlWrap.addView(
            foundButton.view,
            FrameLayout.LayoutParams((32 * dp).toInt(), (32 * dp).toInt(), Gravity.END or Gravity.CENTER_VERTICAL).apply {
                marginEnd = (5 * dp).toInt()
            },
        )
        foundButton.update(sniffOn, onStart)

        // v0.36.290: spanduk, cari di halaman, saran alamat, dan halaman tab baru dirakit [BrowserContent]; field-nya dipasang di sini
        val layers = BrowserContent(
            this,
            object : BrowserContent.Host {
                override val web: WebView get() = this@BrowserActivity.web
                override val pageUrl: String get() = this@BrowserActivity.pageUrl
                override val context: TabContext get() = tabContext()
                override val blockedPopup: String? get() = this@BrowserActivity.lastBlockedPopup
                override val blockedPopupIncognito: Boolean get() = this@BrowserActivity.lastBlockedPopupIncognito
                override fun wrappedWeb(): View {
                    return pull.wrap(this@BrowserActivity.web)
                }
                override fun go(input: String) {
                    this@BrowserActivity.goUser(input) // v0.36.523: saran alamat/Halaman awal diketuk user = ambil alih tab
                }
                override fun openBlockedPopup() {
                    this@BrowserActivity.openBlockedPopup()
                }
                override fun download(hit: Hit) {
                    downloads.enqueue(listOf(hit))
                }
                override fun headersFor(url: String, referer: String) = this@BrowserActivity.headersFor(url, referer)
            },
            urlBox, ink,
        ) { res, desc, pad, onClick -> iconButton(res, desc, pad, onClick) }.build()
        downloadBanner = layers.downloadBanner
        grabBanner = layers.grabBanner
        popup = layers.popupBar
        find = layers.findBar
        suggest = layers.suggestPanel
        start = layers.startPage
        content = layers.content
        // v0.36.407: bar Isi password overlay dasar content (di atas keyboard, tanpa me-resize WebView), di bawah FindBar
        content.addView(
            autofillPrompt.barView(),
            (content.childCount - 1).coerceAtLeast(0),
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM).apply {
                val m = (8 * resources.displayMetrics.density).toInt() // bar melayang dengan jarak tepi, bukan menempel penuh
                setMargins(m, 0, m, m)
            },
        )
        zoomPanel = ZoomPanel(this, content, get = { BrowserStore.zoomFor(this, zoomHost()) }, set = { setPageZoom(it) })
        setContentView(
            LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                fitsSystemWindows = true
                addView(content, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
                addView(loadBar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (3 * dp).toInt()))
                addView(bar)
            },
        )

        onBackPressedDispatcher.addCallback(
            this,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() = goBackOrLeave()
            },
        )

        // v0.36.338: pantauan keyboard (lepas fokus kolom alamat saat keyboard ditutup) ada di [ImeWatch]
        ImeWatch(
            window,
            object : ImeWatch.Host {
                override val urlBox: EditText get() = this@BrowserActivity.urlBox
                override val pageUrl: String get() = this@BrowserActivity.pageUrl
            },
        ).install()

        // recreate = intent-nya sudah pernah diproses; link baru datang lewat onNewIntent.
        // Tanpa ini, restoreState yang dilewati (tab penyamaran/Bundle warisan) membuat link lama dibuka lagi.
        // v0.36.671 (batch refactor 8): alamat awal satu pintu ExternalEntry CREATE
        // (recreate tidak membuka intent lama lagi; link baru datang lewat onNewIntent)
        val given = (ExternalEntry.decide(
            ExternalEntry.Pintu.CREATE, intent.action, intent.dataString, intent.getStringExtra(EXTRA_URL),
            intent.getBooleanExtra(ActivityTargets.EXTRA_FORCE_NORMAL_TAB, false), savedInstanceState != null,
        ) as? ExternalEntry.Hasil.Buka)?.url // v0.36.449: link dari app lain (peran browser) ikut
        startup.route(attached, given, savedInstanceState, intent.getBooleanExtra(ActivityTargets.EXTRA_FORCE_NORMAL_TAB, false))
        updateTabCount()
    }

    // ---------- tab (v0.36.11) ----------

    /**
     * v0.36.6: WebView hidup lebih lama dari activity (dititipkan di ParkedWeb.view saat diminimalkan), jadi konteksnya
     * pembungkus: activity dipasang saat browser tampil, dilepas saat dititipkan (tidak membocorkan activity).
     */
    private fun attachWeb(w: WebView) {
        (w.context as? MutableContextWrapper)?.baseContext = this
        w.webViewClient = Client()
        w.webChromeClient = pageChrome.client()
        w.setOnLongClickListener { linkPanel.longPress() }
        w.setFindListener { active, total, _ -> find?.showCount(active, total) }
        // tautan yang memang unduhan (Content-Disposition: attachment, dll.) diperlakukan seperti temuan
        w.setDownloadListener { url, _, disposition, mime, length -> downloads.link(url, disposition, mime, length) }
        Incognito.cookies(curTab().incognito).apply {
            setAcceptCookie(true)
            // v0.36.82: dulu selalu true; dibebaskan per situs di onPageStarted. v0.36.147 (audit #12): dihitung dari alamat tab saat
            // dipasang (bukan !block3p polos), supaya pengecualian YouTube tidak hilang di WebView titipan yang pindah tab/activity:
            // onPageStarted tidak terpicu navigasi SPA, jadi pengecualiannya tidak dipasang ulang di sana.
            setAcceptThirdPartyCookies(w, Privacy.accept3p(AdBlock.hostOf(w.url.orEmpty())))
        }
        PageAutoplay.apply(w, w.url) // v0.36.158
        verticalGate.reset(UrlSuggest.isVerticalFeed(w.url), !MediaPolicy.requiresGesture(AdBlock.hostOf(w.url.orEmpty()), w.url)) // v0.36.241
    }

    private fun curTab(): BrowserStore.Tab = BrowserStore.tabs[BrowserStore.cur]

    /**
     * v0.36.657 (M7): WebView menolak profil penyamaran saat browser dibuka. Tab penyamaran aktif dibuang dan tab
     * biasa terdekat dipilih (ditambah kalau tidak ada), supaya rute awal tidak memuat alamat privatnya di profil
     * biasa. Tab penyamaran lain dibiarkan; membuka tab itu nanti mencoba profilnya lagi lewat [openCurrent].
     */
    private fun rejectStartupIncognito(t: BrowserStore.Tab) {
        val tabs = BrowserStore.tabs
        val i = tabs.indexOf(t)
        if (i >= 0) tabs.removeAt(i)
        tabHijack.forgetParked(t.key); tahanSusulan.forgetParked(t.key)
        tabHijack.destinationClosed(t.key)
        val normal = tabs.indices.filter { !tabs[it].incognito }
        BrowserStore.cur = when {
            normal.isEmpty() -> { tabs.add(BrowserStore.Tab()); tabs.lastIndex }
            else -> normal.lastOrNull { it < i } ?: normal.first()
        }
        if (tabs.none { it.incognito }) { Incognito.wipe(this); forgetIncognitoPopup() }
        BrowserToast.makeText(this, this.getString(R.string.br_browser_incognito_unavailable), Toast.LENGTH_LONG).show()
    }

    /**
     * v0.36.657 (M7): profil penyamaran tab aktif ditolak ([rejected] WebView profil biasa yang baru dibuat, atau
     * null kalau WebView tanpa MULTI_PROFILE). Tabnya ditutup tanpa memuat alamat/keadaan bekunya dan tanpa
     * membaliknya jadi tab biasa; kembali ke tab sebelumnya (pembukanya) atau tab biasa baru kalau habis.
     */
    private fun rejectIncognitoTab(t: BrowserStore.Tab, rejected: WebView?) {
        try { rejected?.destroy() } catch (_: Exception) { }
        val tabs = BrowserStore.tabs
        val i = tabs.indexOf(t)
        if (i >= 0) tabs.removeAt(i)
        tabHijack.forgetParked(t.key); tahanSusulan.forgetParked(t.key)
        tabHijack.destinationClosed(t.key)
        if (tabs.isEmpty()) tabs.add(BrowserStore.Tab())
        BrowserStore.cur = (i - 1).coerceIn(0, tabs.lastIndex)
        if (tabs.none { it.incognito }) { Incognito.wipe(this); forgetIncognitoPopup() }
        BrowserToast.makeText(this, this.getString(R.string.br_browser_incognito_unavailable), Toast.LENGTH_LONG).show()
        openCurrent(null)
        persistTabs()
    }

    /** v0.36.44: popup skrip terakhir yang ditahan (untuk "Buka popup yang diblokir" di menu Adblock). Utas utama. */
    private var lastBlockedPopup: String? = null

    /** v0.36.566: mode penyamaran tab asal [lastBlockedPopup]; tombol Buka mewarisi ini, bukan tab aktif saat diketuk. */
    private var lastBlockedPopupIncognito: Boolean = false

    /**
     * v0.36.574 (BV1): generasi sesi penyamaran, naik tiap wipe. Callback async (popup yang alamatnya
     * tiba belakangan, post bajakan) menangkap generasi saat mulai; beda generasi = sesi sudah
     * berakhir, alamat sesi lama dibuang walau sesi penyamaran baru sudah lahir.
     */
    private var incognitoGen: Int = 0

    /** v0.36.668 (batch 5): tangkapan konteks tab aktif untuk aksi keluar tab; lihat [TabContext]. */
    private fun tabContext(): TabContext = TabContext.capture(curTab(), incognitoGen)

    private fun rememberBlockedPopup(url: String, incognito: Boolean = curTab().incognito, gen: Int = incognitoGen) {
        if (!KonteksBasi.sesiSegar(incognito, gen, incognitoGen)) return // v0.36.574 (BV1): sesi asal sudah berakhir
        lastBlockedPopup = url
        lastBlockedPopupIncognito = incognito
    }

    /** v0.36.567: sesi penyamaran berakhir: popup ditahan dari tab penyamaran tidak boleh hidup lagi lewat menu/spanduk. */
    private fun forgetIncognitoPopup() {
        incognitoGen++ // v0.36.574 (BV1): callback async sesi lama jadi basi sejak titik ini
        if (lastBlockedPopupIncognito) {
            lastBlockedPopup = null
            lastBlockedPopupIncognito = false
            popup?.hide()
        }
        popup?.forgetIncognito()
    }

    /** v0.36.80: tombol Buka di spanduk: popup yang ditahan dibuka di tab baru (sama dengan Menu > Adblock > Buka popup yang diblokir). */
    private fun openBlockedPopup() {
        val u = lastBlockedPopup
        if (u == null) {
            popup?.hide()
            return
        }
        // v0.36.567: tab penuh beda mode = tidak terbuka; alamat ditahan dan spanduknya tetap, jangan dibuang
        val asal = System.identityHashCode(web) // r2: newTab mengganti [web], kunci tab asal dibaca sebelumnya
        if (tabOps.newTab(u, fromLink = true, incognito = lastBlockedPopupIncognito)) {
            tahanSusulan.userTookOver(asal) // v0.36.598: Buka = user memutuskan sendiri, pengawasan susulan tab ini mati
            lastBlockedPopup = null
            popup?.hide()
        }
    }

    /** Popup skrip yang tetap diizinkan: ke situs yang sama dengan halaman, atau ke layanan login yang lazim memakai jendela popup. */

    /** Maju pudar dan mati kalau tidak ada halaman di depan. */
    private fun updateNav() {
        bottomBar?.updateState()
    }

    /** Salin alamat dan judul halaman yang tampil ke tab aktif (untuk daftar tab). */
    private fun syncTab() {
        val t = curTab()
        web.url?.let { t.url = it }
        web.title?.takeIf { it.isNotEmpty() }?.let { t.title = it }
    }

    /** Beranda dari menu: halaman kosong ditaruh di atas halaman tab ini; Kembali menutupnya dan halaman semula tampil lagi. */
    private var homeOver = false

    /** Menu Beranda: tab ini jadi halaman kosong ([StartPage]). Halaman sebelumnya tetap di riwayat tab, Kembali membukanya lagi. */
    private fun goHome() {
        find?.close()
        if (onStart) return
        syncTab()
        // v0.36.138: halaman Beranda hanya menutupi WebView, activity tidak berhenti (onPause tidak terpanggil), jadi video yang
        // sedang diputar tetap bersuara di belakangnya. Dijeda eksplisit; Kembali memunculkan halamannya lagi dalam keadaan jeda.
        MediaHold.pause(web)
        showStart(true)
        homeOver = true
    }

    /** Tampilkan atau sembunyikan halaman tab baru. Selagi tampil: tombol Temuan disembunyikan dan kolom alamat dikosongkan. */
    private fun showStart(on: Boolean) {
        onStart = on
        if (!on) {
            homeOver = false
            if (this::web.isInitialized) MediaHold.release(web) // Kembali dari Beranda: halaman semula boleh memutar lagi
        }
        start.view.visibility = if (on) View.VISIBLE else View.GONE
        if (on) {
            start.refresh(curTab().incognito)
            pageUrl = ""
            loadBar.visibility = View.GONE
            if (!urlBox.hasFocus()) urlBox.setText("")
        }
        foundButton.update(sniffOn, onStart)
    }

    /** v0.36.14: simpan daftar tab ke disk (alamat, judul, mode desktop) supaya bertahan kalau app dimatikan sistem. */
    private fun persistTabs() {
        snapshotBack()
        BrowserStore.saveTabs(this)
    }

    /**
     * v0.36.21: daftar halaman "Kembali" tab [t]: [BrowserStore.Tab.base] (riwayat yang sudah hilang) lalu halaman-halaman
     * sebelum halaman sekarang di riwayat WebView. Tanpa duplikat berurutan, paling lama [BrowserStore.MAX_BACK].
     */
    private fun effectiveBack(t: BrowserStore.Tab): List<String> {
        val out = ArrayList<String>(t.base)
        try {
            val l = web.copyBackForwardList()
            for (i in 0 until l.currentIndex) {
                BackTrail.offer(out, l.getItemAtIndex(i)?.url)
            }
        } catch (_: Exception) {
            // WebView sedang tidak bisa ditanya: pakai yang ada
        }
        return out.takeLast(BrowserStore.MAX_BACK)
    }

    private fun snapshotBack() {
        if (BrowserStore.tabs.isEmpty()) return
        val t = curTab()
        t.snap = effectiveBack(t)
    }

    private fun updateTabCount() {
        tabBtn.text = BrowserStore.tabs.size.toString()
        // tab penyamaran: kotak hitungan tab diisi warna utama supaya jelas sedang di mode penyamaran
        val inc = BrowserStore.tabs.getOrNull(BrowserStore.cur)?.incognito == true
        val pal = ActivePalette.current
        val ink = pal.onSurface.toInt()
        val primary = pal.primary.toInt()
        val onPrimary = pal.onPrimary.toInt()
        tabBtn.setTextColor(if (inc) onPrimary else ink)
        tabBtn.background = GradientDrawable().apply {
            setStroke((2 * resources.displayMetrics.density).toInt(), if (inc) primary else ink)
            cornerRadius = 4 * resources.displayMetrics.density
            if (inc) setColor(primary)
        }
    }

    /** Lepas WebView tab aktif. [keep]: simpan keadaannya di tab (beku); false = tab ini dibuang. */
    private fun freezeCurrent(keep: Boolean, hold: Boolean = false) {
        val t = curTab()
        fullscreen.exit()
        find?.close()
        if (keep) {
            syncTab()
            t.snap = effectiveBack(t) // tab beku tetap punya daftar Kembali untuk disimpan ke disk
            if (StartRoute.canSave(StartRoute.Wadah.BEKU_MEMORI, t.incognito)) {
                val b = Bundle()
                web.saveState(b)
                t.state = b
            }
        }
        pull.unmount(web)
        if (keep && hold) {
            // v0.36.98: tab pembuka ditahan hidup, tidak dibuang. v0.36.527: tapi navigasi halaman utamanya tetap
            // dinilai bajakan selagi di latar (lihat HeldWebs.hold) — di situlah popunder getape->711gp lolos sesudah 526.
            heldWebs.hold(t, web, onNav = ::heldNav, onStarted = ::heldStarted)
            return
        }
        // v0.36.635: pindah tab biasa membuang WebView ini; pengawasan berkunci identitasnya
        // diparkir berkunci tab, dipasang lagi ke WebView baru saat tab ini dibuka kembali.
        tabHijack.park(System.identityHashCode(web), t.key)
        tahanSusulan.park(System.identityHashCode(web), t.key)
        web.webViewClient = WebViewClient() // panggilan balik terakhir tidak boleh menyentuh layar ini
        web.webChromeClient = null
        web.setDownloadListener(null)
        web.setOnLongClickListener(null)
        web.setFindListener(null)
        web.destroy()
    }

    /** Pasang WebView baru untuk tab aktif: muat [url] kalau diberikan, selain itu pulihkan keadaan bekunya, atau halaman awal. */
    private fun openCurrent(url: String?) {
        zoomPanel.dismiss() // panel zoom milik tab sebelumnya
        translator.reset()
        val t = curTab()
        // v0.36.657 (M7): tab penyamaran sisa di WebView tanpa profil terpisah ditutup, alamatnya tidak dimuat
        if (t.incognito && !Incognito.supported()) {
            heldWebs.of(t)?.let { heldWebs.drop(it) }
            rejectIncognitoTab(t, null)
            return
        }
        recovery.cancel() // pengawas pemulihan tab sebelumnya tidak berlaku lagi
        fbHome.cancel() // v0.36.240: watchdog tab sebelumnya tidak berlaku lagi
        // v0.36.98: tab ini ditahan hidup waktu ditinggalkan: pakai WebView-nya lagi, tanpa muat ulang atau pulihkan riwayat
        val reuse = heldWebs.of(t)
        if (reuse != null && (reuse.dead || url != null)) {
            heldWebs.drop(reuse)
        } else if (reuse != null) {
            heldWebs.release(reuse)
        }
        val keepAlive = reuse?.takeIf { !it.dead && url == null }
        var profileRejected = false
        val w = keepAlive?.web ?: webFactory.create(t.incognito, onNoProfile = { profileRejected = true })
        // v0.36.657 (M7): profil penyamaran ditolak = tab ditutup; alamat/keadaan bekunya tidak dimuat di profil biasa
        if (profileRejected) {
            rejectIncognitoTab(t, w)
            return
        }
        NetLog.off = t.incognito // log jaringan tidak mencatat tab penyamaran
        NetLog.clear()
        if (keepAlive == null && (t.desktop || t.ua != 0)) tabAgent.applyAgent(w, t) // sebelum memuat apa pun, supaya halaman pertama sudah memakai alamat pilihan
        attachWeb(w)
        if (keepAlive != null) {
            w.onResume()
            MediaHold.release(w) // v0.36.157: tab yang ditahan tampil lagi
        }
        web = w
        // v0.36.635: pengawasan tab ini yang diparkir saat WebView lamanya dibuang hidup lagi di WebView baru
        tabHijack.unpark(t.key, System.identityHashCode(w))
        tahanSusulan.unpark(t.key, System.identityHashCode(w))
        content.addView(pull.wrap(w), 0, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        hits.clear()
        collector.resetDisguised() // temuan halaman tab sebelumnya tidak berlaku; halaman ini mencari sendiri saat dimuat
        fbTracks.clear()
        dismissed.clear()
        sniffOn = t.sniff // pengintai per tab: tab lain tidak ikut menyala
        pageUrl = t.url
        urlBox.setText(t.url)
        val st = t.state
        t.state = null
        showStart(false)
        when {
            keepAlive != null -> {
                w.url?.let { t.url = it }
                pageUrl = t.url
                urlBox.setText(t.url)
                loadBar.progress = w.progress
                loadBar.visibility = if (w.progress in 1..99) View.VISIBLE else View.GONE
                updateNav()
                fbHome.arm(w) // v0.36.240: tab ditahan hidup balik tanpa cek apa pun sebelumnya
            }
            url != null -> go(url)
            st != null && StartRoute.canRestore(StartRoute.Wadah.BEKU_MEMORI, false, t.incognito) && w.restoreState(st) != null -> {
                PageAutoplay.forCurrent(w) // v0.36.169 (audit #10): halaman yang dipulihkan bukan lewat go()
                markRestoredAssessed(w, t.url) // v0.36.621 r2: restoreState pilihan user, bukan POST BLOK/pola
                recovery.armRestore(w, t.snap)
                fbHome.arm(w) // v0.36.240: shell FB selesai dimuat melucuti pengawas pemulihan walau feed masih skeleton
            }
            t.url.startsWith("http") -> {
                PageAutoplay.apply(w, t.url) // v0.36.158
                tahanSusulan.markAssessed(System.identityHashCode(w), t.url) // v0.36.618: pulihkan tab, bukan POST pola
                w.loadUrl(t.url)
            }
            else -> showStart(true) // tab baru: halaman awal buatan sendiri, tidak lagi langsung ke mesin pencari
        }
        refresh()
        updateTabCount()
    }

    // ---------- terjemahkan halaman (v0.36.43) ----------

    /** Menu Terjemahkan: belum diterjemahkan = terjemahkan ke Indonesia; sudah = pilih Tampilkan asli atau Terjemahkan konten baru. */
    // ---------- layar penuh, cari di halaman, mode desktop (v0.36.12) ----------

    /** v0.36.21: bersihkan riwayat WebView begitu halaman hasil Kembali cadangan selesai dimuat ([goBackOrLeave]). */
    private var wipeHistory = false

    /** Kembali di halaman; kalau sudah di halaman pertama: tab dari link ditutup (balik ke tab sebelumnya), selain itu minimalkan. */
    private fun goBackOrLeave() {
        when {
            fullscreen.active -> fullscreen.exit()
            find?.isOpen == true -> find?.close()
            onStart && homeOver -> {
                // Beranda ditutup: halaman semula tampil lagi
                showStart(false)
                pageUrl = web.url.orEmpty()
                if (!urlBox.hasFocus()) urlBox.setText(pageUrl)
                refresh()
                fbHome.arm(web) // v0.36.368: probe mati selagi Beranda menutupi; halaman semula bisa masih skeleton
            }
            web.canGoBack() -> {
                tabHijack.userTookOver(System.identityHashCode(web)); tahanSusulan.userTookOver(System.identityHashCode(web)) // v0.36.523/598: Kembali = user mengambil alih tab pembuka
                // v0.36.371: dari rangkaian reel langsung ke halaman sebelumnya (beranda), seperti tombol "<" Reels di halaman
                val l = web.copyBackForwardList()
                val n = BackJump.stepsOutOfVertical((0..l.currentIndex).map { l.getItemAtIndex(it)?.url }, l.currentIndex)
                // v0.36.618 r2: tujuan Kembali sudah dinilai user, pola POST tidak menahannya lagi lalu goBack sekali lagi
                l.getItemAtIndex(l.currentIndex - n)?.url?.let { tabHijack.markAssessed(System.identityHashCode(web), it); tahanSusulan.markAssessed(System.identityHashCode(web), it) }
                PageAutoplay.forHistory(web, -n) // v0.36.169 (audit #10)
                if (n == 1) web.goBack() else web.goBackOrForward(-n)
            }
            curTab().base.isNotEmpty() -> {
                // v0.36.21: riwayat WebView habis tapi halaman sebelumnya masih diingat: muat itu, lalu riwayat dibersihkan
                // setelah selesai dimuat supaya Kembali berikutnya tidak berputar balik ke halaman yang baru ditinggalkan
                val t = curTab()
                val u = t.base.removeAt(t.base.lastIndex)
                wipeHistory = true
                tabHijack.userTookOver(System.identityHashCode(web)); tahanSusulan.userTookOver(System.identityHashCode(web)) // v0.36.523/598: Kembali cadangan juga ambil alih tab
                go(u)
            }
            curTab().fromLink && BrowserStore.tabs.size > 1 -> tabOps.closeTab(BrowserStore.cur, undoable = false)
            else -> minimize()
        }
    }

    /**
     * v0.36.521 (pindah jejak): tab tujuan popup lahir dari [PopupWindows]. Snapshot jejak pembuka (daftar Kembali pembuka +
     * halaman pembuka sekarang, http saja, paling lama [BrowserStore.MAX_BACK]) ditempel ke catatan pengawasan [tabHijack]
     * HANYA kalau WebView aktif masih pembukanya ([openerKey] cocok; [effectiveBack] membaca WebView aktif) dan tab tujuan
     * benar-benar tab baru yang beda dari pembuka (tab penuh = alamat dimuat di tab yang sama, tidak ada yang ditempel).
     * Tanpa catatan 520 (saklar mati/situs diizinkan) tempelan ini no-op. Jejak belum dipindah di sini.
     */
    private fun openPopupTab(url: String, openerKey: Int, incognito: Boolean, gen: Int) {
        if (!KonteksBasi.sesiSegar(incognito, gen, incognitoGen)) return // v0.36.574 (BV1): sesi asal berakhir selagi alamat ditunggu
        val opener = curTab()
        val openerWeb = if (System.identityHashCode(web) == openerKey) web else null
        val trail = if (System.identityHashCode(web) == openerKey) {
            val out = ArrayList(effectiveBack(opener))
            BackTrail.offer(out, web.url ?: opener.url)
            out.takeLast(BrowserStore.MAX_BACK)
        } else {
            emptyList()
        }
        val before = BrowserStore.tabs.size
        tabOps.newTab(url, fromLink = true, incognito = incognito, popup = true) // v0.36.437: tab popup baru lahir bertanda ([PopupBorn])
        val dest = curTab()
        // v0.36.545: pengawasan rantai tab tujuan hanya kalau catatan pembuka ada (gerbang 520 lolos:
        // adblock+navGuard nyala, situs pembuka tidak diizinkan); WebView aktif sekarang tab tujuan.
        if (BrowserStore.tabs.size > before && dest !== opener && tabHijack.diawasi(openerKey)) {
            tabHijack.attachDestChain(
                System.identityHashCode(web), tabHijack.hostPembuka(openerKey) ?: AdBlock.hostOf(opener.url), url,
                android.os.SystemClock.elapsedRealtime(), AdBlock::hostOf,
                AdBlock::sameSite, AdBlock::isLinkThrower,
            )
        }
        if (trail.isNotEmpty() && BrowserStore.tabs.size > before && dest !== opener) {
            tabHijack.attachDestination(openerKey, dest.key, trail)
            // v0.36.526: bajakan bisa sudah ditahan selagi catatan masih sementara (POST popunder mulai sebelum
            // take() mengonfirmasi, tab tujuan belum lahir jadi warisan belum ada dan jatuhnya spanduk Buka).
            // Sekarang jejaknya sudah ditempel: tutup tab asal 521 seperti bajakan yang ditahan sesudah tab lahir.
            val heldUrl = tabHijack.peekHeldUrl(openerKey)
            if (heldUrl != null && openerWeb != null) hijackHeld(openerWeb, heldUrl)
        }
    }

    /**
     * v0.36.740: host halaman kini tab ditahan, satu pintu untuk GET ([heldNav]) dan POST ([heldStarted]). Bukan
     * `tab.url` (dibekukan saat ditahan) dan bukan `WebView.url` (di onPageStarted sudah berisi tujuan).
     */
    private fun heldPageHost(t: BrowserStore.Tab?): String =
        AdBlock.hostOf(t?.let { heldWebs.of(it)?.urlLolos ?: it.url }.orEmpty())

    /**
     * v0.36.527 (bajak tab latar): navigasi halaman utama http(s) di tab pembuka yang sedang ditahan hidup ([HeldWebs]).
     * Klien tab ditahan dulu polos, jadi sesudah tab tujuan popup lahir dan tab asal dibekukan, lompatan bajakannya
     * (lapangan 2026-12-22 sesudah 526: getape satu situs tercatat ok, lalu mendarat di 711gp.net/index?up=exopopunder
     * tanpa catatan) tidak pernah sampai ke NavGuard/PageEvents. Di sini vonis bajakan dinilai persis pagar
     * [TabHijack.held] jalur NavGuard, plus BLOK/pola sejak v0.36.621 (r2: sesudah bajak/susulan, sama POST); TAHAN/debounce/strip tetap urusan tab aktif, dan keadaan
     * tab aktif tidak disentuh. Yang diloloskan ditandai [TabHijack.markAssessed] supaya onPageStarted-nya tidak dinilai
     * ulang; hop satu situs (getape) lolos dan pengawasan tetap hidup buat hop lintas situs berikutnya. true = ditahan.
     *
     * v0.36.528: gestur di sini BUKAN ambil alih (dulu meniru NavGuard): tab ditahan lepas layar + onPause, user
     * mustahil mengetuknya, gesturnya pasti terbawa ketukan play/sintetis. Dinilai [TabHijack.heldBackground] persis
     * [TabHijack.startedHeld] — gestur diabaikan, hop lintas situs bergestur ikut ditahan, pagar konteks utuh.
     * Hop yang lolos selagi diawasi dicatat ok (gesture/redirect apa adanya) supaya hop tepercaya/izin/share
     * (sejak v0.36.529 tidak lagi menghapus catatan) dan hop penghapus catatan (saklar mati) kelihatan di
     * Diagnosa, bukan senyap; tanda assessed menahan catatan
     * dobel di [heldStarted]. Tab ditahan yang tidak diawasi tidak dicatat, supaya log 14 baris tidak banjir.
     */
    private fun heldNav(view: WebView?, url: String, gesture: Boolean, redirect: Boolean): Boolean {
        val v = view ?: return false
        val key = System.identityHashCode(v)
        val diawasi = tabHijack.diawasi(key)
        // v0.36.574 (BV1): tab asal tidak ditemukan = mode tidak dikenal, fail-closed: catatan disensor
        // dan alamat tidak diingat, bukan ditebak dari tab aktif yang bisa beda mode
        val openerTab = BrowserStore.tabs.firstOrNull { heldWebs.of(it)?.web === v }
        val openerIncognito = openerTab?.incognito ?: true
        // v0.36.621 r2: bajak dinilai sebelum BLOK/pola, sama dengan POST heldStarted. Dulu BLOK
        // lebih dulu: bajakan ke host iklan terdaftar tidak memanggil hijackHeld, tab asal tidak
        // ditutup dan jejaknya tidak pindah ke tab tujuan.
        // v0.36.670 (batch refactor 7): urutan latar satu pintu NavVerdict BAJAK_DULU;
        // gestur latar diabaikan vonis (528), hanya masuk catatan.
        val pageHostLatar = heldPageHost(openerTab)
        val hasil = NavVerdict.decide(
            NavVerdict.Urutan.BAJAK_DULU,
            bajak = {
                tabHijack.heldBackground(
                    key, url, AdBlock.enabled && AdBlock.navGuard,
                    AdBlock::hostOf, AdBlock::sameSite, AdBlock::isAllowed,
                    AdBlock::isTrustedLoginNav, AdBlock::isShare,
                )
            },
            rantai = {
                tabHijack.destChainHeld(
                    key, url, false, redirect, AdBlock.enabled && AdBlock.navGuard,
                    android.os.SystemClock.elapsedRealtime(),
                    AdBlock::hostOf, AdBlock::sameSite, AdBlock::isAllowed,
                    AdBlock::isTrustedLoginNav, AdBlock::isShare, AdBlock::isLinkThrower,
                )
            },
            susulan = {
                tahanSusulan.held(
                    key, url, false, "", AdBlock.enabled && AdBlock.navGuard,
                    AdBlock::hostOf, AdBlock::sameSite, AdBlock::isAllowed,
                    AdBlock::isTrustedNav, AdBlock::isShare, AdBlock::isLinkThrower,
                )
            },
            blok = { AdBlock.shouldBlock(url, pageHostLatar) },
            pola = { !redirect && NavGuard.shapeHeld(url, pageHostLatar, AdBlock.enabled && AdBlock.navGuard) },
        )
        if (hasil != NavVerdict.Hasil.LOLOS) {
            if ((hasil == NavVerdict.Hasil.BLOK || hasil == NavVerdict.Hasil.POLA) &&
                AdBlock.enabled && AdBlock.navGuard && !AdBlock.isAllowed(pageHostLatar)
            ) {
                tahanSusulan.noteTahan(key, pageHostLatar)
            }
            AdBlock.noteNav(url, gesture, redirect, false, hasil.label, incognito = openerIncognito)
            catatBrowser("navigasi_ditahan", url, openerIncognito)
            AdBlock.blockedOnPage.incrementAndGet()
            when (hasil) {
                NavVerdict.Hasil.BAJAK -> if (!hijackHeld(v, url) && openerTab != null) {
                    rememberBlockedPopup(url, openerIncognito)
                    popup?.show(url, openerIncognito) // spanduk Buka seperti 520, pengawasan tetap hidup
                }
                NavVerdict.Hasil.POLA -> if (openerTab != null) {
                    rememberBlockedPopup(url, openerIncognito)
                    popup?.show(url, openerIncognito)
                }
                NavVerdict.Hasil.BLOK -> Unit // BLOK latar tanpa spanduk
                else -> if (openerTab != null) {
                    rememberBlockedPopup(url, openerIncognito)
                    popup?.show(url, openerIncognito)
                }
            }
            return true
        }
        if (diawasi) AdBlock.noteNav(url, gesture, redirect, false, "ok", incognito = openerIncognito) // v0.36.528: hop latar lolos tercatat sekali, termasuk tepercaya/izin/share (529: catatan tetap hidup)
        tabHijack.markAssessed(key, url)
        tabHijack.markChainAssessed(key, url) // v0.36.631: hop rantai latar lolos tidak dihitung ulang di heldStarted
        tahanSusulan.markAssessed(key, url)
        return false
    }

    /**
     * v0.36.527: halaman utama tab ditahan mulai dimuat ke [url] — jalur POST popunder di latar, yang tidak pernah
     * sampai ke shouldOverrideUrlLoading. Dinilai persis [PageEvents.started] jalur 525, plus BLOK/pola sejak v0.36.621.
     * v0.36.528: hop yang lolos selagi diawasi dicatat ok sekali — alamat yang sudah dinilai [heldNav]/NavGuard
     * ([TabHijack.sudahDinilai]) tidak dicatat ulang, jadi satu hop satu baris.
     */
    private fun heldStarted(view: WebView?, url: String?) {
        val v = view ?: return
        if (url == null || !url.startsWith("http")) return
        val key = System.identityHashCode(v)
        val diawasi = tabHijack.diawasi(key)
        val sudahDinilai = tabHijack.sudahDinilai(key, url)
        // v0.36.574 (BV1): tab asal tidak ditemukan = fail-closed seperti heldNav, jangan tebak mode tab aktif
        val openerTab = BrowserStore.tabs.firstOrNull { heldWebs.of(it)?.web === v }
        val openerIncognito = openerTab?.incognito ?: true
        // v0.36.670 (batch refactor 7): urutan POST latar satu pintu NavVerdict BAJAK_DULU
        val pageHostLatar = heldPageHost(openerTab)
        val hasil = NavVerdict.decide(
            NavVerdict.Urutan.BAJAK_DULU,
            bajak = {
                tabHijack.startedHeld(
                    key, url, AdBlock.enabled && AdBlock.navGuard,
                    AdBlock::hostOf, AdBlock::sameSite, AdBlock::isAllowed,
                    AdBlock::isTrustedLoginNav, AdBlock::isShare,
                )
            },
            rantai = {
                tabHijack.destChainStartedHeld(
                    key, url, AdBlock.enabled && AdBlock.navGuard,
                    android.os.SystemClock.elapsedRealtime(),
                    AdBlock::hostOf, AdBlock::sameSite, AdBlock::isAllowed,
                    AdBlock::isTrustedLoginNav, AdBlock::isShare, AdBlock::isLinkThrower,
                )
            },
            susulan = {
                tahanSusulan.startedHeld(
                    key, url, "", AdBlock.enabled && AdBlock.navGuard,
                    AdBlock::hostOf, AdBlock::sameSite, AdBlock::isAllowed,
                    AdBlock::isTrustedNav, AdBlock::isShare, AdBlock::isLinkThrower,
                )
            },
            blok = { !tahanSusulan.sudahDinilai(key, url) && AdBlock.shouldBlock(url, pageHostLatar) },
            pola = {
                !tahanSusulan.sudahDinilai(key, url) &&
                    NavGuard.shapeHeld(url, pageHostLatar, AdBlock.enabled && AdBlock.navGuard)
            },
        )
        if (hasil == NavVerdict.Hasil.LOLOS) {
            openerTab?.let { heldWebs.of(it) }?.urlLolos = url
            if (diawasi && !sudahDinilai) AdBlock.noteNav(url, false, false, false, "ok", incognito = openerIncognito) // v0.36.528: hop POST latar lolos tercatat sekali
            return
        }
        v.stopLoading()
        AdBlock.noteNav(url, false, false, false, hasil.label, incognito = openerIncognito)
        catatBrowser("navigasi_ditahan", url, openerIncognito)
        AdBlock.blockedOnPage.incrementAndGet()
        if ((hasil == NavVerdict.Hasil.BLOK || hasil == NavVerdict.Hasil.POLA) &&
            AdBlock.enabled && AdBlock.navGuard && !AdBlock.isAllowed(pageHostLatar)
        ) {
            tahanSusulan.noteTahan(key, pageHostLatar)
        }
        if (hasil == NavVerdict.Hasil.BAJAK) {
            if (!hijackHeld(v, url) && openerTab != null) {
                rememberBlockedPopup(url, openerIncognito)
                popup?.show(url, openerIncognito) // spanduk Buka seperti 520
                if (v.canGoBack()) v.goBack() // pulihkan halaman pembuka yang baru saja ditinggalkan POST
            }
        } else if (openerTab != null) {
            rememberBlockedPopup(url, openerIncognito)
            popup?.show(url, openerIncognito)
            if (v.canGoBack()) v.goBack()
        }
    }

    /**
     * v0.36.521 (pindah jejak): bajakan tab asal [view] ke [url] baru ditahan [NavGuard]. Kalau warisan popup-nya ada dan
     * pagar [TabHijack.bolehTutup] lolos, jejak pembuka digabung ke daftar Kembali tab tujuan ([BrowserStore.Tab.base] +
     * [BrowserStore.Tab.snap] supaya ikut tersimpan) lalu tab asal ditutup `undoable = false` dan user mendarat di tab
     * tujuan; slot tab bebas lagi tanpa kehilangan jejak Kembali. Penutupan lewat Handler utama: callback WebView tab asal
     * masih di tumpukan dan [TabOps.closeTab]/[TabOps.switchTab] mengganti WebView aktif (preseden [TabOps.closeBornPopup]);
     * di dalam post semua pagar dinilai ulang dari identitas tab, dan kalau batal spanduk Buka ditampilkan seperti 520.
     * false = tidak dijadwalkan, [NavGuard] menampilkan spanduk Buka.
     */
    private fun hijackHeld(view: WebView?, url: String): Boolean {
        val v = view ?: return false
        val warisan = tabHijack.peekWarisan(System.identityHashCode(v)) ?: return false
        val opener = if (v === web) curTab() else BrowserStore.tabs.firstOrNull { heldWebs.of(it)?.web === v } ?: return false
        val dest = BrowserStore.tabs.firstOrNull { it.key == warisan.destKey } ?: return false
        if (!TabHijack.bolehTutup(BrowserStore.tabs.size, true, true, opener === dest, opener.incognito == dest.incognito)) return false
        val gen = incognitoGen // v0.36.574 (BV1): post yang mendarat sesudah wipe tidak mengingat lagi popup sesi lama
        android.os.Handler(android.os.Looper.getMainLooper()).post {
            if (isFinishing || isDestroyed) return@post
            val oi = BrowserStore.tabs.indexOf(opener)
            val di = BrowserStore.tabs.indexOf(dest)
            if (!TabHijack.bolehTutup(BrowserStore.tabs.size, oi >= 0, di >= 0, opener === dest, opener.incognito == dest.incognito)) {
                rememberBlockedPopup(url, opener.incognito, gen)
                if (KonteksBasi.sesiSegar(opener.incognito, gen, incognitoGen)) {
                    popup?.show(url, opener.incognito) // batal menutup: spanduk Buka seperti 520, pengawasan tetap hidup
                }
                return@post
            }
            val baseBaru = TabHijack.gabungJejak(warisan.trail, dest.base, BrowserStore.MAX_BACK)
            dest.base.clear()
            dest.base.addAll(baseBaru)
            dest.snap = TabHijack.gabungJejak(warisan.trail, dest.snap, BrowserStore.MAX_BACK)
            tabHijack.forget(System.identityHashCode(v))
            if (oi == BrowserStore.cur) tabOps.switchTab(di) // mendarat di tab tujuan dulu, tab asal ditutup sebagai tab bukan-aktif
            val oi2 = BrowserStore.tabs.indexOf(opener)
            if (oi2 >= 0) tabOps.closeTab(oi2, undoable = false)
            AdBlock.noteNav(url, false, false, false, TabHijack.CLOSE_LABEL, incognito = opener.incognito)
            BrowserToast.makeText(this, getString(R.string.br_browser_hijack_closed), Toast.LENGTH_SHORT).show()
        }
        return true
    }

    private fun copyText(t: String) = LinkActions.copy(this, t)

    private fun shareText(t: String) = LinkActions.share(this, t)

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        folderPickManual?.let { outState.putBoolean(STATE_FOLDER_PICK_MANUAL, it) }
        // v0.36.652: Bundle sistem selamat dari kematian proses, sedangkan tab penyamaran tidak dipulihkan
        // dari disk. Menyimpan keadaannya di sini membuat halaman penyamaran termuat di profil biasa
        // sesudah proses mati. Tab penyamaran cukup dimuat ulang dari alamat tab di memori saat recreate.
        val normal = StartRoute.canSave(StartRoute.Wadah.BUNDLE_SISTEM, curTab().incognito)
        outState.putBoolean(StartRoute.STATE_WEB_STATE_NORMAL, normal)
        if (normal) web.saveState(outState)
    }

    // v0.36.287: isi onPause/onResume/onTrimMemory/onDestroy dipindah ke [BrowserLifecycle]; urutan dengan super tetap di sini
    override fun onPause() {
        life.paused()
        super.onPause()
    }

    // v0.36.622: fokus browser dilaporkan ke VaultClip, supaya sandi vault yang disalin dibersihkan sesudah 30 detik
    // walau user langsung pindah ke browser (dulu hanya VaultActivity/ComposeHostActivity yang melaporkan fokus).
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        VaultClip.onFocus(this, hasFocus)
    }

    override fun onResume() {
        super.onResume()
        life.resumed()
        CaptureScript.host.set(captureHost) // activity lain yang sempat memasang host lalu hancur tidak mematikan capture di sini
    }

    /**
     * v0.36.97: widget cari ([SearchWidgetActivity]) membuka browser dengan FLAG_ACTIVITY_SINGLE_TOP. Kalau browser masih hidup di
     * latar (belum diminimalkan), alamat barunya sampai ke sini (dibuka di tab baru), tanpa menumpuk activity kedua yang berebut
     * [BrowserStore] (WebView, tab, temuan) dengan yang pertama; itu sebabnya pencarian kedua dari widget dulu gagal.
     */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (sendToDownloader(intent)) return // v0.36.450: link TeraBox ke layar utama; tab dan intent browser yang sekarang tidak diubah
        setIntent(intent)
        // v0.36.671 (batch refactor 8): alamat baru satu pintu ExternalEntry NEW_INTENT
        (ExternalEntry.decide(
            ExternalEntry.Pintu.NEW_INTENT, intent.action, intent.dataString, intent.getStringExtra(EXTRA_URL),
            intent.getBooleanExtra(ActivityTargets.EXTRA_FORCE_NORMAL_TAB, false), recreate = false,
        ) as? ExternalEntry.Hasil.Buka)?.let { openGiven(it.url, it.forceNormal) }
    }

    /** v0.36.242: alamat dari widget cari tidak menimpa tab yang sedang berisi halaman. */
    private fun openGiven(url: String, forceNormal: Boolean = false) {
        if (curTab().url.isEmpty() && (!forceNormal || !curTab().incognito)) {
            go(url)
        } else if (forceNormal) {
            // v0.36.647 r3: login Drive tidak menimpa halaman dan tidak masuk profil penyamaran,
            // walau tab penuh: tab biasa kosong dipakai ulang, selain itu tab baru dipaksa
            val reuse = TabPlan.normalTabForLogin(
                BrowserStore.tabs.map { it.incognito }, BrowserStore.tabs.map { it.url }, BrowserStore.cur,
            )
            if (reuse >= 0 && reuse != BrowserStore.cur) {
                tabOps.switchTab(reuse)
                go(url)
            } else if (reuse == BrowserStore.cur) {
                go(url)
            } else {
                tabOps.newTab(url, incognito = false, forceNew = true)
            }
        } else {
            tabOps.newTab(url, incognito = curTab().incognito)
        }
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        life.trim(level)
    }

    override fun onDestroy() {
        CaptureScript.host.clear(captureHost)
        life.destroyed()
        super.onDestroy()
    }

    private fun shareUrl() = withPageUrl { shareText(it) }

    private fun copyPageUrl() = withPageUrl { copyText(it) }

    private fun withPageUrl(act: (String) -> Unit) {
        val u = web.url.orEmpty()
        if (u.isEmpty()) {
            BrowserToast.makeText(this, this.getString(R.string.br_browser_no_page), Toast.LENGTH_SHORT).show()
            return
        }
        act(u)
    }

    /**
     * Minimalkan: activity ditutup tapi WebView-nya dititipkan hidup di [ParkedWeb.view] (halaman, Kembali/Maju, gulir,
     * dan temuan tetap). Tombol Browser di Beranda memasangnya lagi tanpa muat ulang. Unduhan tetap jalan di service,
     * kendalinya di tab Antrean. Kalau proses app dimatikan sistem, tab dipulihkan dari simpanan ([BrowserStore.restoreTabs]) dan dimuat ulang dari alamatnya (Kembali/Maju tab selain yang aktif tidak ikut).
     */
    private fun minimize() {
        finish()
    }

    /**
     * v0.36.12: buka layar utama dari menu. Layar utama singleTask, jadi browser ini ikut ditutup dan WebView-nya dititipkan hidup
     * di [ParkedWeb.view] (sama seperti [GrabBanner.open]): tombol Browser di Beranda memasangnya lagi tanpa muat ulang.
     */
    private fun openHost(queue: Boolean) {
        val i = Intent().setClassName(this, ActivityTargets.COMPOSE_HOST)
        if (queue) i.putExtra(ActivityTargets.EXTRA_OPEN_QUEUE, true)
        startActivity(i)
    }

    /** Tutup sungguhan: WebView dan temuan dibuang (RAM lepas); tab tetap tersimpan, buka berikutnya memulihkan semuanya lalu memuat tab aktif. */
    private fun closeBrowser() {
        closing = true
        finish()
    }

    /** Tandai atau lepas tanda halaman yang sedang dibuka. */
    // ---------- mesin pencari, mode malam, hapus data, simpan halaman (v0.36.47) ----------

    private fun showSearchEngine() = BrowserDialogs.searchEngine(this)

    /** Mode malam/siang isi halaman ([NightMode]): berlaku langsung di halaman ini, dan di halaman lain begitu dimuat. */
    /** Bookmark dan Riwayat: satu panel layar penuh ([BrowserPanels.showLibrary]); ketuk = buka di tab ini. */
    private fun showBookmarks() = BrowserPanels.showLibrary(this, startOnBookmarks = true) { goUser(it) }

    private fun showHistory() = BrowserPanels.showLibrary(this, startOnBookmarks = false) { goUser(it) }

    private fun showSettings() = BrowserDialogs.downloadSettings(this)

    /**
     * v0.36.523: alamat yang diketik/dipilih user sendiri di tab aktif (kolom alamat, saran, Halaman awal, riwayat,
     * penanda): user mengambil alih tab pembuka lagi, pengawasan bajak tab asal untuk WebView aktif mati sebelum dimuat.
     * Jalur muat internal (pulih tab, tautan luar, tab penuh) tetap lewat [go] dan tidak membatalkan apa pun.
     */
    private fun goUser(input: String) {
        tabHijack.userTookOver(System.identityHashCode(web))
        tahanSusulan.userTookOver(System.identityHashCode(web)) // v0.36.598: alamat pilihan user sendiri mematikan pengawasan susulan
        // v0.36.602: magnet yang diketik/ditempel user sendiri dilempar ke app torrent, bukan dicari/dimuat;
        // tidak ada app = toast, fallback https intent (kalau ada) dimuat seperti alamat pilihan user biasa.
        // v0.36.671 (batch refactor 8): keputusan magnet ketikan satu pintu AppLinkGate KETIK
        val app = (AppLinkGate.decide(
            AppLinkGate.Pintu.KETIK, input, true, null, null,
        ) as? AppLinkGate.Hasil.Buka)?.target
        if (app != null) {
            val opened = AppLink.open(this, app)
            AdBlock.noteNav(app.url, true, false, true, if (opened) "TORRENT" else "TORRENT-GAGAL", incognito = curTab().incognito)
            if (!opened) {
                val back = app.fallback
                if (back != null) go(back) else BrowserToast.makeText(this, getString(R.string.br_browser_torrent_missing), Toast.LENGTH_SHORT).show()
            }
            return
        }
        go(input)
    }

    /** Teks kolom alamat -> alamat: sudah berskema dipakai apa adanya, mirip domain ditambah https://, selain itu dicari. */
    private fun go(input: String) {
        val t = input.trim()
        if (t.isEmpty()) return
        val url = UrlSuggest.toUrl(t) { BrowserStore.searchUrl(this, it) } // v0.36.47: mesin pencari pilihan user (menu Mesin pencari), bawaan DuckDuckGo
        showStart(false)
        recovery.cancel() // v0.36.98: user memuat alamat lain: pengawas pemulihan tidak berlaku
        fbHome.cancel()
        curTab().url = url // langsung, supaya tab yang diminimalkan sebelum onPageStarted tidak dikira tab baru
        tabHijack.markAssessed(System.identityHashCode(web), url); tahanSusulan.markAssessed(System.identityHashCode(web), url) // v0.36.525/598: go() muat internal/user, bukan bajakan tak tercatat
        PageAutoplay.apply(web, url) // v0.36.158: alamat diketik langsung: host sudah diketahui sebelum dimuat
        verticalGate.pageStarted(UrlSuggest.isVerticalFeed(url), !MediaPolicy.requiresGesture(AdBlock.hostOf(url), url)) // v0.36.241
        web.loadUrl(url)
    }

    private inner class Client : WebViewClient() {
        override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest?): WebResourceResponse? =
            requestTap.intercept(view, request) // v0.36.283: dipindah ke [RequestTap]

        override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean =
            navGuard.shouldOverride(view, request) // v0.36.283: dipindah ke [NavGuard]

        // v0.36.286: lima panggilan balik halaman di bawah dipindah ke [PageEvents]
        override fun onRenderProcessGone(view: WebView?, detail: RenderProcessGoneDetail?): Boolean = pageEvents.renderGone(view)

        override fun onPageCommitVisible(view: WebView?, url: String?) = pageEvents.commitVisible(view, url)

        override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) = pageEvents.started(view, url)

        // halaman satu-layar (SPA) berganti alamat tanpa onPageStarted; TeraBox begitu saat membuka share
        override fun doUpdateVisitedHistory(view: WebView?, url: String?, isReload: Boolean) = pageEvents.historyUpdated(view, url, isReload)

        override fun onPageFinished(view: WebView?, url: String?) = pageEvents.finished(view, url)

        override fun onReceivedError(view: WebView?, request: WebResourceRequest?, error: WebResourceError?) =
            pageEvents.receivedError(request)

    }

    private fun refresh() {
        updateNav()
        foundButton.update(sniffOn, onStart)
        downloadBanner.update()
        grabBanner.update(pageUrl)
    }

    /** Ketuk tombol mengambang: pengintai mati -> nyalakan; nyala -> daftar temuan. */
    private fun onFoundTap() {
        if (!sniffOn) setSniff(true) else openList()
    }

    private fun toggleSniff() = setSniff(!sniffOn)

    /** Nyalakan/matikan pengintai untuk tab aktif saja. Mati = daftar temuan, spanduk Unduh, dan pengukuran ukuran dibuang. */
    private fun setSniff(on: Boolean) {
        if (sniffOn == on) return
        sniffOn = on
        curTab().sniff = on
        hits.clear()
        collector.resetDisguised()
        fbTracks.clear()
        dismissed.clear()
        if (on) {
            BrowserToast.makeText(this, this.getString(R.string.br_browser_sniffer_on_toast), Toast.LENGTH_LONG).show()
            collector.scanDom(null) // video yang sudah ada di halaman
        } else {
            BrowserToast.makeText(this, this.getString(R.string.br_browser_sniffer_off_toast), Toast.LENGTH_SHORT).show()
        }
        refresh()
    }

    private fun openList() {
        // pindai elemen media dulu supaya daftar yang tampil paling baru
        collector.markAdVideos { collector.scanDom { hitList.show() } }
    }

    // ---------- antrean langsung dari browser (v0.36.4) ----------

    private fun headersFor(url: String, referer: String, halaman: String = referer): Map<String, String> {
        val incognito = curTab().incognito
        val cm = Incognito.cookies(incognito)
        // v0.36.685: tangkap cookie tujuan DAN halaman asal (referer beku pemanggil, lalu halaman
        // aktif) dari profil tab yang sama; asal hanya melengkapi bila sesama situs dengan tujuan
        // dan tidak turun HTTPS ke HTTP (cookie host-only asal tidak terbaca dari subdomain tujuan).
        // v0.36.734 (R2 sweep v732): asal beku pemanggil tidak dicampur halaman aktif;
        // cookie/Referer tab yang sudah navigasi sendiri tidak ikut titipan
        val asalHalaman = halaman.ifEmpty { pageUrl }
        val asal = listOf(referer, asalHalaman).filter { it.isNotEmpty() }.distinct()
            .filter { RequestHeaders.cookieAsalBoleh(url, it, AdBlock::sameSite) }
        val dariFrame = FrameRef.headersFor(url, asalHalaman, incognito)
        val asalRef = UrlHost.webOrigin(referer.ifEmpty { asalHalaman })
        // tanpa Referer = cabang fallback; Origin harus cocok dengan Referer (iframe tak terlapor
        // jangan sampai Referer frame tapi Origin halaman utama)
        val frame = if ("Referer" !in dariFrame && dariFrame["Origin"] != asalRef) emptyMap<String, String>() else dariFrame
        return RequestHeaders.compose(
            web.settings.userAgentString,
            referer,
            asalHalaman,
            frame, // v0.36.48: iframe lintas situs: Referer/Origin milik frame player, bukan halaman utama
            RequestHeaders.cookieGabungan(listOf(cm.getCookie(url)) + asal.map { cm.getCookie(it) }),
        )
    }

    /** Buka pemilih folder; [then] dijalankan kalau user memilih. */
    private fun choosePickFolder(then: (() -> Unit)?) {
        if (SaveFolder.current(this) == null && Prefs.lastFolder(this) != null) {
            BrowserToast.makeText(this, R.string.folder_saved_gone, Toast.LENGTH_LONG).show() // v0.36.91: kasih tahu kenapa ditanya lagi
        }
        afterFolder = then
        folderPickManual = then == null
        try {
            pickFolder.launch(SaveFolder.current(this) ?: Prefs.lastFolder(this)?.let { Uri.parse(it) })
        } catch (_: Exception) {
            afterFolder = null
            folderPickManual = null
            BrowserToast.makeText(this, this.getString(R.string.br_browser_folder_picker_fail), Toast.LENGTH_SHORT).show()
        }
    }

    private fun hostOf(url: String): String = PageHost.of(url)

    companion object {
        const val EXTRA_URL = "url"
        private const val STATE_FOLDER_PICK_MANUAL = "folderPickManual"
    }
}
