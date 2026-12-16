package app.dumulbungkus.ui

import android.content.Context
import app.dumulbungkus.R
import app.dumulbungkus.download.ZipProgress

/** Ukuran file yang enak dibaca, mis. "12.3 MB". */
fun formatSize(bytes: Long): String = when {
    bytes >= 1L shl 30 -> "%.2f GB".format(bytes / (1L shl 30).toDouble())
    bytes >= 1L shl 20 -> "%.1f MB".format(bytes / (1L shl 20).toDouble())
    bytes >= 1L shl 10 -> "%.0f KB".format(bytes / (1L shl 10).toDouble())
    else -> "$bytes B"
}

/**
 * Seperti [formatSize] tapi untuk ukuran yang belum lengkap: "—" kalau belum ada yang terukur, "X+" kalau sebagian
 * (ukuran sebenarnya lebih besar).
 */
fun formatSizePartial(bytes: Long, hasUnknown: Boolean): String = when {
    !hasUnknown -> formatSize(bytes)
    bytes <= 0L -> "—"
    else -> formatSize(bytes) + "+"
}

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
