package app.dumulbungkus

/**
 * v0.36.194 (Fase 3a-2): tujuan unduhan berupa folder, sejauh yang dibutuhkan [ZipDownloader.downloadToFolder]. Dulu engine
 * menerima [FolderSink] (penulis SAF konkret) langsung, jadi jalur folder tidak bisa dijalankan tanpa Android. Sekarang engine
 * hanya tahu kontrak ini; [FolderSink] satu-satunya pelaksana produksi, dan test engine memakai sink di memori.
 *
 * Isi kontraknya persis dua hal yang dulu dipanggil engine di luar [EntrySink]; perilaku tidak berubah:
 * - [alreadyThere]: file hasil Cek ini sudah ada di folder (utuh, atau dilewati menurut kebijakan nama bentrok dan catatan
 *   [FolderLedger]); kalau ya, engine tidak mengunduhnya lagi.
 * - [abort]: dibatalkan atau galat di tengah file: tutup aliran tulis saja, sisa (`.part`) dibiarkan supaya bisa dilanjutkan.
 */
interface FolderTarget : EntrySink {
    fun alreadyThere(name: String, f: RemoteFile): Boolean

    fun abort()
}
