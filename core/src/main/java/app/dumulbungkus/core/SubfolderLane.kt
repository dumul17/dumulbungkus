package app.dumulbungkus.core

/**
 * Fondasi subfolder per lane/extractor di dalam folder pilihan user.
 * Direct tetap root; Drive/TeraBox/Pixeldrain subfolder sendiri.
 * Belum disambungkan ke pintu tulis.
 */
object SubfolderLane {
    fun nama(sourceId: String): String? = when (sourceId) {
        DirectSource.id -> null
        DriveSource.id -> "drive"
        TeraBoxSource.id -> "terabox"
        PixeldrainSource.id -> "pixeldrain"
        else -> null
    }
}
