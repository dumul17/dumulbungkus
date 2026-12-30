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
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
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
    label: String = "", // nama unduhan (judul share atau zip); tampil di atas kartu kalau tidak kosong (v0.35.14)
    celebrate: Boolean = false, // v0.35.87: hasil yang baru selesai di depan mata: kartu berdenyut, centang membal, getar singkat
) {
    if (!hasJobCard(state)) return
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (label.isNotBlank()) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        when (state) {
            is DownloadUi.Running -> ProgressCard(state = state, label = label, onPause = onPause, onCancel = onCancel)
            is DownloadUi.Finished, is DownloadUi.Failed, is DownloadUi.Cancelled ->
                DownloadResult(state, canRetry = canRetry, onRetry = onRetry, celebrate = celebrate)
            else -> Unit
        }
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
private fun ProgressCard(state: DownloadUi.Running, label: String, onPause: () -> Unit, onCancel: () -> Unit) {
    val ctx = LocalContext.current
    val p = state.progress
    val preparing = p.index == 0
    val determinate = !preparing || p.fileTotal > 0
    val remuxing = p.remuxPercent >= 0 // v0.36.24: file sudah utuh, sedang diubah ke MP4
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            // v0.36.753: judul generik "Mengunduh 1/1" dibuang; hanya tahap khusus / banyak file yang berjudul
            if (preparing || remuxing || p.total > 1) {
                Text(
                    text = when {
                        preparing -> stringResource(R.string.progress_prepare)
                        remuxing -> stringResource(R.string.progress_remux_title, p.index, p.total)
                        else -> stringResource(R.string.progress_title, p.index, p.total)
                    },
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
            if (remuxing) {
                GradientProgress(progress = p.remuxPercent / 100f)
                Text(
                    text = stringResource(R.string.progress_remux_detail, p.remuxPercent),
                    style = MaterialTheme.typography.bodyMedium.tabular(),
                    color = MaterialTheme.colorScheme.primary,
                )
            } else if (determinate) {
                if (p.shownTotal > 0) {
                    GradientProgress(progress = p.shownPercent / 100f)
                    Text(
                        text = stringResource(R.string.progress_overall, p.shownPercent, formatSize(p.shownBytes), formatSize(p.shownTotal)),
                        style = MaterialTheme.typography.bodyMedium.tabular(),
                        color = MaterialTheme.colorScheme.primary,
                    )
                } else {
                    GradientProgress(progress = null)
                }
            } else {
                GradientProgress(progress = null)
            }
            val speed = if (preparing || state.paused || remuxing) null else speedEtaText(ctx, p, state.speedBps)
            if (speed != null) {
                Text(text = speed, style = MaterialTheme.typography.bodySmall.tabular(), color = MaterialTheme.colorScheme.onSurfaceVariant)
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
            // v0.36.752: nama file yang sama dengan label kartu tidak diulang
            if (p.name.isNotEmpty() && !label.endsWith(p.name)) {
                Text(
                    text = p.name,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            // v0.36.752: unduhan satu file cukup baris total; rincian file hanya untuk banyak file
            if (determinate && !remuxing && (p.total > 1 || p.shownTotal <= 0L)) {
                Text(
                    text = if (p.fileTotal > 0) {
                        stringResource(R.string.progress_file_detail, p.filePercent, formatSize(p.fileBytes), formatSize(p.fileTotal))
                    } else {
                        formatSize(p.fileBytes)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                if (!preparing) {
                    IconButton(onClick = onPause, enabled = !remuxing, modifier = Modifier.size(36.dp)) {
                        Icon(
                            painterResource(if (state.paused) R.drawable.ic_play_arrow else R.drawable.ic_pause),
                            contentDescription = stringResource(if (state.paused) R.string.btn_resume else R.string.btn_pause),
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
                IconButton(onClick = onCancel, modifier = Modifier.size(36.dp)) {
                    Icon(
                        painterResource(R.drawable.ic_close),
                        contentDescription = stringResource(R.string.btn_cancel),
                        tint = MaterialTheme.colorScheme.error,
                    )
                }
            }
        }
    }
}

/**
 * Hasil unduhan terakhir: selesai (dengan alasan file gagal, maksimal 5 baris, dan tombol Coba ulang kalau ada yang
 * gagal), dibatalkan, atau galat. [canRetry] false selama Cek berjalan.
 */
@Composable
private fun DownloadResult(d: DownloadUi, canRetry: Boolean, onRetry: () -> Unit, celebrate: Boolean = false) {
    when (d) {
        is DownloadUi.Failed -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            ErrorCard(message = d.message, detail = d.detail, pad = CardPad)
            // zip sumber penggabungan hilang dan rencananya lengkap: user yang memutuskan unduh penuh ulang (v0.35.29)
            if (d.redo != null && canRetry) {
                Button(onClick = onRetry, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.btn_redo_full, d.redo.failed.size))
                }
            }
        }
        is DownloadUi.Finished -> {
            val message = if (d.failed == 0) {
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
            val why = d.retry?.failed?.take(5)?.joinToString("\n") { it.label() }
            val detail = if (why.isNullOrEmpty()) null else stringResource(R.string.detail_fmt, why)
            val retry = d.retry
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ResultCard(
                    message = message,
                    detail = detail,
                    color = if (d.failed == 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                    icon = if (d.failed == 0) R.drawable.ic_check_circle else null,
                    celebrate = celebrate && d.failed == 0,
                )
                if (retry != null && canRetry) {
                    Button(onClick = onRetry, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.btn_retry, retry.failed.size))
                    }
                    // zip: digabung ke zip baru; folder: dilanjutkan ke folder yang sama
                    Text(
                        text = stringResource(if (retry.folder) R.string.retry_hint_folder else R.string.retry_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        is DownloadUi.Cancelled -> ResultCard(
            message = stringResource(
                when {
                    d.toFolder && d.kept -> R.string.msg_cancelled_folder
                    d.toFolder -> R.string.msg_cancelled_folder_deleted
                    d.kept -> R.string.msg_cancelled_kept
                    else -> R.string.msg_cancelled
                },
            ),
            detail = null,
            color = MaterialTheme.colorScheme.onSurface,
        )
        else -> Unit
    }
}

@Composable
private fun ResultCard(
    message: String,
    detail: String?,
    color: androidx.compose.ui.graphics.Color,
    icon: Int? = null,
    celebrate: Boolean = false,
) {
    val haptic = LocalHapticFeedback.current
    val pop = remember { Animatable(if (celebrate) 0.3f else 1f) }
    var flash by remember { mutableStateOf(celebrate) }
    LaunchedEffect(celebrate) {
        if (celebrate) {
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
        if (icon != null) {
            Row(
                modifier = Modifier.padding(CardPad),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Icon(
                    painter = painterResource(icon),
                    contentDescription = null,
                    tint = color,
                    modifier = Modifier.size(20.dp).graphicsLayer { scaleX = pop.value; scaleY = pop.value },
                )
                Text(text = message, style = MaterialTheme.typography.bodyMedium, color = color)
            }
        } else {
            Text(text = message, style = MaterialTheme.typography.bodyMedium, color = color, modifier = Modifier.padding(CardPad))
        }
        if (!detail.isNullOrEmpty()) {
            Text(
                text = detail,
                fontFamily = FontFamily.Monospace,
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = CardPad, end = CardPad, bottom = CardPad),
            )
        }
    }
}
