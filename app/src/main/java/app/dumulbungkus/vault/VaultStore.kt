package app.dumulbungkus.vault

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.channels.FileChannel
import java.nio.file.StandardOpenOption
import java.security.MessageDigest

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
    private val pending = File(dir, "$name.dvlt.bak-pending")

    fun exists(): Boolean {
        if (main.isFile || bak.isFile) return true
        // `.tmp` cocok penanda sendirian adalah vault yang bisa dipulihkan unlock, bukan lahan
        // buat vault baru yang menimpanya. Hash hanya dicek saat utama+cadangan sama-sama hilang.
        val pendingHash = mirrorPendingHash() ?: return false
        val t = readTmp() ?: return false
        return hashOf(t) == pendingHash
    }

    fun readMain(): ByteArray? = readCapped(main)

    fun readBackup(): ByteArray? = readCapped(bak)

    /** Sisa `.tmp` simpan yang terputus; hanya dipercaya pemanggil bila hash-nya cocok penanda cermin. */
    fun readTmp(): ByteArray? = readCapped(tmp)

    /**
     * v0.36.633 r2: jadikan `.tmp` yang hash-nya cocok penanda berkas utama lewat rename atomik,
     * tanpa menggeser utama lama ke `.bak` (cadangan lama tetap tidak dipercaya selama penanda ada).
     * `open` supaya tes bisa mensimulasikan rename gagal.
     */
    open fun promoteTmpToMain(): Boolean {
        if (!tmp.isFile) return false
        val ok = tmp.renameTo(main)
        if (ok) syncDir()
        return ok
    }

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

    /**
     * v0.36.632: cermin `.bak` = tulis atomik langsung ke berkas cadangan (tmp + rename), tanpa
     * menggeser berkas utama. Crash di tengah menyisakan `.bak` lama atau baru, utama tetap baru.
     * `open` supaya tes bisa mensimulasikan gagal cermin.
     */
    @Throws(IOException::class)
    open fun writeBackup(bytes: ByteArray) {
        if (!dir.isDirectory && !dir.mkdirs()) throw IOException("folder vault tidak bisa dibuat")
        try {
            FileOutputStream(tmp).use {
                it.write(bytes)
                it.flush()
                it.fd.sync()
            }
            if (!tmp.renameTo(bak)) throw IOException("gagal mencerminkan vault ke cadangan")
            syncDir()
        } catch (e: IOException) {
            tmp.delete()
            throw e
        }
    }

    /** Pulihkan berkas utama dari cadangan terpercaya tanpa menyentuh `.bak` itu sendiri. */
    @Throws(IOException::class)
    fun writeMainOnly(bytes: ByteArray) {
        if (!dir.isDirectory && !dir.mkdirs()) throw IOException("folder vault tidak bisa dibuat")
        try {
            FileOutputStream(tmp).use {
                it.write(bytes)
                it.flush()
                it.fd.sync()
            }
            if (!tmp.renameTo(main)) throw IOException("gagal memulihkan vault")
            syncDir()
        } catch (e: IOException) {
            tmp.delete()
            throw e
        }
    }

    /**
     * v0.36.632: penanda cermin belum tuntas = hash SHA-256 berkas tersegel yang seharusnya ada di
     * `.bak`. Selama penanda ada dan hash `.bak` tidak cocok, `.bak` adalah keadaan LAMA (entri
     * terhapus / sandi utama lama) dan tidak boleh dipercaya saat berkas utama rusak.
     */
    @Throws(IOException::class)
    open fun markMirrorPending(bytes: ByteArray) {
        writePending(hashOf(bytes))
    }

    /** v0.36.633: kembalikan penanda ke keadaan sebelum simpan utama yang batal. */
    fun restoreMirrorPending(previous: String?) {
        try {
            if (previous == null) clearMirrorPending() else writePending(previous)
        } catch (_: IOException) {
            // penanda baru tertinggal: `.bak` tidak dipercaya, sisi yang aman
        }
    }

    @Throws(IOException::class)
    private fun writePending(hash: String) {
        if (!dir.isDirectory && !dir.mkdirs()) throw IOException("folder vault tidak bisa dibuat")
        val next = File(dir, "${pending.name}.tmp")
        try {
            FileOutputStream(next).use {
                it.write(hash.toByteArray(Charsets.US_ASCII))
                it.flush()
                it.fd.sync()
            }
            if (!next.renameTo(pending)) throw IOException("gagal menulis penanda cadangan")
            syncDir()
        } catch (e: IOException) {
            next.delete()
            throw e
        }
    }

    /** null = tidak ada penanda. Penanda ada tapi tak terbaca = "" (tidak cocok apa pun, `.bak` tidak dipercaya). */
    fun mirrorPendingHash(): String? = if (!pending.exists()) null else try {
        pending.readText(Charsets.US_ASCII).trim()
    } catch (_: IOException) {
        ""
    }

    fun clearMirrorPending() {
        if (pending.delete()) syncDir()
    }

    /** Hapus semua berkas vault (utama, cadangan, sisa sementara). Dipakai reset/tes. */
    fun deleteAll() {
        main.delete()
        bak.delete()
        tmp.delete()
        pending.delete()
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

    companion object {
        fun hashOf(bytes: ByteArray): String =
            MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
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
