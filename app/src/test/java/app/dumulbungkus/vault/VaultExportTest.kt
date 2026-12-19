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

/** v0.36.398 (password manager, batch 4 inti): berkas ekspor terenkripsi ([VaultExport]): round-trip, kata sandi salah, header/isi diubah, batas KDF, saling tolak dengan Backup/vault. */
class VaultExportTest {
    private val rnd = SecureRandom()
    private val iter = VaultExport.MIN_ITERATIONS // tercepat yang masih lolos batas buka
    private val pass = "sandi-ekspor-uji-1".toCharArray()
    private val id1 = "0123456789abcdef0123456789abcdef"
    private val id2 = "fedcba9876543210fedcba9876543210"

    private val entries = listOf(
        VaultEntry(id1, "Bank", "https://bank.example", "budi", "rahasia-satu", "catatan", 1_000L, 2_000L),
        VaultEntry(id2, "Aplikasi lain \uD83D\uDE00", null, "siti", "p\"a\\ss\nword", "", 3_000L, 4_000L),
    )

    private fun seal(list: List<VaultEntry> = entries, p: CharArray = pass, kdf: String = Envelope.KDF_SHA256) =
        VaultExport.seal(list, p, kdf, iter, rnd)

    private fun ok(r: VaultExport.OpenResult) = (r as VaultExport.OpenResult.Ok).entries

    private fun malformed(r: VaultExport.OpenResult): String = (r as VaultExport.OpenResult.Malformed).reason

    @Test fun roundTripSha256() {
        assertEquals(entries, ok(VaultExport.open(seal(), pass)))
    }

    @Test fun roundTripSha1() {
        assertEquals(entries, ok(VaultExport.open(seal(kdf = Envelope.KDF_SHA1), pass)))
    }

    @Test fun eksporKosongTetapRoundTrip() {
        assertEquals(emptyList<VaultEntry>(), ok(VaultExport.open(seal(emptyList()), pass)))
    }

    @Test fun berkasTidakMemuatIsiPolos() {
        val s = String(seal(), Charsets.ISO_8859_1)
        for (needle in listOf("Bank", "bank.example", "budi", "rahasia-satu", "siti", "catatan")) assertFalse(needle, s.contains(needle))
    }

    @Test fun berkasDiawaliPenandaDbvxVersiSatu() {
        val f = seal()
        assertEquals("DBVX", String(f.copyOfRange(0, 4), Charsets.US_ASCII))
        assertEquals(1, f[4].toInt())
    }

    @Test fun kataSandiSalahGagalBersih() {
        val f = seal()
        assertTrue(VaultExport.open(f, "sandi-salah-salah".toCharArray()) is VaultExport.OpenResult.WrongPasswordOrChanged)
        assertTrue(VaultExport.open(f, CharArray(0)) is VaultExport.OpenResult.WrongPasswordOrChanged)
    }

    @Test fun setiapEksporMemakaiGarisDanIvBaru() {
        val a = VaultExport.parse(seal()).header
        val b = VaultExport.parse(seal()).header
        assertFalse(a.salt.contentEquals(b.salt))
        assertFalse(a.iv.contentEquals(b.iv))
    }

    @Test fun kataSandiEksporMinimalSepuluhKarakter() {
        assertEquals(null, VaultExport.passwordProblem("1234567890".toCharArray()))
        assertNotEquals(null, VaultExport.passwordProblem("123456789".toCharArray()))
        try {
            seal(p = "123456789".toCharArray())
            fail("seharusnya menolak kata sandi pendek")
        } catch (e: IllegalArgumentException) {
            // diharapkan
        }
    }

    @Test fun iterasiDiLuarBatasDitolakSaatMenyegel() {
        for (bad in listOf(VaultExport.MIN_ITERATIONS - 1, VaultExport.MAX_ITERATIONS + 1)) {
            try {
                VaultExport.seal(entries, pass, Envelope.KDF_SHA256, bad, rnd)
                fail("seharusnya menolak iterasi $bad")
            } catch (e: IllegalArgumentException) {
                // diharapkan
            }
        }
    }

    @Test fun iterasiTersimpanDiHeaderDanBisaDibaca() {
        val h = VaultExport.parse(seal()).header
        assertEquals(iter, h.iterations)
        assertEquals(Envelope.KDF_SHA256, h.kdf)
    }

    @Test fun iterasiDiLuarBatasDitolakSaatMembukaSebelumKdfJalan() {
        for (bad in listOf(0, VaultExport.MIN_ITERATIONS - 1, VaultExport.MAX_ITERATIONS + 1, Int.MAX_VALUE, -1)) {
            val f = seal()
            ByteBuffer.wrap(f).putInt(6, bad)
            assertEquals("parameter enkripsi tidak wajar", malformed(VaultExport.open(f, pass)))
        }
    }

    @Test fun satuByteHeaderDiubahGagalDibuka() {
        // offset 4..37 (versi, kdf, iterasi, garam, iv): tidak satu pun boleh lolos jadi Ok
        for (off in 4 until 38) {
            for (mask in listOf(0x01, 0x80)) {
                val f = seal()
                f[off] = (f[off].toInt() xor mask).toByte()
                assertFalse("offset $off mask $mask", VaultExport.open(f, pass) is VaultExport.OpenResult.Ok)
            }
        }
    }

    @Test fun penandaDiubahDitolakSebagaiBukanEkspor() {
        val f = seal()
        f[0] = (f[0].toInt() xor 0x01).toByte()
        assertEquals("bukan berkas ekspor vault", malformed(VaultExport.open(f, pass)))
    }

    @Test fun isiDanTagDiubahGagalDibuka() {
        val f = seal()
        for (off in listOf(42, 50, f.size - 17, f.size - 1)) {
            val g = f.copyOf()
            g[off] = (g[off].toInt() xor 0x01).toByte()
            assertTrue("offset $off", VaultExport.open(g, pass) is VaultExport.OpenResult.WrongPasswordOrChanged)
        }
    }

    @Test fun berkasDipotongAtauDiperpanjangDitolak() {
        val f = seal()
        assertEquals("panjang data tidak cocok", malformed(VaultExport.open(f.copyOf(f.size - 1), pass)))
        assertEquals("panjang data tidak cocok", malformed(VaultExport.open(f + byteArrayOf(0), pass)))
        assertTrue(VaultExport.open(f.copyOf(10), pass) is VaultExport.OpenResult.Malformed)
        assertTrue(VaultExport.open(ByteArray(0), pass) is VaultExport.OpenResult.Malformed)
    }

    @Test fun berkasMelebihiBatasUkuranDitolak() {
        val besar = ByteArray(VaultExport.MAX_FILE_BYTES + 1)
        "DBVX".toByteArray().copyInto(besar)
        assertEquals("berkas ekspor terlalu besar", malformed(VaultExport.open(besar, pass)))
    }

    @Test fun berkasCadanganPengaturanDitolakDenganPesanJelas() {
        val backup = """{"app":"dumulbungkus-backup","schema":1,"enc":{"kdf":"x","iter":120000,"salt":"AA==","iv":"AA=="},"data":"AA=="}"""
        assertEquals("ini berkas cadangan pengaturan, bukan ekspor vault", malformed(VaultExport.open(backup.toByteArray(), pass)))
    }

    @Test fun berkasVaultInternalDitolakDanSebaliknya() {
        val rndKey = VaultFile.newVaultKey(rnd)
        val vaultFile = VaultFile.wrap(rndKey, pass, Envelope.KDF_SHA256, VaultFile.MIN_ITERATIONS, VaultCodec.encode(entries), rnd).file
        assertEquals("ini berkas vault internal, bukan ekspor vault", malformed(VaultExport.open(vaultFile, pass)))
        try {
            VaultFile.parse(seal())
            fail("berkas vault seharusnya menolak ekspor")
        } catch (e: VaultFormatException) {
            assertEquals("bukan berkas vault", e.message)
        }
        assertTrue(VaultFile.open(seal(), pass) is VaultFile.OpenResult.Malformed)
    }

    @Test fun amplopSahTapiIsiBukanVaultDitolakBersih() {
        // pemegang kata sandi bisa menyegel sampah: harus Malformed, bukan crash
        val salt = ByteArray(16).also { rnd.nextBytes(it) }
        val iv = ByteArray(12).also { rnd.nextBytes(it) }
        val h = VaultExport.Header(Envelope.KDF_SHA256, iter, salt, iv)
        val aad = VaultExport.headerBytes(h)
        val key = Envelope.deriveKey(pass, salt, Envelope.KDF_SHA256, iter)
        val data = Envelope.seal(key, iv, "bukan isi vault".toByteArray(), aad)
        val raw = ByteBuffer.allocate(aad.size + 4 + data.size).put(aad).putInt(data.size).put(data).array()
        assertTrue(VaultExport.open(raw, pass) is VaultExport.OpenResult.Malformed)
    }

    @Test fun entriTidakSahDiIsiDitolakOlehCodec() {
        // entri dengan origin http lolos disegel manual (codec.encode tidak memvalidasi), tapi tidak lolos dibuka
        val salah = VaultEntry(id1, "Bank", "http://bank.example", "budi", "x", "", 1L, 1L)
        val salt = ByteArray(16).also { rnd.nextBytes(it) }
        val iv = ByteArray(12).also { rnd.nextBytes(it) }
        val aad = VaultExport.headerBytes(VaultExport.Header(Envelope.KDF_SHA256, iter, salt, iv))
        val key = Envelope.deriveKey(pass, salt, Envelope.KDF_SHA256, iter)
        val data = Envelope.seal(key, iv, VaultCodec.encode(listOf(salah)), aad)
        val raw = ByteBuffer.allocate(aad.size + 4 + data.size).put(aad).putInt(data.size).put(data).array()
        assertTrue(VaultExport.open(raw, pass) is VaultExport.OpenResult.Malformed)
    }

    @Test fun terlaluBanyakEntriDitolakSaatMenyegel() {
        val banyak = (0..VaultCodec.MAX_ENTRIES).map { entries[0].copy(id = "%032x".format(it)) }
        try {
            seal(banyak)
            fail("seharusnya menolak terlalu banyak entri")
        } catch (e: IllegalArgumentException) {
            // diharapkan
        }
    }

    @Test fun masukanTidakDiubahOlehBuka() {
        val f = seal()
        val salinan = f.copyOf()
        VaultExport.open(f, pass)
        assertArrayEquals(salinan, f)
    }
}
