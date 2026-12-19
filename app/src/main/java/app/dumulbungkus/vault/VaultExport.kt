package app.dumulbungkus.vault

import app.dumulbungkus.storage.Envelope
import java.nio.ByteBuffer
import java.security.GeneralSecurityException
import java.security.SecureRandom

/**
 * v0.36.398 (password manager, batch 4 inti): berkas ekspor/impor vault terenkripsi (versi 1). Logika murni, tanpa UI/SAF: pemilihan
 * berkas dan dialog kata sandi ekspor dipasang di batch UI. Tidak ada ekspor polos: satu-satunya bentuk keluar adalah berkas ini.
 *
 * ```
 * "DBVX" | versi(1) | kdfId(1) | iterasi(int) | garam(16) | iv(12) | panjangData(int) | data
 * ```
 * Kunci AES-256 diturunkan langsung dari kata sandi ekspor (PBKDF2, garam + IV acak baru tiap ekspor); isi = [VaultCodec] satu blob
 * AES-GCM, jadi jumlah entri dan nama situs tidak bocor. Header (sampai IV) ikut jadi AAD: satu byte header diubah = gagal dibuka.
 * Sengaja biner "DBVX" (bukan JSON seperti `Backup`): murni JVM tanpa org.json/Base64 Android, dan penanda berbeda dari berkas vault
 * internal ("DBVT") maupun cadangan pengaturan (JSON, `{`) membuat ketiganya saling menolak dengan pesan yang jelas.
 *
 * Kata sandi ekspor berdiri sendiri (boleh sama dengan kata sandi utama, itu pilihan user), minimal [MIN_PASSWORD] karakter. Batas
 * parameter KDF dicek di [parse] SEBELUM PBKDF2 jalan, jadi berkas jahat tidak bisa menggantung app atau menurunkan kekuatan diam-diam.
 * Karena kunci langsung dari kata sandi, GCM tidak bisa membedakan kata sandi salah dari isi/header diubah: keduanya [OpenResult.WrongPasswordOrChanged].
 */
object VaultExport {
    const val VERSION = 1
    const val MIN_ITERATIONS = VaultFile.MIN_ITERATIONS
    const val MAX_ITERATIONS = VaultFile.MAX_ITERATIONS
    const val MAX_FILE_BYTES = VaultFile.MAX_FILE_BYTES
    const val MIN_PASSWORD = MasterPolicy.MIN_LENGTH

    private const val KDF_ID_SHA256 = 1
    private const val KDF_ID_SHA1 = 2
    private const val SALT_BYTES = 16
    private const val TAG_BYTES = 16
    private val MAGIC = byteArrayOf(0x44, 0x42, 0x56, 0x58) // "DBVX"
    private val MAGIC_VAULT = byteArrayOf(0x44, 0x42, 0x56, 0x54) // "DBVT" (berkas vault internal)

    // offset: magic 0, versi 4, kdf 5, iterasi 6, garam 10, iv 26, panjang 38, data 42
    private const val OFF_KDF = 5
    private const val OFF_ITER = 6
    private const val OFF_SALT = 10
    private const val OFF_IV = 26
    private const val OFF_DATA_LEN = 38
    private const val OFF_DATA = 42

    class Header(val kdf: String, val iterations: Int, val salt: ByteArray, val iv: ByteArray)

    class Parsed(val header: Header, val data: ByteArray)

    sealed class OpenResult {
        class Ok(val entries: List<VaultEntry>) : OpenResult()
        object WrongPasswordOrChanged : OpenResult()
        class Malformed(val reason: String) : OpenResult()
        object Unsupported : OpenResult()
    }

    /** Alasan kata sandi ekspor ditolak, atau null kalau memenuhi syarat (sama ketatnya dengan kata sandi utama). */
    fun passwordProblem(password: CharArray): String? =
        if (password.size < MIN_PASSWORD) "Kata sandi ekspor minimal $MIN_PASSWORD karakter" else null

    private fun kdfId(kdf: String): Int = when (kdf) {
        Envelope.KDF_SHA256 -> KDF_ID_SHA256
        Envelope.KDF_SHA1 -> KDF_ID_SHA1
        else -> throw IllegalArgumentException("algoritma tidak dikenal")
    }

    /** Byte header (magic sampai IV, 38 byte); juga AAD isi. */
    fun headerBytes(h: Header): ByteArray {
        val b = ByteBuffer.allocate(OFF_DATA_LEN)
        b.put(MAGIC)
        b.put(VERSION.toByte())
        b.put(kdfId(h.kdf).toByte())
        b.putInt(h.iterations)
        b.put(h.salt)
        b.put(h.iv)
        return b.array()
    }

    /**
     * Segel [entries] jadi berkas ekspor. BLOKIR (PBKDF2): thread IO. Melempar [IllegalArgumentException] untuk kata sandi pendek /
     * iterasi tidak wajar / terlalu banyak entri, [VaultFormatException] kalau hasilnya melebihi [MAX_FILE_BYTES] (tidak akan bisa
     * diimpor lagi), [GeneralSecurityException] kalau perangkat tidak mendukung [kdf].
     */
    fun seal(entries: List<VaultEntry>, password: CharArray, kdf: String, iterations: Int, rnd: SecureRandom): ByteArray {
        require(passwordProblem(password) == null) { "kata sandi ekspor terlalu pendek" }
        require(iterations in MIN_ITERATIONS..MAX_ITERATIONS) { "iterasi tidak wajar" }
        val salt = ByteArray(SALT_BYTES).also { rnd.nextBytes(it) }
        val iv = ByteArray(Envelope.IV_BYTES).also { rnd.nextBytes(it) }
        val aad = headerBytes(Header(kdf, iterations, salt, iv))
        val plain = VaultCodec.encode(entries)
        try {
            if (OFF_DATA.toLong() + plain.size + TAG_BYTES > MAX_FILE_BYTES) throw VaultFormatException("ekspor terlalu besar")
            val key = Envelope.deriveKey(password, salt, kdf, iterations)
            try {
                val data = Envelope.seal(key, iv, plain, aad)
                val out = ByteBuffer.allocate(OFF_DATA + data.size)
                out.put(aad)
                out.putInt(data.size)
                out.put(data)
                return out.array()
            } finally {
                key.fill(0)
            }
        } finally {
            plain.fill(0)
        }
    }

    /** Baca struktur saja (tanpa kripto, tanpa PBKDF2): murah, aman dipanggil UI untuk memvalidasi berkas sebelum minta kata sandi. */
    fun parse(raw: ByteArray): Parsed {
        if (raw.isNotEmpty() && raw[0] == '{'.code.toByte()) throw VaultFormatException("ini berkas cadangan pengaturan, bukan ekspor vault")
        if (raw.size >= MAGIC_VAULT.size && raw.copyOfRange(0, MAGIC_VAULT.size).contentEquals(MAGIC_VAULT)) {
            throw VaultFormatException("ini berkas vault internal, bukan ekspor vault")
        }
        if (raw.size < OFF_DATA + TAG_BYTES) throw VaultFormatException("berkas ekspor terlalu pendek")
        if (raw.size > MAX_FILE_BYTES) throw VaultFormatException("berkas ekspor terlalu besar")
        if (!raw.copyOfRange(0, MAGIC.size).contentEquals(MAGIC)) throw VaultFormatException("bukan berkas ekspor vault")
        if (raw[MAGIC.size].toInt() != VERSION) throw VaultFormatException("versi berkas ekspor tidak dikenal")
        val kdf = when (raw[OFF_KDF].toInt()) {
            KDF_ID_SHA256 -> Envelope.KDF_SHA256
            KDF_ID_SHA1 -> Envelope.KDF_SHA1
            else -> throw VaultFormatException("algoritma tidak dikenal")
        }
        val buf = ByteBuffer.wrap(raw)
        val iter = buf.getInt(OFF_ITER)
        if (iter < MIN_ITERATIONS || iter > MAX_ITERATIONS) throw VaultFormatException("parameter enkripsi tidak wajar")
        if (buf.getInt(OFF_DATA_LEN) != raw.size - OFF_DATA) throw VaultFormatException("panjang data tidak cocok")
        val h = Header(kdf, iter, raw.copyOfRange(OFF_SALT, OFF_IV), raw.copyOfRange(OFF_IV, OFF_DATA_LEN))
        return Parsed(h, raw.copyOfRange(OFF_DATA, raw.size))
    }

    /** Buka [raw] dengan [password]. BLOKIR (PBKDF2): thread IO. Tidak mengubah apa pun; entri hasilnya sudah divalidasi [VaultCodec]. */
    fun open(raw: ByteArray, password: CharArray): OpenResult {
        val p = try {
            parse(raw)
        } catch (e: VaultFormatException) {
            return OpenResult.Malformed(e.message ?: "berkas ekspor rusak")
        }
        if (password.isEmpty()) return OpenResult.WrongPasswordOrChanged
        val h = p.header
        val key = try {
            Envelope.deriveKey(password, h.salt, h.kdf, h.iterations)
        } catch (e: GeneralSecurityException) {
            return OpenResult.Unsupported
        }
        val plain = try {
            Envelope.open(key, h.iv, p.data, headerBytes(h))
        } finally {
            key.fill(0)
        } ?: return OpenResult.WrongPasswordOrChanged
        try {
            return OpenResult.Ok(VaultCodec.decode(plain))
        } catch (e: VaultFormatException) {
            return OpenResult.Malformed(e.message ?: "isi ekspor rusak")
        } finally {
            plain.fill(0)
        }
    }
}
