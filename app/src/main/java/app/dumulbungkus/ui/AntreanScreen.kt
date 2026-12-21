package app.dumulbungkus.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.background
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animateFloatAsState
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import android.text.format.DateUtils
import app.dumulbungkus.storage.DlSession
import app.dumulbungkus.download.DownloadHub
import app.dumulbungkus.download.DownloadService
import app.dumulbungkus.download.DownloadUi
import app.dumulbungkus.ui.MainViewModel
import app.dumulbungkus.download.PendingDownload
import app.dumulbungkus.storage.Prefs
import app.dumulbungkus.download.QueueItem
import app.dumulbungkus.R
import app.dumulbungkus.download.ResultItem
import app.dumulbungkus.download.ScheduleGate
import app.dumulbungkus.download.RetryPlan
import app.dumulbungkus.storage.SessionStatus
import app.dumulbungkus.storage.Sessions
import app.dumulbungkus.core.Sources
import app.dumulbungkus.core.formatSizePartial
import androidx.compose.foundation.border

/**
 * Tab Antrean. v0.35.14 (Fase 5b): daftar yang bisa dilipat per sumber (TeraBox, Google Drive). Tiap sumber memuat
 * unduhan yang sedang berjalan ([DownloadJobCard] dengan Jeda dan Batal), unduhan yang menunggu (Batal = keluar dari
 * antrean), dan hasil yang sudah berakhir (dengan Coba ulang, bisa ditutup). Header sumber meringkas isinya
 * ("1 jalan, 3 antri"); sumber yang sedang aktif terbuka otomatis, yang lain terlipat selama ada unduhan berjalan.
 * Plus tombol Lanjutkan dari zip lama (hanya di mode zip dan saat tidak ada unduhan).
 *
 * Satu unduhan aktif sekaligus (service mengambil item satu per satu); paralel antar-sumber menyusul di Fase 5c.
 * Jeda dan Batal langsung ke [DownloadHub] / [DownloadService]; Coba ulang dan Lanjutkan dari zip lama lewat tab induk
 * karena butuh launcher Activity.
 */
@Composable
fun AntreanScreen(
    vm: MainViewModel,
    onRetry: (RetryPlan) -> Unit,
    onResumeZip: () -> Unit,
    onResumeSession: (DlSession) -> Unit,
    onRemoveQueued: (Long) -> Unit,
    onClearQueued: () -> Unit,
    onCancelActive: (Long) -> Unit,
    onCancelPrepare: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val ctx = LocalContext.current
    val prep = vm.preparing // v0.35.55: dibaca di sini supaya layar ikut berubah
    val chk by vm.check.collectAsStateWithLifecycle()
    val queue by DownloadHub.queue.collectAsStateWithLifecycle()
    val actives by DownloadHub.activeItems.collectAsStateWithLifecycle() // v0.35.71 (5c-4a): per sumber, bukan pintu lama
    val results by DownloadHub.results.collectAsStateWithLifecycle()
    val busy = actives.isNotEmpty() || queue.isNotEmpty()
    // Lanjutkan dari zip lama hanya untuk mode zip; dibaca ulang tiap layar kembali terlihat (mis. setelah Opsi diubah)
    var toFolder by remember { mutableStateOf(Prefs.toFolder(ctx)) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { toFolder = Prefs.toFolder(ctx) }
    // unduhan yang terputus karena proses lamanya mati (mis. app diperbarui): satu kartu per unduhan (v0.35.74, bisa lebih
    // dari satu kalau dua jalur mati bersamaan). Tetap tampil selagi unduhan lain jalan; yang tujuannya sudah diantrekan
    // atau berjalan disembunyikan. Abaikan hanya melepas penanda kartunya, riwayat unduhannya tetap ada di Antrean
    var ignoredRev by remember { mutableIntStateOf(0) }
    val interruptedAll = remember(vm.sessionsRev, ignoredRev, actives, queue, results) { Sessions.interruptedAll(ctx) }
    val interrupted = remember(interruptedAll, actives, queue) {
        val busyNow = destBusySessions(interruptedAll, DownloadHub.inFlight())
        interruptedAll.filterNot { it in busyNow }
    }

    // v0.35.58: riwayat unduhan (catatan Lanjutkan) per sumber; yang sedang tampil di kartu "terputus" tidak diulang di daftar
    val allSessions = remember(vm.sessionsRev) { Sessions.load(ctx) }
    // v0.35.60: kartu hasil Batal + Simpan progres membawa sesinya (id hasil -> catatan); Lanjutkan ada di kartu itu,
    // jadi barisnya tidak diulang di daftar riwayat selama kartunya tampil
    val cardSessions = remember(results, allSessions) {
        val out = HashMap<Long, DlSession>()
        for (r in results) {
            val u = r.resumeUri ?: continue
            val s = allSessions.firstOrNull { h ->
                h.zipUri == u && h.folder == r.resumeFolder && h.replacedBy.isEmpty() &&
                    (!h.folder || Sessions.sameLink(h.link, r.resumeLink))
            }
            if (s != null) out[r.id] = s
        }
        out
    }
    val history = remember(allSessions, interrupted, cardSessions) {
        allSessions.filterNot { h ->
            interrupted.any { i ->
                h.zipUri == i.zipUri && h.folder == i.folder && (!h.folder || Sessions.sameLink(h.link, i.link))
            } || cardSessions.containsValue(h)
        }
    }
    // v0.35.59: riwayat yang tujuannya sedang berjalan atau antre: ikon Lanjutkan-nya nonaktif (pintu launch tetap penjaga terakhir);
    // v0.35.60: sesi di kartu hasil dinilai sama
    val destBusy = remember(actives, queue, history, cardSessions) {
        destBusySessions(history + cardSessions.values, DownloadHub.inFlight())
    }
    // v0.35.109: zip / folder tujuan yang sudah tidak ada (dihapus atau dipindah) ditandai di riwayat; dicek di latar,
    // dibaca ulang saat layar kembali terlihat atau daftar riwayat berubah
    var resumeRev by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { resumeRev++ }
    var gone by remember { mutableStateOf<Set<DlSession>>(emptySet()) }
    LaunchedEffect(allSessions, resumeRev) {
        gone = withContext(Dispatchers.IO) { allSessions.filter { it.replacedBy.isEmpty() && targetGone(ctx, it) }.toSet() }
    }
    val histOpen = remember { mutableStateMapOf<String, Boolean>() }
    val histAll = remember { mutableStateMapOf<String, Boolean>() }
    var askRemove by remember { mutableStateOf<DlSession?>(null) }
    askRemove?.let { s ->
        AlertDialog(
            onDismissRequest = { askRemove = null },
            title = { Text(stringResource(R.string.riwayat_remove_title)) },
            text = { Text(stringResource(R.string.riwayat_remove_msg)) },
            confirmButton = {
                TextButton(onClick = {
                    Sessions.removeSession(ctx, s)
                    vm.sessionsRev++
                    askRemove = null
                    GlassToast.makeText(ctx, R.string.data_session_removed, Toast.LENGTH_SHORT).show()
                }) { Text(stringResource(R.string.data_session_remove)) }
            },
            dismissButton = { TextButton(onClick = { askRemove = null }) { Text(stringResource(R.string.btn_cancel)) } },
        )
    }
    val scheduleHold by DownloadHub.scheduleHold.collectAsStateWithLifecycle() // v0.36.128
    val groups = remember(actives, queue, results, history) { buildGroups(actives, queue, results, history) }
    val anyActive = groups.any { it.active != null }
    // lipatan yang diubah user menang; bawaan: terbuka kalau sumbernya sedang aktif, atau kalau tidak ada yang berjalan
    val toggled = remember { mutableStateMapOf<String, Boolean>() }
    // v0.35.87: hanya hasil yang selesai selagi layar ini terbuka yang dirayakan (id lebih besar dari yang sudah ada saat masuk)
    val celebrateAfter = remember { results.maxOfOrNull { it.id } ?: -1L }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (scheduleHold) {
            item(key = "schedule-hold") { ScheduleHoldCard() }
        }
        if (prep != null) {
            item(key = "prepare") {
                PreparingCard(
                    label = prep.label,
                    title = stringResource(R.string.prepare_title),
                    stage = stringResource(prep.stage),
                    onCancel = if (prep.job != null) onCancelPrepare else null, // v0.35.57: tahap zip otomatis tanpa Batal
                )
            }
        }
        items(interrupted, key = { "i:" + it.folder + ":" + it.zipUri + ":" + it.time }) { s ->
            InterruptedCard(
                s = s,
                canResume = prep == null && !chk.loading && (s.folder || !toFolder),
                needZip = !s.folder && toFolder,
                onResume = { onResumeSession(s) },
                onIgnore = {
                    Sessions.ignoreInterrupted(ctx, s)
                    ignoredRev++
                },
            )
        }
        for (g in groups) {
            val open = toggled[g.id] ?: (g.active != null || !anyActive)
            item(key = "h:" + g.id) {
                // label sumber inti "Link langsung" (dan jalurnya) diterjemahkan di sini; label inti tidak diubah
                val lane = g.id.removePrefix("direct").toIntOrNull()
                GroupHeader(
                    label = when {
                        g.id == "direct" -> stringResource(R.string.br_direct_link_label)
                        lane != null && lane >= 2 -> stringResource(R.string.br_direct_link_lane_label, lane)
                        else -> Sources.byId(g.id)?.label ?: g.id
                    },
                    summary = groupSummary(ctx, g),
                    open = open,
                    accent = if (g.active != null) Cyber.Ok else if (g.queued.isNotEmpty()) Cyber.Warn else null,
                    onToggle = { toggled[g.id] = !open },
                )
            }
            if (!open) continue
            val a = g.active
            if (a != null) {
                item(key = "a:" + a.id) {
                    val slot = DownloadHub.slotFor(a.sourceId)
                    val st by slot.state.collectAsStateWithLifecycle()
                    val cur = st
                    if (cur is DownloadUi.Running) {
                        DownloadJobCard(
                            state = cur,
                            canRetry = false,
                            onPause = { slot.requestPaused(!slot.paused) },
                            onCancel = { onCancelActive(a.id) }, // v0.35.26: dialog konfirmasi di DownloadFlow, satu pintu untuk zip dan folder
                            onRetry = {},
                            label = a.pending.label,
                        )
                    } else {
                        // item sudah diambil service tapi progres pertama belum masuk
                        PreparingCard(label = a.pending.label)
                    }
                }
            }
            items(g.queued, key = { "q:" + it.id }) { q ->
                QueuedCard(item = q, onRemove = { onRemoveQueued(q.id) })
            }
            items(g.results, key = { "r:" + it.id }) { r ->
                val cs = cardSessions[r.id]
                ResultEntry(
                    r = r,
                    fresh = r.id > celebrateAfter,
                    canRetry = !chk.loading,
                    onRetry = { plan -> onRetry(plan) },
                    session = cs,
                    canResume = cs != null && !chk.loading && (cs.folder || !toFolder) && cs !in destBusy,
                    destBusy = cs != null && cs in destBusy,
                    zipNeedsZipMode = cs != null && !cs.folder && toFolder,
                    // kartunya ditutup begitu Lanjutkan diketuk (unduhan baru punya kartunya sendiri); kalau Lanjutkan batal
                    // di tengah jalan, sesinya muncul lagi di daftar riwayat
                    onResume = {
                        DownloadHub.dismissResult(r.id)
                        cs?.let(onResumeSession)
                    },
                )
            }
            // v0.35.58: riwayat unduhan sumber ini, tertutup bawaan (Lanjutkan dan Hapus lewat ikon)
            val hist = g.history
            if (hist.isNotEmpty()) {
                val hOpen = histOpen[g.id] ?: false
                item(key = "hh:" + g.id) {
                    HistoryHeader(count = hist.size, open = hOpen, onToggle = { histOpen[g.id] = !hOpen })
                }
                if (hOpen) {
                    val showAll = histAll[g.id] ?: false
                    val shown = if (showAll) hist else hist.take(HISTORY_PREVIEW)
                    itemsIndexed(shown, key = { i, _ -> "hs:" + g.id + ":" + i }) { _, h ->
                        RiwayatRow(
                            s = h,
                            // v0.35.59: boleh saat ada unduhan lain (masuk antrean); nonaktif hanya kalau tujuannya sendiri sedang
                            // jalan atau antre. Zip hanya dilanjutkan dari mode zip.
                            canResume = !chk.loading && (h.folder || !toFolder) && h !in destBusy,
                            destBusy = h in destBusy,
                            gone = h in gone,
                            onResume = { onResumeSession(h) },
                            onRemove = { askRemove = h },
                        )
                    }
                    if (hist.size > HISTORY_PREVIEW) {
                        item(key = "hm:" + g.id) {
                            TextButton(onClick = { histAll[g.id] = !showAll }) {
                                Text(
                                    if (showAll) {
                                        stringResource(R.string.data_sessions_less)
                                    } else {
                                        stringResource(R.string.data_sessions_more, hist.size)
                                    },
                                )
                            }
                        }
                    }
                    if (toFolder && hist.any { !it.folder }) {
                        item(key = "hn:" + g.id) {
                            Text(
                                text = stringResource(R.string.data_sessions_tofolder),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
        if (groups.isEmpty() && interrupted.isEmpty() && prep == null) {
            item(key = "empty") {
                EmptyState(text = stringResource(R.string.antrean_empty))
            }
        }
        if (queue.size >= 2 || results.size >= 2) {
            item(key = "bulk") {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (queue.size >= 2) {
                        TextButton(onClick = onClearQueued) { Text(stringResource(R.string.queue_clear)) }
                    }
                    if (results.size >= 2) {
                        TextButton(onClick = { DownloadHub.clearResults() }) { Text(stringResource(R.string.results_clear)) }
                    }
                }
            }
        }
        if (!busy && !chk.loading && !toFolder) {
            item(key = "resume") {
                TextButton(onClick = onResumeZip) { Text(stringResource(R.string.btn_resume_zip)) }
            }
        }
    }
}

/** Isi Antrean untuk satu sumber: yang berjalan, yang menunggu, dan hasilnya (terbaru di atas). */
private class SourceGroup(
    val id: String,
    val active: QueueItem?,
    val queued: List<QueueItem>,
    val results: List<ResultItem>,
    val history: List<DlSession> = emptyList(), // v0.35.58: riwayat unduhan (catatan Lanjutkan) sumber ini
)

/** Kelompokkan per sumber: yang sedang aktif paling atas, lalu urutan sumber terdaftar, lalu sumber lain. */
private fun buildGroups(
    actives: Map<String, QueueItem>,
    queue: List<QueueItem>,
    results: List<ResultItem>,
    history: List<DlSession>,
): List<SourceGroup> {
    val ids = LinkedHashSet<String>()
    for (src in Sources.all) {
        val used = actives.containsKey(src.id) || queue.any { it.sourceId == src.id } ||
            results.any { it.sourceId == src.id } || history.any { it.source == src.id }
        if (used) ids.add(src.id)
    }
    actives.keys.forEach { ids.add(it) }
    queue.forEach { ids.add(it.sourceId) }
    results.forEach { ids.add(it.sourceId) }
    history.forEach { ids.add(it.source) }
    return ids
        .map { id ->
            SourceGroup(
                id = id,
                active = actives[id],
                queued = queue.filter { it.sourceId == id },
                results = results.filter { it.sourceId == id }.asReversed(),
                history = history.filter { it.source == id },
            )
        }
        .sortedByDescending { it.active != null }
}

/** "1 jalan, 3 antri, 2 selesai" (bagian yang kosong dilewati). */
private fun groupSummary(ctx: Context, g: SourceGroup): String {
    val parts = ArrayList<String>(3)
    if (g.active != null) parts.add(ctx.getString(R.string.antrean_sum_running, 1))
    if (g.queued.isNotEmpty()) parts.add(ctx.getString(R.string.antrean_sum_queued, g.queued.size))
    if (g.results.isNotEmpty()) parts.add(ctx.getString(R.string.antrean_sum_done, g.results.size))
    return parts.joinToString(", ")
}

/** Id hasil yang sudah dirayakan (sekali per hasil selama proses hidup). */
private val celebratedIds = HashSet<Long>()

/** Header sumber (v0.35.87): kartu bundar dengan inisial sumber, ringkasan, panah yang berputar, dan garis aksen di kiri. */
@Composable
private fun GroupHeader(label: String, summary: String, open: Boolean, accent: Color?, onToggle: () -> Unit) {
    val rot by animateFloatAsState(if (open) 0f else -90f, tween(200), label = "group-chevron")
    val primary = MaterialTheme.colorScheme.secondary
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .glass(RoundedCornerShape(14.dp))
            .drawBehind { if (accent != null) drawRect(accent, size = Size(3.dp.toPx(), size.height)) }
            .clickable(onClick = onToggle)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            modifier = Modifier.size(36.dp).background(primary.copy(alpha = 0.15f), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Text(text = label.take(1).uppercase(), style = MaterialTheme.typography.titleMedium, color = primary)
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(text = label, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
            if (summary.isNotEmpty()) {
                Text(text = summary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Icon(
            painter = painterResource(R.drawable.ic_arrow_drop_down),
            contentDescription = null,
            tint = primary,
            modifier = Modifier.size(24.dp).rotate(rot),
        )
    }
}

/** Item yang sudah diambil service tapi belum punya progres. */
@Composable
private fun PreparingCard(
    label: String,
    title: String = stringResource(R.string.progress_prepare),
    stage: String? = null,
    onCancel: (() -> Unit)? = null,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (label.isNotBlank()) {
                Text(text = label, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Text(text = title, style = MaterialTheme.typography.titleMedium)
            if (stage != null) {
                Text(text = stage, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            GradientProgress(progress = null)
            if (onCancel != null) {
                TextButton(onClick = onCancel, modifier = Modifier.align(Alignment.End)) { Text(stringResource(R.string.btn_cancel)) }
            }
        }
    }
}

/** Unduhan yang menunggu giliran; Batal mengeluarkannya dari antrean (zip kosong yang sudah dibuat ikut dibuang). */
@Composable
private fun QueuedCard(item: QueueItem, onRemove: () -> Unit) {
    val p = item.pending
    val files = p.info.files
    val bytes = files.sumOf { it.size }
    val unknown = files.any { it.sizeUnknown }
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Row(
            modifier = Modifier.padding(start = 16.dp, top = 8.dp, bottom = 8.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = p.label.ifBlank { stringResource(R.string.queue_unnamed) },
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = stringResource(R.string.queue_item_info, files.size, formatSizePartial(bytes, unknown)),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = stringResource(if (p.toFolder) R.string.queue_waiting_folder else R.string.queue_waiting_zip),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            TextButton(onClick = onRemove) { Text(stringResource(R.string.btn_cancel)) }
        }
    }
}

/** Satu hasil unduhan (kartu hasil + Tutup). */
@Composable
private fun ResultEntry(
    r: ResultItem,
    fresh: Boolean,
    canRetry: Boolean,
    onRetry: (RetryPlan) -> Unit,
    session: DlSession?,
    canResume: Boolean,
    destBusy: Boolean,
    zipNeedsZipMode: Boolean,
    onResume: () -> Unit,
) {
    // sekali per hasil: dicatat per proses supaya kartu yang masuk lagi ke layar karena digulir tidak mengulang
    val celebrate = remember(r.id) { fresh && celebratedIds.add(r.id) }
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        DownloadJobCard(
            state = r.state,
            canRetry = canRetry,
            onPause = {},
            onCancel = {},
            onRetry = {
                val st = r.state
                val plan = if (st is DownloadUi.Finished) st.retry else (st as? DownloadUi.Failed)?.redo
                plan?.let(onRetry)
            },
            label = r.label,
            celebrate = celebrate,
        )
        // v0.35.60: Batal + Simpan progres: Lanjutkan langsung di kartu, jalur yang sama dengan riwayat unduhan
        if (session != null && (destBusy || zipNeedsZipMode)) {
            Text(
                text = stringResource(if (destBusy) R.string.riwayat_dest_busy else R.string.data_sessions_tofolder),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            if (session != null) {
                TextButton(onClick = onResume, enabled = canResume) { Text(stringResource(R.string.data_session_resume)) }
            }
            TextButton(onClick = { DownloadHub.dismissResult(r.id) }) { Text(stringResource(R.string.result_dismiss)) }
        }
    }
}

/** Unduhan yang terputus karena app mati di tengah jalan: Lanjutkan memakai jalur yang sama dengan catatan di Lainnya. */
@Composable
private fun InterruptedCard(s: DlSession, canResume: Boolean, needZip: Boolean, onResume: () -> Unit, onIgnore: () -> Unit) {
    val ago = remember(s) {
        DateUtils.getRelativeTimeSpanString(s.time, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS)
    }
    Section {
        Text(text = stringResource(R.string.antrean_interrupted_title), style = MaterialTheme.typography.titleMedium)
        SessionKind(s.folder, s.zipName)
        Text(
            text = s.title.ifEmpty { s.zipName.ifEmpty { s.link } },
            style = MaterialTheme.typography.bodyMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = stringResource(R.string.data_session_info, s.paths.size, ago),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = stringResource(R.string.antrean_interrupted_desc),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (needZip) {
            Text(
                text = stringResource(R.string.antrean_interrupted_need_zip),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Row {
            TextButton(onClick = onResume, enabled = canResume) { Text(stringResource(R.string.data_session_resume)) }
            TextButton(onClick = onIgnore) { Text(stringResource(R.string.antrean_interrupted_ignore)) }
        }
    }
}

/** Berapa riwayat unduhan yang langsung tampil per sumber; sisanya lewat "Tampilkan semua". */
private const val HISTORY_PREVIEW = 3

/** Header lipat "Riwayat unduhan (N)" di bawah satu sumber (v0.35.87: jumlah di pil hijau, panah berputar). */
@Composable
private fun HistoryHeader(count: Int, open: Boolean, onToggle: () -> Unit) {
    val rot by animateFloatAsState(if (open) 0f else -90f, tween(200), label = "history-chevron")
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onToggle)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(
            painter = painterResource(R.drawable.ic_history),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp),
        )
        Text(
            text = stringResource(R.string.data_sessions_list_title),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = count.toString(),
            style = MaterialTheme.typography.labelMedium.tabular(),
            color = MaterialTheme.colorScheme.onSecondaryContainer,
            modifier = Modifier
                .background(MaterialTheme.colorScheme.secondaryContainer, RoundedCornerShape(10.dp))
                .padding(horizontal = 8.dp, vertical = 2.dp),
        )
        Icon(
            painter = painterResource(R.drawable.ic_arrow_drop_down),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.secondary,
            modifier = Modifier.size(24.dp).rotate(rot),
        )
    }
}

/**
 * Riwayat yang tujuannya sedang berjalan atau menunggu di antrean (v0.35.59). Hanya untuk menonaktifkan ikon: cermin
 * penjaga di DownloadFlow.resumeFromSession (`inQueue` + `zipDuplicateOf`), yang tetap menolak dengan toast kalau lolos.
 * Folder: folder yang sama dan link yang sama. Zip: alamat zip yang sama (atau jadi sumber gabungan), atau zip lain
 * dengan link dan struktur folder yang sama yang sudah mencakup semua file riwayat ini.
 */
private fun destBusySessions(history: List<DlSession>, inFlight: List<PendingDownload>): Set<DlSession> {
    if (history.isEmpty() || inFlight.isEmpty()) return emptySet()
    // himpunan path tiap pesanan dibuat sekali dan hanya kalau perlu (share besar bisa ribuan file)
    val paths = inFlight.map { p -> lazy(LazyThreadSafetyMode.NONE) { p.info.files.mapTo(HashSet()) { it.path } } }
    val out = HashSet<DlSession>()
    for (h in history) {
        if (h.replacedBy.isNotEmpty()) continue // tanpa ikon Lanjutkan
        val uri = Uri.parse(h.zipUri)
        val hit = inFlight.indices.any { i ->
            val p = inFlight[i]
            if (h.folder) {
                p.toFolder && p.uri == uri && Sessions.sameLink(p.link, h.link)
            } else {
                !p.toFolder && (
                    p.uri == uri || p.merge?.source == uri ||
                        (
                            h.paths.isNotEmpty() && Sessions.sameLink(p.link, h.link) && p.keepFolders == h.keepFolders &&
                                paths[i].value.containsAll(h.paths)
                            )
                    )
            }
        }
        if (hit) out.add(h)
    }
    return out
}

/** Satu riwayat unduhan: jenis, judul, jumlah file dan kapan; Lanjutkan dan Hapus berupa ikon (v0.35.58). */
@Composable
private fun RiwayatRow(s: DlSession, canResume: Boolean, destBusy: Boolean, gone: Boolean, onResume: () -> Unit, onRemove: () -> Unit) {
    val replaced = s.replacedBy.isNotEmpty()
    val ago = remember(s) {
        DateUtils.getRelativeTimeSpanString(s.time, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS)
    }
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Row(
            modifier = Modifier.padding(start = 16.dp, top = 8.dp, bottom = 8.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(modifier = Modifier.weight(1f, fill = false)) { SessionKind(s.folder, s.zipName) }
                    if (!replaced) StatusChip(s, gone)
                }
                Text(
                    text = s.title.ifEmpty { s.zipName.ifEmpty { s.link } },
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = stringResource(R.string.data_session_info, s.paths.size, ago),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (replaced) {
                    Text(
                        text = stringResource(R.string.data_session_replaced),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else if (destBusy) {
                    Text(
                        text = stringResource(R.string.riwayat_dest_busy),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
            if (!replaced) {
                IconButton(onClick = onResume, enabled = canResume) {
                    Icon(painterResource(R.drawable.ic_play_arrow), contentDescription = stringResource(R.string.data_session_resume))
                }
            }
            IconButton(onClick = onRemove) {
                Icon(painterResource(R.drawable.ic_delete), contentDescription = stringResource(R.string.data_session_remove))
            }
        }
    }
}

/** Zip (atau folder tujuan) catatan [s] sudah tidak ada / tidak bisa dibuka lagi. Dipanggil di latar. */
private fun targetGone(ctx: Context, s: DlSession): Boolean {
    // gagal / batal tanpa simpan: zip setengah jadi memang sudah dihapus, itu bukan "hilang"
    if (s.status == SessionStatus.FAILED || s.status == SessionStatus.CANCELLED) return false
    return try {
        val uri = Uri.parse(s.zipUri)
        val f = if (s.folder) DocumentFile.fromTreeUri(ctx, uri) else DocumentFile.fromSingleUri(ctx, uri)
        f == null || !f.exists()
    } catch (e: Exception) {
        true
    }
}

/** Label hasil satu riwayat unduhan (v0.35.109): Selesai, Selesai + N gagal, Gagal, Dibatalkan, Progres disimpan, Zip/Folder hilang. */
@Composable
private fun StatusChip(s: DlSession, gone: Boolean) {
    val cs = MaterialTheme.colorScheme
    val (text, bg, fg) = when {
        gone -> Triple(
            stringResource(if (s.folder) R.string.status_gone_folder else R.string.status_gone_zip),
            cs.errorContainer,
            cs.onErrorContainer,
        )
        s.status == SessionStatus.DONE -> Triple(stringResource(R.string.status_done), cs.primaryContainer, cs.onPrimaryContainer)
        s.status == SessionStatus.PARTIAL -> Triple(
            stringResource(R.string.status_partial, s.failedCount),
            cs.tertiaryContainer,
            cs.onTertiaryContainer,
        )
        s.status == SessionStatus.FAILED -> Triple(stringResource(R.string.status_failed), cs.errorContainer, cs.onErrorContainer)
        s.status == SessionStatus.KEPT -> Triple(stringResource(R.string.status_kept), cs.secondaryContainer, cs.onSecondaryContainer)
        s.status == SessionStatus.CANCELLED -> Triple(stringResource(R.string.status_cancelled), cs.surface, cs.onSurfaceVariant)
        else -> return // catatan lama / baru dimulai: belum ada hasil
    }
    Text(
        text = text,
        style = MaterialTheme.typography.labelSmall,
        color = fg,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.background(bg, RoundedCornerShape(8.dp)).padding(horizontal = 8.dp, vertical = 2.dp),
    )
}

/** v0.36.128: spanduk saat antrean menunggu jendela jadwal unduh; Mulai sekarang melewati jadwal sampai antrean habis. */
@Composable
private fun ScheduleHoldCard() {
    val ctx = LocalContext.current
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = stringResource(R.string.sched_hold_title),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = stringResource(R.string.sched_hold_text, ScheduleGate.fmt(Prefs.scheduleStart(ctx))),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            TextButton(onClick = { DownloadService.startNow() }) { Text(stringResource(R.string.btn_start_now)) }
        }
    }
}
