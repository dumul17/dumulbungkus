package app.dumulbungkus.ui

import android.text.format.DateUtils
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.dumulbungkus.download.DownloadFlow
import app.dumulbungkus.download.PendingDialog
import app.dumulbungkus.download.ResumeUi
import app.dumulbungkus.ui.MainViewModel
import app.dumulbungkus.download.NameClash
import app.dumulbungkus.R
import app.dumulbungkus.ui.TabRequest
import app.dumulbungkus.download.describeNetwork
import app.dumulbungkus.core.formatSize

/**
 * Dialog yang menunggu keputusan user (ruang kurang, bukan Wi-Fi, hapus zip lama, dan yang dari Lanjutkan dari zip
 * lama: penjelasan, zip belum dikenal, zip dikenali, pilihan daftar, struktur folder). Isinya dari
 * [MainViewModel.pendingDialog], jadi tampil lagi kalau layar dibuat ulang.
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
        is PendingDialog.Mp4 -> AlertDialog(
            onDismissRequest = { flow.mp4Cancel(d) },
            title = { Text(stringResource(R.string.mp4_title)) },
            text = { Text(stringResource(R.string.mp4_msg)) },
            // dua pilihan ditumpuk: label panjang tidak muat sebaris di layar sempit
            confirmButton = {
                Column(horizontalAlignment = Alignment.End) {
                    TextButton(onClick = { flow.mp4Choose(d, convert = true) }) { Text(stringResource(R.string.mp4_continue)) }
                    TextButton(onClick = { flow.mp4Choose(d, convert = false) }) { Text(stringResource(R.string.mp4_skip)) }
                }
            },
            dismissButton = { TextButton(onClick = { flow.mp4Cancel(d) }) { Text(stringResource(R.string.btn_cancel)) } },
        )
        is PendingDialog.Clash -> AlertDialog(
            onDismissRequest = { flow.clashCancel(d) },
            title = { Text(stringResource(R.string.clash_ask_title)) },
            text = {
                val names = d.sample.joinToString("\n") { "• $it" }
                val more = if (d.count > d.sample.size) "\n" + stringResource(R.string.clash_ask_more, d.count - d.sample.size) else ""
                Text(
                    stringResource(R.string.clash_ask_msg, d.count) + "\n\n" + names + more,
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                )
            },
            // v0.36.169 (audit #7): kelima tombol (empat pilihan + Batal) ditumpuk dalam satu kolom. Dulu Batal di slot terpisah dan
            // kolom empat tombol di slot lain berebut tinggi area tombol, sehingga di layar kecil/font besar ada yang terpotong.
            // Teks pesan dibuat bisa digulir (text di atas), jadi daftar nama yang panjang tidak menekan area tombol.
            confirmButton = {
                Column(horizontalAlignment = Alignment.End) {
                    TextButton(onClick = { flow.clashChoose(d, NameClash.RENAME) }) { Text(stringResource(R.string.clash_ask_rename)) }
                    TextButton(onClick = { flow.clashChoose(d, NameClash.OVERWRITE) }) { Text(stringResource(R.string.clash_ask_overwrite)) }
                    TextButton(onClick = { flow.clashChoose(d, NameClash.SKIP) }) { Text(stringResource(R.string.clash_ask_skip)) }
                    TextButton(onClick = { flow.clashChoose(d, NameClash.AUTO) }) { Text(stringResource(R.string.clash_ask_auto)) }
                    TextButton(onClick = { flow.clashCancel(d) }) { Text(stringResource(R.string.btn_cancel)) }
                }
            },
        )
        is PendingDialog.RootClash -> AlertDialog(
            onDismissRequest = { flow.rootCancel(d) },
            title = { Text(stringResource(R.string.clash_root_title)) },
            text = {
                val names = d.clashes.take(3).joinToString("\n") { "• " + it.name }
                val more = if (d.clashes.size > 3) "\n" + stringResource(R.string.clash_ask_more, d.clashes.size - 3) else ""
                Text(
                    stringResource(R.string.clash_root_msg, d.clashes.size, d.lane) + "\n\n" + names + more,
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                )
            },
            // satu kolom, sama alasannya dengan dialog Clash (v0.36.169)
            confirmButton = {
                Column(horizontalAlignment = Alignment.End) {
                    TextButton(onClick = { flow.rootChoose(d, skip = false) }) { Text(stringResource(R.string.clash_root_download)) }
                    TextButton(onClick = { flow.rootChoose(d, skip = true) }) { Text(stringResource(R.string.clash_ask_skip)) }
                    TextButton(onClick = { flow.rootCancel(d) }) { Text(stringResource(R.string.btn_cancel)) }
                }
            },
        )
        is PendingDialog.OldZip -> AlertDialog(
            onDismissRequest = { flow.oldZipKeep() },
            title = { Text(stringResource(R.string.old_zip_title)) },
            // nama dan ukuran zip lama supaya jelas apa yang dihapus
            text = { Text(stringResource(if (d.complete) R.string.old_zip_msg else R.string.old_zip_msg_incomplete, d.label ?: stringResource(R.string.old_zip_unnamed))) },
            // dua pilihan hapus ditumpuk: label panjang tidak muat sebaris di layar sempit
            confirmButton = {
                Column(horizontalAlignment = Alignment.End) {
                    TextButton(onClick = { flow.oldZipDelete(d) }) { Text(stringResource(R.string.old_zip_delete)) }
                    if (d.complete) TextButton(onClick = { flow.oldZipAlways(d) }) { Text(stringResource(R.string.old_zip_always)) }
                }
            },
            dismissButton = { TextButton(onClick = { flow.oldZipKeep() }) { Text(stringResource(R.string.old_zip_keep)) } },
        )
        PendingDialog.ResumeIntro -> AlertDialog(
            onDismissRequest = { flow.dismissDialog() },
            title = { Text(stringResource(R.string.resume_zip_title)) },
            text = { Text(stringResource(R.string.resume_zip_msg)) },
            confirmButton = { TextButton(onClick = { flow.resumeIntroPick() }) { Text(stringResource(R.string.resume_zip_pick)) } },
            dismissButton = { TextButton(onClick = { flow.dismissDialog() }) { Text(stringResource(R.string.btn_cancel)) } },
        )
        PendingDialog.UnknownZip -> AlertDialog(
            onDismissRequest = { flow.dismissDialog() },
            title = { Text(stringResource(R.string.resume_unknown_title)) },
            text = { Text(stringResource(R.string.resume_unknown_msg)) },
            confirmButton = {
                TextButton(onClick = {
                    flow.dismissDialog()
                    vm.tabRequest = TabRequest(HostTab.Beranda.ordinal)
                }) { Text(stringResource(R.string.resume_goto_home)) }
            },
            dismissButton = { TextButton(onClick = { flow.dismissDialog() }) { Text(stringResource(android.R.string.ok)) } },
        )
        is PendingDialog.ResumeKnown -> AlertDialog(
            onDismissRequest = { flow.dismissDialog() },
            title = { Text(stringResource(R.string.resume_known_ok_title)) },
            text = {
                // kapan unduhan itu dimulai, relatif dari sekarang (dihitung sekali per dialog)
                val ago = remember(d) {
                    DateUtils.getRelativeTimeSpanString(d.session.time, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS)
                }
                Text(
                    stringResource(
                        R.string.resume_known_msg,
                        d.session.title.ifEmpty { d.session.link },
                        d.session.paths.size,
                        ago,
                    ),
                )
            },
            confirmButton = {
                Column(horizontalAlignment = Alignment.End) {
                    TextButton(onClick = { flow.resumeKnownGo(d) }) { Text(stringResource(R.string.resume_go)) }
                    TextButton(onClick = { flow.resumeKnownReselect(d) }) {
                        Text(stringResource(R.string.resume_folder_reselect))
                    }
                }
            },
            dismissButton = { TextButton(onClick = { flow.dismissDialog() }) { Text(stringResource(R.string.btn_cancel)) } },
        )
        is PendingDialog.ResumeChoice -> AlertDialog(
            onDismissRequest = { flow.dismissDialog() },
            title = {
                Text(stringResource(R.string.resume_known_title, d.session.title.ifEmpty { stringResource(R.string.old_zip_unnamed) }))
            },
            // pilihan ditumpuk penuh lebar: label panjang tidak muat sebaris di layar sempit
            text = {
                Column(horizontalAlignment = Alignment.Start) {
                    TextButton(onClick = { flow.resumeChoose(d, 0) }, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.resume_opt_old, d.session.paths.size))
                    }
                    TextButton(onClick = { flow.resumeChoose(d, 1) }, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.resume_opt_mine, d.mineCount))
                    }
                    d.bothCount?.let { both ->
                        TextButton(onClick = { flow.resumeChoose(d, 2) }, modifier = Modifier.fillMaxWidth()) {
                            Text(stringResource(R.string.resume_opt_both, both))
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { flow.dismissDialog() }) { Text(stringResource(R.string.btn_cancel)) } },
        )
        is PendingDialog.ResumeGone -> AlertDialog(
            onDismissRequest = { flow.dismissDialog() },
            title = { Text(stringResource(R.string.resume_gone_title)) },
            text = {
                Text(stringResource(R.string.resume_gone_msg, d.session.zipName.ifEmpty { stringResource(R.string.old_zip_unnamed) }))
            },
            confirmButton = {
                Column(horizontalAlignment = Alignment.End) {
                    TextButton(onClick = { flow.resumeGonePick() }) { Text(stringResource(R.string.resume_gone_pick)) }
                    TextButton(onClick = { flow.resumeGoneRemove(d) }) { Text(stringResource(R.string.data_session_remove)) }
                }
            },
            dismissButton = { TextButton(onClick = { flow.dismissDialog() }) { Text(stringResource(R.string.btn_cancel)) } },
        )
        is PendingDialog.ResumeFolder -> {
            val name = d.folderName ?: d.session.zipName.ifEmpty { "-" }
            val allDone = d.folderName != null && d.total > 0 && d.done == d.total
            val none = d.folderName != null && d.done == 0
            AlertDialog(
                onDismissRequest = { flow.dismissDialog() },
                title = {
                    Text(
                        stringResource(
                            when {
                                d.folderName == null -> R.string.resume_folder_gone_title
                                allDone -> R.string.resume_folder_done_title
                                else -> R.string.resume_folder_title
                            },
                        ),
                    )
                },
                text = {
                    Text(
                        when {
                            d.folderName == null -> stringResource(R.string.resume_folder_gone_msg, name)
                            allDone -> stringResource(R.string.resume_folder_done_msg, d.total, name)
                            none -> stringResource(R.string.resume_folder_none_msg, d.total, name, formatSize(d.remaining))
                            else -> stringResource(
                                R.string.resume_folder_part_msg,
                                d.done,
                                d.total,
                                name,
                                d.total - d.done,
                                formatSize(d.remaining),
                            )
                        },
                    )
                },
                // pilihan ditumpuk: label panjang tidak muat sebaris di layar sempit
                confirmButton = {
                    Column(horizontalAlignment = Alignment.End) {
                        if (d.folderName != null && !allDone) {
                            TextButton(onClick = { flow.resumeFolderGo(d) }) {
                                Text(stringResource(if (none) R.string.resume_folder_all else R.string.resume_go))
                            }
                        }
                        // v0.35.56: Pilih ulang juga saat sudah lengkap (mau menambah file), bukan hanya saat masih ada sisa
                        TextButton(onClick = { flow.resumeFolderReselect(d) }) {
                            Text(stringResource(R.string.resume_folder_reselect))
                        }
                        TextButton(onClick = { flow.resumeFolderPickOther(d) }) {
                            Text(stringResource(if (d.folderName == null) R.string.resume_folder_pick else R.string.resume_folder_pick_other))
                        }
                    }
                },
                dismissButton = {
                    TextButton(onClick = { flow.dismissDialog() }) {
                        Text(stringResource(if (allDone) android.R.string.ok else R.string.btn_cancel))
                    }
                },
            )
        }
        is PendingDialog.CancelActive -> AlertDialog(
            // keluar dari dialog (ketuk di luar atau Kembali) = unduhan terus berjalan
            onDismissRequest = { flow.dismissDialog() },
            title = { Text(stringResource(R.string.cancel_title)) },
            text = {
                val what = stringResource(if (d.toFolder) R.string.cancel_msg_folder else R.string.cancel_msg_zip)
                Text(if (d.label.isBlank()) what else d.label + "\n\n" + what)
            },
            // tiga pilihan ditumpuk: label panjang tidak muat sebaris di layar sempit
            confirmButton = {
                Column(horizontalAlignment = Alignment.End) {
                    TextButton(onClick = { flow.cancelActive(d, keep = true) }) { Text(stringResource(R.string.cancel_keep)) }
                    TextButton(onClick = { flow.cancelActive(d, keep = false) }) { Text(stringResource(R.string.cancel_delete)) }
                }
            },
            dismissButton = { TextButton(onClick = { flow.dismissDialog() }) { Text(stringResource(R.string.cancel_back)) } },
        )
        is PendingDialog.Structure -> AlertDialog(
            onDismissRequest = { flow.dismissDialog() },
            title = { Text(stringResource(R.string.structure_title)) },
            text = {
                val on = stringResource(R.string.structure_on)
                val off = stringResource(R.string.structure_off)
                // zip lama dibuat dengan kebalikan dari setelan sekarang
                Text(stringResource(R.string.structure_msg, if (d.keep) off else on, if (d.keep) on else off))
            },
            // dua pilihan ditumpuk: label panjang tidak muat sebaris di layar sempit
            confirmButton = {
                Column(horizontalAlignment = Alignment.End) {
                    TextButton(onClick = { flow.structureUseZip(d) }) { Text(stringResource(R.string.structure_use_zip)) }
                    TextButton(onClick = { flow.structureKeepNow(d) }) { Text(stringResource(R.string.structure_keep_now)) }
                }
            },
            dismissButton = { TextButton(onClick = { flow.dismissDialog() }) { Text(stringResource(R.string.btn_cancel)) } },
        )
        else -> Unit
    }
}

/**
 * v0.35.50 (ResumeJob): panel proses Lanjutkan, modal di tab mana pun. Selama Cek link, pengukuran ukuran, atau ringkasan
 * folder berjalan, ketukan di belakangnya diblokir dan hanya Batal yang menutupnya (Kembali dan ketuk di luar tidak).
 * Cek gagal: panel gagal dengan Coba lagi, Buka di Beranda (jalan lama, tempat halaman web verifikasi), dan Tutup.
 * Dialog hasilnya (Lanjutkan, Pilih ulang, Pilih folder lain, zip dikenali, struktur) tetap lewat [PendingDialogHost].
 */
@Composable
fun ResumePanelHost(vm: MainViewModel, flow: DownloadFlow, onRelogin: () -> Unit = {}) {
    val u = vm.resumeUi ?: return
    when (u) {
        is ResumeUi.Failed -> AlertDialog(
            onDismissRequest = { flow.resumeCancel() },
            title = { Text(stringResource(R.string.resume_fail_title)) },
            text = {
                Column {
                    Text(u.message)
                    if (u.verify) {
                        Text(stringResource(R.string.resume_fail_verify_hint), Modifier.padding(top = 8.dp))
                    }
                }
            },
            // pilihan ditumpuk: label panjang tidak muat sebaris di layar sempit
            confirmButton = {
                Column(horizontalAlignment = Alignment.End) {
                    if (u.relogin) {
                        // sesi login bermasalah: Login ulang (panel ditutup, Lanjutkan diulang otomatis sesudah login tersimpan)
                        TextButton(onClick = { vm.reloginFor = u.req; vm.resumeUi = null; onRelogin() }) {
                            Text(stringResource(R.string.relogin_button))
                        }
                    }
                    TextButton(onClick = { flow.resumeRetry(u) }) { Text(stringResource(R.string.resume_retry)) }
                    if (!u.relogin) {
                        TextButton(onClick = { flow.resumeViaHome(u) }) { Text(stringResource(R.string.resume_open_home)) }
                    }
                }
            },
            dismissButton = { TextButton(onClick = { flow.resumeCancel() }) { Text(stringResource(R.string.resume_close)) } },
        )
        else -> {
            val progress by vm.checkProgress.collectAsStateWithLifecycle()
            val label = when {
                u is ResumeUi.CheckingFolder -> R.string.resume_checking_folder
                u is ResumeUi.Checking && u.sizing -> R.string.resume_panel_sizing
                u is ResumeUi.Web -> R.string.resume_panel_web
                else -> R.string.resume_panel_link
            }
            AlertDialog(
                onDismissRequest = {}, // modal: hanya tombol Batal yang menutup
                properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false),
                title = { Text(stringResource(R.string.resume_panel_title)) },
                text = {
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.width(16.dp))
                            Text(stringResource(label))
                        }
                        val name = u.req.session.zipName.ifBlank { u.req.session.title }
                        if (name.isNotBlank()) {
                            Text(
                                name,
                                Modifier.padding(top = 12.dp),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (progress.isNotBlank() && u !is ResumeUi.CheckingFolder) {
                            Text(
                                progress,
                                Modifier.padding(top = 4.dp),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                },
                confirmButton = { TextButton(onClick = { flow.resumeCancel() }) { Text(stringResource(R.string.btn_cancel)) } },
            )
        }
    }
}
