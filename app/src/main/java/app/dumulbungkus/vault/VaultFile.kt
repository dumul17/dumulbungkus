package app.dumulbungkus.vault

import app.dumulbungkus.storage.Envelope
import java.nio.ByteBuffer
import java.security.GeneralSecurityException
import java.security.SecureRandom

/**
 * v0.36.395 (password manager, batch 2): wadah berkas vault di disk (format biner, versi 1).
 *
 * ```
 * "DBVT" | versi(1) | kdfId(1) | iterasi(int) | garam(16) | wrapIv(12) | kunciVaultTerbungkus(48) | dataIv(12) | panjangData(int) | data
 * ```
 * Kunci vault acak 256 bit membungkus SELURUH isi (satu blob, jadi nama situs, username, dan jumlah entri tidak bocor). Kata sandi
 * utama tidak mengenkripsi isi langsung: ia menurunkan KEK (PBKDF2) yang hanya membungkus kunci vault, jadi ganti kata sandi =
 * bungkus ulang kunci, tanpa menurunkan ulang kunci isi. Header ikut sebagai AAD: pembungkus kunci mengikat byte dari "DBVT"
 * sampai wrapIv, isi mengikat seluruh header sampai dataIv (termasuk kunci terbungkus). Header yang diubah satu byte = gagal
 * dibuka. [Envelope] memegang primitif AES-256-GCM dan PBKDF2.
 */
object VaultFile {
    const val VERSION = 1
    const val MIN_ITERATIONS = 100_000
    const val MAX_ITERATIONS = 2_000_000
    const val ITERATIONS_SHA256 = 600_000
    const val ITERATIONS_SHA1 = 1_300_000
    const val MAX_FILE_BYTES = 8 * 1024 * 1024

    private const val KDF_ID_SHA256 = 1
    private const val KDF_ID_SHA1 = 2
    private const val SALT_BYTES = 16
    private const val KEY_BYTES = 32
    private const val TAG_BYTES = 16
    private const val WRAPPED_BYTES = KEY_BYTES + TAG_BYTES
    private val MAGIC = byteArrayOf(0x44, 0x42, 0x56, 0x54) // "DBVT"

    // offset: magic 0, versi 4, kdf 5, iterasi 6, garam 10, wrapIv 26, terbungkus 38, dataIv 86, panjang 98, data 102
    private const val OFF_KDF = 5
    private const val OFF_ITER = 6
    private const val OFF_SALT = 10
    private const val OFF_WRAP_IV = 26
    private const val OFF_WRAPPED = 38
    private const val OFF_DATA_IV = 86
    private const val OFF_DATA_LEN = 98
    private const val OFF_DATA = 102

    class Header(
        val kdf: String,
        val iterations: Int,
        val salt: ByteArray,
        val wrapIv: ByteArray,
        val wrapped: ByteArray,
        val dataIv: ByteArray,
    )

    class Parsed(val header: Header, val data: ByteArray)

    /** Berkas utuh siap ditulis + header-nya (untuk save berikutnya). */
    class Sealed(val file: ByteArray, val header: Header)

    sealed class OpenResult {
        class Ok(val header: Header, val vaultKey: ByteArray, val plain: ByteArray) : OpenResult()
        object WrongPassword : OpenResult()
        object Corrupt : OpenResult()
        class Malformed(val reason: String) : OpenResult()
        object Unsupported : OpenResult()
    }

    fun defaultIterations(kdf: String): Int = if (kdf == Envelope.KDF_SHA1) ITERATIONS_SHA1 else ITERATIONS_SHA256

    fun newVaultKey(rnd: SecureRandom): ByteArray = ByteArray(KEY_BYTES).also { rnd.nextBytes(it) }

    private fun kdfId(kdf: String): Int = when (kdf) {
        Envelope.KDF_SHA256 -> KDF_ID_SHA256
        Envelope.KDF_SHA1 -> KDF_ID_SHA1
        else -> throw IllegalArgumentException("algoritma tidak dikenal")
    }

    /**
     * Byte identitas pembungkus kunci (kdf, iterasi, garam, wrapIv, kunci terbungkus) dari
     * berkas mentah, atau null bila berkas terlalu pendek memuat pembungkus utuh. Buat
     * membedakan salinan pembungkus lama dari pembungkus sesi sekarang tanpa membuka isinya:
     * garam berbeda adalah kasus nyatanya, byte lain ikut supaya garam sama yang kebetulan
     * atau disengaja tidak menyamarkan pembungkus lain.
     */
    fun wrapperBytes(raw: ByteArray): ByteArray? =
        if (raw.size < OFF_DATA_IV) null else raw.copyOfRange(OFF_KDF, OFF_DATA_IV)

    fun wrapperBytes(h: Header): ByteArray = headerBytes(h).copyOfRange(OFF_KDF, OFF_DATA_IV)

    fun headerBytes(h: Header): ByteArray {
        val b = ByteBuffer.allocate(OFF_DATA_LEN)
        b.put(MAGIC)
        b.put(VERSION.toByte())
        b.put(kdfId(h.kdf).toByte())
        b.putInt(h.iterations)
        b.put(h.salt)
        b.put(h.wrapIv)
        b.put(h.wrapped)
        b.put(h.dataIv)
        return b.array()
    }

    private fun wrapAad(h: Header): ByteArray = headerBytes(h).copyOfRange(0, OFF_WRAPPED)

    private fun assemble(h: Header, data: ByteArray): ByteArray {
        val hb = headerBytes(h)
        val out = ByteBuffer.allocate(hb.size + 4 + data.size)
        out.put(hb)
        out.putInt(data.size)
        out.put(data)
        return out.array()
    }

    private fun randomBytes(rnd: SecureRandom, n: Int): ByteArray = ByteArray(n).also { rnd.nextBytes(it) }

    /**
     * Bungkus [vaultKey] dengan kata sandi [master] (garam dan IV baru) dan segel [plain] dengan IV data baru. Dipakai untuk membuat
     * vault (kunci baru) dan ganti kata sandi (kunci sama). BLOKIR (PBKDF2): thread IO. Bisa melempar [GeneralSecurityException].
     */
    fun wrap(vaultKey: ByteArray, master: CharArray, kdf: String, iterations: Int, plain: ByteArray, rnd: SecureRandom): Sealed {
        require(iterations in MIN_ITERATIONS..MAX_ITERATIONS) { "iterasi tidak wajar" }
        checkPlainSize(plain)
        val salt = randomBytes(rnd, SALT_BYTES)
        val wrapIv = randomBytes(rnd, Envelope.IV_BYTES)
        val dataIv = randomBytes(rnd, Envelope.IV_BYTES)
        val kek = Envelope.deriveKey(master, salt, kdf, iterations)
        try {
            val draft = Header(kdf, iterations, salt, wrapIv, ByteArray(WRAPPED_BYTES), dataIv)
            val wrapped = Envelope.seal(kek, wrapIv, vaultKey, wrapAad(draft))
            val h = Header(kdf, iterations, salt, wrapIv, wrapped, dataIv)
            return Sealed(assemble(h, Envelope.seal(vaultKey, dataIv, plain, headerBytes(h))), h)
        } finally {
            kek.fill(0)
        }
    }

    /**
     * v0.36.691: batas tulis = batas baca. Berkas hasil segel yang melewati [MAX_FILE_BYTES] akan ditolak
     * pembaca sendiri, jadi menolaknya di sini (satu pintu buat wrap dan reseal) mencegah simpan yang
     * dilaporkan sukses tapi tidak bisa dibuka lagi. Persis di batas masih boleh.
     */
    private fun checkPlainSize(plain: ByteArray) {
        if (OFF_DATA.toLong() + TAG_BYTES + plain.size > MAX_FILE_BYTES) {
            throw VaultFormatException("isi vault terlalu besar")
        }
    }

    /** Segel ulang [plain] dengan kunci yang sudah terbuka dan header lama, IV data selalu baru. Tanpa PBKDF2 (murah). */
    fun reseal(h: Header, vaultKey: ByteArray, plain: ByteArray, rnd: SecureRandom): Sealed {
        checkPlainSize(plain)
        val nh = Header(h.kdf, h.iterations, h.salt, h.wrapIv, h.wrapped, randomBytes(rnd, Envelope.IV_BYTES))
        return Sealed(assemble(nh, Envelope.seal(vaultKey, nh.dataIv, plain, headerBytes(nh))), nh)
    }

    /** Baca struktur saja (tanpa kripto); melempar [VaultFormatException]. Batas iterasi dicek di sini. */
    fun parse(raw: ByteArray): Parsed {
        if (raw.size < OFF_DATA + TAG_BYTES) throw VaultFormatException("berkas vault terlalu pendek")
        if (raw.size > MAX_FILE_BYTES) throw VaultFormatException("berkas vault terlalu besar")
        if (!raw.copyOfRange(0, MAGIC.size).contentEquals(MAGIC)) throw VaultFormatException("bukan berkas vault")
        if (raw[MAGIC.size].toInt() != VERSION) throw VaultFormatException("versi berkas vault tidak dikenal")
        val kdf = when (raw[OFF_KDF].toInt()) {
            KDF_ID_SHA256 -> Envelope.KDF_SHA256
            KDF_ID_SHA1 -> Envelope.KDF_SHA1
            else -> throw VaultFormatException("algoritma tidak dikenal")
        }
        val buf = ByteBuffer.wrap(raw)
        val iter = buf.getInt(OFF_ITER)
        if (iter < MIN_ITERATIONS || iter > MAX_ITERATIONS) throw VaultFormatException("parameter enkripsi tidak wajar")
        val dataLen = buf.getInt(OFF_DATA_LEN)
        if (dataLen != raw.size - OFF_DATA) throw VaultFormatException("panjang data tidak cocok")
        val h = Header(
            kdf,
            iter,
            raw.copyOfRange(OFF_SALT, OFF_WRAP_IV),
            raw.copyOfRange(OFF_WRAP_IV, OFF_WRAPPED),
            raw.copyOfRange(OFF_WRAPPED, OFF_DATA_IV),
            raw.copyOfRange(OFF_DATA_IV, OFF_DATA_LEN),
        )
        return Parsed(h, raw.copyOfRange(OFF_DATA, raw.size))
    }

    /** Buka [raw] dengan [master]. BLOKIR (PBKDF2): thread IO. Pemanggil menimpa nol `vaultKey` dan `plain` sesudah dipakai. */
    fun open(raw: ByteArray, master: CharArray): OpenResult {
        val p = try {
            parse(raw)
        } catch (e: VaultFormatException) {
            return OpenResult.Malformed(e.message ?: "berkas vault rusak")
        }
        val h = p.header
        val kek = try {
            Envelope.deriveKey(master, h.salt, h.kdf, h.iterations)
        } catch (e: GeneralSecurityException) {
            return OpenResult.Unsupported
        }
        try {
            val key = Envelope.open(kek, h.wrapIv, h.wrapped, wrapAad(h)) ?: return OpenResult.WrongPassword
            val plain = Envelope.open(key, h.dataIv, p.data, headerBytes(h))
            if (plain == null) {
                key.fill(0)
                return OpenResult.Corrupt
            }
            return OpenResult.Ok(h, key, plain)
        } finally {
            kek.fill(0)
        }
    }

    /** Apakah [master] membuka pembungkus kunci pada [h]; null kalau algoritmanya tidak didukung perangkat. BLOKIR (PBKDF2). */
    fun checkMaster(h: Header, master: CharArray): Boolean? {
        val kek = try {
            Envelope.deriveKey(master, h.salt, h.kdf, h.iterations)
        } catch (e: GeneralSecurityException) {
            return null
        }
        try {
            val key = Envelope.open(kek, h.wrapIv, h.wrapped, wrapAad(h))
            key?.fill(0)
            return key != null
        } finally {
            kek.fill(0)
        }
    }
}
