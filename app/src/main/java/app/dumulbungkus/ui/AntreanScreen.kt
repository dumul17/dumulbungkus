package app.dumulbungkus.ui

import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import android.text.format.DateUtils
import app.dumulbungkus.DlSession
import app.dumulbungkus.DownloadHub
import app.dumulbungkus.DownloadService
import app.dumulbungkus.DownloadUi
import app.dumulbungkus.MainViewModel
import app.dumulbungkus.Prefs
import app.dumulbungkus.R
import app.dumulbungkus.Sessions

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
    onResumeSession: (DlSession) -> Unit,
    modifier: Modifier = Modifier,
) {
    val ctx = LocalContext.current
    val chk by vm.check.collectAsStateWithLifecycle()
    val dl by DownloadHub.state.collectAsStateWithLifecycle()
    val running = dl is DownloadUi.Running
    // Lanjutkan dari zip lama hanya untuk mode zip; dibaca ulang tiap layar kembali terlihat (mis. setelah Opsi diubah)
    var toFolder by remember { mutableStateOf(Prefs.toFolder(ctx)) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { toFolder = Prefs.toFolder(ctx) }
    // unduhan yang terputus karena proses lamanya mati (mis. app diperbarui): hanya ditawarkan saat tidak ada unduhan
    // atau hasil di layar; Abaikan hanya melepas penandanya, catatan unduhannya tetap ada di Lainnya
    var ignoredRev by remember { mutableIntStateOf(0) }
    val idle = dl is DownloadUi.Idle
    val interrupted = remember(idle, vm.sessionsRev, ignoredRev) { if (idle) Sessions.interrupted(ctx) else null }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (interrupted != null) {
            item(key = "interrupted") {
                InterruptedCard(
                    s = interrupted,
                    canResume = !chk.loading && (interrupted.folder || !toFolder),
                    needZip = !interrupted.folder && toFolder,
                    onResume = { onResumeSession(interrupted) },
                    onIgnore = {
                        Sessions.clearActive(ctx)
                        ignoredRev++
                    },
                )
            }
        }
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
        } else if (interrupted == null) {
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

/** Unduhan yang terputus karena app mati di tengah jalan: Lanjutkan memakai jalur yang sama dengan catatan di Lainnya. */
@Composable
private fun InterruptedCard(s: DlSession, canResume: Boolean, needZip: Boolean, onResume: () -> Unit, onIgnore: () -> Unit) {
    val ago = remember(s) {
        DateUtils.getRelativeTimeSpanString(s.time, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS)
    }
    Section {
        Text(text = stringResource(R.string.antrean_interrupted_title), style = MaterialTheme.typography.titleMedium)
        Text(
            text = s.title.ifEmpty { s.zipName.ifEmpty { s.link } },
            style = MaterialTheme.typography.bodyMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = if (s.folder) {
                stringResource(R.string.data_session_info_folder, s.paths.size, s.zipName.ifEmpty { "-" }, ago)
            } else {
                stringResource(R.string.data_session_info, s.paths.size, ago)
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = stringResource(R.string.antrean_interrupted_desc),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (needZip) {
            Text(
                text = stringResource(R.string.antrean_interrupted_need_zip),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Row {
            TextButton(onClick = onResume, enabled = canResume) { Text(stringResource(R.string.data_session_resume)) }
            TextButton(onClick = onIgnore) { Text(stringResource(R.string.antrean_interrupted_ignore)) }
        }
    }
}
