package app.dumulbungkus.vault

import java.io.File
import java.io.FileInputStream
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
open class VaultStore(private val dir: File, private val name: String = "vault") {
    private val main = File(dir, "$name.dvlt")
    private val bak = File(dir, "$name.dvlt.bak")
    private val tmp = File(dir, "$name.dvlt.tmp")
    private val pending = File(dir, "$name.dvlt.bak-pending")
    // Scratch pulih/cermin terpisah dari `.tmp`: `.tmp` bisa salinan keadaan baru yang belum
    // terbaca/terpromosi, jadi operasi lain tidak boleh memakainya sebagai berkas sementara.
    private val restoreTmp = File(dir, "$name.dvlt.pulih.tmp")
    private val mirrorTmp = File(dir, "$name.dvlt.cermin.tmp")

    fun exists(): Boolean {
        if (main.isFile || bak.isFile) return true
        // `.tmp` berpenanda sendirian adalah vault yang mungkin bisa dipulihkan unlock, bukan lahan
        // buat vault baru yang menimpanya. Hash hanya dicek saat utama+cadangan sama-sama hilang;
        // `.tmp` yang ada tapi tak terbaca juga jangan ditimpa create.
        val pendingHash = mirrorPendingHash() ?: return false
        if (!tmp.exists()) return false
        val t = readTmp() ?: return true
        return hashOf(t) == pendingHash
    }

    /**
     * Hasil baca berkas vault: hilang, terbaca utuh, atau ADA tapi tidak terbaca (gagal IO,
     * bukan berkas biasa, atau melebihi batas). Yang terakhir BUKAN bukti rusak: isinya bisa
     * saja keadaan sehat terbaru yang gagal dibaca sesaat, jadi pemanggil tidak boleh menimpanya.
     * `open` supaya tes bisa mensimulasikan gagal baca sesaat.
     */
    sealed class ReadResult {
        class Ok(val bytes: ByteArray) : ReadResult()
        object Missing : ReadResult()
        object Unreadable : ReadResult()
    }

    open fun readMainResult(): ReadResult = readResult(main)

    open fun readBackupResult(): ReadResult = readResult(bak)

    /** Sisa `.tmp` simpan yang terputus; hanya dipercaya pemanggil bila hash-nya cocok penanda cermin. */
    open fun readTmpResult(): ReadResult = readResult(tmp)

    fun readMain(): ByteArray? = (readMainResult() as? ReadResult.Ok)?.bytes

    fun readBackup(): ByteArray? = (readBackupResult() as? ReadResult.Ok)?.bytes

    fun readTmp(): ByteArray? = (readTmpResult() as? ReadResult.Ok)?.bytes

    /**
     * v0.36.636 r2: sisakan salinan berkas utama yang TERBUKTI rusak sebelum ia ditimpa pulihan
     * `.bak`, sebagai `vault.dvlt.rusak` (isi beda berikutnya `-rusak-2`, dan seterusnya; isi
     * yang sama tidak beranak). Salinan lama tidak pernah ditimpa. Gagal = IOException, dan
     * pemanggil wajib membatalkan penimpaan utama. `open` supaya tes bisa mensimulasikan gagal.
     */
    @Throws(IOException::class)
    open fun preserveDamagedMain(bytes: ByteArray) {
        if (!dir.isDirectory && !dir.mkdirs()) throw IOException("folder vault tidak bisa dibuat")
        // v0.36.706: nomor bolong diisi ulang sesudah pembuangan, jadi isi sama dicek ke semua salinan.
        // r3: tumpukan lama dari sebelum batas tiga ikut dipangkas di jalur ini juga, salinan yang
        // cocok dilindungi supaya bukti isi utama sekarang tidak ikut terbuang.
        val sama = damagedCopies().firstOrNull { !it.name.endsWith(".tmp") && (readResult(it) as? ReadResult.Ok)?.bytes?.contentEquals(bytes) == true }
        if (sama != null) {
            pruneDamagedCopies(sama)
            if (!syncDir()) throw IOException("fsync folder vault gagal")
            return
        }
        var n = 1
        while (true) {
            val candidate = File(dir, if (n == 1) "$name.dvlt.rusak" else "$name.dvlt.rusak-$n")
            if (candidate.exists()) {
                val existing = (readResult(candidate) as? ReadResult.Ok)?.bytes
                if (existing != null && existing.contentEquals(bytes)) {
                    // percobaan sebelumnya bisa gagal fsync sesudah rename; coba ulang wajib
                    // melewati pengecekan keawetan yang sama, bukan return diam-diam
                    if (!syncDir()) throw IOException("fsync folder vault gagal")
                    return
                }
                n++
                continue
            }
            val scratch = File(dir, candidate.name + ".tmp")
            try {
                FileOutputStream(scratch).use {
                    it.write(bytes)
                    it.flush()
                    it.fd.sync()
                }
                if (!scratch.renameTo(candidate)) throw IOException("gagal menyimpan salinan vault rusak")
                if (!syncDir()) throw IOException("fsync folder vault gagal")
                pruneDamagedCopies(candidate)
                return
            } catch (e: IOException) {
                scratch.delete()
                throw e
            }
        }
    }

    /**
     * v0.36.636 r3: hapus semua salinan utama rusak (`vault.dvlt.rusak`, `-rusak-2`, …,
     * termasuk scratch `.tmp`-nya). Salinan itu masih membawa pembungkus kunci LAMA, jadi
     * sesudah ganti kata sandi utama ia tidak boleh tertinggal: sandi lama + salinan itu
     * membuka kunci vault yang sama, termasuk isi yang ditambah sesudah ganti. True hanya
     * bila tidak ada salinan yang tertinggal. `open` supaya tes bisa mensimulasikan gagal.
     */
    open fun deleteDamagedCopies(): Boolean {
        var bersih = true
        var terhapus = false
        damagedCopies().forEach {
            if (it.delete()) terhapus = true else bersih = false
        }
        if (terhapus && !syncDir()) bersih = false
        return bersih
    }

    /**
     * v0.36.705: salinan rusak dibatasi tiga supaya tidak menumpuk tanpa batas. [dilindungi]
     * (salinan yang baru ditulis atau yang isinya sama dengan utama sekarang) tidak pernah
     * ikut dibuang; dua sisanya yang paling baru menurut waktu ubah. Kegagalan membuang
     * tidak menggagalkan pemulihan.
     */
    private fun pruneDamagedCopies(dilindungi: File) {
        damagedCopies().filter { it != dilindungi && !it.name.endsWith(".tmp") }
            .sortedBy { it.lastModified() }
            .dropLast(2).forEach { it.delete() }
    }

    private fun damagedCopies(): List<File> {
        val pola = Regex(Regex.escape(name) + "\\.dvlt\\.rusak(-\\d+)?(\\.tmp)?")
        return dir.listFiles()?.filter { pola.matches(it.name) }.orEmpty()
    }

    /**
     * v0.36.636 r4: hapus salinan rusak yang pembungkus kuncinya BEDA dari pembungkus sesi
     * sekarang (garamnya beda pada kasus nyata ganti kata sandi yang prosesnya mati sebelum
     * pembersihan, atau pembersihan sebelumnya gagal). Salinan sepembungkus dipertahankan
     * sebagai bahan pemulihan manual; yang tak terbaca atau pembungkusnya tak utuh tidak
     * dihapus dan membuat hasil false supaya unlock sehat berikut mencoba lagi.
     */
    open fun deleteStaleDamagedCopies(currentWrapper: ByteArray): Boolean {
        var bersih = true
        var terhapus = false
        damagedCopies().forEach { f ->
            val bytes = (readResult(f) as? ReadResult.Ok)?.bytes
            val wrapper = bytes?.let { VaultFile.wrapperBytes(it) }
            when {
                wrapper == null -> bersih = false
                wrapper.contentEquals(currentWrapper) -> Unit
                f.delete() -> terhapus = true
                else -> bersih = false
            }
        }
        if (terhapus && !syncDir()) bersih = false
        return bersih
    }

    /**
     * v0.36.636 r4: scratch pulih/cermin tidak pernah dibaca lagi sesudah operasinya selesai
     * atau proses mati di tengahnya, tapi isinya salinan tersegel utuh yang bisa membawa
     * pembungkus lama. Hapus keduanya; gagal = false, dicoba lagi unlock sehat berikut.
     */
    open fun deleteScratchCopies(): Boolean {
        var bersih = true
        var terhapus = false
        for (f in listOf(restoreTmp, mirrorTmp)) {
            if (!f.exists()) continue
            if (f.delete()) terhapus = true else bersih = false
        }
        if (terhapus && !syncDir()) bersih = false
        return bersih
    }

    /**
     * v0.36.633 r2: jadikan `.tmp` yang hash-nya cocok penanda berkas utama lewat rename atomik,
     * tanpa menggeser utama lama ke `.bak` (cadangan lama tetap tidak dipercaya selama penanda ada).
     * `open` supaya tes bisa mensimulasikan rename gagal.
     */
    open fun promoteTmpToMain(): Boolean {
        if (!tmp.isFile) return false
        val ok = tmp.renameTo(main)
        if (ok) syncDir() // sudah terpromosi: fsync gagal bukan alasan bilang promosi gagal
        return ok
    }

    /**
     * True = rename utama terbukti awet (fsync folder berhasil). False = berkas sudah berganti
     * tapi keawetannya belum terbukti; itu dilaporkan, bukan dilempar sebagai gagal simpan,
     * karena datanya sudah berubah dan user tidak boleh mengira simpanannya hilang.
     */
    @Throws(IOException::class)
    open fun write(bytes: ByteArray): Boolean {
        if (!dir.isDirectory && !dir.mkdirs()) throw IOException("folder vault tidak bisa dibuat")
        var shifted = false
        try {
            FileOutputStream(tmp).use {
                it.write(bytes)
                it.flush()
                it.fd.sync()
            }
            if (main.exists()) {
                bak.delete()
                if (!main.renameTo(bak)) throw IOException("gagal menyimpan salinan vault sebelumnya")
                shifted = true
            }
            if (!renameTmpToMain()) {
                // v0.36.636: `.tmp` kini satu-satunya salinan keadaan baru. Kembalikan utama
                // lama dari `.bak` dulu; hanya kalau itu berhasil `.tmp` boleh dibuang.
                // Rollback ikut gagal = `.tmp` dipertahankan sebagai salinan keadaan baru untuk
                // pemulihan manual, BUKAN untuk dipromosikan unlock berikut: simpan ini
                // dilaporkan gagal dan penanda cerminnya dikembalikan pemanggil, jadi unlock
                // berikut tetap membuka keadaan lama dan simpan berikut menimpa `.tmp` ini.
                if (shifted && renameBakToMain()) {
                    syncDir()
                    tmp.delete()
                } else if (!shifted) tmp.delete()
                throw IOException("gagal menyimpan vault")
            }
            return syncDir()
        } catch (e: IOException) {
            // Sesudah utama tergeser `.tmp` bisa jadi salinan baru satu-satunya: jangan hapus.
            if (!shifted) tmp.delete()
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
            FileOutputStream(mirrorTmp).use {
                it.write(bytes)
                it.flush()
                it.fd.sync()
            }
            if (!mirrorTmp.renameTo(bak)) throw IOException("gagal mencerminkan vault ke cadangan")
            if (!syncDir()) throw IOException("fsync folder vault gagal")
        } catch (e: IOException) {
            mirrorTmp.delete()
            throw e
        }
    }

    /** Rename `.tmp` jadi utama; `open` supaya tes bisa mensimulasikan rename gagal sesudah geser. */
    open fun renameTmpToMain(): Boolean = tmp.renameTo(main)

    /** Rollback utama lama dari `.bak`; `open` supaya tes bisa mensimulasikan rollback ikut gagal. */
    open fun renameBakToMain(): Boolean = bak.renameTo(main)

    /** Pulihkan berkas utama dari cadangan terpercaya tanpa menyentuh `.bak` itu sendiri. */
    @Throws(IOException::class)
    open fun writeMainOnly(bytes: ByteArray) {
        if (!dir.isDirectory && !dir.mkdirs()) throw IOException("folder vault tidak bisa dibuat")
        try {
            FileOutputStream(restoreTmp).use {
                it.write(bytes)
                it.flush()
                it.fd.sync()
            }
            if (!restoreTmp.renameTo(main)) throw IOException("gagal memulihkan vault")
            if (!syncDir()) throw IOException("fsync folder vault gagal")
        } catch (e: IOException) {
            restoreTmp.delete()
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
            if (!syncDir()) throw IOException("fsync folder vault gagal")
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

    /** Hapus semua berkas vault (utama, cadangan, sisa sementara, salinan rusak). Dipakai reset/tes. */
    fun deleteAll() {
        main.delete()
        bak.delete()
        tmp.delete()
        restoreTmp.delete()
        mirrorTmp.delete()
        pending.delete()
        dir.listFiles()?.filter { it.name.startsWith("$name.dvlt.rusak") }?.forEach { it.delete() }
        syncDir()
    }

    /**
     * v0.36.628: fsync direktori sesudah rename/hapus, supaya entri nama berkas ikut awet saat listrik mati
     * (fsync berkas `.tmp` saja tidak menjamin rename-nya tersimpan).
     * v0.36.696: kegagalannya dilaporkan ke pemanggil kritis, tidak ditelan; mati listrik sesudah
     * rename/hapus yang dilaporkan sukses bisa menghidupkan lagi entri terhapus atau sandi lama.
     * `java.nio.file` baru ada Android 8; di bawahnya ini keputusan sadar best-effort (dianggap
     * berhasil), bukan kegagalan senyap. Pemanggil sisi-aman (hapus penanda, reset) boleh
     * mengabaikan hasilnya: penanda yang hidup lagi hanya membuat `.bak` tidak dipercaya.
     * `open` supaya tes bisa mensimulasikan fsync gagal.
     */
    open fun syncDir(): Boolean = try {
        FileChannel.open(dir.toPath(), StandardOpenOption.READ).use { it.force(true) }
        true
    } catch (_: LinkageError) {
        true // Android < 8: API java.nio.file memang tidak ada, best-effort sadar
    } catch (_: Exception) {
        false // fsync benar-benar gagal
    }

    companion object {
        fun hashOf(bytes: ByteArray): String =
            MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
    }

    private fun readResult(f: File): ReadResult {
        if (!f.exists()) return ReadResult.Missing
        if (!f.isFile || f.length() > VaultFile.MAX_FILE_BYTES) return ReadResult.Unreadable
        return try {
            FileInputStream(f).use { input ->
                val out = java.io.ByteArrayOutputStream()
                val buf = ByteArray(8192)
                var total = 0
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    total += n
                    if (total > VaultFile.MAX_FILE_BYTES) return ReadResult.Unreadable
                    out.write(buf, 0, n)
                }
                ReadResult.Ok(out.toByteArray())
            }
        } catch (e: IOException) {
            ReadResult.Unreadable
        }
    }
}
