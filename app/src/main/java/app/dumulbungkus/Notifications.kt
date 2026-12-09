package app.dumulbungkus

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import app.dumulbungkus.ui.ComposeHostActivity

/** Semua urusan notifikasi unduhan: progres (foreground service) dan hasil akhir. */
object Notifications {
    const val CH_PROGRESS = "unduhan"
    const val CH_DONE = "selesai"
    const val ID_PROGRESS = 1001
    const val ID_DONE = 1002

    fun ensureChannels(ctx: Context) {
        if (Build.VERSION.SDK_INT < 26) return
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(
                CH_PROGRESS,
                ctx.getString(R.string.ch_progress),
                NotificationManager.IMPORTANCE_LOW, // tanpa suara, progres update terus
            ),
        )
        nm.createNotificationChannel(
            NotificationChannel(
                CH_DONE,
                ctx.getString(R.string.ch_done),
                NotificationManager.IMPORTANCE_DEFAULT,
            ),
        )
    }

    private fun openApp(ctx: Context): PendingIntent {
        val intent = Intent(ctx, ComposeHostActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            .putExtra(ComposeHostActivity.EXTRA_OPEN_QUEUE, true) // unduhan: langsung ke tab Antrean
        return PendingIntent.getActivity(
            ctx, 0, intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }

    /** Notifikasi progres; [p] null berarti masih menyiapkan. */
    fun progress(
        ctx: Context,
        p: ZipProgress?,
        speedBps: Long = 0L,
        paused: Boolean = false,
        slow: Bandwidth.Slow = Bandwidth.Slow.NONE,
        queued: Int = 0, // jumlah unduhan yang menunggu di antrean (v0.35.14)
        itemId: Long = -1L, // v0.35.73: item yang diwakili notifikasi ini; Batal dan Jeda hanya mengenai item itu (-1 = item aktif pertama)
    ): Notification {
        // v0.35.26: Batal membuka app di tab Antrean dengan dialog konfirmasi (simpan progres atau hapus), tidak langsung membatalkan
        val cancel = PendingIntent.getActivity(
            ctx, 1,
            Intent(ctx, ComposeHostActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                .putExtra(ComposeHostActivity.EXTRA_OPEN_QUEUE, true)
                .putExtra(ComposeHostActivity.EXTRA_ASK_CANCEL, true)
                .putExtra(ComposeHostActivity.EXTRA_CANCEL_ITEM, itemId),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val toggle = PendingIntent.getService(
            ctx, 2,
            Intent(ctx, DownloadService::class.java)
                .setAction(if (paused) DownloadService.ACTION_RESUME else DownloadService.ACTION_PAUSE)
                .putExtra(DownloadService.EXTRA_ITEM, itemId),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val b = NotificationCompat.Builder(ctx, CH_PROGRESS)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(ctx.getString(R.string.notif_title))
            .setContentIntent(openApp(ctx))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
        // Jeda hanya bermakna setelah unduhan file dimulai (bukan saat menyiapkan / menyalin zip lama)
        if (p != null && p.index != 0) {
            b.addAction(0, ctx.getString(if (paused) R.string.btn_resume else R.string.btn_pause), toggle)
        }
        b.addAction(0, ctx.getString(R.string.btn_cancel), cancel)
        if (p == null || p.index == 0) {
            b.setContentText(ctx.getString(R.string.notif_preparing))
            b.setProgress(0, 0, true)
        } else {
            val speedText = if (paused) null else speedEtaText(ctx, p, speedBps)
            val extra = when {
                speedText == null -> null
                slow == Bandwidth.Slow.SERVER -> speedText + " \u00b7 " + ctx.getString(R.string.slow_server_short)
                slow == Bandwidth.Slow.NETWORK -> speedText + " \u00b7 " + ctx.getString(R.string.slow_network_short)
                else -> speedText
            }
            val text = if (paused) {
                ctx.getString(R.string.notif_paused, p.index, p.total, p.overallPercent)
            } else if (extra != null) {
                ctx.getString(R.string.notif_progress_speed, p.index, p.total, p.overallPercent, extra)
            } else {
                ctx.getString(R.string.notif_progress, p.index, p.total, p.overallPercent)
            }
            b.setContentText(if (queued > 0) text + " \u00b7 " + ctx.getString(R.string.notif_queued, queued) else text)
            b.setProgress(100, p.overallPercent, false)
        }
        return b.build()
    }

    fun updateProgress(
        ctx: Context,
        p: ZipProgress,
        speedBps: Long,
        paused: Boolean = false,
        slow: Bandwidth.Slow = Bandwidth.Slow.NONE,
        queued: Int = 0,
        itemId: Long = -1L,
    ) {
        try {
            ctx.getSystemService(NotificationManager::class.java)
                .notify(ID_PROGRESS, progress(ctx, p, speedBps, paused, slow, queued, itemId))
        } catch (_: Exception) {
        }
    }

    /** Notifikasi hasil akhir (selesai / gagal). Diam-diam dilewati kalau izin notifikasi ditolak. */
    fun done(ctx: Context, title: String, text: String, id: Int = ID_DONE) {
        try {
            val n = NotificationCompat.Builder(ctx, CH_DONE)
                .setSmallIcon(android.R.drawable.stat_sys_download_done)
                .setContentTitle(title)
                .setContentText(text)
                .setStyle(NotificationCompat.BigTextStyle().bigText(text))
                .setContentIntent(openApp(ctx))
                .setAutoCancel(true)
                .build()
            ctx.getSystemService(NotificationManager::class.java).notify(id, n)
        } catch (_: Exception) {
        }
    }
}
