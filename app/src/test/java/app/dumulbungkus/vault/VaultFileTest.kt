package app.dumulbungkus.vault

import app.dumulbungkus.storage.Envelope
import java.nio.ByteBuffer
import java.security.SecureRandom
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** v0.36.395 (password manager, batch 2): wadah berkas vault ([VaultFile]): round-trip, kata sandi salah, header/isi diubah, batas parameter KDF, bungkus ulang. */
class VaultFileTest {
    private val rnd = SecureRandom()
    private val iter = VaultFile.MIN_ITERATIONS // tercepat yang masih lolos batas buka
    private val master = "kata-sandi-utama-uji".toCharArray()
    private val plain = "isi vault rahasia".toByteArray()

    private fun bikin(kdf: String = Envelope.KDF_SHA256, key: ByteArray = VaultFile.newVaultKey(rnd)) =
        VaultFile.wrap(key, master, kdf, iter, plain, rnd)

    private fun ok(r: VaultFile.OpenResult) = r as VaultFile.OpenResult.Ok

    @Test fun roundTripSha256() {
        val key = VaultFile.newVaultKey(rnd)
        val s = bikin(key = key)
        val r = ok(VaultFile.open(s.file, master))
        assertArrayEquals(plain, r.plain)
        assertArrayEquals(key, r.vaultKey)
        assertEquals(Envelope.KDF_SHA256, r.header.kdf)
        assertEquals(iter, r.header.iterations)
    }

    @Test fun roundTripSha1() {
        val s = bikin(kdf = Envelope.KDF_SHA1)
        val r = ok(VaultFile.open(s.file, master))
        assertArrayEquals(plain, r.plain)
        assertEquals(Envelope.KDF_SHA1, r.header.kdf)
    }

    @Test fun kataSandiSalahGagalBersih() {
        val s = bikin()
        assertTrue(VaultFile.open(s.file, "salah-salah-salah".toCharArray()) is VaultFile.OpenResult.WrongPassword)
        assertTrue(VaultFile.open(s.file, CharArray(0)) is VaultFile.OpenResult.WrongPassword)
    }

    @Test fun berkasTidakMemuatIsiPolos() {
        val s = bikin()
        assertFalse(String(s.file, Charsets.ISO_8859_1).contains("isi vault rahasia"))
    }

    @Test fun setiapPembuatanMemakaiGarisDanIvBaru() {
        val key = VaultFile.newVaultKey(rnd)
        val a = bikin(key = key)
        val b = bikin(key = key)
        assertFalse(a.header.salt.contentEquals(b.header.salt))
        assertFalse(a.header.wrapIv.contentEquals(b.header.wrapIv))
        assertFalse(a.header.dataIv.contentEquals(b.header.dataIv))
        assertFalse(a.file.contentEquals(b.file))
    }

    @Test fun headerDanIsiDiubahSatuByteGagal() {
        val s = bikin()
        val f = s.file
        // satu byte di tiap bagian: kdfId, garam, wrapIv, kunci terbungkus, dataIv, isi
        for (pos in listOf(5, 12, 30, 50, 90, 102, f.size - 1)) {
            val rusak = f.copyOf().also { it[pos] = (it[pos].toInt() xor 0x01).toByte() }
            val r = VaultFile.open(rusak, master)
            assertFalse("byte $pos harus membuat gagal", r is VaultFile.OpenResult.Ok)
        }
    }

    @Test fun bagianHeaderYangMengikatKunciMembuatKataSandiSalah() {
        val f = bikin().file
        // garam (10..25), wrapIv (26..37), kunci terbungkus (38..85): pembungkus gagal = WrongPassword
        for (pos in listOf(10, 25, 26, 37, 38, 85)) {
            val rusak = f.copyOf().also { it[pos] = (it[pos].toInt() xor 0x80).toByte() }
            assertTrue("byte $pos", VaultFile.open(rusak, master) is VaultFile.OpenResult.WrongPassword)
        }
    }

    @Test fun isiDanIvDataDiubahMembuatCorrupt() {
        val f = bikin().file
        for (pos in listOf(86, 97, 102, f.size - 1)) {
            val rusak = f.copyOf().also { it[pos] = (it[pos].toInt() xor 0x80).toByte() }
            assertTrue("byte $pos", VaultFile.open(rusak, master) is VaultFile.OpenResult.Corrupt)
        }
    }

    private fun malformed(raw: ByteArray) = assertTrue(VaultFile.open(raw, master) is VaultFile.OpenResult.Malformed)

    @Test fun strukturTidakWajarMalformedTanpaMenurunkanKunci() {
        val f = bikin().file
        malformed(ByteArray(0))
        malformed(f.copyOf(50))
        malformed(f.copyOf(f.size - 1))
        malformed(f + byteArrayOf(0))
        malformed(f.copyOf().also { it[0] = 'X'.code.toByte() })
        malformed(f.copyOf().also { it[4] = 2 }) // versi
        malformed(f.copyOf().also { it[5] = 9 }) // algoritma
    }

    @Test fun batasIterasiDitolakDiAmbangPersis() {
        val f = bikin().file
        fun denganIter(n: Int) = f.copyOf().also { ByteBuffer.wrap(it).putInt(6, n) }
        malformed(denganIter(VaultFile.MIN_ITERATIONS - 1))
        malformed(denganIter(VaultFile.MAX_ITERATIONS + 1))
        malformed(denganIter(0))
        malformed(denganIter(-1))
        malformed(denganIter(Int.MAX_VALUE))
        // di dalam batas: lolos struktur (kata sandi salah karena iterasi diubah, bukan Malformed)
        assertTrue(VaultFile.open(denganIter(VaultFile.MIN_ITERATIONS + 1), master) is VaultFile.OpenResult.WrongPassword)
    }

    @Test fun panjangDataTidakCocokMalformed() {
        val f = bikin().file
        malformed(f.copyOf().also { ByteBuffer.wrap(it).putInt(98, 5) })
        malformed(f.copyOf().also { ByteBuffer.wrap(it).putInt(98, -1) })
        malformed(f.copyOf().also { ByteBuffer.wrap(it).putInt(98, Int.MAX_VALUE) })
    }

    @Test fun berkasTerlaluBesarDitolak() {
        malformed(ByteArray(VaultFile.MAX_FILE_BYTES + 1))
    }

    @Test fun tulisPersisDiBatasBolehLewatSatuByteDitolak() {
        // berkas = header 102 byte + isi + tag GCM 16 byte; persis MAX_FILE_BYTES masih bisa dibaca lagi
        val key = VaultFile.newVaultKey(rnd)
        val a = bikin(key = key)
        val pas = ByteArray(VaultFile.MAX_FILE_BYTES - 118)
        assertEquals(VaultFile.MAX_FILE_BYTES, VaultFile.reseal(a.header, key, pas, rnd).file.size)
        assertEquals(
            VaultFile.MAX_FILE_BYTES,
            VaultFile.wrap(key, master, Envelope.KDF_SHA256, iter, pas, rnd).file.size,
        )
        val lewat = ByteArray(VaultFile.MAX_FILE_BYTES - 117)
        try {
            VaultFile.reseal(a.header, key, lewat, rnd)
            fail("reseal melewati batas baca harus ditolak sebelum ditulis")
        } catch (e: VaultFormatException) {
            // diharapkan
        }
        try {
            VaultFile.wrap(key, master, Envelope.KDF_SHA256, iter, lewat, rnd)
            fail("wrap melewati batas baca harus ditolak sebelum ditulis")
        } catch (e: VaultFormatException) {
            // diharapkan
        }
    }

    @Test fun resealMemakaiIvDataBaruDanKunciTerbungkusSama() {
        val key = VaultFile.newVaultKey(rnd)
        val a = bikin(key = key)
        val b = VaultFile.reseal(a.header, key, "isi baru".toByteArray(), rnd)
        assertArrayEquals(a.header.wrapped, b.header.wrapped)
        assertArrayEquals(a.header.salt, b.header.salt)
        assertFalse(a.header.dataIv.contentEquals(b.header.dataIv))
        assertArrayEquals("isi baru".toByteArray(), ok(VaultFile.open(b.file, master)).plain)
    }

    @Test fun bungkusUlangMemindahkanKunciVaultKeKataSandiBaru() {
        val key = VaultFile.newVaultKey(rnd)
        val lama = bikin(key = key)
        val baru = "kata-sandi-baru-1234".toCharArray()
        val s = VaultFile.wrap(key, baru, Envelope.KDF_SHA256, iter, plain, rnd)
        assertTrue(VaultFile.open(s.file, master) is VaultFile.OpenResult.WrongPassword)
        val r = ok(VaultFile.open(s.file, baru))
        assertArrayEquals(key, r.vaultKey) // kunci vault yang sama, hanya pembungkusnya yang baru
        assertFalse(lama.header.wrapped.contentEquals(s.header.wrapped))
    }

    @Test fun checkMasterBenarSalahDanTidakMengubahApaPun() {
        val s = bikin()
        assertEquals(true, VaultFile.checkMaster(s.header, master))
        assertEquals(false, VaultFile.checkMaster(s.header, "bukan-itu-sandinya".toCharArray()))
    }

    @Test fun wrapMenolakIterasiDiLuarBatas() {
        for (n in listOf(0, VaultFile.MIN_ITERATIONS - 1, VaultFile.MAX_ITERATIONS + 1)) {
            try {
                VaultFile.wrap(VaultFile.newVaultKey(rnd), master, Envelope.KDF_SHA256, n, plain, rnd)
                fail("iterasi $n harus ditolak")
            } catch (e: IllegalArgumentException) {
                assertNotEquals("", e.message.orEmpty())
            }
        }
    }

    @Test fun iterasiBawaanSesuaiPeta() {
        assertEquals(600_000, VaultFile.defaultIterations(Envelope.KDF_SHA256))
        assertEquals(1_300_000, VaultFile.defaultIterations(Envelope.KDF_SHA1))
        assertTrue(VaultFile.ITERATIONS_SHA1 <= VaultFile.MAX_ITERATIONS)
    }
}
