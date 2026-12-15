package app.dumulbungkus

import java.io.IOException
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

// v0.36.196 (Fase 3b-1): kontrak tujuan tulis engine ([EntrySink], [ZipSink], [ResumeLostException]) dipindah verbatim dari
// ZipDownloader.kt supaya engine dan sink punya berkas sendiri. Tidak ada perubahan isi atau perilaku.

/**
 * v0.36.104: [EntrySink.begin] diminta melanjutkan dari byte tertentu, tapi sisa (.part) hilang atau lebih pendek sejak dicek.
 * Bukan galat tulis: pemanggil mengulang file itu dari awal, tidak membatalkan seluruh batch.
 */
class ResumeLostException(message: String) : IOException(message)

/** Tujuan tulis satu file hasil unduhan: entry di dalam zip, atau file di dalam folder. */
interface EntrySink {
    /** Besar sisa unduhan file [name] dari sesi sebelumnya (0 = mulai dari awal). Hanya mode folder yang menyimpan sisa. */
    fun partialSize(name: String, size: Long): Long = 0L

    /** Masih bisakah file [name] dilanjutkan dari byte [at]? Mode folder: .part harus ada dan tidak lebih pendek dari [at]. Mode zip: selalu ya. */
    fun validResume(name: String, at: Long): Boolean = true

    /** v0.35.43: identitas file [name] di share ([path], [size] asli); dipanggil sebelum [partialSize] dan [begin]. Mode zip: tidak dipakai. */
    fun tag(name: String, path: String, size: Long, estimated: Boolean = false, variant: String = "", tracked: Boolean = true) {}

    /** Mulai file bernama [name] (boleh berisi "/" untuk subfolder); [resumeAt] > 0: teruskan sisa yang ada mulai byte itu. */
    fun begin(name: String, resumeAt: Long = 0L)
    fun write(b: ByteArray, off: Int, len: Int)

    /** Tutup file yang sedang dibuka, utuh atau terpotong (sisa yang terpotong tetap disimpan). */
    fun end()

    /** File yang barusan ditutup sudah utuh: jadikan hasil akhir (mode folder: ganti nama dari .part). */
    fun complete() {}

    /**
     * v0.36.23: dipanggil sesudah [complete] berhasil, untuk pekerjaan lanjutan di file yang baru utuh (mode folder: ubah .ts HLS
     * ke MP4). [onPct] 0..100 hanya dipanggil kalau ada yang benar-benar dikerjakan (layar menampilkan "Mengubah ke MP4").
     * [cancelled] true = user membatalkan, hentikan secepatnya. Tidak boleh gagal ke luar: file utuh tetap utuh.
     */
    fun afterComplete(onPct: (Int) -> Unit, cancelled: () -> Boolean) {}
}

/** Menulis ke satu zip yang sedang dialirkan. */
class ZipSink(private val zip: ZipOutputStream) : EntrySink {
    override fun begin(name: String, resumeAt: Long) = zip.putNextEntry(ZipEntry(name))
    override fun write(b: ByteArray, off: Int, len: Int) = zip.write(b, off, len)
    override fun end() = zip.closeEntry()
}
