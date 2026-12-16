package app.dumulbungkus.download

import androidx.documentfile.provider.DocumentFile
import app.dumulbungkus.extract.RemoteFile

/**
 * v0.36.194 (Fase 3a-2): tujuan unduhan berupa folder, sejauh yang dibutuhkan [ZipDownloader.downloadToFolder]. Dulu engine
 * menerima [FolderSink] (penulis SAF konkret) langsung, jadi jalur folder tidak bisa dijalankan tanpa Android. Sekarang engine
 * hanya tahu kontrak ini; [FolderSink] satu-satunya pelaksana produksi, dan test engine memakai sink di memori.
 *
 * Isi kontraknya persis tiga hal yang dipanggil engine di luar [EntrySink]; perilaku tidak berubah:
 * - [alreadyThere]: file hasil Cek ini sudah ada di folder (utuh, atau dilewati menurut kebijakan nama bentrok dan catatan
 *   [FolderLedger]); kalau ya, engine tidak mengunduhnya lagi.
 * - [abort]: dibatalkan atau galat di tengah file: tutup aliran tulis saja, sisa (`.part`) dibiarkan supaya bisa dilanjutkan.
 * - [completeFile]: v0.36.208 (remux C langkah 2): [complete] yang melapor file finalnya sebagai nilai [CompletedFile],
 *   supaya pekerjaan lanjutan menerima laporannya eksplisit, bukan membaca state sink yang bisa basi antar-file.
 *
 * v0.36.210 (remux C langkah 4): `afterComplete` (v0.36.207) dicabut dari kontrak ini. Pekerjaan sesudah file utuh bukan lagi urusan
 * sink: pemanggil menyerahkannya ke [ZipDownloader.downloadToFolder] sebagai lambda (produksi: [FolderRemux.afterComplete]).
 */

/** v0.36.208: laporan file final dari [FolderTarget.completeFile]: [name] nama akhir sesudah kebijakan bentrok, [key] null = tidak dicatat di [FolderLedger]. */
class CompletedFile(val dir: DocumentFile, val name: String, val key: String?)

interface FolderTarget : EntrySink {
    fun alreadyThere(name: String, f: RemoteFile): Boolean

    fun abort()

    /**
     * v0.36.208: resmikan file utuh seperti [complete], lalu laporkan file finalnya. Default menjalankan [complete] tanpa
     * laporan (null), jadi pelaksana yang tidak punya pekerjaan lanjutan tidak perlu berubah.
     */
    fun completeFile(): CompletedFile? { complete(); return null }
}
