package app.dumulbungkus

import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import android.provider.DocumentsContract
import androidx.core.app.ServiceCompat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException

/**
 * Foreground service yang menjalankan unduhan zip, jadi tetap hidup
 * walau app ditutup atau layar mati. Progres tampil di notifikasi (ada tombol Batal).
 *
 * v0.35.14 (Fase 5b): satu service mengambil item dari [DownloadHub.queue] satu per satu (satu unduhan aktif);
 * Batal dan Jeda hanya mengenai item yang sedang berjalan, dan tiap hasil dicatat ke [DownloadHub.results].
 */
class DownloadService : Service() {

    companion object {
        const val ACTION_CANCEL = "app.dumulbungkus.CANCEL"
        const val ACTION_PAUSE = "app.dumulbungkus.PAUSE"
        const val ACTION_RESUME = "app.dumulbungkus.RESUME"

        /** Pelengkap ACTION_CANCEL (v0.35.26): true = simpan progres, false (bawaan) = hapus sisanya. */
        const val EXTRA_KEEP = "keep"

        /** Pelengkap ACTION_CANCEL: id item yang dimaksud user; kalau sudah bukan item aktif, Batal diabaikan. */
        const val EXTRA_ITEM = "item"
        private const val TAG = "DumulBungkus"
        private const val WAKE_TIMEOUT_MS = 6 * 60 * 60 * 1000L
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val extractors = Extractors(this) // tidak menyentuh context saat dibuat (belum terpasang di sini)
    private val downloader = ZipDownloader({ f -> extractors.byId(f.source) }, { DownloadHub.paused }, { !noNetwork(this) })
    private var worker: Job? = null // loop yang mengambil item dari antrean
    private var itemJob: Job? = null // item yang sedang berjalan; Batal hanya membatalkan ini

    /** User menekan Batal. Dipakai supaya hasil akhir selalu "Dibatalkan", apa pun yang dilempar koneksi yang diputus. */
    @Volatile
    private var userCancelled = false

    /** Pilihan user di dialog Batal untuk item ini: simpan progres (true) atau hapus (false). */
    @Volatile
    private var keepOnCancel = false

    /** Id item yang sedang berjalan (-1 = tidak ada). */
    @Volatile
    private var currentItemId = -1L
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_CANCEL) {
            val want = intent?.getLongExtra(EXTRA_ITEM, -1L) ?: -1L
            if (want != -1L && want != currentItemId) {
                // dialog konfirmasi terbuka selagi item itu selesai atau berganti: jangan membatalkan item lain
                Log.i(TAG, "Batal diabaikan: item $want bukan item aktif ($currentItemId)")
                return START_NOT_STICKY
            }
            val j = itemJob
            Log.i(TAG, "Batal diterima (item aktif=${j?.isActive}, state=${DownloadHub.state.value::class.simpleName})")
            if (j != null && j.isActive) {
                keepOnCancel = intent?.getBooleanExtra(EXTRA_KEEP, false) ?: false
                userCancelled = true
                j.cancel() // hanya item ini; item berikutnya di antrean tetap jalan
                downloader.abortActive() // jangan menunggu timeout baca kalau koneksi sedang macet
            } else {
                // tidak ada unduhan yang berjalan: kalau layar masih menampilkan "berjalan", bereskan
                if (DownloadHub.isRunning) DownloadHub.set(DownloadUi.Idle)
                if (worker?.isActive != true) stopSelf()
            }
            return START_NOT_STICKY
        }

        val action = intent?.action
        if (action == ACTION_PAUSE || action == ACTION_RESUME) {
            if (itemJob?.isActive == true) {
                DownloadHub.requestPaused(action == ACTION_PAUSE)
            } else if (worker?.isActive != true) {
                stopSelf()
            }
            return START_NOT_STICKY
        }

        // wajib segera naik ke foreground setelah startForegroundService()
        Notifications.ensureChannels(this)
        // item baru masuk saat unduhan sudah jalan (atau dijeda): jangan menimpa notifikasi progres dengan "menyiapkan"
        val cur = DownloadHub.state.value as? DownloadUi.Running
        val note = if (cur != null) {
            Notifications.progress(this, cur.progress, cur.speedBps, cur.paused, cur.slow, DownloadHub.queue.value.size)
        } else {
            Notifications.progress(this, null)
        }
        ServiceCompat.startForeground(this, Notifications.ID_PROGRESS, note, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)

        if (worker?.isActive == true) return START_NOT_STICKY // loop sudah jalan: ia mengambil item baru dari antrean
        if (DownloadHub.queue.value.isEmpty()) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }

        worker = scope.launch {
            try {
                while (true) {
                    val item = DownloadHub.pollNext() ?: break
                    acquireWakeLock()
                    // UNDISPATCHED (v0.35.21): run() jalan sampai suspend pertamanya sebelum itemJob dipasang, jadi Batal
                    // tidak bisa menyelip di antara pengambilan item dan mulainya (item batal sebelum mulai tidak
                    // pernah menjalankan run(): tanpa hasil, tanpa pembuangan zip kosong, kartu aktif menggantung)
                    currentItemId = item.id
                    val j = launch(start = CoroutineStart.UNDISPATCHED) { run(item) }
                    itemJob = j
                    j.join()
                    itemJob = null
                    currentItemId = -1L
                }
            } finally {
                itemJob = null
                DownloadHub.endActive()
                releaseWakeLock()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    private suspend fun run(item: QueueItem) {
        val p = item.pending
        val total = p.info.files.size
        userCancelled = false
        keepOnCancel = false
        DownloadHub.paused = false
        DownloadHub.onPause = { downloader.abortActive() }
        // ditandai di sini (bukan saat masuk antrean): hanya item yang benar-benar mulai yang bisa "terputus"
        Sessions.markActive(this, p.uri.toString(), p.toFolder, p.link)
        DownloadHub.set(
            DownloadUi.Running(ZipProgress(0, total, "", 0, 0, 0, p.info.files.sumOf { it.size })),
        )
        var lastNotify = 0L
        val meter = SpeedMeter()
        // batas ukuran file hanya dikenal di TeraBox; Drive tidak diberi penjelasan "dibatasi server"
        val throttleable = p.info.files.isNotEmpty() && p.info.files.all { it.source == Sources.DEFAULT_ID }
        val detector = Bandwidth.Detector()
        val gate = WifiGate(this, p.wifiOnly)
        try {
            val failed = withContext(Dispatchers.IO) {
                val onProg: (ZipProgress) -> Unit = { prog ->
                    val now = SystemClock.elapsedRealtime()
                    val speed = meter.update(prog.overallBytes, now)
                    val paused = DownloadHub.paused
                    val rawSlow = if (paused || prog.index == 0) Bandwidth.Slow.NONE
                    else Bandwidth.raw(throttleable, prog.fileTotal, prog.fileBytes, speed)
                    val slow = detector.update(rawSlow, now)
                    DownloadHub.set(DownloadUi.Running(prog, speed, paused, slow))
                    if (now - lastNotify > 700) {
                        lastNotify = now
                        Notifications.updateProgress(this@DownloadService, prog, speed, paused, slow, DownloadHub.queue.value.size)
                    }
                }
                if (p.toFolder) {
                    val items = p.items ?: downloader.plan(p.info, p.keepFolders).let { all ->
                        if (p.smallFirst) Bandwidth.smallFirst(all) { it.file } else all
                    }
                    downloader.downloadToFolder(items, FolderSink(this@DownloadService, p.uri, Sources.keyOf(p.link).takeIf { p.link.isNotBlank() }.orEmpty()), gate::allowed, onProg)
                } else {
                    val m = p.merge
                    if (m == null) {
                        val os = contentResolver.openOutputStream(p.uri)
                            ?: throw IOException(getString(R.string.err_cannot_write))
                        downloader.downloadToZip(p.info, os, allowed = gate::allowed, keepFolders = p.keepFolders, smallFirst = p.smallFirst, onProgress = onProg)
                    } else {
                        // v0.35.29: zip sumber diperiksa SEBELUM zip tujuan dibuka, dan hilangnya dibedakan dari galat lain
                        val ins = try {
                            contentResolver.openInputStream(m.source)
                        } catch (_: Exception) {
                            null
                        } ?: throw SourceGoneException(getString(R.string.err_source_gone))
                        val os = contentResolver.openOutputStream(p.uri)
                        if (os == null) {
                            ins.close()
                            throw IOException(getString(R.string.err_cannot_write))
                        }
                        ins.use { downloader.mergeToZip(m.failed, it, os, gate::allowed, onProg) }
                    }
                }
            }
            if (userCancelled) throw CancellationException("dibatalkan user") // pembatalan sempat tertelan di dalam unduhan
            val retry = if (failed.isEmpty()) null else RetryPlan(p.uri, failed, folder = p.toFolder)
            finish(item, DownloadUi.Finished(total, failed.size, retry, merged = p.merge != null, toFolder = p.toFolder))
            val text = if (failed.isEmpty()) {
                getString(if (p.toFolder) R.string.notif_done_text_folder else R.string.notif_done_text, total)
            } else {
                getString(
                    if (p.toFolder) R.string.notif_done_text_failed_folder else R.string.notif_done_text_failed,
                    total - failed.size,
                    failed.size,
                )
            }
            Notifications.done(this, getString(R.string.notif_done_title), withLabel(p, text), doneId(item))
        } catch (e: CancellationException) {
            Log.i(TAG, "run: dibatalkan (userCancelled=$userCancelled)")
            // hasil dipasang lebih dulu, baru zip setengah jadi dihapus: menghapus berkas besar bisa lama dan
            // tombol Batal tidak boleh terlihat menggantung selama itu
            settleCancelled(item, p)
        } catch (e: Throwable) {
            Log.w(TAG, "run: galat (userCancelled=$userCancelled)", e)
            if (userCancelled) {
                // koneksi diputus oleh Batal sendiri: bukan galat jaringan
                settleCancelled(item, p)
                return
            }
            discard(p)
            if (e is SourceGoneException) {
                // zip sumber hilang: gagal dengan pesan jelas, tanpa mengunduh apa pun. Unduh penuh ulang ditawarkan hanya
                // kalau rencananya lengkap (full); rencana sebagian tidak punya daftar file seluruh share
                val m = p.merge
                val redo = if (m != null && m.full) RetryPlan(m.source, m.failed, full = true, gone = true) else null
                val msg = getString(if (redo != null) R.string.err_source_gone_redo else R.string.err_source_gone)
                Sessions.remove(this, p.uri.toString()) // zip tujuan sudah dihapus di atas: catatannya tidak menunjuk apa-apa
                DownloadHub.touchSessions()
                finish(item, DownloadUi.Failed(msg, null, redo))
                Notifications.done(this, getString(R.string.notif_failed_title), withLabel(p, msg), doneId(item))
                return
            }
            val f = ErrorMessages.from(this, e)
            finish(item, DownloadUi.Failed(f.message, f.detail))
            Notifications.done(this, getString(R.string.notif_failed_title), withLabel(p, f.message), doneId(item))
        } finally {
            DownloadHub.paused = false
            DownloadHub.onPause = null
            // jaga-jaga: apa pun yang terjadi, layar tidak boleh terjebak di "sedang mengunduh"
            if (DownloadHub.isRunning) {
                Log.w(TAG, "finally: state masih Running, dipaksa Idle")
                DownloadHub.set(DownloadUi.Idle)
            }
            // berakhir normal (selesai, gagal, atau Batal dari user): penanda "terputus" dilepas; kalau service dimatikan
            // sistem di tengah jalan, penanda tinggal supaya Antrean menawarkan Lanjutkan
            val endState = DownloadHub.state.value
            if (endState is DownloadUi.Finished || endState is DownloadUi.Failed || (endState is DownloadUi.Cancelled && userCancelled)) {
                Sessions.clearActive(this, p.uri.toString(), p.toFolder)
            }
            Log.i(TAG, "run selesai, state akhir=${DownloadHub.state.value::class.simpleName}")
            DownloadHub.endActive()
            // service berhenti oleh loop di onStartCommand begitu antrean habis
        }
    }

    /** Pasang hasil akhir di state dan catat ke daftar hasil (tampil di Antrean, tidak hilang saat item berikutnya jalan). */
    private fun finish(item: QueueItem, state: DownloadUi) {
        val p = item.pending
        val r = ResultItem(DownloadHub.nextId(), p.label, item.sourceId, state)
        if (state is DownloadUi.Finished) {
            p.merge?.let {
                r.oldZip = it.source // zip baru memuat isi zip lama atau lebih
                r.newZip = p.uri
                r.finalZipName = p.finalName
                // v0.35.45: gabungan lengkap (tanpa file gagal) menggantikan catatan zip lama; zip yang gagal sebagian
                // tidak, karena zip lama masih bahan Lanjutkan sampai gabungannya lengkap
                if (state.failed == 0 && Sessions.markReplaced(this, it.source.toString(), p.uri.toString())) {
                    DownloadHub.touchSessions()
                }
            }
        }
        if (state is DownloadUi.Cancelled && state.kept) {
            r.resumeUri = p.uri.toString()
            r.resumeFolder = p.toFolder
            r.resumeLink = p.link
        }
        DownloadHub.set(state)
        DownloadHub.addResult(r)
    }

    /**
     * Batal dari user: hasil dipasang dulu (tombol tidak boleh terlihat menggantung), lalu sesuai pilihan di dialog
     * (v0.35.26). Simpan: zip yang belum lengkap dan catatannya dibiarkan, atau .part disimpan. Hapus: zip dan catatannya
     * dibuang, atau .part item ini dihapus (file yang sudah utuh di folder tidak pernah dihapus).
     */
    private suspend fun settleCancelled(item: QueueItem, p: PendingDownload) {
        val keep = keepOnCancel
        finish(item, DownloadUi.Cancelled(p.toFolder, kept = keep))
        if (keep) return
        if (p.toFolder) {
            withContext(NonCancellable + Dispatchers.IO) {
                try {
                    val names = (p.items ?: downloader.plan(p.info, p.keepFolders)).map { it.name }
                    FolderSink(this@DownloadService, p.uri).deletePartials(names)
                } catch (e: Exception) {
                    Log.w(TAG, "hapus sisa .part gagal", e)
                }
            }
        } else {
            discard(p)
            Sessions.remove(this, p.uri.toString()) // zipnya sudah dihapus: catatannya tidak lagi menunjuk apa-apa
            DownloadHub.touchSessions() // daftar di Lainnya dan Antrean dibaca ulang (v0.35.27)
        }
    }

    private fun withLabel(p: PendingDownload, text: String): String = if (p.label.isBlank()) text else "${p.label}: $text"

    /** Tiap hasil punya id notifikasi sendiri supaya hasil item sebelumnya tidak tertimpa. */
    private fun doneId(item: QueueItem): Int = 2000 + (item.id % 1000).toInt()

    /** Hapus zip yang belum selesai (dijalankan walau coroutine sudah dibatalkan). Mode folder: tidak ada yang dihapus di sini. */
    private suspend fun discard(p: PendingDownload) {
        if (p.toFolder) return // folder pilihan user jangan pernah dihapus; sisa unduhan (.part) sengaja disimpan
        withContext(NonCancellable + Dispatchers.IO) {
            try {
                DocumentsContract.deleteDocument(contentResolver, p.uri)
            } catch (e: Exception) {
                Log.w(TAG, "discard gagal", e)
            }
        }
    }

    private fun acquireWakeLock() {
        releaseWakeLock() // satu kunci per item; batas waktunya dihitung ulang tiap item
        val pm = getSystemService(PowerManager::class.java)
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "dumulbungkus:download").apply {
            setReferenceCounted(false)
            acquire(WAKE_TIMEOUT_MS)
        }
    }

    private fun releaseWakeLock() {
        wakeLock?.let { if (it.isHeld) it.release() }
        wakeLock = null
    }

    override fun onDestroy() {
        releaseWakeLock()
        scope.cancel()
        super.onDestroy()
    }
}
