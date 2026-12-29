package app.dumulbungkus.ui

import android.text.format.DateUtils
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.dumulbungkus.core.CatatanDebug
import app.dumulbungkus.core.Sources
import app.dumulbungkus.storage.History
import app.dumulbungkus.R
import app.dumulbungkus.core.formatSize

// v0.36.306: dialog Riwayat link dan kartu tawaran clipboard, dipindah verbatim dari UnduhScreen.kt (batch 2).

/** Tawaran memakai link (TeraBox, Google Drive, atau Pixeldrain) yang baru disalin. Tetap tampil sampai dipakai atau diabaikan. */
@Composable
internal fun ClipOfferCard(link: String, onUse: () -> Unit, onDismiss: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f).padding(vertical = 8.dp)) {
                Text(
                    text = stringResource(R.string.clip_found, Sources.byId(Sources.idOf(link))?.label ?: "TeraBox"),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = link,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            TextButton(onClick = onUse) { Text(stringResource(R.string.clip_use)) }
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.clip_dismiss)) }
        }
    }
}

/** Link yang pernah berhasil di-Cek: ketuk untuk Cek lagi, tahan untuk hapus satu, atau Hapus semua. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun HistoryDialog(onDismiss: () -> Unit, onPick: (String) -> Unit) {
    val ctx = LocalContext.current
    var list by remember { mutableStateOf(History.load(ctx)) }
    var confirmClear by rememberSaveable { mutableStateOf(false) }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            text = { Text(stringResource(R.string.history_clear_confirm)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        History.clear(ctx)
                        CatatanDebug.hapus() // v0.36.735: log debug ikut riwayat link
                        list = emptyList()
                        confirmClear = false
                    },
                ) { Text(stringResource(R.string.history_clear)) }
            },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text(stringResource(R.string.btn_cancel)) } },
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.history_title)) },
        text = {
            if (list.isEmpty()) {
                Text(stringResource(R.string.history_empty))
            } else {
                LazyColumn(modifier = Modifier.heightIn(max = (androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp * 0.5f).coerceIn(120f, 360f).dp)) {
                    items(list, key = { it.link }) { h ->
                        val ago = remember(h.time) {
                            DateUtils.getRelativeTimeSpanString(h.time, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS)
                        }
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .combinedClickable(
                                    onClick = { onPick(h.link) },
                                    onLongClick = {
                                        History.remove(ctx, h.link)
                                        list = list.filter { it.link != h.link }
                                    },
                                )
                                .padding(vertical = 10.dp),
                        ) {
                            Text(
                                text = h.title.ifEmpty { h.link },
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = stringResource(R.string.history_meta, h.fileCount, formatSize(h.totalBytes), ago),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.btn_cancel)) } },
        dismissButton = if (list.isNotEmpty()) {
            { TextButton(onClick = { confirmClear = true }) { Text(stringResource(R.string.history_clear)) } }
        } else {
            null
        },
    )
}
