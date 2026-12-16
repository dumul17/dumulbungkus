package app.dumulbungkus.download

/**
 * v0.36.212 (Fase 3, murnikan ikatan Android [DownloadFlow], P2): hasil hitung ringkasan Lanjutkan mode folder: dari [total] file
 * rencana, [done] sudah dianggap ada di folder, [remaining] byte yang masih akan diunduh, [fallback] berapa kali isi folder tidak
 * terbaca oleh pembaca cepat dan keputusannya jatuh ke pemeriksa lambat (hanya untuk log).
 */
internal class FolderTally(val total: Int, val done: Int, val remaining: Long, val fallback: Int)

/**
 * v0.36.212: keputusan "file ini sudah ada di folder atau belum" milik [DownloadFlow.folderSummary], dipisah dari SAF. Tiga sumber
 * bukti masuk sebagai lambda ([there] pembaca isi folder satu-query, [alreadyThere] pemeriksa lambat [FolderSink.alreadyThere],
 * [ledgerStale]/[ledgerDone] catatan permanen [FolderLedger]), jadi aturannya bisa dites tanpa Android. Badan penyaring dan urutan
 * evaluasinya pindah verbatim dari `folderSummary`; tidak ada aturan yang berubah.
 */
internal object FolderSummaries {
    /**
     * [there] menerima nama dan ukuran pembanding (0 untuk ukuran perkiraan) dan mengembalikan null kalau isi folder tak terbaca.
     * [alreadyThere] hanya dipanggil kalau [there] null. [ledgerStale] hanya dipanggil kalau sudah ada, [ledgerDone] hanya kalau
     * belum terhitung ada oleh bukti pertama.
     */
    fun tally(
        plan: List<FailedFile>,
        there: (name: String, size: Long) -> Boolean?,
        alreadyThere: (FailedFile) -> Boolean,
        ledgerStale: (FailedFile) -> Boolean,
        ledgerDone: (FailedFile) -> Boolean,
    ): FolderTally {
        var fallback = 0
        val left = plan.filter {
            // v0.36.161: ukuran perkiraan (HLS/DASH) tidak dibandingkan (0 = tidak ada kecocokan ukuran); catatan basi memveto tebakan ukuran
            val r = there(it.name, if (FolderLedger.estimated(it.file)) 0L else it.file.size)
            val have = r ?: run {
                fallback++
                alreadyThere(it)
            }
            !((have && !ledgerStale(it)) || ledgerDone(it)) // v0.36.159: catatan permanen ([FolderLedger]) juga bukti sudah ada
        }
        return FolderTally(plan.size, plan.size - left.size, left.sumOf { it.file.size }, fallback)
    }
}
