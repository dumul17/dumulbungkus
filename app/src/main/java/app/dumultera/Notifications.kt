package app.dumultera

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat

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
        val intent = Intent(ctx, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        return PendingIntent.getActivity(
            ctx, 0, intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }

    /** Notifikasi progres; [p] null berarti masih menyiapkan. */
    fun progress(ctx: Context, p: ZipProgress?, speedBps: Long = 0L): Notification {
        val cancel = PendingIntent.getService(
            ctx, 1,
            Intent(ctx, DownloadService::class.java).setAction(DownloadService.ACTION_CANCEL),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val b = NotificationCompat.Builder(ctx, CH_PROGRESS)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(ctx.getString(R.string.notif_title))
            .setContentIntent(openApp(ctx))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .addAction(0, ctx.getString(R.string.btn_cancel), cancel)
        if (p == null || p.index == 0) {
            b.setContentText(ctx.getString(R.string.notif_preparing))
            b.setProgress(0, 0, true)
        } else {
            val extra = speedEtaText(ctx, p, speedBps)
            b.setContentText(
                if (extra != null) {
                    ctx.getString(R.string.notif_progress_speed, p.index, p.total, p.overallPercent, extra)
                } else {
                    ctx.getString(R.string.notif_progress, p.index, p.total, p.overallPercent)
                },
            )
            b.setProgress(100, p.overallPercent, false)
        }
        return b.build()
    }

    fun updateProgress(ctx: Context, p: ZipProgress, speedBps: Long) {
        try {
            ctx.getSystemService(NotificationManager::class.java)
                .notify(ID_PROGRESS, progress(ctx, p, speedBps))
        } catch (_: Exception) {
        }
    }

    /** Notifikasi hasil akhir (selesai / gagal). Diam-diam dilewati kalau izin notifikasi ditolak. */
    fun done(ctx: Context, title: String, text: String) {
        try {
            val n = NotificationCompat.Builder(ctx, CH_DONE)
                .setSmallIcon(android.R.drawable.stat_sys_download_done)
                .setContentTitle(title)
                .setContentText(text)
                .setStyle(NotificationCompat.BigTextStyle().bigText(text))
                .setContentIntent(openApp(ctx))
                .setAutoCancel(true)
                .build()
            ctx.getSystemService(NotificationManager::class.java).notify(ID_DONE, n)
        } catch (_: Exception) {
        }
    }
}
