package app.dumulbungkus.ui

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.dumulbungkus.R
import app.dumulbungkus.storage.DlSession
import java.text.DateFormat
import java.util.Date

/*
 * v0.36.333: lembar aksi dan dialog kecil tab Berkas (bedah BerkasScreen batch 10), pindah verbatim dari BerkasScreen.kt.
 * Isinya: [SheetReq] + [PartPick] (permintaan lembar aksi dan pilihan link `.part`), [FileSheet] (+ `SheetRow`),
 * [RenameDialog], [InfoDialog] (+ `InfoLine`), dan [CreateDialog]. Hanya visibilitas yang berubah: yang dipakai
 * BerkasScreen jadi `internal`, `SheetRow`/`InfoLine` tetap private. Perilaku tidak berubah.
 */

/**
 * Lembar aksi: [full] = false untuk ketuk video/audio (Buka, Buka dengan); true untuk tahan lama (ditambah Informasi, Bagikan).
 * [resume] = catatan unduhan yang cocok dengan `.part` atau zip yang belum utuh: menambah baris Lanjutkan unduhan.
 */
internal class SheetReq(val e: Entry, val full: Boolean, val resume: DlSession? = null)

/** v0.35.44: `.part` tanpa identitas dan kandidat catatan asalnya (satu per link) yang harus dipilih user. */
internal class PartPick(val e: Entry, val cands: List<DlSession>)

/** Satu baris aksi di lembar bawah: ikon + teks. */
@Composable
private fun SheetRow(@DrawableRes icon: Int, @StringRes label: Int, onClick: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 24.dp, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(icon), null, tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(24.dp))
        Spacer(Modifier.width(24.dp))
        Text(stringResource(label), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
    }
}

/** Lembar bawah berjudul nama file; yang singkat untuk ketuk media, yang lengkap untuk tahan lama. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun FileSheet(
    req: SheetReq,
    onDismiss: () -> Unit,
    onOpen: () -> Unit,
    onOpenWith: () -> Unit,
    onInfo: () -> Unit,
    onVerify: () -> Unit,
    onShare: () -> Unit,
    onCopy: () -> Unit,
    onCut: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
    onResume: () -> Unit,
    onRemux: () -> Unit,
    onAudio: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = MaterialTheme.colorScheme.surface) {
        Column(modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(bottom = 16.dp)) {
            Text(
                text = req.e.name,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
            )
            if (req.resume != null && req.e.isPart) {
                // v0.35.36: link asal terlihat sebelum Lanjutkan jalan, supaya `.part` tidak nyasar diam-diam
                Text(
                    text = stringResource(R.string.berkas_part_from, req.resume.title.ifEmpty { req.resume.link }),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 24.dp).padding(bottom = 8.dp),
                )
            }
            HorizontalDivider()
            if (req.resume != null) {
                SheetRow(R.drawable.ic_download, R.string.berkas_resume) {
                    onDismiss()
                    onResume()
                }
            }
            if (!req.e.isDir && !req.e.isPart) {
                // zip yang belum utuh di lembar singkat: Lanjutkan unduhan + Buka dengan (tanpa Buka langsung)
                if (req.resume == null || req.full) {
                    SheetRow(R.drawable.ic_open_in_new, R.string.berkas_sheet_open) {
                        onDismiss()
                        onOpen()
                    }
                }
                SheetRow(R.drawable.ic_apps, R.string.berkas_menu_open) {
                    onDismiss()
                    onOpenWith()
                }
            }
            if (req.full) {
                if (req.e.isTs) {
                    SheetRow(R.drawable.ic_videocam, R.string.berkas_remux) {
                        onDismiss()
                        onRemux()
                    }
                }
                if (req.e.canExtractAudio) {
                    SheetRow(R.drawable.ic_audiotrack, R.string.berkas_audio_extract) {
                        onDismiss()
                        onAudio()
                    }
                }
                if (!req.e.isDir) {
                    SheetRow(R.drawable.ic_info, R.string.berkas_menu_info) {
                        onDismiss()
                        onInfo()
                    }
                    if (!req.e.isPart) {
                        // v0.36.123: sisa .part belum utuh, hash-nya tidak ada pembandingnya
                        SheetRow(R.drawable.ic_shield, R.string.berkas_verify) {
                            onDismiss()
                            onVerify()
                        }
                    }
                    SheetRow(R.drawable.ic_share, R.string.berkas_menu_share) {
                        onDismiss()
                        onShare()
                    }
                }
                SheetRow(R.drawable.ic_content_copy, R.string.berkas_copy) {
                    onDismiss()
                    onCopy()
                }
                if (req.e.canDelete) {
                    SheetRow(R.drawable.ic_content_cut, R.string.berkas_cut) {
                        onDismiss()
                        onCut()
                    }
                }
                if (req.e.canRename) {
                    SheetRow(R.drawable.ic_edit, R.string.berkas_rename) {
                        onDismiss()
                        onRename()
                    }
                }
                if (req.e.canDelete) {
                    SheetRow(R.drawable.ic_delete, R.string.berkas_delete) {
                        onDismiss()
                        onDelete()
                    }
                }
            }
        }
    }
}

/** Dialog nama baru (terisi nama lama). Simpan aktif kalau nama tidak kosong, berubah, dan tanpa garis miring. */
@Composable
internal fun RenameDialog(e: Entry, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var name by remember(e.docId) { mutableStateOf(e.name) }
    val ok = name.isNotBlank() && name.trim() != e.name && '/' !in name
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.berkas_rename_title)) },
        text = {
            CompactField(
                value = name,
                onValueChange = { name = it },
                placeholder = stringResource(R.string.berkas_rename_hint),
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            TextButton(enabled = ok, onClick = { onConfirm(name.trim()) }) { Text(stringResource(R.string.berkas_rename_ok)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.btn_cancel)) } },
    )
}

@Composable
private fun InfoLine(@StringRes label: Int, value: String) {
    Column(modifier = Modifier.padding(bottom = 10.dp)) {
        Text(stringResource(label), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodyMedium)
    }
}

/** Informasi satu file: jenis, ukuran, tanggal ubah, lokasi. [where] = jalur folder induk. */
@Composable
internal fun InfoDialog(e: Entry, where: String, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.berkas_close)) } },
        title = { Text(e.name, style = MaterialTheme.typography.titleMedium, maxLines = 3, overflow = TextOverflow.Ellipsis) },
        text = {
            Column {
                InfoLine(R.string.berkas_info_type, e.mime.ifEmpty { "?" })
                if (e.size >= 0L) InfoLine(R.string.berkas_info_size, sizeText(e.size) + " (" + e.size + " B)")
                if (e.modified > 0L) {
                    InfoLine(
                        R.string.berkas_info_date,
                        DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(e.modified)),
                    )
                }
                InfoLine(R.string.berkas_info_where, where)
            }
        },
    )
}

/** Dialog Buat baru: pilih Folder atau File, lalu nama. */
@Composable
internal fun CreateDialog(onDismiss: () -> Unit, onConfirm: (name: String, folder: Boolean) -> Unit) {
    var folder by remember { mutableStateOf(true) }
    var name by remember { mutableStateOf("") }
    val ok = name.isNotBlank() && '/' !in name
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.berkas_create_title)) },
        text = {
            Column {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(bottom = 12.dp)) {
                    FilterChip(selected = folder, onClick = { folder = true }, label = { Text(stringResource(R.string.berkas_create_folder)) })
                    FilterChip(selected = !folder, onClick = { folder = false }, label = { Text(stringResource(R.string.berkas_create_file)) })
                }
                CompactField(
                    value = name,
                    onValueChange = { name = it },
                    placeholder = stringResource(R.string.berkas_create_hint),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(enabled = ok, onClick = { onConfirm(name.trim(), folder) }) { Text(stringResource(R.string.berkas_create_ok)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.btn_cancel)) } },
    )
}
