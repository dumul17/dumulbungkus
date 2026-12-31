package app.dumulbungkus.core

/**
 * Fondasi subfolder per lane/extractor di dalam folder pilihan user.
 * Direct tetap root; Drive/TeraBox/Pixeldrain subfolder sendiri.
 * Tersambung ke unduhan mode folder, remux sesudahnya, dan zip otomatis di folder zip.
 * Simpanan browser (blob/data, Simpan halaman, temuan sniffer) sumbernya Direct, jadi sengaja di root.
 */
object SubfolderLane {
    fun nama(sourceId: String): String? = when (sourceId) {
        DirectSource.id -> null
        DriveSource.id -> "drive"
        TeraBoxSource.id -> "terabox"
        PixeldrainSource.id -> "pixeldrain"
        else -> null
    }

    /** Lane satu unduhan dari sumber file-filenya; campuran atau kosong = root. */
    fun dari(sourceIds: List<String>): String? = sourceIds.map { nama(it) }.distinct().singleOrNull()

    /** Path relatif [name] di dalam folder pilihan user. */
    fun jalur(lane: String?, name: String): String = if (lane == null) name else "$lane/$name"

    /** Kebalikan [jalur]: buang awalan [lane] kalau ada. */
    fun lepas(lane: String?, rel: String): String = if (lane == null) rel else rel.removePrefix("$lane/")
}
