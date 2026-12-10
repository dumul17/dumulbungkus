package app.dumulbungkus.ui

import androidx.compose.foundation.layout.fillMaxWidth
import android.Manifest
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalView
import androidx.compose.runtime.DisposableEffect
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import net.openid.appauth.AuthorizationService
import app.dumulbungkus.CookieStore
import app.dumulbungkus.DriveAuth
import app.dumulbungkus.DriveSource
import app.dumulbungkus.DownloadHub
import app.dumulbungkus.DownloadUi
import app.dumulbungkus.LinkFinder
import app.dumulbungkus.LoginActivity
import app.dumulbungkus.MainViewModel
import app.dumulbungkus.Prefs
import app.dumulbungkus.Sessions
import app.dumulbungkus.Sources
import app.dumulbungkus.TabRequest
import app.dumulbungkus.UpdateCheck
import app.dumulbungkus.UpdateInfo
import app.dumulbungkus.Updater
import app.dumulbungkus.R
import app.dumulbungkus.ResumeUi
import app.dumulbungkus.RetryPlan
import app.dumulbungkus.WebFetchActivity
import app.dumulbungkus.WebFetchHub

/**
 * Layar utama aplikasi (launcher) dan penerima menu Bagikan. Tab Beranda (link dan pilih file) dan Antrean (unduhan
 * yang berjalan, Fase 1b-1); tab Lainnya berisi Tentang dan Lisensi (Fase 2). Antar tab bisa digeser kiri-kanan selain diketuk (Fase 1b-4).
 * Tombol Download, pemilih lokasi, dan izin notifikasi ada di sini (butuh launcher Activity); alurnya di [DownloadFlow].
 */
class ComposeHostActivity : ComponentActivity() {
    companion object {
        /** Penanda di intent notifikasi: buka tab Antrean. */
        const val EXTRA_OPEN_QUEUE = "open_queue"

        /** Penanda di intent tombol Batal notifikasi: tampilkan dialog konfirmasi batal (v0.35.26). */
        const val EXTRA_ASK_CANCEL = "ask_cancel"

        /** Pelengkap EXTRA_ASK_CANCEL (v0.35.73): id item yang diwakili notifikasi; -1 = item aktif pertama. */
        const val EXTRA_CANCEL_ITEM = "cancel_item"
    }

    private val vm: MainViewModel by viewModels()

    /** Cadangan saat TeraBox minta verifikasi: daftar file diambil lewat halaman web. */
    private val webFetch = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { r ->
        val info = WebFetchHub.take()
        val ru = vm.resumeUi
        if (ru is ResumeUi.Web) {
            // dibuka dari panel Lanjutkan (v0.35.65): hasilnya kembali ke panel, bukan ke Beranda
            if (r.resultCode == RESULT_OK && info != null) vm.resumeWebInfo(ru, info) else vm.resumeWebFailed(ru)
        } else if (r.resultCode == RESULT_OK && info != null) {
            vm.useWebInfo(info)
        } else {
            vm.webFailed()
        }
    }

    /** v0.35.66: Login ulang dari galat Cek/Lanjutkan; sesudah login tersimpan, yang tadi gagal diulang otomatis. */
    private val reloginLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { r -> vm.afterRelogin(r.resultCode == RESULT_OK) }

    /** Hapus sesi lama lalu buka layar login. Terkunci selama ada unduhan (sama seperti menu akun). */
    private fun startRelogin() {
        if (DownloadHub.isRunning) {
            vm.reloginFor = null
            Toast.makeText(this, R.string.relogin_busy, Toast.LENGTH_LONG).show()
            return
        }
        CookieStore.signOut(this)
        reloginLauncher.launch(Intent(this, LoginActivity::class.java))
    }

    /** Naik tiap status login Google berubah: layar membaca ulang ikon akunnya. */
    private var googleRev by mutableIntStateOf(0)

    /** Login Google (izin baca Drive) lewat browser: AppAuth membuka halaman login, [DriveAuth.finish] menukar kodenya. */
    private val googleAuth = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { r ->
        lifecycleScope.launch {
            val err = DriveAuth.finish(this@ComposeHostActivity, r.data)
            googleRev++
            Toast.makeText(
                this@ComposeHostActivity,
                if (err == null) getString(R.string.google_login_ok) else getString(R.string.google_login_fail, err),
                Toast.LENGTH_LONG,
            ).show()
        }
    }

    private var authService: AuthorizationService? = null

    /** Ikon akun di link Drive: buka halaman login Google di browser. */
    private fun startGoogleLogin() {
        try {
            val svc = authService ?: AuthorizationService(this).also { authService = it }
            googleAuth.launch(DriveAuth.authIntent(svc))
        } catch (e: Exception) {
            Toast.makeText(
                this,
                getString(R.string.google_login_fail, e.message ?: e.javaClass.simpleName),
                Toast.LENGTH_LONG,
            ).show()
        }
    }

    override fun onDestroy() {
        authService?.dispose()
        authService = null
        super.onDestroy()
    }

    private val flow by lazy { DownloadFlow(this, vm, askThenPick = { askThenPick() }, pickOldZip = { launchOldZipPicker() }) }

    /** Pemilih zip lama untuk dilanjutkan (hasil unduhan yang gagal, terpotong, atau app ditutup paksa). */
    private val pickOldZip = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { r ->
        val uri = r.data?.data
        if (r.resultCode == RESULT_OK && uri != null) flow.onOldZipPicked(uri)
    }

    private fun launchOldZipPicker() {
        pickOldZip.launch(
            Intent(Intent.ACTION_OPEN_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE)
                .setType("*/*")
                .putExtra(
                    Intent.EXTRA_MIME_TYPES,
                    arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream"),
                )
                .addFlags(
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or
                        Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
                        Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION,
                ),
        )
    }

    /** Pemilih lokasi simpan: user menentukan nama dan folder file .zip. */
    private val pickZip = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/zip"),
    ) { uri ->
        if (uri != null) {
            flow.startZip(uri)
        } else {
            // batal memilih lokasi
            vm.retryInfo = null
            vm.resumeCtx = null
        }
    }

    /** Pemilih folder tujuan (mode tanpa zip). Di Android 11+ folder Download dan root penyimpanan tidak bisa dipilih. */
    private val pickFolder = registerForActivityResult(
        ActivityResultContracts.OpenDocumentTree(),
    ) { uri ->
        // v0.35.54: Back dari pemilih folder Lanjutkan balik ke dialog ringkasan; hilang hanya lewat Batal di dialog
        val back = vm.pickBack
        vm.pickBack = null
        if (uri != null) {
            flow.startFolder(uri)
        } else {
            vm.resumeCtx = null
            if (back != null) vm.pendingDialog = back
        }
    }

    /** Pemilih folder zip (mode zip tanpa tanya lokasi): folder diingat, zip berikutnya langsung dibuat di sana. */
    private val pickZipFolder = registerForActivityResult(
        ActivityResultContracts.OpenDocumentTree(),
    ) { uri ->
        if (uri != null) flow.onZipFolderPicked(uri)
    }

    /** Izin notifikasi (Android 13+). Ditolak pun unduhan tetap jalan, hanya tanpa notifikasi. */
    private val askNotification = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { openPicker() }

    /** Tombol Download: izin notifikasi dulu (kalau perlu), lalu pemilih lokasi. */
    private fun onDownload() {
        // v0.35.14: Download tidak lagi terkunci saat ada unduhan; yang baru masuk antrean (lokasi dipilih sekarang)
        val info = vm.check.value.info ?: return
        if (vm.selectedInfo() == null) return
        vm.retryInfo = null // unduhan baru, bukan coba ulang
        vm.resumeCtx = null // dan bukan Lanjutkan dari catatan (v0.35.50)
        // v0.35.16: zip yang sama sudah berjalan atau menunggu: tahan sebelum pemilih lokasi (tidak ada zip kembar)
        if (vm.reselect?.let { Sessions.sameLink(it.session.link, vm.currentLink) } != true && flow.isZipDuplicate()) {
            Toast.makeText(this, R.string.queue_duplicate_zip, Toast.LENGTH_SHORT).show()
            return
        }
        // "Pilih ulang": link masih sama = lanjut ke folder catatan, apa pun toggle "Simpan ke folder" (v0.35.42)
        val re = vm.reselect
        vm.reselect = null
        if (re != null && Sessions.sameLink(re.session.link, vm.currentLink)) vm.resumeFolder = re.old
        vm.pendingName = DownloadFlow.zipFileName(info)
        if (flow.needsNotificationPermission()) {
            askNotification.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            openPicker()
        }
    }

    /**
     * Langkah setelah izin notifikasi: coba ulang mode folder langsung jalan (folder sudah dikenal), coba ulang zip
     * membuka pemilih zip baru (zip gabungan), selain itu pemilih lokasi biasa (folder atau file zip).
     */
    private fun openPicker() {
        val retry = vm.retryInfo
        val resumeFolder = vm.resumeFolder
        vm.resumeFolder = null
        val forcePick = vm.forcePickFolder
        vm.forcePickFolder = false
        val back = vm.resumeBack // v0.35.54: hanya dua jalan Lanjutkan di bawah yang boleh membawanya ke pemilih
        vm.resumeBack = null
        vm.pickBack = null
        when {
            forcePick -> {
                vm.pickBack = back
                pickFolder.launch(null)
            }
            // Lanjutkan dari catatan mode folder: folder dari catatan (kalau tidak bisa dipakai lagi: pemilih folder)
            resumeFolder != null -> flow.startFolderAt(resumeFolder) {
                vm.pickBack = back
                pickFolder.launch(null)
            }
            retry != null && retry.folder -> {
                vm.retryInfo = null
                flow.startFolderRetry(retry)
            }
            // v0.35.19: zip gabungan langsung dibuat di folder zip tersimpan; pemilih hanya kalau tidak bisa
            retry != null -> flow.startZipRetryAuto { pickZip.launch(vm.pendingName) }
            // v0.35.62: Opsi \"Tanya lokasi folder tiap kali\": pemilih folder selalu terbuka (pilihannya tetap diingat)
            Prefs.toFolder(this) && Prefs.askFolderLocation(this) -> pickFolder.launch(null)
            // folder terakhir masih bisa dipakai: langsung ke sana, tanpa pemilih (Opsi: Ganti folder)
            Prefs.toFolder(this) -> flow.startFolderAt(Prefs.lastFolder(this)?.let { Uri.parse(it) }) { pickFolder.launch(null) }
            // Opsi "Tanya lokasi zip tiap kali": pemilih file seperti sebelum v0.31.0
            Prefs.askZipLocation(this) -> pickZip.launch(vm.pendingName)
            // folder zip tersimpan: zip langsung dibuat di sana; belum ada atau rusak: pilih folder dulu
            else -> flow.startZipAuto {
                Toast.makeText(this, R.string.zip_folder_pick_hint, Toast.LENGTH_LONG).show()
                pickZipFolder.launch(null)
            }
        }
    }

    /** Tombol Coba ulang di kartu hasil: bahan coba ulang dari hasil itu, lalu izin notifikasi dan pemilih. */
    private fun onRetry(retry: RetryPlan) {
        vm.resumeCtx = null // v0.35.50: bahan Lanjutkan yang tersisa (batal di tengah jalan) tidak ikut Coba ulang
        if (retry.gone) { // v0.35.29: zip sumber hilang, Unduh penuh ulang lewat catatan unduhan
            flow.redoFull(retry)
            return
        }
        vm.retryInfo = retry
        if (!retry.folder) vm.pendingName = flow.retryZipName(retry.source)
        askThenPick()
    }

    /** Izin notifikasi dulu (kalau perlu), lalu pemilih lokasi. Dipakai Coba ulang dan Lanjutkan dari zip lama. */
    private fun askThenPick() {
        if (flow.needsNotificationPermission()) {
            askNotification.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            openPicker()
        }
    }

    /** Tap notifikasi unduhan: buka tab Antrean. */
    private fun handleOpenQueue(intent: Intent?) {
        val i = intent ?: return
        if (i.getBooleanExtra(EXTRA_OPEN_QUEUE, false)) {
            i.removeExtra(EXTRA_OPEN_QUEUE) // sekali saja; tidak diulang setelah recreate
            vm.tabRequest = TabRequest(HostTab.Antrean.ordinal)
        }
        if (i.getBooleanExtra(EXTRA_ASK_CANCEL, false)) {
            i.removeExtra(EXTRA_ASK_CANCEL)
            val item = i.getLongExtra(EXTRA_CANCEL_ITEM, -1L)
            i.removeExtra(EXTRA_CANCEL_ITEM)
            flow.askCancel(item.takeIf { it != -1L })
        }
    }

    /**
     * Link dari menu Bagikan (ACTION_SEND) atau dari ketukan link TeraBox di app lain (ACTION_VIEW, v0.35.105):
     * isi kolom lalu langsung Cek (dan pindah ke Beranda, tempat Cek terlihat).
     */
    private fun handleShare(intent: Intent?) {
        val i = intent ?: return
        val link = when (i.action) {
            Intent.ACTION_SEND -> LinkFinder.find(i.getStringExtra(Intent.EXTRA_TEXT))
            Intent.ACTION_VIEW -> LinkFinder.find(i.dataString)
            else -> return
        }
        if (link == null) {
            Toast.makeText(this, R.string.share_no_link, Toast.LENGTH_LONG).show()
            return
        }
        if (vm.useLink(link)) {
            vm.tabRequest = TabRequest(HostTab.Beranda.ordinal)
        } else {
            Toast.makeText(this, R.string.busy_check, Toast.LENGTH_SHORT).show()
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleShare(intent)
        handleOpenQueue(intent)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) offerClipboardLink()
    }

    /**
     * Tawarkan link TeraBox yang baru disalin (kartu di layar Unduh). Di Android 12+ membaca isi clipboard
     * memunculkan toast sistem, jadi isinya hanya dibaca kalau clipboard berubah (dicek lewat timestamp).
     */
    private fun offerClipboardLink() {
        if (vm.check.value.loading) return
        val cm = getSystemService(ClipboardManager::class.java)
        val desc = cm.primaryClipDescription ?: return
        if (!desc.hasMimeType(ClipDescription.MIMETYPE_TEXT_PLAIN) &&
            !desc.hasMimeType(ClipDescription.MIMETYPE_TEXT_HTML)
        ) {
            return
        }
        if (Build.VERSION.SDK_INT >= 26) {
            val stamp = desc.timestamp
            if (stamp == vm.lastClipStamp) return
            vm.lastClipStamp = stamp
        }
        val text = cm.primaryClip?.takeIf { it.itemCount > 0 }
            ?.getItemAt(0)?.coerceToText(this)?.toString()
        val link = LinkFinder.find(text) ?: return
        if (link == vm.lastOfferedLink || link == vm.linkText.trim()) return
        vm.lastOfferedLink = link
        vm.clipOffer = link
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        flow.sweepEmptyZips() // v0.35.17: zip 0B sisa proses yang mati (sekali per proses)
        // dibuka lewat menu Bagikan; hanya saat pertama dibuat supaya tidak diulang setelah recreate
        if (savedInstanceState == null) {
            handleShare(intent)
            handleOpenQueue(intent)
        }
        setContent {
            DumulBungkusTheme {
                HostScreen(
                    vm = vm,
                    flow = flow,
                    onDownload = { onDownload() },
                    onRetry = { onRetry(it) },
                    onExit = { finish() },
                    onGoogleLogin = { startGoogleLogin() },
                    googleRev = googleRev,
                    onLaunchWeb = { url ->
                        webFetch.launch(Intent(this, WebFetchActivity::class.java).putExtra("url", url))
                    },
                    onRelogin = { startRelogin() },
                )
            }
        }
    }
}

/** Urutan tab = urutan di navigasi bawah; [ordinal] dipakai [TabRequest]. */
internal enum class HostTab(@StringRes val label: Int, @DrawableRes val icon: Int) {
    Beranda(R.string.tab_beranda, R.drawable.ic_home),
    Antrean(R.string.tab_antrean, R.drawable.ic_download),
    Berkas(R.string.tab_berkas, R.drawable.ic_folder),
    Lainnya(R.string.tab_lainnya, R.drawable.ic_more_vert),
}

/** Jeda maksimal antara dua ketukan Kembali di Beranda supaya dihitung sebagai niat keluar. */
private const val BACK_EXIT_WINDOW_MS = 2000L

/** Nama versi yang terpasang, atau "?" kalau tidak terbaca. */
@Composable
private fun appVersion(): String {
    val ctx = LocalContext.current
    return remember {
        try {
            ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName
        } catch (_: Exception) {
            null
        } ?: "?"
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HostScreen(
    vm: MainViewModel,
    flow: DownloadFlow,
    onDownload: () -> Unit,
    onRetry: (RetryPlan) -> Unit,
    onExit: () -> Unit,
    onGoogleLogin: () -> Unit,
    googleRev: Int,
    onLaunchWeb: (String) -> Unit,
    onRelogin: () -> Unit,
) {
    val ctx = LocalContext.current
    val tabs = HostTab.values()
    // geser kiri-kanan dan ketuk ikon sama-sama lewat pager; halaman aktifnya selamat dari recreate
    val pagerState = rememberPagerState(initialPage = HostTab.Beranda.ordinal) { tabs.size }
    val scope = rememberCoroutineScope()
    // pindah tab dengan animasi (ketuk ikon, tombol di layar); perpindahan otomatis memakai scrollToPage
    val goTo: (Int) -> Unit = { page -> scope.launch { pagerState.animateScrollToPage(page) } }
    // status gulir daftar file dipegang di sini: halaman Beranda dilepas dari komposisi saat pager jauh darinya, jadi
    // kalau dipegang di dalamnya, daftar kembali ke atas tiap kembali dari tab lain
    val homeListState = rememberLazyListState()
    val onHome = pagerState.currentPage == HostTab.Beranda.ordinal
    // tombol Kembali: dari Antrean atau Lainnya ke Beranda; di Beranda harus dua kali dalam 2 detik untuk keluar.
    // Dialog dan sheet adalah jendela sendiri dan menangani Kembali lebih dulu, jadi tidak lewat sini
    var lastBackAt by remember { mutableLongStateOf(0L) }
    BackHandler(enabled = !onHome) { goTo(HostTab.Beranda.ordinal) }
    BackHandler(enabled = onHome) {
        val now = SystemClock.elapsedRealtime()
        if (now - lastBackAt <= BACK_EXIT_WINDOW_MS) {
            onExit()
        } else {
            lastBackAt = now
            Toast.makeText(ctx, R.string.back_again, Toast.LENGTH_SHORT).show()
        }
    }
    // pill top bar (1b-5): dialog Riwayat dibuka dari ikonnya, tampil di UnduhScreen; status login dibaca ulang tiap
    // layar kembali terlihat (mis. setelah menutup layar Login)
    var showHistory by rememberSaveable { mutableStateOf(false) }
    var loggedIn by remember { mutableStateOf(CookieStore.load(ctx).isNotEmpty()) }
    // login Google (link Drive): ikon akun yang sama, status dan labelnya mengikuti sumber link yang sedang diketik
    var googleIn by remember { mutableStateOf(DriveAuth.signedIn(ctx)) }
    var askLogout by remember { mutableStateOf(false) }
    // menu akun dari lonceng di pill; ditutup kalau pindah dari Beranda supaya tidak terbuka sendiri saat kembali
    var menuOpen by remember { mutableStateOf(false) }
    var askTeraLogout by remember { mutableStateOf(false) }
    LaunchedEffect(onHome) { if (!onHome) menuOpen = false }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        loggedIn = CookieStore.load(ctx).isNotEmpty()
        googleIn = DriveAuth.signedIn(ctx)
    }
    LaunchedEffect(googleRev) { googleIn = DriveAuth.signedIn(ctx) }
    // pembaruan dari GitHub Releases: cek otomatis sekali tiap app dibuka (dibatasi per 6 jam), cek manual dari tab Lainnya
    var update by remember { mutableStateOf<UpdateInfo?>(null) }
    var checkingUpdate by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        val now = System.currentTimeMillis()
        if (Prefs.updateAuto(ctx) && now - Prefs.updateLastCheck(ctx) >= Updater.AUTO_EVERY_MS) {
            val r = Updater.check(ctx, Prefs.updateBeta(ctx))
            if (r !is UpdateCheck.Failed) Prefs.setUpdateLastCheck(ctx, now)
            if (r is UpdateCheck.Available && r.info.version != Prefs.updateSkip(ctx)) update = r.info
        }
    }
    val checkUpdateNow: () -> Unit = {
        if (!checkingUpdate) {
            checkingUpdate = true
            scope.launch {
                val r = Updater.check(ctx, Prefs.updateBeta(ctx))
                checkingUpdate = false
                when (r) {
                    is UpdateCheck.Available -> update = r.info
                    UpdateCheck.UpToDate -> Toast.makeText(ctx, R.string.update_uptodate, Toast.LENGTH_SHORT).show()
                    is UpdateCheck.Failed ->
                        Toast.makeText(ctx, ctx.getString(R.string.update_check_fail, r.reason), Toast.LENGTH_LONG).show()
                }
            }
        }
    }
    update?.let { info -> UpdateDialog(info = info, onClose = { update = null }) }
    val onDrive by remember { derivedStateOf { Sources.idOf(vm.linkText) == DriveSource.id } }
    // permintaan pindah tab dari luar (Bagikan, tap notifikasi, Lanjutkan dari zip lama yang perlu Cek)
    // scrollToPage dulu, baru penanda dikosongkan: mengosongkannya mengganti kunci efek ini dan membatalkannya
    LaunchedEffect(vm.tabRequest) {
        vm.tabRequest?.let {
            pagerState.scrollToPage(it.tab)
            vm.tabRequest = null
        }
    }
    // unduhan selesai (di tab mana pun): tawarkan hapus zip lama kalau ini hasil coba ulang. Sekali per hasil:
    // flow mengosongkan ResultItem.oldZip, jadi recreate atau kembali ke layar ini tidak memunculkannya lagi.
    // Satu dialog sekali; hasil lain yang menunggu diproses begitu dialog ditutup
    val results by DownloadHub.results.collectAsStateWithLifecycle()
    // catatan unduhan diubah oleh service (Batal lalu Hapus): daftar yang membaca Sessions ikut dibaca ulang (v0.35.27)
    val sessionsTick by DownloadHub.sessionsTick.collectAsStateWithLifecycle()
    LaunchedEffect(sessionsTick) { if (sessionsTick > 0) vm.sessionsRev++ }
    LaunchedEffect(results, vm.pendingDialog) {
        if (vm.pendingDialog == null) results.firstOrNull { it.oldZip != null }?.let { flow.onFinished(it) }
    }
    // unduhan benar-benar mulai (lewat pemilih lokasi, dialog ruang, dialog Wi-Fi): pindah ke Antrean, kalau tidak
    // user tidak melihat apa pun terjadi setelah menekan Download. Sekali per unduhan, tidak diulang setelah recreate
    val running by DownloadHub.anyRunning.collectAsStateWithLifecycle() // v0.35.72 (5c-4b)
    var wasRunning by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(running) {
        val started = running && !wasRunning
        wasRunning = running
        if (started) pagerState.scrollToPage(HostTab.Antrean.ordinal)
    }
    // zip lama yang menunggu Cek link-nya (Lanjutkan dari zip lama, otomatis): lanjutkan begitu hasil Cek ada
    val chk by vm.check.collectAsStateWithLifecycle()
    LaunchedEffect(chk) { flow.onCheckChanged(chk) }
    // v0.35.50 (ResumeJob): kelanjutan panel proses Lanjutkan. Di sini (bukan di ViewModel) karena butuh dialog, pemilih
    // lokasi, dan toast; kunci efek = keadaan panel, jadi layar yang dibuat ulang di tengah jalan memulai tahap itu lagi
    // (ringkasan folder hanya membaca, aman diulang)
    val resume = vm.resumeUi
    LaunchedEffect(resume) {
        when (resume) {
            is ResumeUi.Checked -> flow.onResumeChecked(resume)
            is ResumeUi.CheckingFolder -> flow.runFolderSummary(resume)
            is ResumeUi.Web -> if (vm.claimResumeWeb(resume)) {
                val raw = (app.dumulbungkus.LinkFinder.find(resume.req.session.link) ?: resume.req.session.link).trim()
                onLaunchWeb(if (raw.startsWith("http", ignoreCase = true)) raw else "https://$raw")
            }
            else -> Unit
        }
    }
    // sekali per hasil Cek yang butuh verifikasi: buka halaman web (penandanya di ViewModel). Di sini, bukan di
    // Beranda, supaya tetap jalan kalau Cek dimulai saat tab lain yang terbuka
    LaunchedEffect(chk) {
        if (vm.claimWebLaunch(chk)) {
            val raw = vm.currentLink.trim()
            onLaunchWeb(if (raw.startsWith("http", ignoreCase = true)) raw else "https://$raw")
        }
    }
    if (askLogout) {
        AlertDialog(
            onDismissRequest = { askLogout = false },
            title = { Text(stringResource(R.string.google_logout_title)) },
            text = { Text(stringResource(R.string.google_logout_msg, DriveAuth.email(ctx).ifEmpty { "Google" })) },
            confirmButton = {
                TextButton(onClick = {
                    DriveAuth.signOut(ctx)
                    googleIn = false
                    askLogout = false
                }) { Text(stringResource(R.string.google_logout_yes)) }
            },
            dismissButton = {
                TextButton(onClick = { askLogout = false }) { Text(stringResource(R.string.btn_cancel)) }
            },
        )
    }
    if (askTeraLogout) {
        AlertDialog(
            onDismissRequest = { askTeraLogout = false },
            title = { Text(stringResource(R.string.terabox_logout_title)) },
            text = { Text(stringResource(R.string.terabox_logout_msg)) },
            confirmButton = {
                TextButton(onClick = {
                    CookieStore.signOut(ctx)
                    loggedIn = false
                    askTeraLogout = false
                }) { Text(stringResource(R.string.google_logout_yes)) }
            },
            dismissButton = {
                TextButton(onClick = { askTeraLogout = false }) { Text(stringResource(R.string.btn_cancel)) }
            },
        )
    }
    // landscape: tinggi layar sempit, jadi tab pindah dari bawah ke rel di sisi kiri
    val cfg = LocalConfiguration.current
    val landscape = cfg.screenWidthDp > cfg.screenHeightDp
    // keyboard terbuka: di landscape keyboard menutup lebih dari separuh layar, jadi top bar dan rel disembunyikan sementara
    var imeOpen by remember { mutableStateOf(false) }
    val rootView = LocalView.current
    DisposableEffect(rootView) {
        val decor = rootView.rootView
        ViewCompat.setOnApplyWindowInsetsListener(decor) { v, insets ->
            imeOpen = insets.isVisible(WindowInsetsCompat.Type.ime())
            ViewCompat.onApplyWindowInsets(v, insets)
        }
        onDispose { ViewCompat.setOnApplyWindowInsetsListener(decor, null) }
    }
    val hideChrome = landscape && imeOpen
    Box(Modifier.fillMaxSize()) {
    AmbientBackground()
    Scaffold(
        containerColor = Color.Transparent,
        // Scaffold transparan tidak punya warna isi bawaan: tanpa ini teks tanpa warna eksplisit jatuh ke hitam
        contentColor = MaterialTheme.colorScheme.onBackground,
        topBar = {
            if (!hideChrome) TopAppBar(
                title = { Text(stringResource(R.string.app_name)) },
                navigationIcon = {
                    Icon(
                        painter = painterResource(R.drawable.ic_bungkus),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(start = 16.dp, end = 4.dp).size(28.dp),
                    )
                },
                // pill hanya di Beranda; selama ada unduhan berjalan atau Cek berjalan, ikonnya nonaktif (seperti tombolnya dulu)
                actions = {
                    AnimatedVisibility(visible = onHome, enter = fadeIn(), exit = fadeOut()) {
                        HomePill(
                            loggedIn = if (onDrive) googleIn else loggedIn,
                            loginCdOk = if (onDrive) R.string.login_google_cd_ok else R.string.login_cd_ok,
                            loginCdNo = if (onDrive) R.string.login_google_cd_no else R.string.login_cd_no,
                            historyEnabled = !chk.loading,
                            onHistory = { showHistory = true },
                            onBell = { menuOpen = true },
                            accountMenu = {
                                AccountMenu(
                                    expanded = menuOpen,
                                    onDismiss = { menuOpen = false },
                                    teraIn = loggedIn,
                                    googleIn = googleIn,
                                    actionsEnabled = !running,
                                    onTera = {
                                        menuOpen = false
                                        if (loggedIn) {
                                            askTeraLogout = true
                                        } else {
                                            val login = Intent(ctx, LoginActivity::class.java)
                                            if (!onDrive) login.putExtra("url", vm.linkText.trim())
                                            ctx.startActivity(login)
                                        }
                                    },
                                    onGoogle = {
                                        menuOpen = false
                                        if (googleIn) askLogout = true else onGoogleLogin()
                                    },
                                    onManage = {
                                        menuOpen = false
                                        goTo(HostTab.Lainnya.ordinal)
                                    },
                                )
                            },
                            modifier = Modifier.padding(end = 12.dp),
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color.Transparent,
                    titleContentColor = MaterialTheme.colorScheme.onBackground,
                ),
            )
        },
        bottomBar = {
            if (!landscape) NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                tabs.forEachIndexed { i, tab ->
                    NavigationBarItem(
                        selected = pagerState.currentPage == i,
                        onClick = { goTo(i) },
                        icon = {
                            // titik penanda di tab Antrean selama ada unduhan berjalan (kelihatan dari tab lain)
                            BadgedBox(badge = { if (tab == HostTab.Antrean && running) Badge() }) {
                                // tanpa teks: nama tab jadi contentDescription (TalkBack dan kontrak label tes)
                                Icon(painterResource(tab.icon), contentDescription = stringResource(tab.label))
                            }
                        },
                    )
                }
            }
        },
    ) { padding ->
        PendingDialogHost(vm = vm, flow = flow)
        ResumePanelHost(vm = vm, flow = flow, onRelogin = onRelogin)
        // beyondViewportPageCount = 0: halaman sebelah baru disusun saat digeser (Beranda berat: daftar file + thumbnail).
        // Dialog dan sheet adalah jendela sendiri, jadi tidak ikut tergeser.
        Row(Modifier.padding(padding).fillMaxSize()) {
        if (landscape && !hideChrome) {
            NavigationRail(
                containerColor = MaterialTheme.colorScheme.surface,
                windowInsets = WindowInsets(0, 0, 0, 0),
            ) {
                tabs.forEachIndexed { i, tab ->
                    NavigationRailItem(
                        selected = pagerState.currentPage == i,
                        onClick = { goTo(i) },
                        icon = {
                            BadgedBox(badge = { if (tab == HostTab.Antrean && running) Badge() }) {
                                Icon(painterResource(tab.icon), contentDescription = stringResource(tab.label))
                            }
                        },
                    )
                }
            }
        }
        Column(Modifier.weight(1f).fillMaxHeight()) {
        // v0.35.50: "Memeriksa folder..." sekarang tahap panel proses Lanjutkan (ResumePanelHost), bukan spanduk
        if (vm.reselect != null && tabs[pagerState.currentPage] == HostTab.Beranda) {
            Column(Modifier.padding(horizontal = 16.dp)) {
                Text(stringResource(R.string.resume_reselect_hint, vm.reselectFolder))
                TextButton(onClick = { vm.reselect = null }, modifier = Modifier.align(Alignment.End)) {
                    Text(stringResource(R.string.btn_cancel))
                }
            }
        }
        HorizontalPager(
            state = pagerState,
            modifier = Modifier.weight(1f).fillMaxWidth(),
            beyondViewportPageCount = 0,
        ) { page ->
            when (tabs[page]) {
                HostTab.Beranda -> UnduhScreen(
                    vm = vm,
                    listState = homeListState,
                    showHistory = showHistory,
                    onHistoryDismiss = { showHistory = false },
                    onDownload = onDownload,
                    onOpenAntrean = { goTo(HostTab.Antrean.ordinal) },
                    modifier = Modifier.fillMaxSize(),
                    onRelogin = onRelogin,
                )
                HostTab.Antrean -> AntreanScreen(
                    vm = vm,
                    onRetry = onRetry,
                    onResumeZip = { flow.showResumeIntro() },
                    onResumeSession = { flow.resumeFromSession(it) },
                    onRemoveQueued = { flow.removeQueued(it) },
                    onClearQueued = { flow.clearQueued() },
                    onCancelActive = { id -> flow.askCancel(id) },
                    onCancelPrepare = { flow.prepareCancel() },
                    modifier = Modifier.fillMaxSize(),
                )
                HostTab.Berkas -> BerkasScreen(
                    busy = running,
                    active = { DownloadHub.runningProgresses() },
                    onResumeSession = { flow.resumeFromSession(it) },
                    sessionsRev = vm.sessionsRev,
                    modifier = Modifier.fillMaxSize(),
                )
                HostTab.Lainnya -> LainnyaScreen(
                    versionName = appVersion(),
                    busy = running,
                    googleRev = googleRev,
                    onGoogleLogin = onGoogleLogin,
                    onAccountsChanged = {
                        loggedIn = CookieStore.load(ctx).isNotEmpty()
                        googleIn = DriveAuth.signedIn(ctx)
                    },
                    sessionsRev = vm.sessionsRev,
                    onCheckUpdate = checkUpdateNow,
                    checkingUpdate = checkingUpdate,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
        }
        }
    }
    }
}
