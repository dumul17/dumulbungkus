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
 */
class DownloadService : Service() {

    companion object {
        const val ACTION_CANCEL = "app.dumulbungkus.CANCEL"
        const val ACTION_PAUSE = "app.dumulbungkus.PAUSE"
        const val ACTION_RESUME = "app.dumulbungkus.RESUME"
        private const val TAG = "DumulBungkus"
        private const val WAKE_TIMEOUT_MS = 6 * 60 * 60 * 1000L
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val extractors = Extractors(this) // tidak menyentuh context saat dibuat (belum terpasang di sini)
    private val downloader = ZipDownloader({ f -> extractors.byId(f.source) }, { DownloadHub.paused }, { !noNetwork(this) })
    private var job: Job? = null

    /** User menekan Batal. Dipakai supaya hasil akhir selalu "Dibatalkan", apa pun yang dilempar koneksi yang diputus. */
    @Volatile
    private var userCancelled = false
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_CANCEL) {
            val j = job
            Log.i(TAG, "Batal diterima (job aktif=${j?.isActive}, state=${DownloadHub.state.value::class.simpleName})")
            if (j != null && j.isActive) {
                userCancelled = true
                j.cancel()
                downloader.abortActive() // jangan menunggu timeout baca kalau koneksi sedang macet
            } else {
                // tidak ada unduhan yang berjalan: kalau layar masih menampilkan "berjalan", bereskan
                if (DownloadHub.isRunning) DownloadHub.set(DownloadUi.Idle)
                stopSelf()
            }
            return START_NOT_STICKY
        }

        val action = intent?.action
        if (action == ACTION_PAUSE || action == ACTION_RESUME) {
            if (job?.isActive == true) DownloadHub.requestPaused(action == ACTION_PAUSE) else stopSelf()
            return START_NOT_STICKY
        }

        // wajib segera naik ke foreground setelah startForegroundService()
        Notifications.ensureChannels(this)
        ServiceCompat.startForeground(
            this,
            Notifications.ID_PROGRESS,
            Notifications.progress(this, null),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
        )

        if (job?.isActive == true) return START_NOT_STICKY // sudah ada unduhan berjalan

        val pending = DownloadHub.pending
        if (pending == null) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }
        DownloadHub.pending = null

        acquireWakeLock()
        job = scope.launch { run(pending) }
        return START_NOT_STICKY
    }

    private suspend fun run(p: PendingDownload) {
        val total = p.info.files.size
        userCancelled = false
        DownloadHub.paused = false
        DownloadHub.onPause = { downloader.abortActive() }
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
                        Notifications.updateProgress(this@DownloadService, prog, speed, paused, slow)
                    }
                }
                if (p.toFolder) {
                    val items = p.items ?: downloader.plan(p.info, p.keepFolders).let { all ->
                        if (p.smallFirst) Bandwidth.smallFirst(all) { it.file } else all
                    }
                    downloader.downloadToFolder(items, FolderSink(this@DownloadService, p.uri), gate::allowed, onProg)
                } else {
                    val os = contentResolver.openOutputStream(p.uri)
                        ?: throw IOException(getString(R.string.err_cannot_write))
                    val m = p.merge
                    if (m == null) {
                        downloader.downloadToZip(p.info, os, allowed = gate::allowed, keepFolders = p.keepFolders, smallFirst = p.smallFirst, onProgress = onProg)
                    } else {
                        val ins = contentResolver.openInputStream(m.source)
                        if (ins == null) {
                            os.close()
                            throw IOException(getString(R.string.err_cannot_read))
                        }
                        ins.use { downloader.mergeToZip(m.failed, it, os, gate::allowed, onProg) }
                    }
                }
            }
            if (userCancelled) throw CancellationException("dibatalkan user") // pembatalan sempat tertelan di dalam unduhan
            p.merge?.let {
                DownloadHub.oldZip = it.source // zip baru memuat isi zip lama atau lebih
                DownloadHub.newZip = p.uri
                DownloadHub.finalZipName = p.finalName
            }
            val retry = if (failed.isEmpty()) null else RetryPlan(p.uri, failed, folder = p.toFolder)
            DownloadHub.set(
                DownloadUi.Finished(total, failed.size, retry, merged = p.merge != null, toFolder = p.toFolder),
            )
            val text = if (failed.isEmpty()) {
                getString(if (p.toFolder) R.string.notif_done_text_folder else R.string.notif_done_text, total)
            } else {
                getString(
                    if (p.toFolder) R.string.notif_done_text_failed_folder else R.string.notif_done_text_failed,
                    total - failed.size,
                    failed.size,
                )
            }
            Notifications.done(this, getString(R.string.notif_done_title), text)
        } catch (e: CancellationException) {
            Log.i(TAG, "run: dibatalkan (userCancelled=$userCancelled)")
            // hasil dipasang lebih dulu, baru zip setengah jadi dihapus: menghapus berkas besar bisa lama dan
            // tombol Batal tidak boleh terlihat menggantung selama itu
            DownloadHub.set(DownloadUi.Cancelled(p.toFolder))
            discard(p)
        } catch (e: Throwable) {
            Log.w(TAG, "run: galat (userCancelled=$userCancelled)", e)
            if (userCancelled) {
                // koneksi diputus oleh Batal sendiri: bukan galat jaringan
                DownloadHub.set(DownloadUi.Cancelled(p.toFolder))
                discard(p)
                return
            }
            discard(p)
            val f = ErrorMessages.from(this, e)
            DownloadHub.set(DownloadUi.Failed(f.message, f.detail))
            Notifications.done(this, getString(R.string.notif_failed_title), f.message)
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
                Sessions.clearActive(this)
            }
            Log.i(TAG, "run selesai, state akhir=${DownloadHub.state.value::class.simpleName}")
            releaseWakeLock()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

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
