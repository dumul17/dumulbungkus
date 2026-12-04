package app.dumulbungkus.ui

import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.dumulbungkus.DownloadHub
import app.dumulbungkus.DownloadService
import app.dumulbungkus.DownloadUi
import app.dumulbungkus.MainViewModel
import app.dumulbungkus.Prefs
import app.dumulbungkus.R

/**
 * Tab Antrean (Fase 1b-1): semua yang berkaitan dengan unduhan yang berjalan. Sekarang satu unduhan aktif
 * ([DownloadJobCard]: progres dengan Jeda dan Batal, lalu hasilnya dengan Coba ulang), plus tombol Lanjutkan dari zip
 * lama (hanya di mode zip). Fase 5 mengubahnya menjadi daftar item.
 *
 * Jeda dan Batal langsung ke [DownloadHub] / [DownloadService]; Coba ulang dan Lanjutkan dari zip lama lewat tab induk
 * karena butuh launcher Activity.
 */
@Composable
fun AntreanScreen(
    vm: MainViewModel,
    onRetry: () -> Unit,
    onResumeZip: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val ctx = LocalContext.current
    val chk by vm.check.collectAsStateWithLifecycle()
    val dl by DownloadHub.state.collectAsStateWithLifecycle()
    val running = dl is DownloadUi.Running
    // Lanjutkan dari zip lama hanya untuk mode zip; dibaca ulang tiap layar kembali terlihat (mis. setelah Opsi diubah)
    var toFolder by remember { mutableStateOf(Prefs.toFolder(ctx)) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { toFolder = Prefs.toFolder(ctx) }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (hasJobCard(dl)) {
            item(key = "job") {
                DownloadJobCard(
                    state = dl,
                    canRetry = !chk.loading,
                    onPause = { DownloadHub.requestPaused(!DownloadHub.paused) },
                    onCancel = {
                        ctx.startService(Intent(ctx, DownloadService::class.java).setAction(DownloadService.ACTION_CANCEL))
                    },
                    onRetry = onRetry,
                )
            }
        } else {
            item(key = "empty") {
                Text(
                    text = stringResource(R.string.antrean_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (!running && !chk.loading && !toFolder) {
            item(key = "resume") {
                TextButton(onClick = onResumeZip) { Text(stringResource(R.string.btn_resume_zip)) }
            }
        }
    }
}
