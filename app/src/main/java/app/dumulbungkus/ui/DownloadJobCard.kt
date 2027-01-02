package app.dumulbungkus.ui

import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.runtime.remember
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.dumulbungkus.download.Bandwidth
import app.dumulbungkus.download.DownloadUi
import app.dumulbungkus.download.speedEtaText
import app.dumulbungkus.storage.Prefs
import app.dumulbungkus.R
import app.dumulbungkus.download.ScheduleGate
import app.dumulbungkus.core.formatSize

/**
 * Kartu satu unduhan: progres (dengan Jeda dan Batal) selama berjalan, atau hasilnya (selesai, gagal, dibatalkan)
 * setelah berhenti. Komponen mandiri: menerima satu keadaan unduhan [state] dan aksinya, tanpa tahu dari mana
 * keadaan itu datang. Dipakai [AntreanScreen] per item: satu untuk unduhan aktif dan satu untuk tiap hasil (v0.35.14).
 * Keadaan tanpa kartu (belum ada unduhan) tidak menggambar apa-apa.
 */
@Composable
fun DownloadJobCard(
    state: DownloadUi,
    canRetry: Boolean,
    onPause: () -> Unit,
    onCancel: () -> Unit,
    onRetry: () -> Unit,
    label: String = "", // nama unduhan (judul share atau zip); jadi judul di dalam kartu
    celebrate: Boolean = false, // v0.35.87: hasil yang baru selesai di depan mata: kartu berdenyut, centang membal, getar singkat
    leading: @Composable () -> Unit = {}, // v0.36.756: ikon di kiri kartu
    header: @Composable () -> Unit = {}, // v0.36.756: baris sumber di dalam kartu
    footer: @Composable () -> Unit = {}, // v0.36.757: aksi tambahan di bawah isi kartu hasil
    jalur: @Composable () -> Unit = {},
    onDismiss: () -> Unit = {}, // v0.36.757: tombol Tutup di kanan kartu hasil
) {
    if (!hasJobCard(state)) return
    when (state) {
        is DownloadUi.Running -> ProgressCard(state, label, leading, header, jalur, onPause, onCancel)
        else -> ResultCard(state, label, leading, header, footer, canRetry, onRetry, onDismiss, celebrate)
    }
}

/** Ada kartu untuk [state]: sedang berjalan atau sudah punya hasil. */
fun hasJobCard(state: DownloadUi): Boolean =
    state is DownloadUi.Running || state is DownloadUi.Finished || state is DownloadUi.Failed || state is DownloadUi.Cancelled

/** Pesan galat ramah; detail teknisnya (kalau ada) bisa dibuka-tutup. */
@Composable
internal fun ErrorCard(message: String, detail: String?, onRelogin: (() -> Unit)? = null, pad: Dp = 16.dp) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
    ) {
        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onErrorContainer,
            modifier = Modifier.padding(pad),
        )
        if (onRelogin != null) {
            Button(onClick = onRelogin, modifier = Modifier.padding(start = pad, end = pad, bottom = 8.dp)) {
                Text(stringResource(R.string.relogin_button))
            }
        }
        if (!detail.isNullOrEmpty()) {
            TextButton(onClick = { expanded = !expanded }, modifier = Modifier.padding(horizontal = 8.dp)) {
                Text(stringResource(if (expanded) R.string.compose_detail_hide else R.string.compose_detail_show))
            }
            if (expanded) {
                Text(
                    text = detail,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.padding(start = pad, end = pad, bottom = pad),
                )
            }
        }
    }
}

/**
 * Progres unduhan: judul, bilah, total, kecepatan + sisa waktu, file yang sedang jalan, dan Jeda / Batal.
 * Selama fase menyiapkan (index 0, mis. menyalin zip lama) bilah hanya bergerak kalau ukuran entry-nya diketahui,
 * dan Jeda belum ada (sama dengan UI lama).
 */
@Composable
private fun ProgressCard(
    state: DownloadUi.Running,
    label: String,
    leading: @Composable () -> Unit,
    header: @Composable () -> Unit,
    jalur: @Composable () -> Unit,
    onPause: () -> Unit,
    onCancel: () -> Unit,
) {
    val ctx = LocalContext.current
    val p = state.progress
    val preparing = p.index == 0
    val determinate = !preparing || p.fileTotal > 0
    val remuxing = p.remuxPercent >= 0 // v0.36.24: file sudah utuh, sedang diubah ke MP4
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        // v0.36.756: susunan sama dengan kartu riwayat: ikon, isi, aksi di kanan
        Row(
            modifier = Modifier.heightIn(min = CardMin).padding(start = CardPad, top = CardPad, bottom = CardPad, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
        leading()
        Column(modifier = Modifier.weight(1f).padding(start = 8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            val title = label.ifBlank { p.name }
            // v0.36.832: status file (Mengunduh 2/14) di sebelah judul, baris rincian buat persen+ukuran
            val status = when {
                preparing -> stringResource(R.string.progress_prepare)
                remuxing -> stringResource(R.string.progress_remux_detail, p.remuxPercent)
                state.paused && p.total > 1 -> stringResource(R.string.progress_paused_title, p.index, p.total)
                state.paused -> stringResource(R.string.btn_pause)
                p.total > 1 -> stringResource(R.string.progress_title, p.index, p.total)
                else -> ""
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                if (title.isNotEmpty()) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                }
                if (status.isNotEmpty()) {
                    Text(text = status, style = MaterialTheme.typography.bodySmall.tabular(), color = MaterialTheme.colorScheme.primary, maxLines = 1)
                }
            }
            // v0.36.794: sumber + jalur tujuan satu baris meta, bukan dua baris bertumpuk
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                header()
                Box(modifier = Modifier.weight(1f, fill = false)) { jalur() }
            }
            // v0.36.797: bilah = progres keseluruhan unduhan; ring di ikon = progres file yang sedang jalan
            // (pengganti teks "file ini", lihat MediaIcon di AntreanScreen)
            GradientProgress(
                progress = if (!preparing && p.overallTotal > 0) p.overallPercent / 100f else null, // v0.36.831: total sebagian tetap bilah pasti, bukan animasi menyiapkan
            )
            // v0.36.794: status, total, dan nama file satu baris rincian;
            // kecepatan tetap di kanan supaya angkanya tidak ikut terpotong nama file panjang
            val rincian = buildList {
                if (!remuxing && p.shownTotal > 0) {
                    add(stringResource(R.string.progress_overall, p.shownPercent, formatSize(p.shownBytes), formatSize(p.shownTotal)))
                } else if (!remuxing && !preparing && p.overallTotal > 0) {
                    // v0.36.831: ada file tanpa ukuran rencana, totalnya sebagian (tanda +), persen dari yang diketahui
                    add(stringResource(R.string.progress_overall, p.overallPercent, formatSize(p.overallBytes), formatSize(p.overallTotal) + "+"))
                }
                if (determinate && !remuxing && p.shownTotal <= 0L && p.overallTotal <= 0L) {
                    add(if (p.fileTotal > 0) "${formatSize(p.fileBytes)} / ${formatSize(p.fileTotal)}" else formatSize(p.fileBytes))
                }
                // nama file berjalan hanya untuk unduhan banyak file; saat dijeda p.name berisi label "Dijeda", bukan nama
                if (p.total > 1 && !state.paused && p.name.isNotEmpty()) add(p.name)
            }
            val speed = if (preparing || state.paused || remuxing) null else speedEtaText(ctx, p, state.speedBps)
            if (rincian.isNotEmpty() || speed != null) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (rincian.isNotEmpty()) {
                        Text(
                            text = rincian.joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall.tabular(),
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                    }
                    if (speed != null) {
                        Text(text = speed, style = MaterialTheme.typography.bodySmall.tabular(), color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                    }
                }
            }
            if (state.paused && state.lowBattery) {
                // v0.36.127: jeda otomatis; lanjut sendiri begitu dicas, atau tekan Lanjutkan untuk meneruskan sekarang
                Text(
                    text = stringResource(R.string.paused_low_battery),
                    style = MaterialTheme.typography.bodySmall,
                    color = Cyber.Warn,
                )
            }
            if (state.paused && state.scheduled) {
                // v0.36.128: jeda otomatis karena di luar jadwal unduh
                Text(
                    text = stringResource(R.string.paused_schedule, ScheduleGate.fmt(Prefs.scheduleStart(ctx))),
                    style = MaterialTheme.typography.bodySmall,
                    color = Cyber.Warn,
                )
            }
            if (!preparing && !state.paused && !remuxing && state.slow != Bandwidth.Slow.NONE) {
                Text(
                    text = stringResource(if (state.slow == Bandwidth.Slow.SERVER) R.string.slow_server else R.string.slow_network),
                    style = MaterialTheme.typography.bodySmall,
                    color = Cyber.Warn,
                )
            }
        }
        Column {
            if (!preparing) {
                IconButton(onClick = onPause, enabled = !remuxing, modifier = Modifier.size(40.dp)) {
                    Icon(
                        painterResource(if (state.paused) R.drawable.ic_play_circle else R.drawable.ic_pause_circle),
                        contentDescription = stringResource(if (state.paused) R.string.btn_resume else R.string.btn_pause),
                        tint = if (state.paused) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(28.dp),
                    )
                }
            }
            IconButton(onClick = onCancel, modifier = Modifier.size(40.dp)) {
                Icon(
                    painterResource(R.drawable.ic_close),
                    contentDescription = stringResource(R.string.btn_cancel),
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
        }
    }
}

/**
 * Hasil unduhan: selesai (dengan alasan file gagal, maksimal 5 baris, dan Coba ulang kalau ada yang gagal), dibatalkan,
 * atau galat. v0.36.757: susunannya sama dengan kartu riwayat: ikon, isi, aksi di kanan. [canRetry] false selama Cek
 * berjalan.
 */
@Composable
private fun ResultCard(
    d: DownloadUi,
    label: String,
    leading: @Composable () -> Unit,
    header: @Composable () -> Unit,
    footer: @Composable () -> Unit,
    canRetry: Boolean,
    onRetry: () -> Unit,
    onDismiss: () -> Unit,
    celebrate: Boolean,
) {
    val done = d is DownloadUi.Finished && d.failed == 0
    val message: String
    var detail: String? = null
    var retryText: String? = null
    var hint: String? = null
    var color = MaterialTheme.colorScheme.onSurface
    when (d) {
        is DownloadUi.Failed -> {
            message = d.message
            detail = d.detail
            color = MaterialTheme.colorScheme.error
            // zip sumber penggabungan hilang dan rencananya lengkap: user yang memutuskan unduh penuh ulang (v0.35.29)
            if (d.redo != null) retryText = stringResource(R.string.btn_redo_full, d.redo.failed.size)
        }
        is DownloadUi.Finished -> {
            message = if (d.failed == 0) {
                stringResource(
                    when {
                        d.toFolder -> R.string.msg_done_folder
                        d.merged -> R.string.msg_done_merged
                        else -> R.string.msg_done
                    },
                    d.total,
                )
            } else {
                stringResource(if (d.toFolder) R.string.msg_done_failed_folder else R.string.msg_done_failed, d.failed)
            }
            color = if (d.failed == 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
            val why = d.retry?.failed?.take(5)?.joinToString("\n") { it.label() }
            if (!why.isNullOrEmpty()) detail = stringResource(R.string.detail_fmt, why)
            val retry = d.retry
            if (retry != null) {
                retryText = stringResource(R.string.btn_retry, retry.failed.size)
                // zip: digabung ke zip baru; folder: dilanjutkan ke folder yang sama
                hint = stringResource(if (retry.folder) R.string.retry_hint_folder else R.string.retry_hint)
            }
        }
        is DownloadUi.Cancelled -> message = stringResource(
            when {
                d.toFolder && d.kept -> R.string.msg_cancelled_folder
                d.toFolder -> R.string.msg_cancelled_folder_deleted
                d.kept -> R.string.msg_cancelled_kept
                else -> R.string.msg_cancelled
            },
        )
        else -> return
    }
    // galat: detail teknis disembunyikan sampai diminta; file gagal langsung tampil
    var expanded by rememberSaveable { mutableStateOf(d !is DownloadUi.Failed) }
    val haptic = LocalHapticFeedback.current
    val celebrating = celebrate && done
    val pop = remember { Animatable(if (celebrating) 0.3f else 1f) }
    var flash by remember { mutableStateOf(celebrating) }
    LaunchedEffect(celebrating) {
        if (celebrating) {
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            flash = false
            pop.animateTo(1f, spring(dampingRatio = 0.35f, stiffness = 260f))
        }
    }
    val container by animateColorAsState(
        targetValue = if (flash) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
        animationSpec = tween(900),
        label = "result-flash",
    )
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = container),
    ) {
        Row(
            modifier = Modifier.heightIn(min = CardMin).padding(start = CardPad, top = CardPad, bottom = CardPad, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            leading()
            Column(modifier = Modifier.weight(1f).padding(start = 8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    header()
                    if (label.isNotBlank()) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (done) {
                        Icon(
                            painter = painterResource(R.drawable.ic_check_circle),
                            contentDescription = null,
                            tint = color,
                            modifier = Modifier.size(16.dp).graphicsLayer { scaleX = pop.value; scaleY = pop.value },
                        )
                    }
                    Text(text = message, style = MaterialTheme.typography.bodySmall, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    (d as? DownloadUi.Finished)?.subfolder?.let {
                        Text(text = stringResource(R.string.done_subfolder, it), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                if (!detail.isNullOrEmpty()) {
                    if (d is DownloadUi.Failed) {
                        TextButton(onClick = { expanded = !expanded }, contentPadding = PaddingValues(0.dp)) {
                            Text(stringResource(if (expanded) R.string.compose_detail_hide else R.string.compose_detail_show))
                        }
                    }
                    if (expanded) {
                        Text(
                            text = detail.orEmpty(),
                            fontFamily = FontFamily.Monospace,
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                if (retryText != null && canRetry) {
                    TextButton(onClick = onRetry, contentPadding = PaddingValues(0.dp)) { Text(retryText.orEmpty()) }
                    hint?.let {
                        Text(text = it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                footer()
            }
            IconButton(onClick = onDismiss) {
                Icon(painterResource(R.drawable.ic_close), contentDescription = stringResource(R.string.result_dismiss))
            }
        }
    }
}
