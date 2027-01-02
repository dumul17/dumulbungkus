package app.dumulbungkus.download

import android.app.Notification
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import android.provider.DocumentsContract
import androidx.core.app.ServiceCompat
import app.dumulbungkus.R
import app.dumulbungkus.extract.Extractors
import app.dumulbungkus.core.CatatanDebug
import app.dumulbungkus.core.Sources
import app.dumulbungkus.core.SubfolderLane
import app.dumulbungkus.extract.FriendlyException
import app.dumulbungkus.extract.NoFilesException
import app.dumulbungkus.extract.NoSessionException
import app.dumulbungkus.extract.VerifyException
import app.dumulbungkus.media.HlsIndex
import app.dumulbungkus.storage.Prefs
import app.dumulbungkus.storage.SessionStatus
import app.dumulbungkus.storage.Sessions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import java.util.Calendar
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * Foreground service yang menjalankan unduhan zip, jadi tetap hidup
 * walau app ditutup atau layar mati. Progres tampil di notifikasi (ada tombol Batal).
 *
 * v0.35.14 (Fase 5b): satu service mengambil item dari [DownloadHub.queue] satu per satu (satu unduhan aktif);
 * Batal dan Jeda hanya mengenai item yang sedang berjalan, dan tiap hasil dicatat ke [DownloadHub.results].
 *
 * v0.35.70 (Fase 5c-3): status per-item (slot, pengunduh, Batal, Jeda) dipindah ke [Lane]; service masih menjalankan
 * satu jalur untuk semua sumber, jadi perilakunya sama seperti sebelumnya.
 *
 * v0.35.73 (Fase 5c-5): satu jalur per sumber (TeraBox dan Drive bisa jalan bareng; satu unduhan aktif per sumber). Tiap
 * jalur punya [Lane], loop pengambil item, dan wakelock sendiri. Batal dan Jeda dikirim per item lewat [EXTRA_ITEM];
 * service berhenti hanya setelah semua jalur kosong. Notifikasi progres masih satu: ia mewakili item aktif pertama
 * ([DownloadHub.primaryActive]) dan tombolnya membawa id item itu.
 *
 * v0.35.75 (Fase 5c-6): notifikasi progres per jalur. Notifikasi foreground ([Notifications.ID_PROGRESS], satu-satunya
 * yang boleh jadi foreground) mewakili item aktif pertama; jalur lain punya notifikasi sendiri
 * ([Notifications.laneId]) dengan Jeda dan Batal untuk item-nya sendiri. Saat lebih dari satu jalur jalan, judulnya
 * memuat nama sumber. Jalur yang selesai melepas notifikasinya; jalur berikutnya naik jadi notifikasi utama.
 *
 * v0.36.128: jadwal unduh ([ScheduleGate]). Di luar jendela jam, loop jalur menahan item antrean ([awaitWindow]) tanpa
 * wakelock dan alarm ([ScheduleAlarm]) membangunkan HP saat jendela terbuka; unduhan yang sedang jalan dijeda
 * ([gateTick]) dan dilanjutkan sendiri. Mulai sekarang ([startNow]) melewati jadwal sampai semua jalur berhenti.
 */
class DownloadService : Service() {

    companion object {
        const val ACTION_CANCEL = "app.dumulbungkus.CANCEL"
        const val ACTION_PAUSE = "app.dumulbungkus.PAUSE"
        const val ACTION_RESUME = "app.dumulbungkus.RESUME"

        /** v0.36.128: lewati jadwal unduh sekarang (tombol di notifikasi menunggu jadwal). */
        const val ACTION_START_NOW = "app.dumulbungkus.START_NOW"

        /** Pelengkap ACTION_CANCEL (v0.35.26): true = simpan progres, false (bawaan) = hapus sisanya. */
        const val EXTRA_KEEP = "keep"

        /**
         * Pelengkap ACTION_CANCEL, ACTION_PAUSE, dan ACTION_RESUME: id item yang dimaksud user; kalau sudah bukan item
         * aktif, perintahnya diabaikan. Tanpa id (-1): item aktif pertama.
         */
        const val EXTRA_ITEM = "item"
        private const val TAG = "DumulBungkus"
        private const val WAKE_TIMEOUT_MS = 6 * 60 * 60 * 1000L
        private const val WATCH_TICK_MS = 15_000L // v0.36.112: periode pengawas stall + perpanjangan wakelock
        private const val STALL_WINDOW_MS = 3 * 60 * 1000L // tanpa kemajuan selama ini = koneksi diputus dan disambung ulang
        private const val STALL_MIN_BYTES = 16L * 1024 // kemajuan paling sedikit per jendela yang dianggap "jalan"
        private const val HOLD_RECHECK_MS = 5 * 60 * 1000L // v0.36.128: cadangan kalau alarm terlambat: cek ulang jendela jadwal tiap ini

        /** Service yang sedang hidup (thread utama dan alarm); null kalau tidak ada. */
        @Volatile
        private var instance: DownloadService? = null

        /** Mulai sekarang ditekan: jadwal dilewati sampai semua jalur berhenti. */
        @Volatile
        private var bypassWindow = false

        /** Naik tiap ada yang perlu dicek ulang soal jadwal (alarm, saklar, Mulai sekarang); jalur yang menunggu ikut bangun. */
        private val scheduleTick = MutableStateFlow(0)

        private fun poke() {
            scheduleTick.update { it + 1 }
            instance?.let { svc -> svc.scope.launch { svc.resumeSchedulePaused() } }
        }

        /** Alarm jadwal berbunyi ([ScheduleReceiver]). */
        fun onScheduleAlarm() = poke()

        /** Setelan jadwal berubah di layar Lainnya: terapkan sekarang, tanpa menunggu tik berikutnya. */
        fun pokeSchedule() = poke()

        /** Tombol Mulai sekarang di Antrean. Tidak berarti apa-apa kalau tidak ada unduhan yang menunggu. */
        fun startNow() {
            if (instance == null) return
            bypassWindow = true
            poke()
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val extractors = Extractors(this) // tidak menyentuh context saat dibuat (belum terpasang di sini)
    private val privateExtractors = Extractors(this, privateHeaders = true) // v0.36.633: item tab penyamaran

    // v0.35.73 (5c-5): satu jalur per sumber; semua dipakai dari thread utama (onStartCommand dan scope Main)
    private val lanes = HashMap<String, Lane>()

    /** Sumber yang loop pengambilnya sedang hidup. Diisi sebelum loop diluncurkan, dilepas di akhir loop (thread utama). */
    private val workerSources = HashSet<String>()
    private val wakeLocks = HashMap<String, PowerManager.WakeLock>()

    private fun laneFor(sourceId: String): Lane = lanes.getOrPut(sourceId) {
        val s = DownloadHub.slotFor(sourceId)
        val incogItem = AtomicBoolean()
        Lane(sourceId, s, ZipDownloader({ f -> (if (incogItem.get()) privateExtractors else extractors).byId(f.source) }, { s.paused }, { !noNetwork(this) }, { Prefs.parallelConnections(this) }, { Prefs.parallelChunkMb(this) }, { Prefs.parallelRateMb(this) }, ProgressLabels(getString(R.string.err_progress_paused), getString(R.string.err_progress_wait_wifi), getString(R.string.err_progress_skip_existing), getString(R.string.err_progress_wait_net), getString(R.string.err_progress_copy_zip), getString(R.string.err_cancelled), getString(R.string.err_progress_check_validator), getString(R.string.err_validator_offline))), incogItem)
    }

    /** Jalur yang sedang menjalankan item [itemId]; -1 = jalur item aktif pertama. Null kalau tidak ada. */
    private fun laneOf(itemId: Long): Lane? =
        if (itemId == -1L) DownloadHub.primaryActive()?.let { lanes[it.sourceId] }
        else lanes.values.firstOrNull { it.currentItemId == itemId }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        instance = this
        Prefs.downloadDns(this) // v0.36.834
        HlsIndex.init(this) // v0.36.7: catatan ukuran potongan HLS untuk Lanjutkan
        Notifications.cancelLanes(this) // notifikasi tambahan sisa proses yang mati tidak boleh tinggal
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action
        if (action == ACTION_CANCEL) {
            val want = intent?.getLongExtra(EXTRA_ITEM, -1L) ?: -1L
            val lane = laneOf(want)
            if (lane == null) {
                // dialog konfirmasi terbuka selagi item itu selesai atau berganti: jangan membatalkan item lain
                Log.i(TAG, "Batal diabaikan: item $want bukan item aktif")
                lanes.values.forEach { if (!it.isActive && it.slot.isRunning) it.slot.set(DownloadUi.Idle) }
                if (workerSources.isEmpty()) stopSelf()
                return START_NOT_STICKY
            }
            val j = lane.itemJob
            Log.i(TAG, "Batal diterima (sumber=${lane.sourceId}, item aktif=${j?.isActive}, state=${lane.slot.state.value::class.simpleName})")
            if (j != null && j.isActive) {
                lane.keepOnCancel = intent?.getBooleanExtra(EXTRA_KEEP, false) ?: false
                lane.userCancelled = true
                j.cancel() // hanya item ini; jalur lain dan item berikutnya di antrean tetap jalan
                lane.downloader.abortActive() // jangan menunggu timeout baca kalau koneksi sedang macet
            } else {
                // tidak ada unduhan yang berjalan: kalau layar masih menampilkan "berjalan", bereskan
                if (lane.slot.isRunning) lane.slot.set(DownloadUi.Idle)
                if (workerSources.isEmpty()) stopSelf()
            }
            return START_NOT_STICKY
        }

        if (action == ACTION_START_NOW) {
            if (workerSources.isNotEmpty()) {
                bypassWindow = true
                poke()
            } else {
                stopSelf()
            }
            return START_NOT_STICKY
        }

        if (action == ACTION_PAUSE || action == ACTION_RESUME) {
            val want = intent?.getLongExtra(EXTRA_ITEM, -1L) ?: -1L
            val lane = laneOf(want)
            if (lane != null && lane.isActive) {
                lane.slot.requestPaused(action == ACTION_PAUSE)
                if (action == ACTION_RESUME) renewWakeLock(lane.sourceId) // v0.36.112: kunci bisa sudah habis selama dijeda lama
            } else if (workerSources.isEmpty()) {
                stopSelf()
            }
            return START_NOT_STICKY
        }

        // wajib segera naik ke foreground setelah startForegroundService()
        Notifications.ensureChannels(this)
        // item baru masuk saat unduhan sudah jalan (atau dijeda): jangan menimpa notifikasi progres dengan "menyiapkan"
        ServiceCompat.startForeground(this, Notifications.ID_PROGRESS, buildNote(), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)

        // tiap sumber yang punya item menunggu mendapat loop pengambilnya sendiri (kalau belum ada); loop yang sudah
        // jalan mengambil item baru dari antrean sendiri
        for (sid in DownloadHub.queue.value.map { it.sourceId }.distinct()) startWorker(sid)
        if (workerSources.isEmpty()) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
        return START_NOT_STICKY
    }

    /** Loop pengambil item untuk satu sumber: satu unduhan aktif per sumber, urut sesuai antrean. */
    private fun startWorker(sourceId: String) {
        if (!workerSources.add(sourceId)) return
        val lane = laneFor(sourceId)
        scope.launch {
            try {
                while (true) {
                    awaitWindow(sourceId) // v0.36.128: di luar jadwal unduh item menunggu di antrean, tanpa wakelock
                    val item = DownloadHub.pollNext(sourceId) ?: break
                    acquireWakeLock(sourceId)
                    // UNDISPATCHED (v0.35.21): run() jalan sampai suspend pertamanya sebelum lane.itemJob dipasang, jadi Batal
                    // tidak bisa menyelip di antara pengambilan item dan mulainya (item batal sebelum mulai tidak
                    // pernah menjalankan run(): tanpa hasil, tanpa pembuangan zip kosong, kartu aktif menggantung)
                    lane.beginItem(item.id)
                    val j = launch(start = CoroutineStart.UNDISPATCHED) { run(lane, item) }
                    lane.itemJob = j
                    j.join()
                    lane.endItem()
                }
            } finally {
                lane.endItem()
                DownloadHub.endActive(sourceId)
                releaseWakeLock(sourceId)
                workerSources.remove(sourceId)
                if (workerSources.isEmpty()) {
                    bypassWindow = false
                    ScheduleAlarm.cancel(this@DownloadService)
                    Notifications.cancelLanes(this@DownloadService)
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                } else {
                    refreshNotifications() // jalur lain masih jalan: notifikasi pindah mewakili item aktifnya
                }
            }
        }
    }

    /**
     * Notifikasi progres untuk item aktif [a] (null = belum ada, "menyiapkan"). Tombolnya membawa id item itu; judul memuat
     * nama sumber kalau [multi] (lebih dari satu jalur jalan); jumlah antre dihitung untuk sumber itu saja.
     */
    private fun noteFor(a: QueueItem?, multi: Boolean, notifId: Int): Notification {
        val cur = a?.let { DownloadHub.slotFor(it.sourceId).state.value as? DownloadUi.Running }
        val id = a?.id ?: -1L
        val label = if (multi && a != null) Sources.byId(a.sourceId)?.label else null
        return if (cur != null) {
            Notifications.progress(this, cur.progress, cur.speedBps, cur.paused, cur.slow, queuedOf(a), id, notifId, label, cur.lowBattery, cur.scheduled)
        } else {
            Notifications.progress(this, null, itemId = id, notifId = notifId, sourceLabel = label)
        }
    }

    private fun queuedOf(a: QueueItem?): Int =
        if (a == null) DownloadHub.queue.value.size else DownloadHub.queue.value.count { it.sourceId == a.sourceId }

    /** Notifikasi foreground: item aktif pertama. */
    private fun buildNote(): Notification {
        val act = DownloadHub.activeItems.value.values.toList()
        return noteFor(act.firstOrNull(), act.size > 1, Notifications.ID_PROGRESS)
    }

    /** Pasang ulang semua notifikasi progres: yang pertama di ID_PROGRESS, sisanya di id jalurnya; id jalur yang tidak terpakai dilepas. */
    private fun refreshNotifications() {
        try {
            val nm = getSystemService(NotificationManager::class.java)
            val act = DownloadHub.activeItems.value.values.toList()
            val multi = act.size > 1
            nm.notify(Notifications.ID_PROGRESS, noteFor(act.firstOrNull(), multi, Notifications.ID_PROGRESS))
            for (a in act.drop(1)) nm.notify(Notifications.laneId(a.sourceId), noteFor(a, true, Notifications.laneId(a.sourceId)))
            for (src in Sources.all) if (act.drop(1).none { it.sourceId == src.id }) Notifications.cancelLane(this, src.id)
        } catch (_: Exception) {
        }
    }

    private suspend fun run(lane: Lane, item: QueueItem) {
        val p = item.pending
        val total = p.info.files.size
        val slot = lane.slot
        val downloader = lane.downloader
        lane.privateItem.set(DownloadHub.planIncognito(p.ledger, p.merge?.incognito)) // v0.36.633/634: header memori profil penyamaran
        downloader.shareLink = p.link // v0.36.125: untuk memperbarui alamat unduh yang kedaluwarsa di tengah unduhan
        // userCancelled dan keepOnCancel sudah dibersihkan Lane.beginItem sebelum run() dimulai
        slot.paused = false
        slot.lowBattery = false
        slot.scheduled = false
        slot.onPause = { downloader.abortActive() }
        // ditandai di sini (bukan saat masuk antrean): hanya item yang benar-benar mulai yang bisa "terputus"
        // v0.36.634: link penyamaran tidak ditulis ke penanda aktif persisten (proses mati = tidak ditawarkan Lanjutkan)
        if (!DownloadHub.planIncognito(p.ledger, p.merge?.incognito)) {
            Sessions.markActive(this, p.uri.toString(), p.toFolder, p.link)
        }
        slot.set(
            DownloadUi.Running(ZipProgress(0, total, "", 0, 0, 0, p.info.files.sumOf { it.size }, totalPasti = p.info.files.none { it.size <= 0L })),
        )
        var lastNotify = 0L
        var postedOnLane = false // notifikasi terakhir jalur ini ada di id jalurnya (bukan yang utama)
        val meter = SpeedMeter()
        // batas ukuran file hanya dikenal di TeraBox; Drive tidak diberi penjelasan "dibatasi server"
        val throttleable = p.info.files.isNotEmpty() && p.info.files.all { it.source == Sources.DEFAULT_ID }
        val detector = Bandwidth.Detector()
        val gate = WifiGate(this, p.wifiOnly)
        // v0.36.112: pengawas stall + perpanjangan wakelock (thread utama). Server yang menetes 1 byte per menit tidak pernah kena
        // readTimeout; tanpa ini ia menahan jalur dan wakelock selamanya. Diputus = pengunduh menyambung ulang lewat percobaan ulang biasa.
        val seenBytes = AtomicLong(0L)
        val transferring = AtomicBoolean(false)
        val guard = StallGuard(STALL_WINDOW_MS, STALL_MIN_BYTES)
        var lastWake = SystemClock.elapsedRealtime()
        val watchdog = scope.launch {
            while (isActive) {
                delay(WATCH_TICK_MS)
                gateTick(lane, slot, transferring.get())
                val now = SystemClock.elapsedRealtime()
                val live = !slot.paused && lane.itemJob?.isActive == true
                // v0.36.128: kunci juga diambil lagi kalau sudah dilepas (jeda jadwal melepasnya; Lanjutkan dari kartu tidak melewati ACTION_RESUME)
                if (live && (WakePolicy.renewDue(now, lastWake, WAKE_TIMEOUT_MS) || wakeLocks[lane.sourceId]?.isHeld != true)) {
                    lastWake = now
                    renewWakeLock(lane.sourceId)
                }
                // v0.36.116: byte yang ditarik ikut dihitung (potongan paralel besar di koneksi lambat), dan fase resolve / tunggu Wi-Fi bukan stall
                val active = live && transferring.get() && !downloader.inQuietPhase && !noNetwork(this@DownloadService)
                if (guard.check(now, seenBytes.get() + downloader.pulledBytes.get(), active)) {
                    Log.w(TAG, "stall: tidak ada kemajuan ${STALL_WINDOW_MS / 1000} dtk (sumber=${lane.sourceId}), koneksi diputus")
                    downloader.abortActive()
                }
            }
        }
        try {
            var brokenExtra = 0 // v0.36.562 (H4): entry korup luar rencana dari merge, ikut hitungan gagal di bawah
            val failed = withContext(Dispatchers.IO) {
                val onProg: (ZipProgress) -> Unit = { prog ->
                    seenBytes.set(prog.overallBytes)
                    transferring.set(prog.index > 0 && prog.remuxPercent < 0)
                    val now = SystemClock.elapsedRealtime()
                    val speed = meter.update(prog.overallBytes, now)
                    val paused = slot.paused
                    val rawSlow = if (paused || prog.index == 0 || prog.remuxPercent >= 0) Bandwidth.Slow.NONE
                    else Bandwidth.raw(throttleable, prog.fileTotal, prog.fileBytes, speed)
                    val slow = detector.update(rawSlow, now)
                    slot.set(DownloadUi.Running(prog, speed, paused, slow))
                    // notifikasi per jalur (v0.35.75): item aktif pertama di ID_PROGRESS, jalur lain di id jalurnya sendiri
                    if (now - lastNotify > 700) {
                        lastNotify = now
                        val act = DownloadHub.activeItems.value.values.toList()
                        if (act.any { it.id == item.id }) {
                            val first = act.first().id == item.id
                            val nid = if (first) Notifications.ID_PROGRESS else Notifications.laneId(item.sourceId)
                            if (first && postedOnLane) {
                                Notifications.cancelLane(this@DownloadService, item.sourceId) // naik jadi notifikasi utama
                                postedOnLane = false
                            } else if (!first) {
                                postedOnLane = true
                            }
                            val label = if (act.size > 1) Sources.byId(item.sourceId)?.label else null
                            Notifications.updateProgress(
                                this@DownloadService, prog, speed, paused, slow,
                                DownloadHub.queue.value.count { it.sourceId == item.sourceId }, item.id, nid, label, slot.lowBattery, slot.scheduled,
                            )
                        }
                    }
                }
                if (p.toFolder) {
                    val items = p.items ?: downloader.plan(p.info, p.keepFolders, reserveReport = false).let { all ->
                        if (p.smallFirst) Bandwidth.smallFirst(all) { it.file } else all
                    }
                    // v0.36.210 (remux C langkah 4): remux dibuat di sini, bukan di sink; ledger tetap milik sink (lambda retarget dari sink).
                    val sink = FolderSink(this@DownloadService, p.uri, FolderSink.keyFor(p.link), clash = (p.nameClash ?: NameClashSetting.chosen(this@DownloadService)).resolved(), ledger = p.ledger)
                    sink.lane = SubfolderLane.dari(p.info.files.map { it.source })
                    // v0.36.681: flag penyamaran ikut remux
                    p.autoMp4Jalan = Prefs.autoMp4(this@DownloadService)
                    DownloadHub.segarkanRencana()
                    val remux = FolderRemux(this@DownloadService, p.convertMp4 && Prefs.autoMp4(this@DownloadService), DownloadHub.planIncognito(p.ledger, p.merge?.incognito), sink::retargetLedger) {
                        IOException(getString(R.string.err_cannot_write))
                    }
                    p.jadi.reset() // v0.36.800 (M8+M9)
                    sink.onJadi = p.jadi::catat
                    remux.onRenamed = p.jadi::ganti
                    downloader.downloadToFolder(items, sink, gate::allowed, remux::afterComplete, onProg)
                } else {
                    val m = p.merge
                    if (m == null) {
                        val os = contentResolver.openOutputStream(p.uri, "wt") // "wt": potong dulu, sisa byte file lama tidak menempel di ekor
                            ?: throw IOException(getString(R.string.err_cannot_write))
                        downloader.downloadToZip(p.info, os, allowed = gate::allowed, keepFolders = p.keepFolders, smallFirst = p.smallFirst, privateResume = DownloadHub.planIncognito(p.ledger, p.merge?.incognito), onProgress = onProg)
                    } else {
                        // v0.35.29: zip sumber diperiksa SEBELUM zip tujuan dibuka, dan hilangnya dibedakan dari galat lain
                        if (TargetProbe(this@DownloadService).sameDocument(m.source, p.uri)) throw IOException(getString(R.string.err_cannot_write)) // buka tujuan dengan "wt" akan menghapus sumbernya (termasuk representasi Uri lain untuk dokumen yang sama)
                        val ins = try {
                            contentResolver.openInputStream(m.source)
                        } catch (_: Exception) {
                            null
                        } ?: throw SourceGoneException(getString(R.string.err_source_gone))
                        val os = contentResolver.openOutputStream(p.uri, "wt")
                        if (os == null) {
                            ins.close()
                            throw IOException(getString(R.string.err_cannot_write))
                        }
                        // v0.36.562 (H4): merge membuka zip lama dua kali (periksa CRC dulu, baru salin). Pembukaan
                        // pertama memakai aliran yang sudah diperiksa di atas; yang kedua membuka ulang sumbernya.
                        var first = true
                        val merged = downloader.mergeToZip(m.failed, {
                            if (first) {
                                first = false
                                ins
                            } else {
                                contentResolver.openInputStream(m.source)
                                    ?: throw IOException(getString(R.string.err_source_gone))
                            }
                        }, os, gate::allowed, privateResume = DownloadHub.planIncognito(p.ledger, m.incognito), onProgress = onProg)
                        brokenExtra = merged.brokenExtra.size
                        merged.still
                    }
                }
            }
            if (lane.userCancelled) throw CancellationException("dibatalkan user") // pembatalan sempat tertelan di dalam unduhan
            // v0.36.581: zip hasil wajib terbukti bisa dibuka dan berisi sebelum dinyatakan selesai;
            // zip lama tidak disentuh sebelum bukti itu ada. v0.36.814: umumkan dulu (metadata
            // penyedia bisa basi 0 B), verifikasi di IO dari byte zip sendiri, dan kalau bukti
            // tetap gagal zip hasil disimpan untuk Coba ulang — bukan dibuang sesudah kuota habis.
            if (!p.toFolder) {
                val plan = p.merge?.failed ?: downloader.plan(p.info, p.keepFolders, reserveReport = true)
                val okPlan = if (failed.isEmpty()) plan else plan.filter { ff -> failed.none { it.name == ff.name } }
                val reason = withContext(Dispatchers.IO) {
                    SafFinal.publish(this@DownloadService, p.uri, null, null, "application/zip", null)
                    TargetProbe(this@DownloadService).verifyFreshZip(p.uri, okPlan)
                }
                if (lane.userCancelled) throw CancellationException("dibatalkan user")
                if (reason != null) {
                    val incognito = DownloadHub.planIncognito(p.ledger, p.merge?.incognito)
                    val redo = RetryPlan(
                        p.uri, plan, full = p.merge?.full ?: true,
                        link = p.link, title = p.label, incognito = incognito,
                    )
                    throw ZipHasilException(
                        "zip hasil tidak terbukti utuh atau kosong: $reason" +
                            if (incognito) "" else "; zip disimpan untuk Coba ulang",
                        redo,
                    )
                }
            }
            // v0.36.562 (H4): entry luar rencana yang korup ikut hitungan gagal (gabungan tidak lengkap, zip lama tidak
            // terhapus otomatis), tapi bukan bahan coba ulang: tidak ada sumber unduhnya
            val failedCount = failed.size + brokenExtra
            if (failedCount > 0) CatatanDebug.catat(CatatanDebug.Kategori.UNDUHAN, "sebagian_gagal")
            val retry = if (failed.isEmpty()) null else RetryPlan(p.uri, failed, folder = p.toFolder, link = p.link, title = p.label, incognito = DownloadHub.planIncognito(p.ledger, p.merge?.incognito)) // v0.36.344/634: asal + profil coba ulang
            val sub = if (p.toFolder) SubfolderLane.dari(p.info.files.map { it.source }) else null // v0.36.791
            finish(lane, item, DownloadUi.Finished(total, failedCount, retry, merged = p.merge != null, toFolder = p.toFolder, subfolder = sub))
            val text = if (failedCount == 0) {
                getString(if (p.toFolder) R.string.notif_done_text_folder else R.string.notif_done_text, total)
            } else {
                getString(
                    if (p.toFolder) R.string.notif_done_text_failed_folder else R.string.notif_done_text_failed,
                    (total - failedCount).coerceAtLeast(0),
                    failedCount,
                )
            }
            val hasil = if (sub == null) text else text + "\n" + getString(R.string.done_subfolder, sub)
            Notifications.done(this, getString(R.string.notif_done_title), withLabel(p, hasil), doneId(item))
        } catch (e: CancellationException) {
            Log.i(TAG, "run: dibatalkan (userCancelled=${lane.userCancelled})")
            // hasil dipasang lebih dulu, baru zip setengah jadi dihapus: menghapus berkas besar bisa lama dan
            // tombol Batal tidak boleh terlihat menggantung selama itu
            settleCancelled(lane, item, p)
        } catch (e: Throwable) {
            Log.w(TAG, "run: galat (userCancelled=${lane.userCancelled})", e)
            if (!lane.userCancelled) {
                // nama kelas buatan app teracak minify di rilis, jadi jenisnya dipetakan tetap
                val jenis = when (e) {
                    is MergeOfflineException -> "MergeOffline"
                    is SourceGoneException -> "SourceGone"
                    is java.net.SocketTimeoutException -> "Timeout"
                    is java.net.UnknownHostException -> "UnknownHost"
                    is FriendlyException -> "Friendly"
                    is NoFilesException -> "NoFiles"
                    is VerifyException -> "Verify"
                    is NoSessionException -> "NoSession"
                    is ResumeLostException -> "ResumeLost"
                    is java.io.IOException -> "IO"
                    else -> "lain"
                }
                CatatanDebug.catat(CatatanDebug.Kategori.UNDUHAN, jenis)
            }
            if (lane.userCancelled) {
                // koneksi diputus oleh Batal sendiri: bukan galat jaringan
                settleCancelled(lane, item, p)
                return
            }
            // v0.36.814: bukti zip hasil gagal bukan bukti byte-nya tidak ada; simpan zipnya
            // untuk digabung ulang (penyamaran tetap dibuang, tidak meninggalkan jejak berkas)
            if (e is ZipHasilException && !e.redo.incognito) {
                val f = ErrorMessages.from(this, e)
                finish(lane, item, DownloadUi.Failed(f.message, f.detail, e.redo))
                Notifications.done(this, getString(R.string.notif_failed_title), withLabel(p, f.message), doneId(item))
                return
            }
            discard(p)
            if (e is MergeOfflineException) {
                val m = p.merge
                val redo = if (m != null) RetryPlan(m.source, m.failed, full = m.full, link = p.link, title = p.label, incognito = DownloadHub.planIncognito(p.ledger, m.incognito)) else null
                finish(lane, item, DownloadUi.Failed(e.message ?: "offline", null, redo))
                Notifications.done(this, getString(R.string.notif_failed_title), withLabel(p, e.message ?: "offline"), doneId(item))
                return
            }
            if (e is SourceGoneException) {
                // zip sumber hilang: gagal dengan pesan jelas, tanpa mengunduh apa pun. Unduh penuh ulang ditawarkan hanya
                // kalau rencananya lengkap (full); rencana sebagian tidak punya daftar file seluruh share
                val m = p.merge
                val redo = if (m != null && m.full) RetryPlan(m.source, m.failed, full = true, gone = true, link = p.link, title = p.label, incognito = DownloadHub.planIncognito(p.ledger, m.incognito)) else null
                val msg = getString(if (redo != null) R.string.err_source_gone_redo else R.string.err_source_gone)
                if (!DownloadHub.planIncognito(p.ledger, p.merge?.incognito)) {
                    Sessions.remove(this, p.uri.toString()) // zip tujuan sudah dihapus di atas: catatannya tidak menunjuk apa-apa
                    DownloadHub.touchSessions()
                }
                finish(lane, item, DownloadUi.Failed(msg, null, redo))
                Notifications.done(this, getString(R.string.notif_failed_title), withLabel(p, msg), doneId(item))
                return
            }
            val f = ErrorMessages.from(this, e)
            finish(lane, item, DownloadUi.Failed(f.message, f.detail))
            Notifications.done(this, getString(R.string.notif_failed_title), withLabel(p, f.message), doneId(item))
        } finally {
            watchdog.cancel()
            slot.paused = false
            slot.lowBattery = false
            slot.scheduled = false
            slot.onPause = null
            // jaga-jaga: apa pun yang terjadi, layar tidak boleh terjebak di "sedang mengunduh"
            if (slot.isRunning) {
                Log.w(TAG, "finally: state masih Running, dipaksa Idle")
                slot.set(DownloadUi.Idle)
            }
            // berakhir normal (selesai, gagal, atau Batal dari user): penanda "terputus" dilepas; kalau service dimatikan
            // sistem di tengah jalan, penanda tinggal supaya Antrean menawarkan Lanjutkan
            val endState = slot.state.value
            if (!DownloadHub.planIncognito(p.ledger, p.merge?.incognito) &&
                (endState is DownloadUi.Finished || endState is DownloadUi.Failed || (endState is DownloadUi.Cancelled && lane.userCancelled))
            ) {
                Sessions.clearActive(this, p.uri.toString(), p.toFolder, p.link) // v0.36.563 (M10): lepas penanda milik unduhan ini saja
            }
            Log.i(TAG, "run selesai, state akhir=${slot.state.value::class.simpleName}")
            DownloadHub.endActive(item.sourceId)
            Notifications.cancelLane(this, item.sourceId) // notifikasi tambahan jalur ini (kalau ada) dilepas
            // jalur lain masih jalan: notifikasi langsung mewakili item aktifnya, tanpa menunggu progres berikutnya
            if (DownloadHub.activeItems.value.isNotEmpty()) refreshNotifications()
            // service berhenti oleh loop jalur terakhir begitu antrean habis
        }
    }

    /** Jalur yang sedang menahan item antrean karena di luar jendela jadwal unduh (thread utama). */
    private val holding = HashSet<String>()

    /** Jadwal unduh menyala, tidak dilewati, dan sekarang di luar jendelanya. */
    private fun scheduleClosed(): Boolean {
        if (bypassWindow || !Prefs.scheduleOn(this)) return false
        val c = Calendar.getInstance()
        val nowMin = c.get(Calendar.HOUR_OF_DAY) * 60 + c.get(Calendar.MINUTE)
        return !ScheduleGate.isOpen(nowMin, Prefs.scheduleStart(this), Prefs.scheduleEnd(this))
    }

    /**
     * v0.36.128: tahan loop jalur [sourceId] sampai jendela jadwal terbuka (atau antrean sumber ini kosong, mis. dibersihkan
     * user). Menunggu tanpa wakelock; alarm membangunkan HP saat jendela terbuka dan [HOLD_RECHECK_MS] jadi cadangan.
     */
    private suspend fun awaitWindow(sourceId: String) {
        try {
            while (true) {
                val seen = scheduleTick.value // dibaca sebelum cek, supaya poke di antara cek dan tunggu tidak hilang
                if (!scheduleClosed()) return
                if (DownloadHub.queue.value.none { it.sourceId == sourceId }) return
                if (holding.add(sourceId)) DownloadHub.setScheduleHold(true)
                postWaitingNote()
                ScheduleAlarm.arm(this)
                // v0.36.156 (audit #8): antrean sumber ini jadi kosong (item ditahan jadwal lalu dibuang user) juga membangunkan loop;
                // dulu hanya poke jadwal atau cek ulang 5 menit, jadi service foreground dan spanduk "menunggu" nyangkut selama itu
                withTimeoutOrNull(HOLD_RECHECK_MS) {
                    combine(scheduleTick, DownloadHub.queue.map { q -> q.any { it.sourceId == sourceId } }.distinctUntilChanged()) { tick, has ->
                        tick != seen || !has
                    }.first { it }
                }
            }
        } finally {
            if (holding.remove(sourceId) && holding.isEmpty()) DownloadHub.setScheduleHold(false)
        }
    }

    /** Notifikasi foreground "Menunggu jadwal"; tidak menimpa notifikasi progres kalau ada jalur yang sedang mengunduh. */
    private fun postWaitingNote() {
        if (DownloadHub.activeItems.value.isNotEmpty()) return
        try {
            val text = getString(R.string.notif_waiting_schedule, ScheduleGate.fmt(Prefs.scheduleStart(this)))
            getSystemService(NotificationManager::class.java).notify(Notifications.ID_PROGRESS, Notifications.waiting(this, text))
        } catch (_: Exception) {
        }
    }

    /** Terapkan jadwal dan baterai ke semua jalur yang sedang mengunduh sekarang juga (alarm, saklar, Mulai sekarang). */
    private fun resumeSchedulePaused() {
        for (l in lanes.values) {
            if (!l.isActive) continue
            val st = l.slot.state.value as? DownloadUi.Running
            gateTick(l, l.slot, st != null && st.progress.index > 0 && st.progress.remuxPercent < 0)
        }
    }

    /**
     * v0.36.136: jeda otomatis gabungan, baterai rendah (v0.36.127) dan di luar jendela jadwal unduh (v0.36.128). Thread utama,
     * dari tik pengawas 15 dtk dan dari [poke]. Keputusannya di [PauseGate.step]; di sini hanya menerapkannya. Memakai jalur Jeda
     * yang sama dengan tombol Jeda (koneksi ditutup, disambung dari byte terakhir). Jeda melepas wakelock supaya HP boleh tidur
     * (alarm jadwal yang membangunkannya), dan unduhan baru lanjut kalau kedua penahan sudah lepas. Jeda dari user tidak disentuh.
     */
    private fun gateTick(lane: Lane, slot: DownloadHub.Slot, transferring: Boolean) {
        val on = Prefs.lowBatteryPause(this)
        val b = if (on) BatteryGate.read(this) else null
        val low: Boolean? = when {
            !on -> false // saklar dimatikan selagi ditahan: lepaskan penahannya
            b == null -> null // sistem tidak memberi keadaan baterai: biarkan apa adanya
            else -> BatteryGate.isLow(b.percent, b.charging, Prefs.lowBatteryPercent(this))
        }
        val out = PauseGate.step(lane.gates, slot.paused, low, scheduleClosed(), transferring)
        lane.gates = out.gates
        val g = out.gates
        when (out.move) {
            PauseGate.Move.PAUSE -> {
                slot.lowBattery = g.batteryHold
                slot.scheduled = g.schedHold
                slot.requestPaused(true)
                releaseWakeLock(lane.sourceId)
                if (g.schedHold) ScheduleAlarm.arm(this)
                Log.i(TAG, "jeda otomatis: baterai=${g.batteryHold} jadwal=${g.schedHold} (sumber=${lane.sourceId}, baterai ${b?.percent ?: -1}%)")
                refreshNotifications()
            }
            PauseGate.Move.REFRESH -> {
                // masih dijeda, hanya alasannya yang berubah (satu penahan lepas atau penahan kedua terpasang): tampilan ikut
                slot.lowBattery = g.batteryHold
                slot.scheduled = g.schedHold
                slot.set(slot.state.value)
                if (g.schedHold) ScheduleAlarm.arm(this)
                refreshNotifications()
            }
            PauseGate.Move.RESUME -> {
                slot.requestPaused(false)
                renewWakeLock(lane.sourceId) // kunci bisa sudah habis selama dijeda lama
                Log.i(TAG, "lanjut otomatis: baterai dan jadwal sudah normal (sumber=${lane.sourceId}, baterai ${b?.percent ?: -1}%)")
                refreshNotifications()
            }
            PauseGate.Move.NONE -> Unit
        }
    }

    /** Pasang hasil akhir di state dan catat ke daftar hasil (tampil di Antrean, tidak hilang saat item berikutnya jalan). */
    private fun finish(lane: Lane, item: QueueItem, state: DownloadUi) {
        val p = item.pending
        // v0.36.800 (M8+M9): satu path sorot untuk kartu hasil dan riwayat
        val sorot = if (p.toFolder) p.sorotTujuan(state is DownloadUi.Finished && state.failed == 0, Prefs.autoMp4(this)) else ""
        val r = ResultItem(
            DownloadHub.nextId(), p.label, item.sourceId, state, p.info.files.map { it.path },
            destUri = p.uri,
            destFolder = p.toFolder,
            destSubfolder = if (p.toFolder) SubfolderLane.dari(p.info.files.map { it.source }).orEmpty() else "",
            destPath = sorot,
        )
        val incognito = DownloadHub.planIncognito(p.ledger, p.merge?.incognito)
        if (state is DownloadUi.Finished) {
            p.merge?.let {
                r.oldZip = it.source // zip baru memuat isi zip lama atau lebih
                r.newZip = p.uri
                r.finalZipName = p.finalName
                // v0.35.45: gabungan lengkap (tanpa file gagal) menggantikan catatan zip lama; zip yang gagal sebagian
                // tidak, karena zip lama masih bahan Lanjutkan sampai gabungannya lengkap
                if (!incognito && state.failed == 0 && Sessions.markReplaced(this, it.source.toString(), p.uri.toString())) {
                    DownloadHub.touchSessions()
                }
            }
        }
        if (!incognito && state is DownloadUi.Cancelled && state.kept) {
            r.resumeUri = p.uri.toString()
            r.resumeFolder = p.toFolder
            r.resumeLink = p.link
        }
        // v0.35.109: hasil dicatat di riwayat unduhan (label Selesai / Gagal / Batal / Progres disimpan)
        val status = when (state) {
            is DownloadUi.Finished -> if (state.failed == 0) SessionStatus.DONE else SessionStatus.PARTIAL
            is DownloadUi.Failed -> SessionStatus.FAILED
            is DownloadUi.Cancelled -> if (state.kept) SessionStatus.KEPT else SessionStatus.CANCELLED
            else -> null
        }
        if (status != null) {
            val failedN = (state as? DownloadUi.Finished)?.failed ?: 0
            val subLane = if (p.toFolder) SubfolderLane.dari(p.info.files.map { it.source }).orEmpty() else "" // v0.36.792
            if (!incognito && Sessions.setStatus(this, p.uri.toString(), p.toFolder, p.link, status, failedN, subLane, sorot)) DownloadHub.touchSessions()
        }
        lane.slot.set(state)
        DownloadHub.addResult(r)
    }

    /**
     * Batal dari user: hasil dipasang dulu (tombol tidak boleh terlihat menggantung), lalu sesuai pilihan di dialog
     * (v0.35.26). Simpan: zip yang belum lengkap dan catatannya dibiarkan, atau .part disimpan. Hapus: zip dan catatannya
     * dibuang, atau .part item ini dihapus (file yang sudah utuh di folder tidak pernah dihapus).
     */
    private suspend fun settleCancelled(lane: Lane, item: QueueItem, p: PendingDownload) {
        val keep = lane.keepOnCancel
        finish(lane, item, DownloadUi.Cancelled(p.toFolder, kept = keep))
        if (keep) {
            // v0.36.630: zip setengah jadi yang disimpan diumumkan ukuran sebenarnya ke app lain
            if (!p.toFolder) SafFinal.publish(this, p.uri, null, null, "application/zip", null)
            return
        }
        if (p.toFolder) {
            withContext(NonCancellable + Dispatchers.IO) {
                try {
                    val rencana = p.items ?: lane.downloader.plan(p.info, p.keepFolders, reserveReport = false)
                    val names = rencana.map { it.name }
                    val sink = FolderSink(this@DownloadService, p.uri, FolderSink.keyFor(p.link), ledger = p.ledger)
                    sink.lane = SubfolderLane.dari(p.info.files.map { it.source })
                    for (i in rencana) sink.tag(i.name, i.file.path, i.file.size, FolderLedger.resumeEstimated(i.file), FolderLedger.variant(i.file), FolderLedger.trackable(i.file))
                    sink.deletePartials(names) // v0.36.654: batal-hapus penyamaran tidak menyentuh identitas persisten
                } catch (e: Exception) {
                    Log.w(TAG, "hapus sisa .part gagal", e)
                }
            }
        } else {
            discard(p)
            if (!DownloadHub.planIncognito(p.ledger, p.merge?.incognito)) {
                Sessions.remove(this, p.uri.toString()) // zipnya sudah dihapus: catatannya tidak lagi menunjuk apa-apa
                DownloadHub.touchSessions() // daftar di Lainnya dan Antrean dibaca ulang (v0.35.27)
            }
        }
    }

    private fun withLabel(p: PendingDownload, text: String): String = if (p.label.isBlank()) text else "${p.label}: $text"

    /** Tiap hasil punya id notifikasi sendiri supaya hasil item sebelumnya tidak tertimpa. */
    private fun doneId(item: QueueItem): Int = 2000 + (item.id % 1000).toInt()

    /** Hapus zip yang belum selesai (dijalankan walau coroutine sudah dibatalkan). Mode folder: tidak ada yang dihapus di sini. */
    private suspend fun discard(p: PendingDownload) {
        if (p.toFolder) return // folder pilihan user jangan pernah dihapus; sisa unduhan (.part) sengaja disimpan
        // v0.36.722 (H1 sweep v720): tujuan merge yang sama dengan zip sumber jangan pernah dihapus,
        // guard sebelum buka tujuan tidak cukup karena cleanup galat/batal ikut memanggil discard
        val m = p.merge
        if (m != null && TargetProbe(this).sameDocument(m.source, p.uri)) return
        withContext(NonCancellable + Dispatchers.IO) {
            val deleted = try {
                DocumentsContract.deleteDocument(contentResolver, p.uri)
            } catch (e: Exception) {
                Log.w(TAG, "discard gagal", e)
                false
            }
            // v0.36.630: zip yang dibuang diumumkan hilang; kalau gagal dihapus, umumkan ukuran sebenarnya
            if (deleted) SafFinal.removed(this@DownloadService, p.uri, mime = "application/zip") else SafFinal.publish(this@DownloadService, p.uri, null, null, "application/zip", null)
        }
    }

    private fun acquireWakeLock(sourceId: String) {
        releaseWakeLock(sourceId) // satu kunci per jalur; batas waktunya dihitung ulang tiap item
        val pm = getSystemService(PowerManager::class.java)
        wakeLocks[sourceId] = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "dumulbungkus:download:$sourceId").apply {
            setReferenceCounted(false)
            acquire(WAKE_TIMEOUT_MS)
        }
    }

    /** v0.36.112: perpanjang batas waktu kunci jalur ini; kalau sudah lepas (habis atau belum ada), ambil lagi. Thread utama saja. */
    private fun renewWakeLock(sourceId: String) {
        val wl = wakeLocks[sourceId]
        if (wl == null || !wl.isHeld) acquireWakeLock(sourceId) else wl.acquire(WAKE_TIMEOUT_MS)
    }

    private fun releaseWakeLock(sourceId: String) {
        wakeLocks.remove(sourceId)?.let { if (it.isHeld) it.release() }
    }

    override fun onDestroy() {
        if (instance === this) {
            instance = null
            bypassWindow = false // v0.36.136: service yang dihancurkan sistem tidak mewariskan "Mulai sekarang" ke service berikutnya
        }
        // v0.36.112: scope.cancel() tidak menghentikan thread IO yang sedang membaca jaringan; putus koneksinya supaya tidak menggantung
        lanes.values.forEach { runCatching { it.downloader.abortActive() } }
        Notifications.cancelLanes(this)
        wakeLocks.keys.toList().forEach { releaseWakeLock(it) }
        scope.cancel()
        super.onDestroy()
    }
}
