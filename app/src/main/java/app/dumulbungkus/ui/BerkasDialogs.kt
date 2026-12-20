package app.dumulbungkus.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.dumulbungkus.R
import app.dumulbungkus.core.formatSize
import app.dumulbungkus.storage.DlSession

/*
 * v0.36.335: tiga dialog layar utama Berkas yang tidak menyimpan state layar (bedah BerkasScreen batch 12, bagian pertama),
 * dipindah dari BerkasScreen.kt: [PartPickDialog] (pilih link asal `.part`), [RemuxProgressDialog] (progres .ts ke MP4 / suara ke
 * .m4a, membaca [BerkasRemux]) dan [PastingDialog] (menunggu Tempel). Perilaku tidak berubah: yang tadinya mengubah state layar
 * sekarang lewat callback (`onDismiss`, `onPick`) yang dipasang pemanggil dengan isi yang sama.
 * Dialog hapus, ganti nama, buat baru, dan hapus sisa TIDAK ikut: isinya menulis state layar (hits, rev, picked) dan jadi batch 13.
 */

/** v0.35.44: dialog pilih link asal `.part` tanpa identitas; memilih satu kandidat = tutup dialog lalu buka lembar aksi dengan Lanjutkan. */
@Composable
internal fun PartPickDialog(pk: PartPick, onDismiss: () -> Unit, onPick: (DlSession) -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.berkas_part_pick_title)) },
        text = {
            Column {
                Text(
                    text = stringResource(R.string.berkas_part_pick_msg, pk.e.name),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(bottom = 8.dp),
                )
                pk.cands.forEach { c ->
                    TextButton(
                        onClick = { onPick(c) },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Text(c.title.ifEmpty { c.link }, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text(
                                text = c.link,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.btn_cancel)) } },
    )
}

/** Dialog progres pengubahan .ts ke MP4 atau pengambilan suara ke .m4a ([n] = nama file); tidak bisa ditutup, hanya Batal. */
@Composable
internal fun RemuxProgressDialog(n: String) {
    AlertDialog(
        onDismissRequest = {},
        title = { Text(stringResource(if (BerkasRemux.audio) R.string.berkas_audio_title else R.string.berkas_remux_title)) },
        text = {
            Column {
                Text(n, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                LinearProgressIndicator(
                    progress = { BerkasRemux.pct / 100f },
                    modifier = Modifier.fillMaxWidth().padding(top = 16.dp),
                )
                Text(
                    text = "${BerkasRemux.pct}%",
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(top = 8.dp),
                )
                Text(
                    text = stringResource(if (BerkasRemux.audio) R.string.berkas_audio_note else R.string.berkas_remux_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
        },
        confirmButton = { TextButton(onClick = { BerkasRemux.job?.cancel() }) { Text(stringResource(R.string.btn_cancel)) } },
    )
}

/** v0.36.367: peringatan ruang penyimpanan tidak cukup untuk pengubahan .ts ke MP4 ([needed] dan [free] dalam byte); tidak ada yang dibuat atau diubah. */
@Composable
internal fun RemuxSpaceDialog(needed: Long, free: Long, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.berkas_remux_space_title)) },
        text = { Text(stringResource(R.string.berkas_remux_space_msg, formatSize(needed), formatSize(free))) },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.berkas_remux_space_ok)) } },
    )
}

/**
 * v0.36.457: pengubahan ke MP4 gagal. Toast hilang sendiri dan tidak membawa sebab lengkap; dialog ini bertahan sampai ditutup
 * dan punya tombol Kirim log (codec/trek yang terbaca, semua bacaan ukuran hasil, tahap yang gagal).
 */
@Composable
internal fun RemuxFailDialog(name: String, reason: String, onSend: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.berkas_remux_fail_title)) },
        text = { Text(stringResource(R.string.berkas_remux_fail_msg, name, reason)) },
        confirmButton = { TextButton(onClick = onSend) { Text(stringResource(R.string.berkas_remux_fail_send)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.berkas_remux_fail_close)) } },
    )
}

/** Dialog menunggu selama Tempel berjalan; tidak bisa ditutup. */
@Composable
internal fun PastingDialog() {
    AlertDialog(
        onDismissRequest = {},
        confirmButton = {},
        text = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(modifier = Modifier.size(28.dp), strokeWidth = 3.dp)
                Spacer(Modifier.width(16.dp))
                Text(stringResource(R.string.berkas_pasting))
            }
        },
    )
}
