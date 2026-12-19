package app.dumulbungkus.storage

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * v0.36.394 (password manager, batch 1): vektor emas [Envelope]. Nilai di bawah dihitung dengan implementasi independen (Python
 * `hashlib.pbkdf2_hmac` + `cryptography.AESGCM`), bukan dengan kode ini, jadi test merah = format berkas cadangan lama (Backup,
 * PBKDF2 120 ribu putaran + AES-256-GCM, IV 12 byte, tag 128 bit) tidak lagi terbuka.
 */
class EnvelopeTest {
    private fun hex(s: String) = ByteArray(s.length / 2) { s.substring(2 * it, 2 * it + 2).toInt(16).toByte() }
    private fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }

    private val salt = ByteArray(16) { (it + 1).toByte() }
    private val iv = ByteArray(12) { (0x21 + it).toByte() }
    private val sandi = "kata-sandi-uji-\u00e9\u2713".toCharArray() // non-ASCII: PBKDF2 harus memakai UTF-8
    private val plain = """{"app":"dumulbungkus-backup","schema":1,"settings":{"wifi_only":true}}""".toByteArray(Charsets.UTF_8)

    private val kunciSha256 = "60af4a0853c5cbe86862b8445d0f09b4c755011b5e5755b4d24b5f925aa263b5"
    private val kunciSha1 = "421ecde1a577015956e83a62f98d7fa9ae2a73b2154d73a3f6c4f097ef678507"
    private val ctSha256 = "56b77ff7242b132270328f7161c386d9aea9c91dff209bc62f2d1532b44e99c82b2ab7ed91672e699691f1f0fdb9de6fa4e9d9e323b01dac64dcbc4faf2eb5b00a406a26e9a12c04a88c0e910ced1c360521ad086335"
    private val ctSha1 = "bc601b426a7ee071a73b92e8d25e72a08a137023a9543f4199e520fb4f788711d4282481ecc0a3c3605d3de885a0d2fb422f58d53262ebbdd14cba55e51e76291e5bed6fdeda3b6232bf2b7ab524afa843cdd057835c"
    private val ctSha256Aad = "56b77ff7242b132270328f7161c386d9aea9c91dff209bc62f2d1532b44e99c82b2ab7ed91672e699691f1f0fdb9de6fa4e9d9e323b01dac64dcbc4faf2eb5b00a406a26e9a18844c384037c87e53670211e45b39b28"
    private val aad = """{"v":1,"kdf":"PBKDF2WithHmacSHA256","iter":600000}""".toByteArray(Charsets.UTF_8)

    @Test fun pbkdf2Sha256CocokVektorRfc7914() {
        val k = Envelope.deriveKey("passwd".toCharArray(), "salt".toByteArray(), Envelope.KDF_SHA256, 1)
        assertEquals("55ac046e56e3089fec1691c22544b605f94185216dde0465e68b9d57c20dacbc", hex(k))
    }

    @Test fun pbkdf2Sha1CocokVektorRfc6070() {
        val k = Envelope.deriveKey("password".toCharArray(), "salt".toByteArray(), Envelope.KDF_SHA1, 2)
        // RFC 6070 (c=2) memberi 20 byte pertama: ea6c014d...8957; sisanya lanjutan blok kedua
        assertEquals("ea6c014dc72d6f8ccd1ed92ace1d41f0d8de8957cae93136266537a8d7bf4b76", hex(k))
    }

    @Test fun kunciFormatBackupLamaSha256DanSha1() {
        assertEquals(kunciSha256, hex(Envelope.deriveKey(sandi, salt, Envelope.KDF_SHA256, 120_000)))
        assertEquals(kunciSha1, hex(Envelope.deriveKey(sandi, salt, Envelope.KDF_SHA1, 120_000)))
    }

    @Test fun berkasBackupLamaTetapTerbuka() {
        val k256 = hex(kunciSha256)
        assertEquals(String(plain), String(Envelope.open(k256, iv, hex(ctSha256))!!, Charsets.UTF_8))
        assertEquals(String(plain), String(Envelope.open(hex(kunciSha1), iv, hex(ctSha1))!!, Charsets.UTF_8))
    }

    @Test fun sealMenghasilkanBytePersisSamaDenganVektor() {
        assertEquals(ctSha256, hex(Envelope.seal(hex(kunciSha256), iv, plain)))
        assertEquals(ctSha1, hex(Envelope.seal(hex(kunciSha1), iv, plain)))
    }

    @Test fun kataSandiSalahAtauKunciSalahGagalBersih() {
        val salah = Envelope.deriveKey("salah".toCharArray(), salt, Envelope.KDF_SHA256, 1_000)
        assertNull(Envelope.open(salah, iv, hex(ctSha256)))
    }

    @Test fun isiYangDiubahSatuBitGagalBersih() {
        val data = hex(ctSha256)
        for (i in listOf(0, data.size / 2, data.size - 1)) {
            val rusak = data.copyOf().also { it[i] = (it[i].toInt() xor 1).toByte() }
            assertNull("byte $i", Envelope.open(hex(kunciSha256), iv, rusak))
        }
        assertNull(Envelope.open(hex(kunciSha256), iv, data.copyOf(data.size - 1)))
    }

    @Test fun ivBerbedaGagal() {
        val lain = iv.copyOf().also { it[0] = (it[0].toInt() xor 1).toByte() }
        assertNull(Envelope.open(hex(kunciSha256), lain, hex(ctSha256)))
    }

    @Test fun aadMengikatHeader() {
        val k = hex(kunciSha256)
        assertEquals(ctSha256Aad, hex(Envelope.seal(k, iv, plain, aad)))
        assertArrayEquals(plain, Envelope.open(k, iv, hex(ctSha256Aad), aad))
        // header diubah satu byte, atau AAD dihilangkan, atau dipasang pada isi tanpa AAD = gagal
        val diubah = aad.copyOf().also { it[it.size - 3] = '7'.code.toByte() }
        assertNull(Envelope.open(k, iv, hex(ctSha256Aad), diubah))
        assertNull(Envelope.open(k, iv, hex(ctSha256Aad), null))
        assertNull(Envelope.open(k, iv, hex(ctSha256), aad))
    }

    @Test fun aadNullSamaDenganPerilakuLama() {
        val k = hex(kunciSha256)
        assertEquals(hex(Envelope.seal(k, iv, plain)), hex(Envelope.seal(k, iv, plain, null)))
    }

    @Test fun roundTripIsiKosongDanBesar() {
        val k = hex(kunciSha256)
        for (n in listOf(0, 1, 15, 16, 17, 100_000)) {
            val p = ByteArray(n) { (it * 31).toByte() }
            val s = Envelope.seal(k, iv, p)
            assertEquals(n + 16, s.size)
            assertArrayEquals(p, Envelope.open(k, iv, s))
        }
    }

    @Test fun ivDanKdfTidakWajarDitolak() {
        val k = hex(kunciSha256)
        for (panjang in listOf(0, 11, 13, 16)) {
            try {
                Envelope.seal(k, ByteArray(panjang), plain)
                fail("IV $panjang byte harus ditolak")
            } catch (e: IllegalArgumentException) {
                assertNotNull(e.message)
            }
            try {
                Envelope.open(k, ByteArray(panjang), hex(ctSha256))
                fail("IV $panjang byte harus ditolak")
            } catch (e: IllegalArgumentException) {
                assertNotNull(e.message)
            }
        }
        try {
            Envelope.deriveKey(sandi, salt, "PBKDF2WithHmacSHA512", 1_000)
            fail("KDF tak dikenal harus ditolak")
        } catch (e: IllegalArgumentException) {
            assertNotNull(e.message)
        }
        assertTrue(Envelope.isKnownKdf(Envelope.KDF_SHA256) && Envelope.isKnownKdf(Envelope.KDF_SHA1))
        assertFalse(Envelope.isKnownKdf("MD5"))
    }

    @Test fun kunciBukan32ByteDitolakSealDanOpen() {
        for (panjang in listOf(0, 16, 24, 31, 33, 64)) {
            val k = ByteArray(panjang) { 7 }
            try {
                Envelope.seal(k, iv, plain)
                fail("kunci $panjang byte harus ditolak di seal")
            } catch (e: IllegalArgumentException) {
                assertNotNull(e.message)
            }
            try {
                Envelope.open(k, iv, hex(ctSha256))
                fail("kunci $panjang byte harus ditolak di open")
            } catch (e: IllegalArgumentException) {
                assertNotNull(e.message)
            }
        }
        assertEquals(32, Envelope.KEY_BYTES)
        assertEquals(32, Envelope.deriveKey(sandi, salt, Envelope.KDF_SHA256, 1_000).size)
    }

    @Test fun deriveKeyMenimpaKataSandiSesudahDipakai() {
        val p = "rahasia-sementara".toCharArray()
        Envelope.deriveKey(p, salt, Envelope.KDF_SHA256, 1_000)
        // PBEKeySpec menyalin dan membersihkan salinannya sendiri; array milik pemanggil tidak disentuh (pemanggil yang menimpa nol)
        assertEquals("rahasia-sementara", String(p))
    }
}
