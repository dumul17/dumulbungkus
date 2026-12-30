package app.dumulbungkus.ui

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Environment
import android.os.StatFs
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.dumulbungkus.R
import app.dumulbungkus.core.formatSize
import app.dumulbungkus.download.DownloadHub
import app.dumulbungkus.download.DownloadUi
import app.dumulbungkus.download.ScheduleGate
import app.dumulbungkus.download.totalSpeed
import app.dumulbungkus.storage.Prefs
import app.dumulbungkus.storage.SessionStatus
import app.dumulbungkus.storage.Sessions

/** Filter chip di Antrean dan Riwayat; kartu ringkasan membuka layarnya dengan filter yang sama. */
internal const val ANTREAN_RUNNING = 1
internal const val ANTREAN_UNFINISHED = 2
internal const val RIWAYAT_ALL = 0
internal const val RIWAYAT_DONE = 1
internal const val RIWAYAT_FAILED = 2

internal fun cocokRiwayat(filter: Int, status: SessionStatus?): Boolean = when (filter) {
    RIWAYAT_DONE -> status == SessionStatus.DONE
    RIWAYAT_FAILED -> status == SessionStatus.FAILED || status == SessionStatus.PARTIAL
    else -> true
}

/** v0.36.761: isi Beranda saat belum ada hasil Cek: empat angka yang bisa diketuk, ruang kosong, koneksi, jadwal. */
@Composable
internal fun Ringkasan(sessionsRev: Int, onAntrean: (Int) -> Unit, onRiwayat: (Int) -> Unit) {
    val ctx = LocalContext.current
    val actives by DownloadHub.activeItems.collectAsStateWithLifecycle()
    val queue by DownloadHub.queue.collectAsStateWithLifecycle()
    val results by DownloadHub.results.collectAsStateWithLifecycle()
    val states = actives.values.map { item ->
        key(item.sourceId) {
            val state by DownloadHub.slotFor(item.sourceId).state.collectAsStateWithLifecycle()
            state
        }
    }
    val paused = states.count { (it as? DownloadUi.Running)?.paused == true }
    val running = actives.size - paused
    // hitungannya sama dengan chip "Belum selesai" di Antrean
    val interrupted = remember(sessionsRev, actives, queue, results) {
        val all = Sessions.interruptedAll(ctx)
        all.size - destBusySessions(all, DownloadHub.inFlight()).size
    }
    val unfinished = paused + queue.size + interrupted + results.count {
        it.state is DownloadUi.Failed || it.state is DownloadUi.Cancelled ||
            (it.state is DownloadUi.Finished && it.state.failed > 0)
    }
    val history = remember(sessionsRev, results) { Sessions.load(ctx).filter { it.replacedBy.isEmpty() } }
    var resumed by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { resumed++ }
    val free = remember(resumed, results) {
        runCatching { StatFs(Environment.getExternalStorageDirectory().path).availableBytes }.getOrNull()
    }
    val network = remember(resumed) { networkLabel(ctx) }
    val speed = totalSpeed(states).speedBps

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Angka(running, R.string.home_card_running, if (speed > 0) formatSize(speed) + "/s" else null, Modifier.weight(1f)) {
                onAntrean(ANTREAN_RUNNING)
            }
            Angka(unfinished, R.string.home_card_unfinished, null, Modifier.weight(1f)) { onAntrean(ANTREAN_UNFINISHED) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Angka(history.count { cocokRiwayat(RIWAYAT_DONE, it.status) }, R.string.status_done, null, Modifier.weight(1f)) {
                onRiwayat(RIWAYAT_DONE)
            }
            Angka(history.count { cocokRiwayat(RIWAYAT_FAILED, it.status) }, R.string.status_failed, null, Modifier.weight(1f)) {
                onRiwayat(RIWAYAT_FAILED)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Info(R.string.home_free_space, free?.let(::formatSize) ?: "-", Modifier.weight(1f))
            Info(R.string.home_connection, stringResource(network), Modifier.weight(1f))
        }
        if (Prefs.scheduleOn(ctx)) {
            Info(R.string.home_schedule, ScheduleGate.fmt(Prefs.scheduleStart(ctx)) + " - " + ScheduleGate.fmt(Prefs.scheduleEnd(ctx)), Modifier)
        }
    }
}

@Composable
private fun Angka(count: Int, label: Int, extra: String?, modifier: Modifier, onClick: () -> Unit) {
    Card(
        modifier = modifier.clip(CardDefaults.shape).clickable(onClick = onClick),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(14.dp)) {
            Text(text = count.toString(), style = MaterialTheme.typography.headlineMedium.tabular(), color = MaterialTheme.colorScheme.primary)
            Text(text = stringResource(label), style = MaterialTheme.typography.bodyMedium, maxLines = 1)
            // baris laju selalu ada supaya tinggi kartu tidak loncat
            Text(
                text = extra.orEmpty(),
                style = MaterialTheme.typography.bodySmall.tabular(),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun Info(label: Int, value: String, modifier: Modifier) {
    Column(modifier = modifier.padding(horizontal = 4.dp)) {
        Text(text = stringResource(label), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(text = value, style = MaterialTheme.typography.bodyLarge.tabular())
    }
}

private fun networkLabel(ctx: Context): Int = runCatching {
    val cm = ctx.applicationContext.getSystemService(ConnectivityManager::class.java)
    val caps = cm?.getNetworkCapabilities(cm.activeNetwork)
    when {
        caps == null -> R.string.home_net_none
        caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> R.string.home_net_wifi
        caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> R.string.home_net_cellular
        else -> R.string.home_net_other
    }
}.getOrDefault(R.string.home_net_other)
