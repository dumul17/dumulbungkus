package app.dumulbungkus

/**
 * v0.36.194 (Fase 3a-2): tujuan unduhan berupa folder, sejauh yang dibutuhkan [ZipDownloader.downloadToFolder]. Dulu engine
 * menerima [FolderSink] (penulis SAF konkret) langsung, jadi jalur folder tidak bisa dijalankan tanpa Android. Sekarang engine
 * hanya tahu kontrak ini; [FolderSink] satu-satunya pelaksana produksi, dan test engine memakai sink di memori.
 *
 * Isi kontraknya persis tiga hal yang dipanggil engine di luar [EntrySink]; perilaku tidak berubah:
 * - [alreadyThere]: file hasil Cek ini sudah ada di folder (utuh, atau dilewati menurut kebijakan nama bentrok dan catatan
 *   [FolderLedger]); kalau ya, engine tidak mengunduhnya lagi.
 * - [abort]: dibatalkan atau galat di tengah file: tutup aliran tulis saja, sisa (`.part`) dibiarkan supaya bisa dilanjutkan.
 * - [afterComplete]: v0.36.207, turun dari [EntrySink]: pekerjaan lanjutan sesudah file utuh hanya milik jalur folder (zip dan
 *   gabung tidak pernah menjalankannya), jadi kontraknya tinggal di sini; engine menerimanya lewat [Ctx.afterComplete].
 */
interface FolderTarget : EntrySink {
    fun alreadyThere(name: String, f: RemoteFile): Boolean

    fun abort()

    /**
     * v0.36.23: dipanggil sesudah [complete] berhasil, untuk pekerjaan lanjutan di file yang baru utuh (mode folder: ubah .ts HLS
     * ke MP4). [onPct] 0..100 hanya dipanggil kalau ada yang benar-benar dikerjakan (layar menampilkan "Mengubah ke MP4").
     * [cancelled] true = user membatalkan, hentikan secepatnya. Tidak boleh gagal ke luar: file utuh tetap utuh.
     */
    fun afterComplete(onPct: (Int) -> Unit, cancelled: () -> Boolean) {}
}
