package app.dumulbungkus.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import android.os.SystemClock
import android.text.format.Formatter
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.dumulbungkus.download.FileCheck
import app.dumulbungkus.download.Integrity
import app.dumulbungkus.R
import app.dumulbungkus.download.ZipCheck
import app.dumulbungkus.download.ZipWhy
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.FileInputStream
import java.io.IOException

/**
 * v0.36.123: Verifikasi satu berkas di tab Berkas. Membaca berkas sekali untuk SHA-256 dan, kalau zip, memeriksa CRC32
 * tiap entry ([Integrity]). Hasil bisa disalin atau dibandingkan dengan hash yang ditempel. Menutup dialog = membatalkan
 * pembacaan (LaunchedEffect ikut dibatalkan). Tidak mengubah apa pun di berkas.
 */
@Composable
internal fun VerifyDialog(uri: Uri, name: String, size: Long, isZip: Boolean, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    var done by remember(uri) { mutableLongStateOf(0L) }
    var result by remember(uri) { mutableStateOf<FileCheck?>(null) }
    var error by remember(uri) { mutableStateOf<String?>(null) }
    var pasted by remember(uri) { mutableStateOf("") }

    LaunchedEffect(uri) {
        try {
            val r = withContext(Dispatchers.IO) {
                var lastAt = 0L
                val tick: (Long) -> Unit = { n ->
                    ensureActive() // dialog ditutup = berhenti membaca
                    val now = SystemClock.elapsedRealtime()
                    if (now - lastAt >= 120L) {
                        lastAt = now
                        done = n
                    }
                }
                val cr = ctx.applicationContext.contentResolver
                val out: FileCheck? = if (isZip) {
                    cr.openFileDescriptor(uri, "r")?.use { pfd ->
                        // kanal dari fd yang sama seperti checkZip di BerkasScreen: fd ditutup oleh pfd.use, bukan oleh stream ini
                        Integrity.check(FileInputStream(pfd.fileDescriptor).channel, true, tick)
                    }
                } else {
                    cr.openInputStream(uri)?.use { Integrity.hashOnly(it, tick) }
                }
                out ?: throw IOException(ctx.getString(R.string.verify_open_fail))
            }
            done = r.bytes
            result = r
        } catch (ce: CancellationException) {
            throw ce
        } catch (x: Exception) {
            error = ctx.getString(R.string.verify_error, x.message ?: x.javaClass.simpleName)
        }
    }

    val finished = result != null || error != null
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.verify_title)) },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(if (finished) R.string.berkas_close else R.string.btn_cancel))
            }
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(name, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                val res = result
                val err = error
                when {
                    err != null -> Text(err, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
                    res == null -> {
                        if (size > 0L) {
                            LinearProgressIndicator(progress = { (done.toFloat() / size).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
                        } else {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        }
                        Text(
                            text = if (size > 0L) {
                                stringResource(R.string.verify_reading, Formatter.formatShortFileSize(ctx, done), Formatter.formatShortFileSize(ctx, size))
                            } else {
                                stringResource(R.string.verify_reading_nosize, Formatter.formatShortFileSize(ctx, done))
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    else -> ResultBody(ctx, res, pasted) { pasted = it }
                }
            }
        },
    )
}

@Composable
private fun ResultBody(ctx: Context, res: FileCheck, pasted: String, onPasted: (String) -> Unit) {
    res.zip?.let { z ->
        val (text, color) = zipLine(z)
        Text(text, color = color, style = MaterialTheme.typography.bodyMedium)
    }
    Text(stringResource(R.string.verify_sha_label), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    SelectionContainer {
        Text(res.sha256, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
    }
    TextButton(onClick = {
        ctx.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("SHA-256", res.sha256))
        GlassToast.makeText(ctx, R.string.verify_copied, Toast.LENGTH_SHORT).show()
    }) { Text(stringResource(R.string.verify_copy)) }

    OutlinedTextField(
        value = pasted,
        onValueChange = onPasted,
        modifier = Modifier.fillMaxWidth(),
        label = { Text(stringResource(R.string.verify_compare_hint)) },
        textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
        maxLines = 3,
    )
    if (pasted.isNotBlank()) {
        when {
            Integrity.sameHash(res.sha256, pasted) ->
                Text(stringResource(R.string.verify_match), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodyMedium)
            !Integrity.looksLikeSha256(pasted) ->
                Text(stringResource(R.string.verify_not_sha), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
            else ->
                Text(stringResource(R.string.verify_mismatch), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

/** Satu kalimat hasil zip beserta warnanya (hijau/tema = utuh, merah = rusak, redup = tidak bisa dinilai). */
@Composable
private fun zipLine(z: ZipCheck): Pair<String, Color> = when (z) {
    is ZipCheck.Ok -> stringResource(R.string.verify_zip_ok, z.entries) to MaterialTheme.colorScheme.primary
    is ZipCheck.Skipped -> stringResource(R.string.verify_zip_skipped) to MaterialTheme.colorScheme.onSurfaceVariant
    is ZipCheck.Bad -> {
        val n = z.name ?: "?"
        val s = when (z.why) {
            ZipWhy.CRC -> stringResource(R.string.verify_zip_crc, n, z.entries)
            ZipWhy.TRUNCATED -> stringResource(R.string.verify_zip_trunc, n, z.entries)
            ZipWhy.NO_END -> stringResource(R.string.verify_zip_noend, z.entries)
            ZipWhy.COUNT -> stringResource(R.string.verify_zip_count, z.detail)
            ZipWhy.NOT_ZIP -> stringResource(R.string.verify_zip_notzip)
            ZipWhy.OTHER -> stringResource(R.string.verify_zip_other, z.detail.ifEmpty { n })
        }
        s to MaterialTheme.colorScheme.error
    }
}
