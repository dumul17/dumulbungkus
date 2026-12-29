package app.dumulbungkus.ui

import android.text.format.Formatter
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.dumulbungkus.storage.Prefs
import app.dumulbungkus.R
import app.dumulbungkus.storage.UpdateInfo
import app.dumulbungkus.storage.Updater
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Dialog "Update tersedia": versi sekarang → baru, [Perbarui] mengunduh APK dengan progres lalu membuka installer sistem.
 * [onClose] dipanggil saat dialog selesai (ditutup, dilewati, atau APK sudah diserahkan ke installer).
 */
@Composable
internal fun UpdateDialog(info: UpdateInfo, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var downloading by remember { mutableStateOf(false) }
    var progress by remember { mutableFloatStateOf(0f) }
    var doneBytes by remember { mutableStateOf(0L) }
    var totalBytes by remember { mutableStateOf(0L) }
    var job by remember { mutableStateOf<Job?>(null) }

    fun start() {
        if (!Updater.canInstall(ctx)) {
            // izin pasang app belum ada: buka pengaturannya dulu (sebelum mengunduh), pengguna menekan Perbarui lagi
            GlassToast.makeText(ctx, R.string.update_need_permission, Toast.LENGTH_LONG).show()
            Updater.openInstallPermission(ctx)
            return
        }
        downloading = true
        progress = 0f
        job = scope.launch {
            try {
                val apk = Updater.download(ctx, info) { done, total ->
                    doneBytes = done
                    totalBytes = total
                    progress = if (total > 0) (done.toFloat() / total).coerceIn(0f, 1f) else 0f
                }
                Updater.install(ctx, apk)
                onClose()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ensureActive() // sudah dibatalkan user: keluar diam-diam, tanpa toast gagal
                GlassToast.makeText(
                    ctx,
                    ctx.getString(R.string.update_fail, e.message?.takeIf { it.isNotBlank() } ?: "?"),
                    Toast.LENGTH_LONG,
                ).show()
                downloading = false
            }
        }
    }

    if (downloading) {
        AlertDialog(
            onDismissRequest = {}, // saat mengunduh, hanya tombol Batal yang menutup
            title = { Text(stringResource(R.string.update_downloading)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (totalBytes > 0) {
                        LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
                        Text(
                            text = Formatter.formatShortFileSize(ctx, doneBytes) + " / " +
                                Formatter.formatShortFileSize(ctx, totalBytes),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    } else {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = {
                    // v0.36.729 (M7 sweep v720): tunggu unduhan lama benar-benar berhenti
                    // sebelum dialog bisa memulai unduhan baru ke berkas yang sama
                    val lama = job
                    lama?.cancel()
                    scope.launch {
                        lama?.join()
                        downloading = false
                    }
                }) { Text(stringResource(R.string.btn_cancel)) }
            },
        )
    } else {
        AlertDialog(
            onDismissRequest = onClose,
            title = { Text(stringResource(R.string.update_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = stringResource(
                            R.string.update_version_fmt,
                            Updater.installedVersion(ctx),
                            info.version,
                        ) + if (info.beta) " (" + stringResource(R.string.update_beta_tag) + ")" else "",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    if (info.size > 0) {
                        Text(
                            text = stringResource(R.string.update_size_fmt, Formatter.formatShortFileSize(ctx, info.size)),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Text(
                        text = stringResource(R.string.update_source),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (info.notes.isNotEmpty()) {
                        Text(
                            text = info.notes,
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 8,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    TextButton(onClick = {
                        Prefs.setUpdateSkip(ctx, info.version)
                        onClose()
                    }) { Text(stringResource(R.string.update_skip)) }
                }
            },
            confirmButton = { TextButton(onClick = { start() }) { Text(stringResource(R.string.update_now)) } },
            dismissButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.update_later)) } },
        )
    }
}

/**
 * v0.36.448: dialog tanya sekali "Cek pembaruan otomatis?" (opt-in). Menutup lewat luar dialog atau Kembali = Jangan.
 * [onAnswer] (true = nyalakan) dipanggil tepat sekali.
 */
@Composable
internal fun UpdateConsentDialog(onAnswer: (Boolean) -> Unit) {
    AlertDialog(
        onDismissRequest = { onAnswer(false) },
        title = { Text(stringResource(R.string.update_ask_title)) },
        text = { Text(stringResource(R.string.update_ask_body), style = MaterialTheme.typography.bodyMedium) },
        confirmButton = { TextButton(onClick = { onAnswer(true) }) { Text(stringResource(R.string.update_ask_yes)) } },
        dismissButton = { TextButton(onClick = { onAnswer(false) }) { Text(stringResource(R.string.update_ask_no)) } },
    )
}
