package app.dumulbungkus


/**
 * v0.36.106: penamaan entry di zip hasil unduhan. Murni (tanpa Android), jadi gampang diuji.
 *
 * `_gagal.txt` ([ZipDirectory.REPORT_NAME]) ditulis pengunduh di akhir zip sebagai laporan file gagal. File asli bernama sama
 * di akar zip akan bentrok (entry kembar), jadi nama itu dicadangkan sejak awal dan file aslinya diberi `_gagal (2).txt`.
 */
object ZipNames {
    /**
     * Himpunan nama terpakai. [reserveReport] = sudah memuat nama laporan (jalur zip). Mode folder tidak menulis laporan, jadi
     * file asli bernama `_gagal.txt` di akar share di sana tidak perlu digeser jadi `_gagal (2).txt` (v0.36.109).
     */
    fun newUsed(reserveReport: Boolean = true): MutableSet<String> =
        if (reserveReport) hashSetOf(ZipDirectory.REPORT_NAME) else hashSetOf<String>()

    /** [name] kalau belum terpakai, kalau sudah: `base (2).ext`, `base (3).ext`, dst. Nama yang dikembalikan ikut dicatat di [used]. */
    fun unique(name: String, used: MutableSet<String>): String {
        if (used.add(name)) return name
        val dot = name.lastIndexOf('.')
        val slash = name.lastIndexOf('/')
        val base = if (dot > slash) name.substring(0, dot) else name
        val ext = if (dot > slash) name.substring(dot) else ""
        var i = 2
        while (true) {
            val candidate = "$base ($i)$ext"
            if (used.add(candidate)) return candidate
            i++
        }
    }
}
