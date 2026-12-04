package app.dumultera.ui

import android.Manifest
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.dumultera.DownloadHub
import app.dumultera.DownloadUi
import app.dumultera.LinkFinder
import app.dumultera.MainViewModel
import app.dumultera.Prefs
import app.dumultera.R
import app.dumultera.WebFetchActivity
import app.dumultera.WebFetchHub

/**
 * Layar utama aplikasi (launcher) dan penerima menu Bagikan. Tab Unduh lengkap (Fase 1); tab Antrean dan Lainnya
 * masih kosong.
 * Tombol Download, pemilih lokasi, dan izin notifikasi ada di sini (butuh launcher Activity); alurnya di [DownloadFlow].
 */
class ComposeHostActivity : ComponentActivity() {
    private val vm: MainViewModel by viewModels()

    /** Cadangan saat TeraBox minta verifikasi: daftar file diambil lewat halaman web. */
    private val webFetch = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { r ->
        val info = WebFetchHub.take()
        if (r.resultCode == RESULT_OK && info != null) vm.useWebInfo(info) else vm.webFailed()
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
        if (uri != null) flow.startZip(uri) else vm.retryInfo = null // batal memilih lokasi
    }

    /** Pemilih folder tujuan (mode tanpa zip). Di Android 11+ folder Download dan root penyimpanan tidak bisa dipilih. */
    private val pickFolder = registerForActivityResult(
        ActivityResultContracts.OpenDocumentTree(),
    ) { uri -> if (uri != null) flow.startFolder(uri) }

    /** Izin notifikasi (Android 13+). Ditolak pun unduhan tetap jalan, hanya tanpa notifikasi. */
    private val askNotification = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { openPicker() }

    /** Tombol Download: izin notifikasi dulu (kalau perlu), lalu pemilih lokasi. */
    private fun onDownload() {
        if (DownloadHub.isRunning) return
        val info = vm.check.value.info ?: return
        if (vm.selectedInfo() == null) return
        vm.retryInfo = null // unduhan baru, bukan coba ulang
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
        when {
            retry != null && retry.folder -> {
                vm.retryInfo = null
                flow.startFolderRetry(retry)
            }
            retry != null -> pickZip.launch(vm.pendingName)
            Prefs.toFolder(this) -> pickFolder.launch(null)
            else -> pickZip.launch(vm.pendingName)
        }
    }

    /** Tombol Coba ulang di kartu hasil: bahan coba ulang dari hasil unduhan terakhir, lalu izin notifikasi dan pemilih. */
    private fun onRetry() {
        val retry = (DownloadHub.state.value as? DownloadUi.Finished)?.retry ?: return
        if (DownloadHub.isRunning) return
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

    /** Link dari menu Bagikan: isi kolom lalu langsung Cek. */
    private fun handleShare(intent: Intent?) {
        if (intent?.action != Intent.ACTION_SEND) return
        val link = LinkFinder.find(intent.getStringExtra(Intent.EXTRA_TEXT))
        if (link == null) {
            Toast.makeText(this, R.string.share_no_link, Toast.LENGTH_LONG).show()
            return
        }
        if (!vm.useLink(link)) {
            Toast.makeText(
                this,
                if (DownloadHub.isRunning) R.string.busy_wait else R.string.busy_check,
                Toast.LENGTH_SHORT,
            ).show()
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleShare(intent)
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
        if (DownloadHub.isRunning || vm.check.value.loading) return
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
        // dibuka lewat menu Bagikan; hanya saat pertama dibuat supaya tidak diulang setelah recreate
        if (savedInstanceState == null) handleShare(intent)
        setContent {
            DumulTeraTheme {
                HostScreen(
                    vm = vm,
                    flow = flow,
                    onDownload = { onDownload() },
                    onRetry = { onRetry() },
                    onLaunchWeb = { url ->
                        webFetch.launch(Intent(this, WebFetchActivity::class.java).putExtra("url", url))
                    },
                )
            }
        }
    }
}

private enum class HostTab(@StringRes val label: Int, @DrawableRes val icon: Int, @StringRes val placeholder: Int) {
    Unduh(R.string.tab_unduh, R.drawable.ic_tab_download, R.string.compose_placeholder_unduh),
    Antrean(R.string.tab_antrean, R.drawable.ic_tab_queue, R.string.compose_placeholder_antrean),
    Lainnya(R.string.tab_lainnya, R.drawable.ic_tab_more, R.string.compose_placeholder_lainnya),
}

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
    onRetry: () -> Unit,
    onLaunchWeb: (String) -> Unit,
) {
    val tabs = HostTab.values()
    var selected by rememberSaveable { mutableStateOf(0) }
    // unduhan selesai (di tab mana pun): tawarkan hapus zip lama kalau ini hasil coba ulang. Sekali per unduhan:
    // flow mengosongkan DownloadHub.oldZip, jadi recreate atau kembali ke layar ini tidak memunculkannya lagi
    val dl by DownloadHub.state.collectAsStateWithLifecycle()
    LaunchedEffect(dl) { if (dl is DownloadUi.Finished) flow.onFinished() }
    // zip lama yang menunggu Cek link-nya (Lanjutkan dari zip lama, otomatis): lanjutkan begitu hasil Cek ada
    val chk by vm.check.collectAsStateWithLifecycle()
    LaunchedEffect(chk) { flow.onCheckChanged(chk) }
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.app_name)) },
                navigationIcon = {
                    Icon(
                        painter = painterResource(R.drawable.ic_owl),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(start = 16.dp, end = 4.dp).size(28.dp),
                    )
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                    titleContentColor = MaterialTheme.colorScheme.onBackground,
                ),
            )
        },
        bottomBar = {
            NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                tabs.forEachIndexed { i, tab ->
                    NavigationBarItem(
                        selected = selected == i,
                        onClick = { selected = i },
                        icon = { Icon(painterResource(tab.icon), contentDescription = null) },
                        label = { Text(stringResource(tab.label)) },
                    )
                }
            }
        },
    ) { padding ->
        PendingDialogHost(vm = vm, flow = flow)
        if (tabs[selected] == HostTab.Unduh) {
            UnduhScreen(
                vm = vm,
                onLaunchWeb = onLaunchWeb,
                onDownload = onDownload,
                onRetry = onRetry,
                onResumeZip = { flow.showResumeIntro() },
                modifier = Modifier.padding(padding).fillMaxSize(),
            )
        } else {
            Box(Modifier.padding(padding).fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(
                    modifier = Modifier.padding(32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = stringResource(tabs[selected].label),
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        text = stringResource(tabs[selected].placeholder),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                    // versi terpasang: dipakai untuk memastikan patch terbaru sudah menimpa (sampai ada tab Tentang, Fase 2)
                    if (tabs[selected] == HostTab.Lainnya) {
                        Text(
                            text = stringResource(R.string.version_fmt, appVersion()),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.outline,
                        )
                    }
                }
            }
        }
    }
}
