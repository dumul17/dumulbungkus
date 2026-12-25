package app.dumulbungkus.download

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

    /** v0.36.587 (M11): validator versi `.part` sesi lalu beserta tag sumbernya; hanya mode folder yang menyimpannya. */
    fun partialValidator(name: String): Pair<String, String?>? = null

    /**
     * v0.36.587 (M11): catat validator versi yang sedang ditulis di memori saja. Catatan di disk
     * baru ditulis [begin] saat `.part` benar-benar dibuka, supaya request yang gagal sebelum
     * begin tidak menimpa identitas `.part` lama milik link lain.
     */
    fun saveValidator(name: String, validator: String?, source: String?) {}

    /** v0.35.43: identitas file [name] di share ([path], [size] asli); dipanggil sebelum [partialSize] dan [begin]. Mode zip: tidak dipakai. */
    fun tag(name: String, path: String, size: Long, estimated: Boolean = false, variant: String = "", tracked: Boolean = true) {}

    /** Mulai file bernama [name] (boleh berisi "/" untuk subfolder); [resumeAt] > 0: teruskan sisa yang ada mulai byte itu. */
    fun begin(name: String, resumeAt: Long = 0L)
    fun write(b: ByteArray, off: Int, len: Int)

    /** Tutup file yang sedang dibuka, utuh atau terpotong (sisa yang terpotong tetap disimpan). */
    fun end()

    /** File yang barusan ditutup sudah utuh: jadikan hasil akhir (mode folder: ganti nama dari .part). */
    fun complete() {}
}

/** Menulis ke satu zip yang sedang dialirkan. */
class ZipSink(private val zip: ZipOutputStream) : EntrySink {
    // v0.36.601: pertahanan terakhir zip-slip di pintu tulis; nama rencana sudah aman dari
    // ZipNames.planNames, jadi ini hanya menangkap pemanggil yang melewati rencana.
    override fun begin(name: String, resumeAt: Long) = zip.putNextEntry(ZipEntry(ZipNames.safeEntryPath(name)))
    override fun write(b: ByteArray, off: Int, len: Int) = zip.write(b, off, len)
    override fun end() = zip.closeEntry()
}
