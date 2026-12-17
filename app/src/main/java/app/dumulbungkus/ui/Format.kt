package app.dumulbungkus.ui

import android.content.Context
import app.dumulbungkus.R
import app.dumulbungkus.download.ZipProgress
import app.dumulbungkus.core.formatSize

fun formatEta(ctx: Context, seconds: Long): String = when {
    seconds < 60 -> ctx.getString(R.string.eta_sec, seconds)
    seconds < 3600 -> ctx.getString(R.string.eta_min, (seconds + 59) / 60)
    else -> ctx.getString(R.string.eta_hour, seconds / 3600, (seconds % 3600) / 60)
}

/** "2.1 MB/s · sisa ±4 mnt", atau null kalau kecepatan belum diketahui. */
fun speedEtaText(ctx: Context, p: ZipProgress, speedBps: Long): String? {
    if (speedBps <= 0L) return null
    val remain = (p.overallTotal - p.overallBytes).coerceAtLeast(0L)
    return ctx.getString(R.string.speed_eta, formatSize(speedBps) + "/s", formatEta(ctx, remain / speedBps))
}
