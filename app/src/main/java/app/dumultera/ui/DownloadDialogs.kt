package app.dumultera.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import app.dumultera.MainViewModel
import app.dumultera.PendingDialog
import app.dumultera.R
import app.dumultera.describeNetwork
import app.dumultera.formatSize

/**
 * Dialog yang menunggu keputusan user (ruang kurang, bukan Wi-Fi, hapus zip lama). Isinya dari
 * [MainViewModel.pendingDialog], jadi tampil lagi kalau layar dibuat ulang. Struktur folder menyusul di langkah 6c.
 */
@Composable
fun PendingDialogHost(vm: MainViewModel, flow: DownloadFlow) {
    when (val d = vm.pendingDialog) {
        is PendingDialog.Space -> AlertDialog(
            onDismissRequest = { flow.spaceCancel(d) },
            title = { Text(stringResource(R.string.space_title)) },
            text = { Text(stringResource(R.string.space_msg, formatSize(d.needed), formatSize(d.free))) },
            confirmButton = { TextButton(onClick = { flow.spaceContinue(d) }) { Text(stringResource(R.string.space_continue)) } },
            dismissButton = { TextButton(onClick = { flow.spaceCancel(d) }) { Text(stringResource(R.string.btn_cancel)) } },
        )
        is PendingDialog.Wifi -> AlertDialog(
            onDismissRequest = { flow.wifiCancel(d) },
            title = { Text(stringResource(R.string.wifi_title)) },
            text = {
                // koneksi yang terdeteksi, supaya jelas kenapa dianggap berbayar (dibaca sekali per dialog)
                val ctx = LocalContext.current
                val net = remember(d) { describeNetwork(ctx) }
                Text(stringResource(R.string.wifi_msg) + "\n\n" + stringResource(R.string.wifi_detected, stringResource(net)))
            },
            // dua pilihan ditumpuk: label panjang tidak muat sebaris di layar sempit
            confirmButton = {
                Column(horizontalAlignment = Alignment.End) {
                    TextButton(onClick = { flow.wifiChoose(d, wifiOnly = true) }) { Text(stringResource(R.string.wifi_wait)) }
                    TextButton(onClick = { flow.wifiChoose(d, wifiOnly = false) }) { Text(stringResource(R.string.wifi_continue)) }
                }
            },
            dismissButton = { TextButton(onClick = { flow.wifiCancel(d) }) { Text(stringResource(R.string.btn_cancel)) } },
        )
        is PendingDialog.OldZip -> AlertDialog(
            onDismissRequest = { flow.oldZipKeep() },
            title = { Text(stringResource(R.string.old_zip_title)) },
            // nama dan ukuran zip lama supaya jelas apa yang dihapus
            text = { Text(stringResource(R.string.old_zip_msg, d.label ?: stringResource(R.string.old_zip_unnamed))) },
            // dua pilihan hapus ditumpuk: label panjang tidak muat sebaris di layar sempit
            confirmButton = {
                Column(horizontalAlignment = Alignment.End) {
                    TextButton(onClick = { flow.oldZipDelete(d) }) { Text(stringResource(R.string.old_zip_delete)) }
                    TextButton(onClick = { flow.oldZipAlways(d) }) { Text(stringResource(R.string.old_zip_always)) }
                }
            },
            dismissButton = { TextButton(onClick = { flow.oldZipKeep() }) { Text(stringResource(R.string.old_zip_keep)) } },
        )
        else -> Unit
    }
}
