package app.dumulbungkus.ui

import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.background
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import androidx.documentfile.provider.DocumentFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import android.widget.Toast
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.Role
import java.util.Calendar
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.key
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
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
import app.dumulbungkus.download.ZipNames
import app.dumulbungkus.storage.Prefs
import app.dumulbungkus.download.QueueItem
import app.dumulbungkus.R
import app.dumulbungkus.download.ResultItem
import app.dumulbungkus.download.ScheduleGate
import app.dumulbungkus.download.RetryPlan
import app.dumulbungkus.storage.SessionStatus
import app.dumulbungkus.storage.Sessions
import app.dumulbungkus.core.Sources
import app.dumulbungkus.core.SubfolderLane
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
    riwayat: Boolean,
    onRiwayat: (Boolean) -> Unit,
    filter: Int,
    onFilter: (Int) -> Unit,
    historyFilter: Int,
    onHistoryFilter: (Int) -> Unit,
    onRetry: (RetryPlan) -> Unit,
    onResumeZip: () -> Unit,
    onResumeSession: (DlSession) -> Unit,
    onRemoveQueued: (Long) -> Unit,
    onClearQueued: () -> Unit,
    onCancelActive: (Long) -> Unit,
    onCancelPrepare: () -> Unit,
    onOpenBerkas: () -> Unit = {}, // v0.36.795: ketuk ikon kartu -> tab Berkas di file tujuan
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
    val visibleHistory = remember(history, destBusy) { history.filterNot { it in destBusy } }
    val groups = remember(actives, queue, results) { buildGroups(actives, queue, results) }
    // v0.36.759: riwayat per hari, terbaru di atas
    val historyByDay = remember(visibleHistory, historyFilter) { visibleHistory.filter { cocokRiwayat(historyFilter, it.status) }.sortedByDescending { it.time }.groupBy { dayStart(it.time) }.toList() }
    // gulir tiap sub-tab diingat sendiri
    val queueScroll = rememberLazyListState()
    val historyScroll = rememberLazyListState()
    val unfinishedResults = results.count {
        it.state is DownloadUi.Failed || it.state is DownloadUi.Cancelled ||
            (it.state is DownloadUi.Finished && it.state.failed > 0)
    }
    var pausedActives = 0
    for (item in actives.values) key(item.sourceId) {
        val paused by remember {
            DownloadHub.slotFor(item.sourceId).state
                .map { (it as? DownloadUi.Running)?.paused == true }
                .distinctUntilChanged()
        }.collectAsStateWithLifecycle(false)
        if (paused) pausedActives++
    }
    val filterCounts = listOf(
        actives.size + queue.size + results.size + interrupted.size,
        actives.size - pausedActives,
        queue.size + unfinishedResults + interrupted.size + pausedActives,
    )
    // v0.35.87: hanya hasil yang selesai selagi layar ini terbuka yang dirayakan (id lebih besar dari yang sudah ada saat masuk)
    val celebrateAfter = remember { results.maxOfOrNull { it.id } ?: -1L }
    val scope = rememberCoroutineScope()
    // v0.36.795: hitung tujuan di latar (planNames/DocumentFile bisa berat), lalu lompat tab
    val bukaTujuan: (Uri?, Boolean, String, String, String) -> Unit = { uri, folder, subfolder, path, zipName ->
        if (uri != null) scope.launch {
            val t = withContext(Dispatchers.IO) { tujuanBerkas(ctx, uri, folder, subfolder, path, zipName) }
            if (t == null) {
                GlassToast.makeText(ctx, R.string.destination_not_in_berkas, Toast.LENGTH_SHORT).show()
            } else {
                BerkasNav.bukaTujuan(t)
                onOpenBerkas()
            }
        }
    }
    val bukaPending: (PendingDownload) -> Unit = { p ->
        scope.launch {
            val path = if (p.toFolder) withContext(Dispatchers.Default) {
                p.planNames().firstOrNull()?.let { ZipNames.namaTampil(it, p.convertMp4, p.autoMp4Jalan ?: Prefs.autoMp4(ctx)) }.orEmpty()
            } else {
                ""
            }
            val sub = if (p.toFolder) SubfolderLane.dari(p.info.files.map { it.source }).orEmpty() else ""
            bukaTujuan(p.uri, p.toFolder, sub, path, p.finalName.orEmpty())
        }
    }

    Column(modifier = modifier) {
    SubTabs(riwayat = riwayat, onRiwayat = onRiwayat)
    LazyColumn(
        state = if (riwayat) historyScroll else queueScroll,
        modifier = Modifier.weight(1f).fillMaxWidth(),
        contentPadding = PaddingValues(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (riwayat) {
            item(key = "h-filter") {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(R.string.history_filter_all, R.string.status_done, R.string.status_failed).forEachIndexed { i, label ->
                        FilterChip(selected = historyFilter == i, onClick = { onHistoryFilter(i) }, label = { Text(stringResource(label)) })
                    }
                }
            }
            if (historyByDay.isEmpty()) {
                item(key = "h-empty") { EmptyState(text = stringResource(R.string.antrean_history_empty)) }
            }
            historyByDay.forEach { (day, sessions) ->
                item(key = "hd:$day") { DayHeader(day) }
                itemsIndexed(sessions, key = { i, _ -> "hs:$day:$i" }) { _, h ->
                    RiwayatRow(
                        s = h,
                        canResume = !chk.loading && (h.folder || !toFolder),
                        gone = h in gone,
                        onResume = { onResumeSession(h) },
                        onRemove = { askRemove = h },
                        onOpenIcon = { bukaTujuan(Uri.parse(h.zipUri), h.folder, h.subfolder, h.sorot.ifEmpty { h.paths.firstOrNull().orEmpty() }, h.zipName) },
                    )
                }
            }
            if (toFolder && visibleHistory.any { !it.folder }) {
                item(key = "hn") {
                    Text(
                        text = stringResource(R.string.data_sessions_tofolder),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            return@LazyColumn
        }
        item(key = "filter") {
            val chipScroll = rememberScrollState()
            Box {
            Row(modifier = Modifier.horizontalScroll(chipScroll).padding(end = 18.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val labels = listOf(
                    stringResource(R.string.antrean_filter_all, filterCounts[0]),
                    stringResource(R.string.antrean_filter_running, filterCounts[1]),
                    stringResource(R.string.antrean_filter_unfinished, filterCounts[2]),
                )
                labels.forEachIndexed { i, label ->
                    FilterChip(selected = filter == i, onClick = { onFilter(i) }, label = { Text(label, maxLines = 1) })
                }
            }
            if (chipScroll.maxValue > 0 && chipScroll.value < chipScroll.maxValue) {
                Text("›", color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.align(Alignment.CenterEnd))
            }
            }
        }
        // v0.36.758: hanya saat paralel; satu unduhan sudah menampilkan lajunya sendiri di kartunya
        if (filter != 2 && actives.size - pausedActives >= 2) {
            item(key = "total-speed") { TotalSpeedCard(actives.values.map { it.sourceId }) }
        }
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
        items(if (filter == 1) emptyList() else interrupted, key = { "i:" + it.folder + ":" + it.zipUri + ":" + it.time }) { s ->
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
        // v0.36.752: satu kolom tanpa laci per sumber; sumber jadi label kecil di tiap kartu
        for (g in groups) {
            val a = g.active
            if (a != null) {
                item(key = "a:" + a.id) {
                    val slot = DownloadHub.slotFor(a.sourceId)
                    val st by slot.state.collectAsStateWithLifecycle()
                    val cur = st
                    val paused = (cur as? DownloadUi.Running)?.paused == true
                    if (filter == 1 && paused || filter == 2 && !paused) return@item
                    var dest by remember(a.id) { mutableStateOf("") }
                    LaunchedEffect(a.id) {
                        dest = a.pending.finalName ?: withContext(Dispatchers.IO) {
                            val u = a.pending.uri
                            runCatching {
                                (if (a.pending.toFolder) DocumentFile.fromTreeUri(ctx, u)
                                else DocumentFile.fromSingleUri(ctx, u))?.name
                            }.getOrNull().orEmpty()
                        }
                    }
                    if (cur is DownloadUi.Running) {
                        DownloadJobCard(
                            state = cur,
                            canRetry = false,
                            onPause = { slot.requestPaused(!slot.paused) },
                            onCancel = { onCancelActive(a.id) },
                            onRetry = {},
                            label = a.pending.label,
                            jalur = { PathLabel(a.pending, if (dest.isNotBlank() && dest.removeSuffix(".zip") != a.pending.label) dest else "") },
                            leading = {
                                val pr = cur.progress
                                MediaIcon(
                                    a.pending.info.files.map { it.path },
                                    // v0.36.797: ring = progres per file di dalam unduhan banyak file
                                    // (remux ikut file ini); progres keseluruhan urusan bilah di kartu.
                                    // Satu file biasa tidak pakai ring: angkanya sama dengan bilah.
                                    ring = when {
                                        pr.remuxPercent >= 0 -> pr.remuxPercent / 100f
                                        pr.index > 0 && pr.fileTotal > 0 -> pr.filePercent / 100f
                                        else -> null
                                    },
                                    ringJalan = pr.total > 1 || pr.remuxPercent >= 0,
                                    ringJeda = cur.paused,
                                    ringRemux = pr.remuxPercent >= 0,
                                    onClick = { bukaPending(a.pending) },
                                )
                            },
                            header = { SourceLabel(g.id) },
                        )
                    } else {
                        PreparingCard(label = a.pending.label, jalur = { PathLabel(a.pending) })
                    }
                }
            }
        }
        for (g in if (filter == 1) emptyList() else groups) {
            items(g.queued, key = { "q:" + it.id }) { q ->
QueuedCard(item = q, onRemove = { onRemoveQueued(q.id) }, onOpenIcon = { bukaPending(q.pending) })
            }
        }
        for (g in if (filter == 1) emptyList() else groups) {
            items(g.results.filter { filter == 0 || it.state is DownloadUi.Failed || it.state is DownloadUi.Cancelled || (it.state is DownloadUi.Finished && it.state.failed > 0) }, key = { "r:" + it.id }) { r ->
                val cs = cardSessions[r.id]
                    ResultEntry(
                        r = r,
                        fresh = r.id > celebrateAfter,
                        canRetry = !chk.loading,
                        onRetry = { plan -> onRetry(plan) },
                        session = cs,
                        canResume = cs != null && !chk.loading && (cs.folder || !toFolder) && cs !in destBusy,
                        destBusy = cs != null && cs in destBusy,
                        onOpenIcon = { bukaTujuan(r.destUri, r.destFolder, r.destSubfolder, r.destPath, r.finalZipName.orEmpty()) },
                        zipNeedsZipMode = cs != null && !cs.folder && toFolder,
                        onResume = {
                            DownloadHub.dismissResult(r.id)
                            cs?.let(onResumeSession)
                        },
                    )
            }
        }
        if (groups.isEmpty() && interrupted.isEmpty() && prep == null) {
            item(key = "empty") {
                EmptyState(text = stringResource(R.string.antrean_empty))
            }
        }
        if (filter != 0 && filterCounts[filter] == 0 && prep == null && !(groups.isEmpty() && interrupted.isEmpty())) {
            item(key = "filter-empty") { EmptyState(text = stringResource(R.string.antrean_filter_empty)) }
        }
        if (filter == 0 && (queue.size >= 2 || results.size >= 2)) {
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
}

/** Isi Antrean untuk satu sumber: yang berjalan, yang menunggu, dan hasilnya (terbaru di atas). */
private class SourceGroup(
    val id: String,
    val active: QueueItem?,
    val queued: List<QueueItem>,
    val results: List<ResultItem>,
)

/** Kelompokkan per sumber: yang sedang aktif paling atas, lalu urutan sumber terdaftar, lalu sumber lain. */
private fun buildGroups(
    actives: Map<String, QueueItem>,
    queue: List<QueueItem>,
    results: List<ResultItem>,
): List<SourceGroup> {
    val ids = LinkedHashSet<String>()
    for (src in Sources.all) {
        val used = actives.containsKey(src.id) || queue.any { it.sourceId == src.id } ||
            results.any { it.sourceId == src.id }
        if (used) ids.add(src.id)
    }
    actives.keys.forEach { ids.add(it) }
    queue.forEach { ids.add(it.sourceId) }
    results.forEach { ids.add(it.sourceId) }
    return ids
        .map { id ->
            SourceGroup(
                id = id,
                active = actives[id],
                queued = queue.filter { it.sourceId == id },
                results = results.filter { it.sourceId == id }.asReversed(),
            )
        }
        .sortedByDescending { it.active != null }
}

/** v0.36.752: ikon media; isi campuran atau tak dikenal memakai ikon folder generik. */
@Composable
private fun MediaIcon(
    paths: List<String>,
    ring: Float? = null, // v0.36.794: progres 0..1 di ring ikon; null + ringJalan = berputar (menyiapkan / ukuran belum diketahui)
    ringJalan: Boolean = false,
    ringJeda: Boolean = false,
    ringRemux: Boolean = false,
    onClick: (() -> Unit)? = null, // v0.36.795: ketuk ikon -> file tujuan di tab Berkas
) {
    fun category(name: String): Int? = when (name.substringAfterLast('.', "").lowercase()) {
        "mp4", "mkv", "webm", "mov", "ts", "m3u8" -> R.drawable.ic_videocam
        "mp3", "flac", "opus", "ogg", "m4a", "wav" -> R.drawable.ic_audiotrack
        "jpg", "jpeg", "png", "webp", "gif" -> R.drawable.ic_image
        "zip", "rar", "7z" -> R.drawable.ic_archive
        else -> null
    }
    val kinds = paths.mapNotNull(::category).toSet()
    val icon = if (kinds.size == 1) kinds.single() else R.drawable.ic_folder
    Box(
        modifier = Modifier.size(if (onClick != null) 48.dp else 40.dp)
            .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier.size(34.dp).background(MaterialTheme.colorScheme.surface, RoundedCornerShape(9.dp)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(painterResource(icon), contentDescription = if (onClick != null) stringResource(R.string.open_destination) else null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(19.dp))
        }
        if (ringJalan) {
            // satu Canvas 40dp di kartu aktif saja; kartu antre/hasil/riwayat tidak beranimasi
            val warna = when {
                ringJeda -> Cyber.Warn
                ringRemux -> MaterialTheme.colorScheme.tertiary
                else -> MaterialTheme.colorScheme.primary
            }
            val alur = MaterialTheme.colorScheme.outlineVariant
            val tampil by animateFloatAsState(targetValue = ring?.coerceIn(0f, 1f) ?: 0f, animationSpec = tween(400), label = "ring-progres")
            val putar = if (ring == null && !ringJeda) {
                val transisi = rememberInfiniteTransition(label = "ring-putar")
                transisi.animateFloat(
                    initialValue = 0f,
                    targetValue = 360f,
                    animationSpec = infiniteRepeatable(tween(1100, easing = LinearEasing), RepeatMode.Restart),
                    label = "ring-sudut",
                ).value
            } else {
                0f
            }
            Canvas(
                modifier = Modifier.size(40.dp).semantics {
                    progressBarRangeInfo = if (ring != null) ProgressBarRangeInfo(ring.coerceIn(0f, 1f), 0f..1f) else ProgressBarRangeInfo.Indeterminate
                },
            ) {
                val tebal = 3.dp.toPx()
                val inset = tebal / 2f
                val ukuran = Size(size.width - tebal, size.height - tebal)
                drawArc(color = alur, startAngle = 0f, sweepAngle = 360f, useCenter = false, topLeft = Offset(inset, inset), size = ukuran, style = Stroke(width = tebal))
                val sapu = if (ring != null) 360f * tampil else 90f
                if (sapu > 0f) {
                    drawArc(
                        color = warna,
                        startAngle = -90f + putar,
                        sweepAngle = sapu,
                        useCenter = false,
                        topLeft = Offset(inset, inset),
                        size = ukuran,
                        style = Stroke(width = tebal, cap = StrokeCap.Round),
                    )
                }
            }
        }
    }
}

/** v0.36.752: label sumber kecil di atas kartu, pengganti laci per sumber. */
@Composable
private fun SourceLabel(id: String) {
    val lane = id.removePrefix("direct").toIntOrNull()
    Text(
        text = when {
            id == "direct" -> stringResource(R.string.br_direct_link_label)
            lane != null && lane >= 2 -> stringResource(R.string.br_direct_link_lane_label, lane)
            else -> Sources.byId(id)?.label ?: id
        },
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.primary,
    )
}

/** Rencana tujuan di kartu Antrean; dihitung di background. */
@Composable
private fun PathLabel(p: PendingDownload, dest: String = "") {
    if (!p.toFolder) return
    val ctx = LocalContext.current
    val rev by DownloadHub.rencanaRev.collectAsStateWithLifecycle()
    val hasil by produceState<Pair<String, Int>?>(p.rencanaTampil, p, rev) {
        value = withContext(Dispatchers.Default) {
            val plan = p.planNames()
            val first = plan.firstOrNull()?.let { ZipNames.namaTampil(it, p.convertMp4, p.autoMp4Jalan ?: Prefs.autoMp4(ctx)) }
            val lane = SubfolderLane.dari(p.info.files.map { it.source })
            ZipNames.susunTampil(listOfNotNull(first), lane)?.let { it.first to plan.size - 1 }.also { p.rencanaTampil = it }
        }
    }
    val (full, sisa) = hasil ?: return
    val shown = ZipNames.ringkasPath(full)
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(text = "→ " + if (dest.isBlank()) shown else "$dest/$shown", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
        if (sisa > 0) Text(text = "+$sisa", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Item yang sudah diambil service tapi belum punya progres. */
@Composable
private fun PreparingCard(
    label: String,
    title: String = stringResource(R.string.progress_prepare),
    stage: String? = null,
    onCancel: (() -> Unit)? = null,
    jalur: @Composable () -> Unit = {},
    pad: Dp = CardPad,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Column(modifier = Modifier.padding(pad), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            if (label.isNotBlank()) {
                Text(text = label, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            jalur()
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
private fun QueuedCard(item: QueueItem, onRemove: () -> Unit, onOpenIcon: () -> Unit = {}) {
    val p = item.pending
    val files = p.info.files
    val bytes = files.sumOf { it.size }
    val unknown = files.any { it.sizeUnknown }
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Row(
            modifier = Modifier.heightIn(min = CardMin).padding(start = CardPad, top = CardPad, bottom = CardPad, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MediaIcon(files.map { it.path }, onClick = onOpenIcon)
            Column(modifier = Modifier.weight(1f).padding(start = 8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = p.label.ifBlank { stringResource(R.string.queue_unnamed) },
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    SourceLabel(item.sourceId)
                    Text(
                        text = stringResource(R.string.queue_item_info, files.size, formatSizePartial(bytes, unknown)) + " · " +
                            stringResource(if (p.toFolder) R.string.queue_waiting_folder else R.string.queue_waiting_zip),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                }
                PathLabel(p)
            }
            TextButton(onClick = onRemove) { Text(stringResource(R.string.btn_cancel)) }
        }
    }
}

/** Id hasil yang sudah dirayakan (sekali per hasil selama proses hidup). */
private val celebratedIds = HashSet<Long>()

/** Satu hasil unduhan (kartu hasil; Tutup di kanan). */
@Composable
private fun ResultEntry(
    r: ResultItem,
    fresh: Boolean,
    canRetry: Boolean,
    onRetry: (RetryPlan) -> Unit,
    session: DlSession?,
    canResume: Boolean,
    destBusy: Boolean,
    onOpenIcon: () -> Unit = {},
    zipNeedsZipMode: Boolean,
    onResume: () -> Unit,
) {
    // sekali per hasil: dicatat per proses supaya kartu yang masuk lagi ke layar karena digulir tidak mengulang
    val celebrate = remember(r.id) { fresh && celebratedIds.add(r.id) }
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
        leading = { MediaIcon(r.paths, onClick = onOpenIcon) },
        header = { SourceLabel(r.sourceId) },
        footer = {
            // v0.35.60: Batal + Simpan progres: Lanjutkan langsung di kartu, jalur yang sama dengan riwayat unduhan
            if (session != null) {
                if (destBusy || zipNeedsZipMode) {
                    Text(
                        text = stringResource(if (destBusy) R.string.riwayat_dest_busy else R.string.data_sessions_tofolder),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                TextButton(onClick = onResume, enabled = canResume, contentPadding = PaddingValues(0.dp)) {
                    Text(stringResource(R.string.data_session_resume))
                }
            }
        },
        onDismiss = { DownloadHub.dismissResult(r.id) },
    )
}

/** Unduhan yang terputus karena app mati di tengah jalan: Lanjutkan memakai jalur yang sama dengan catatan di Lainnya. */
@Composable
private fun InterruptedCard(s: DlSession, canResume: Boolean, needZip: Boolean, onResume: () -> Unit, onIgnore: () -> Unit) {
    val ago = remember(s) {
        DateUtils.getRelativeTimeSpanString(s.time, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS)
    }
    Section(pad = CardPad) {
        Text(text = stringResource(R.string.antrean_interrupted_title), style = MaterialTheme.typography.titleMedium)
        SessionKind(s.folder, if (s.title.isEmpty() || s.title == s.zipName.removeSuffix(".zip")) "" else s.zipName)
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

/** v0.36.759: pil kecil Antrean | Riwayat, menempel di atas daftar. Pindahnya lewat ketuk; geser tetap milik tab utama. */
@Composable
private fun SubTabs(riwayat: Boolean, onRiwayat: (Boolean) -> Unit) {
    Box(modifier = Modifier.fillMaxWidth().padding(top = 8.dp), contentAlignment = Alignment.Center) {
        Row(
            modifier = Modifier
                .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(50))
                .padding(3.dp),
        ) {
            listOf(false to R.string.tab_antrean, true to R.string.antrean_sub_history).forEach { (value, label) ->
                val on = value == riwayat
                Text(
                    text = stringResource(label),
                    style = MaterialTheme.typography.labelMedium,
                    color = if (on) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(if (on) MaterialTheme.colorScheme.primary else Color.Transparent)
                        .selectable(selected = on, role = Role.Tab, onClick = { onRiwayat(value) })
                        .padding(horizontal = 18.dp, vertical = 6.dp),
                )
            }
        }
    }
}

/** Awal hari (waktu lokal) dari [time]. */
private fun dayStart(time: Long): Long = Calendar.getInstance().run {
    timeInMillis = time
    set(Calendar.HOUR_OF_DAY, 0)
    set(Calendar.MINUTE, 0)
    set(Calendar.SECOND, 0)
    set(Calendar.MILLISECOND, 0)
    timeInMillis
}

@Composable
private fun DayHeader(day: Long) {
    val ctx = LocalContext.current
    Text(
        text = when {
            DateUtils.isToday(day) -> stringResource(R.string.antrean_day_today)
            DateUtils.isToday(day + DateUtils.DAY_IN_MILLIS) -> stringResource(R.string.antrean_day_yesterday)
            else -> DateUtils.formatDateTime(ctx, day, DateUtils.FORMAT_SHOW_DATE)
        },
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/**
 * Riwayat yang tujuannya sedang berjalan atau menunggu di antrean (v0.35.59). Hanya untuk menonaktifkan ikon: cermin
 * penjaga di DownloadFlow.resumeFromSession (`inQueue` + `zipDuplicateOf`), yang tetap menolak dengan toast kalau lolos.
 * Folder: folder yang sama dan link yang sama. Zip: alamat zip yang sama (atau jadi sumber gabungan), atau zip lain
 * dengan link dan struktur folder yang sama yang sudah mencakup semua file riwayat ini.
 */
internal fun destBusySessions(history: List<DlSession>, inFlight: List<PendingDownload>): Set<DlSession> {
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
private fun RiwayatRow(s: DlSession, canResume: Boolean, gone: Boolean, onResume: () -> Unit, onRemove: () -> Unit, onOpenIcon: () -> Unit = {}) {
    val replaced = s.replacedBy.isNotEmpty()
    val ago = remember(s) {
        DateUtils.getRelativeTimeSpanString(s.time, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS)
    }
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Row(
            modifier = Modifier.heightIn(min = CardMin).padding(start = CardPad, top = CardPad, bottom = CardPad, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MediaIcon(s.paths, onClick = onOpenIcon)
            Column(modifier = Modifier.weight(1f).padding(start = 8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = s.title.ifEmpty { s.zipName.ifEmpty { s.link } },
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    SourceLabel(s.source)
                    Text(
                        text = stringResource(R.string.data_session_info, s.paths.size, ago) +
                            if (s.subfolder.isEmpty()) "" else " · " + stringResource(R.string.done_subfolder, s.subfolder),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(modifier = Modifier.weight(1f, fill = false)) { SessionKind(s.folder, if (s.title.isEmpty() || s.title == s.zipName.removeSuffix(".zip")) "" else s.zipName) }
                    if (!replaced) StatusChip(s, gone)
                }
                if (replaced) {
                    Text(
                        text = stringResource(R.string.data_session_replaced),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                val unfinished = s.status == SessionStatus.FAILED || s.status == SessionStatus.PARTIAL ||
                    s.status == SessionStatus.KEPT || s.status == SessionStatus.CANCELLED
                if (!replaced && !gone && unfinished) {
                    TextButton(onClick = onResume, enabled = canResume, contentPadding = PaddingValues(0.dp)) {
                        Text(stringResource(R.string.data_session_resume))
                    }
                }
            }
            var menu by remember { mutableStateOf(false) }
            Box {
                IconButton(onClick = { menu = true }) {
                    Icon(painterResource(R.drawable.ic_more_vert), contentDescription = stringResource(R.string.antrean_actions))
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    if (!replaced) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.data_session_resume)) },
                            enabled = canResume,
                            onClick = { menu = false; onResume() },
                        )
                    }
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.data_session_remove)) },
                        onClick = { menu = false; onRemove() },
                    )
                }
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
        Column(modifier = Modifier.padding(CardPad), verticalArrangement = Arrangement.spacedBy(4.dp)) {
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

/**
 * v0.36.795: tujuan tab Berkas untuk satu kartu. Mode folder: [uri] tree tujuan, segmen = subfolder lane +
 * folder induk file pertama, sorot = nama file pertama (atau `.part`-nya, dinilai di BerkasScreen).
 * Mode zip: [uri] berkas zip; hanya bisa dilompati kalau zip itu berada di dalam tree yang sudah dikenal
 * (folder Berkas / folder zip tersimpan / folder unduhan tersimpan), selain itu null (toast, bukan tebakan).
 * Dipanggil di latar.
 */
internal fun tujuanBerkas(
    ctx: Context,
    uri: Uri,
    folder: Boolean,
    subfolder: String,
    path: String,
    zipName: String,
): BerkasNav.Tujuan? {
    if (folder) {
        val (segmen, sorot) = segmenTujuan(subfolder, path)
        return BerkasNav.Tujuan(uri, segmen, sorot)
    }
    val docId = runCatching { DocumentsContract.getDocumentId(uri) }.getOrNull() ?: return null
    val kandidat = listOfNotNull(
        BerkasStore.load(ctx),
        Prefs.zipFolder(ctx)?.let { Uri.parse(it) },
        Prefs.lastFolder(ctx)?.let { Uri.parse(it) },
    ).distinctBy { it.toString() }
    for (tree in kandidat) {
        if (tree.authority != uri.authority) continue
        val rootId = runCatching { DocumentsContract.getTreeDocumentId(tree) }.getOrNull() ?: continue
        if (docId == rootId) continue
        val rel = when {
            docId.startsWith("$rootId/") -> docId.removePrefix("$rootId/")
            rootId.endsWith(":") && docId.startsWith(rootId) -> docId.removePrefix(rootId)
            else -> continue
        }
        val segmen = rel.split('/').filter { it.isNotEmpty() }
        if (segmen.isEmpty()) continue
        return BerkasNav.Tujuan(tree, segmen.dropLast(1), zipName.ifEmpty { segmen.last() })
    }
    return null
}

/** Segmen folder + nama sorot tujuan mode folder: subfolder lane dulu, lalu folder induk file pertama. */
internal fun segmenTujuan(subfolder: String, path: String): Pair<List<String>, String> {
    val segmenPath = path.split('/').filter { it.isNotEmpty() }.map { ZipNames.safSegment(it) }
    return (listOfNotNull(subfolder.ifEmpty { null }) + segmenPath.dropLast(1)) to segmenPath.lastOrNull().orEmpty()
}
