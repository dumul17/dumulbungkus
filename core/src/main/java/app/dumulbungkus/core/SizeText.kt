package app.dumulbungkus.core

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
