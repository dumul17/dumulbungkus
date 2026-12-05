package app.dumulbungkus

import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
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
        val gate = WifiGate(this, p.wifiOnly)
        try {
            val failed = withContext(Dispatchers.IO) {
                val onProg: (ZipProgress) -> Unit = { prog ->
                    val now = SystemClock.elapsedRealtime()
                    val speed = meter.update(prog.overallBytes, now)
                    val paused = DownloadHub.paused
                    DownloadHub.set(DownloadUi.Running(prog, speed, paused))
                    if (now - lastNotify > 700) {
                        lastNotify = now
                        Notifications.updateProgress(this@DownloadService, prog, speed, paused)
                    }
                }
                if (p.toFolder) {
                    val items = p.items ?: downloader.plan(p.info, p.keepFolders)
                    downloader.downloadToFolder(items, FolderSink(this@DownloadService, p.uri), gate::allowed, onProg)
                } else {
                    val os = contentResolver.openOutputStream(p.uri)
                        ?: throw IOException(getString(R.string.err_cannot_write))
                    val m = p.merge
                    if (m == null) {
                        downloader.downloadToZip(p.info, os, allowed = gate::allowed, keepFolders = p.keepFolders, onProgress = onProg)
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
            discard(p)
            DownloadHub.set(DownloadUi.Cancelled(p.toFolder))
        } catch (e: Throwable) {
            discard(p)
            if (userCancelled) {
                // koneksi diputus oleh Batal sendiri: bukan galat jaringan
                DownloadHub.set(DownloadUi.Cancelled(p.toFolder))
                return
            }
            val f = ErrorMessages.from(this, e)
            DownloadHub.set(DownloadUi.Failed(f.message, f.detail))
            Notifications.done(this, getString(R.string.notif_failed_title), f.message)
        } finally {
            DownloadHub.paused = false
            DownloadHub.onPause = null
            // jaga-jaga: apa pun yang terjadi, layar tidak boleh terjebak di "sedang mengunduh"
            if (DownloadHub.isRunning) DownloadHub.set(DownloadUi.Idle)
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
            } catch (_: Exception) {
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
