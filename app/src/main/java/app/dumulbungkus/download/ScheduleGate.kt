package app.dumulbungkus.download

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import app.dumulbungkus.storage.Prefs
import java.util.Calendar

/**
 * v0.36.128: jadwal unduh (hanya unduh pada jam tertentu). Bagian keputusan murni (tanpa Android) supaya mudah diuji.
 * Jendela dihitung dalam menit sejak tengah malam dan boleh melewati tengah malam (mis. 23:00 sampai 06:00).
 * Mulai sama dengan selesai = tanpa batas (jadwal tidak membatasi apa pun).
 */
object ScheduleGate {
    const val DAY = 24 * 60

    fun isOpen(nowMin: Int, start: Int, end: Int): Boolean = when {
        start == end -> true
        start < end -> nowMin in start until end
        else -> nowMin >= start || nowMin < end
    }

    /** Menit sampai jendela berikutnya terbuka (0 = sedang terbuka), dihitung dari awal menit [nowMin]. */
    fun minutesUntilOpen(nowMin: Int, start: Int, end: Int): Int =
        if (isOpen(nowMin, start, end)) 0 else (start - nowMin + DAY) % DAY

    /**
     * Keputusan satu tik untuk unduhan yang sedang jalan; aturannya sama dengan jeda baterai ([BatteryGate.next]):
     * hanya jeda yang dipasang gerbang ini yang dilanjutkan otomatis, dan Lanjutkan dari user menahan jeda sampai
     * jendela berikutnya terbuka.
     */
    fun next(open: Boolean, paused: Boolean, auto: Boolean, override: Boolean, canPause: Boolean): BatteryAct =
        BatteryGate.next(low = !open, paused = paused, auto = auto, override = override, canPause = canPause)

    fun fmt(min: Int): String = "%02d:%02d".format(min / 60, min % 60)
}

/** Alarm pembangun: membangunkan HP dari Doze tepat saat jendela jadwal terbuka (tanpa izin alarm tepat-waktu). */
object ScheduleAlarm {
    private const val REQ = 4128

    /** Milidetik sampai jendela terbuka; 0 kalau sedang terbuka atau jadwal mati. */
    fun msUntilOpen(ctx: Context): Long {
        if (!Prefs.scheduleOn(ctx)) return 0L
        val c = Calendar.getInstance()
        val nowMin = c.get(Calendar.HOUR_OF_DAY) * 60 + c.get(Calendar.MINUTE)
        val mins = ScheduleGate.minutesUntilOpen(nowMin, Prefs.scheduleStart(ctx), Prefs.scheduleEnd(ctx))
        if (mins == 0) return 0L
        val into = c.get(Calendar.SECOND) * 1000L + c.get(Calendar.MILLISECOND)
        return mins * 60_000L - into
    }

    private fun pending(ctx: Context): PendingIntent =
        PendingIntent.getBroadcast(
            ctx, REQ, Intent(ctx, ScheduleReceiver::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

    /** Pasang alarm untuk saat jendela terbuka berikutnya (menggantikan alarm sebelumnya). Tidak melakukan apa-apa kalau sudah terbuka. */
    fun arm(ctx: Context) {
        val ms = msUntilOpen(ctx)
        if (ms <= 0L) return
        try {
            ctx.getSystemService(AlarmManager::class.java)
                .setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, System.currentTimeMillis() + ms + 1000L, pending(ctx))
        } catch (_: Exception) {
        }
    }

    fun cancel(ctx: Context) {
        try {
            ctx.getSystemService(AlarmManager::class.java).cancel(pending(ctx))
        } catch (_: Exception) {
        }
    }
}

/** Alarm jadwal berbunyi: bangunkan [DownloadService] yang masih hidup (antrean hanya ada di memori, jadi proses mati tidak dipulihkan). */
class ScheduleReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        DownloadService.onScheduleAlarm()
    }
}
