package app.dumultera.ui

import android.Manifest
import android.content.Intent
import android.os.Bundle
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
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.dumultera.DownloadHub
import app.dumultera.MainViewModel
import app.dumultera.Prefs
import app.dumultera.R
import app.dumultera.WebFetchActivity
import app.dumultera.WebFetchHub

/**
 * Pintu masuk UI Compose baru. Berdampingan dengan UI lama, yang tetap jadi launcher.
 * Tab Unduh dibangun bertahap (Fase 1); tab lain masih kosong. Tombol "UI lama" menutup layar ini.
 * Tombol Download, pemilih lokasi, dan izin notifikasi ada di sini (butuh launcher Activity); alurnya di [DownloadFlow].
 */
class ComposeHostActivity : ComponentActivity() {
    private val vm: MainViewModel by viewModels()

    /** Cadangan saat TeraBox minta verifikasi: daftar file diambil lewat halaman web (sama seperti UI lama). */
    private val webFetch = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { r ->
        val info = WebFetchHub.take()
        if (r.resultCode == RESULT_OK && info != null) vm.useWebInfo(info) else vm.webFailed()
    }

    private val flow by lazy { DownloadFlow(this, vm) }

    /** Pemilih lokasi simpan: user menentukan nama dan folder file .zip. */
    private val pickZip = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/zip"),
    ) { uri -> if (uri != null) flow.startZip(uri) }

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
        vm.pendingName = DownloadFlow.zipFileName(info)
        if (flow.needsNotificationPermission()) {
            askNotification.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            openPicker()
        }
    }

    private fun openPicker() {
        if (Prefs.toFolder(this)) pickFolder.launch(null) else pickZip.launch(vm.pendingName)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            DumulTeraTheme {
                HostScreen(
                    vm = vm,
                    flow = flow,
                    onDownload = { onDownload() },
                    onClose = { finish() },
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HostScreen(
    vm: MainViewModel,
    flow: DownloadFlow,
    onDownload: () -> Unit,
    onClose: () -> Unit,
    onLaunchWeb: (String) -> Unit,
) {
    val tabs = HostTab.values()
    var selected by rememberSaveable { mutableStateOf(0) }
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
                actions = {
                    TextButton(onClick = onClose) { Text(stringResource(R.string.compose_back)) }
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
                    Text(
                        text = stringResource(R.string.compose_experiment),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.outline,
                    )
                }
            }
        }
    }
}
