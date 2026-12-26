package app.dumulbungkus.vault

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.channels.FileChannel
import java.nio.file.StandardOpenOption

/**
 * v0.36.395 (password manager, batch 2): berkas vault di folder privat app, simpan atomik. Urutan simpan: tulis `.tmp` dan
 * fsync, geser berkas lama ke `.bak` (satu salinan terenkripsi sebelumnya), lalu ganti nama `.tmp` jadi berkas utama. Crash di
 * titik mana pun menyisakan paling buruk berkas utama yang lama atau `.bak` (pembaca jatuh ke `.bak` kalau utama hilang/rusak),
 * tidak pernah berkas setengah tertulis sebagai satu-satunya salinan. Murni java.io: tanpa Context (pemanggil memberi folder).
 * `open` supaya tes bisa mensimulasikan gagal tulis.
 */
open class VaultStore(private val dir: File, name: String = "vault") {
    private val main = File(dir, "$name.dvlt")
    private val bak = File(dir, "$name.dvlt.bak")
    private val tmp = File(dir, "$name.dvlt.tmp")

    fun exists(): Boolean = main.isFile || bak.isFile

    fun readMain(): ByteArray? = readCapped(main)

    fun readBackup(): ByteArray? = readCapped(bak)

    @Throws(IOException::class)
    open fun write(bytes: ByteArray) {
        if (!dir.isDirectory && !dir.mkdirs()) throw IOException("folder vault tidak bisa dibuat")
        try {
            FileOutputStream(tmp).use {
                it.write(bytes)
                it.flush()
                it.fd.sync()
            }
            if (main.exists()) {
                bak.delete()
                if (!main.renameTo(bak)) throw IOException("gagal menyimpan salinan vault sebelumnya")
            }
            if (!tmp.renameTo(main)) throw IOException("gagal menyimpan vault")
            syncDir()
        } catch (e: IOException) {
            tmp.delete()
            throw e
        }
    }

    /** Hapus semua berkas vault (utama, cadangan, sisa sementara). Dipakai reset/tes. */
    fun deleteAll() {
        main.delete()
        bak.delete()
        tmp.delete()
        syncDir()
    }

    /**
     * v0.36.628: fsync direktori sesudah rename/hapus, supaya entri nama berkas ikut awet saat listrik mati
     * (fsync berkas `.tmp` saja tidak menjamin rename-nya tersimpan). `java.nio.file` baru ada Android 8;
     * di bawahnya panggilan ini gagal dan ditelan (perilaku lama), bukan menggagalkan simpan yang sudah jadi.
     */
    private fun syncDir() {
        try {
            FileChannel.open(dir.toPath(), StandardOpenOption.READ).use { it.force(true) }
        } catch (_: Throwable) {
        }
    }

    private fun readCapped(f: File): ByteArray? {
        if (!f.isFile || f.length() > VaultFile.MAX_FILE_BYTES) return null
        return try {
            f.readBytes()
        } catch (e: IOException) {
            null
        }
    }
}
