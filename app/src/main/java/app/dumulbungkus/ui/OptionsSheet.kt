package app.dumulbungkus.ui

import android.net.Uri
import androidx.annotation.StringRes
import androidx.documentfile.provider.DocumentFile
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import app.dumulbungkus.download.NameClash
import app.dumulbungkus.download.NameClashSetting
import app.dumulbungkus.storage.Prefs
import app.dumulbungkus.R

// v0.36.305: lembar Opsi unduhan, dipindah verbatim dari UnduhScreen.kt (batch 1).

/**
 * Opsi unduhan di bottom sheet. Nilainya langsung disimpan ke [Prefs] (sumber yang sama dengan UI lama), jadi
 * tidak ada tombol Simpan. Hanya bisa dibuka saat tidak ada unduhan berjalan.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun OptionsSheet(onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    var keep by remember { mutableStateOf(Prefs.keepFolders(ctx)) }
    var smallFirst by remember { mutableStateOf(Prefs.smallFirst(ctx)) }
    var autoMp4 by remember { mutableStateOf(Prefs.autoMp4(ctx)) }
    var clash by remember { mutableStateOf(NameClashSetting.chosen(ctx)) }
    var toFolder by remember { mutableStateOf(Prefs.toFolder(ctx)) }
    var askZip by remember { mutableStateOf(Prefs.askZipLocation(ctx)) }
    var askFolder by remember { mutableStateOf(Prefs.askFolderLocation(ctx)) }
    var wifi by remember { mutableStateOf(Prefs.wifiOnly(ctx)) }
    var autoDelete by remember { mutableStateOf(Prefs.autoDeleteOldZip(ctx)) }
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = MaterialTheme.colorScheme.surface) {
        // digulir: baris Wi-Fi dan Hapus zip lama ada paling bawah dan terpotong di layar kecil kalau kolom tidak bisa digulir
        Column(modifier = Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).navigationBarsPadding().padding(bottom = 16.dp)) {
            Text(
                text = stringResource(R.string.compose_options_title),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(bottom = 8.dp),
            )
            OptionRow(R.string.keep_folders, keep) {
                keep = it
                Prefs.setKeepFolders(ctx, it)
            }
            OptionRow(R.string.small_first, smallFirst) {
                smallFirst = it
                Prefs.setSmallFirst(ctx, it)
            }
            OptionRow(R.string.to_folder, toFolder) {
                toFolder = it
                Prefs.setToFolder(ctx, it)
            }
            if (toFolder) Text(text = stringResource(R.string.subfolder_per_sumber), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            // v0.35.62: tanya folder tiap kali (mode folder), setara "Tanya lokasi zip tiap kali" di mode zip
            if (toFolder) {
                OptionRow(R.string.ask_folder_location, askFolder) {
                    askFolder = it
                    Prefs.setAskFolderLocation(ctx, it)
                }
                OptionRow(R.string.auto_mp4, autoMp4) {
                    autoMp4 = it
                    Prefs.setAutoMp4(ctx, it)
                }
                // v0.36.124: file hasil unduhan bernama sama dengan file lain yang isinya beda
                Text(
                    text = stringResource(R.string.clash_title),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(top = 8.dp),
                )
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    NameClash.values().forEach { c ->
                        FilterChip(
                            selected = clash == c,
                            onClick = {
                                clash = c
                                NameClashSetting.choose(ctx, c)
                            },
                            label = { Text(stringResource(clashLabel(c))) },
                        )
                    }
                }
                Text(
                    text = stringResource(clashHelp(clash)),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 8.dp),
                )
            }
            // folder tujuan yang diingat: Download berikutnya langsung ke sana; Ganti folder = tanya pemilih lagi
            var savedFolder by remember { mutableStateOf(Prefs.lastFolder(ctx)) }
            val shownFolder = savedFolder
            if (toFolder && !askFolder && shownFolder != null) {
                val folderName = remember(shownFolder) {
                    val n: String? = try {
                        DocumentFile.fromTreeUri(ctx, Uri.parse(shownFolder))?.name
                    } catch (_: Exception) {
                        null
                    }
                    n ?: shownFolder
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = stringResource(R.string.folder_saved_label, folderName),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f).padding(end = 12.dp),
                    )
                    TextButton(onClick = {
                        Prefs.setLastFolder(ctx, null)
                        savedFolder = null
                    }) { Text(stringResource(R.string.folder_change)) }
                }
            }
            // folder zip yang diingat (mode zip): Download berikutnya langsung membuat zip di sana
            if (!toFolder) {
                OptionRow(R.string.ask_zip_location, askZip) {
                    askZip = it
                    Prefs.setAskZipLocation(ctx, it)
                }
                var savedZip by remember { mutableStateOf(Prefs.zipFolder(ctx)) }
                val shownZip = savedZip
                if (!askZip && shownZip != null) {
                    val zipFolderName = remember(shownZip) {
                        val n: String? = try {
                            DocumentFile.fromTreeUri(ctx, Uri.parse(shownZip))?.name
                        } catch (_: Exception) {
                            null
                        }
                        n ?: shownZip
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = stringResource(R.string.zip_folder_label, zipFolderName),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f).padding(end = 12.dp),
                        )
                        TextButton(onClick = {
                            Prefs.setZipFolder(ctx, null)
                            savedZip = null
                        }) { Text(stringResource(R.string.folder_change)) }
                    }
                }
            }
            OptionRow(R.string.wifi_only, wifi) {
                wifi = it
                Prefs.setWifiOnly(ctx, it)
            }
            OptionRow(R.string.auto_delete_old, autoDelete) {
                autoDelete = it
                Prefs.setAutoDeleteOldZip(ctx, it)
            }
        }
    }
}

@StringRes
internal fun clashLabel(c: NameClash): Int = when (c) {
    NameClash.AUTO -> R.string.clash_auto
    NameClash.RENAME -> R.string.clash_rename
    NameClash.OVERWRITE -> R.string.clash_overwrite
    NameClash.SKIP -> R.string.clash_skip
    NameClash.ASK -> R.string.clash_ask
}

@StringRes
internal fun clashHelp(c: NameClash): Int = when (c) {
    NameClash.AUTO -> R.string.clash_help_auto
    NameClash.RENAME -> R.string.clash_help_rename
    NameClash.OVERWRITE -> R.string.clash_help_overwrite
    NameClash.SKIP -> R.string.clash_help_skip
    NameClash.ASK -> R.string.clash_help_ask
}

/** Satu baris opsi: seluruh baris bisa diketuk (bukan hanya saklarnya). */
@Composable
private fun OptionRow(@StringRes label: Int, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .toggleable(value = checked, role = Role.Switch, onValueChange = onChange),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = stringResource(label),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f).padding(end = 12.dp),
        )
        Switch(checked = checked, onCheckedChange = null)
    }
}
