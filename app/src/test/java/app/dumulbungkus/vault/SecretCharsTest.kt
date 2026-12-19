package app.dumulbungkus.vault

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** v0.36.397 (password manager, batch 3): salinan CharArray kata sandi utama selalu ditimpa nol ([SecretChars.use]). */
class SecretCharsTest {
    private fun nol(c: CharArray) = c.all { it == '\u0000' }

    @Test fun blokMelihatIsiAsliLaluDitimpaNol() {
        var dalam: CharArray? = null
        val hasil = SecretChars.use("kata-sandi-utama") { c ->
            dalam = c
            assertEquals("kata-sandi-utama", String(c))
            c.size
        }
        assertEquals(16, hasil)
        assertTrue(dalam!!.isNotEmpty() && nol(dalam!!))
    }

    @Test fun tetapDitimpaKalauBlokMelempar() {
        var dalam: CharArray? = null
        try {
            SecretChars.use("rahasia-sementara") { c ->
                dalam = c
                throw IllegalStateException("gagal di tengah")
            }
            fail("harus melempar")
        } catch (e: IllegalStateException) {
            assertEquals("gagal di tengah", e.message)
        }
        assertTrue(nol(dalam!!))
    }

    @Test fun stringAsliTidakBerubahDanKosongAman() {
        val s = "abcdefghij"
        SecretChars.use(s) { }
        assertEquals("abcdefghij", s)
        SecretChars.use("") { assertEquals(0, it.size) }
    }

    @Test fun vaultTidakMenimpaKataSandiPemanggilJadiPemanggilYangWajib() {
        // kontrak batch 2 yang dibungkus SecretChars: Vault memakai CharArray tapi tidak menimpanya
        val dir = java.nio.file.Files.createTempDirectory("sc").toFile()
        try {
            val v = Vault(VaultStore(dir), app.dumulbungkus.storage.Envelope.KDF_SHA256, iterations = VaultFile.MIN_ITERATIONS)
            val c = "sandi-panjang-uji".toCharArray()
            assertEquals(Vault.CreateResult.Created, v.create(c))
            assertEquals("sandi-panjang-uji", String(c))
            var dalam: CharArray? = null
            v.lock()
            assertEquals(Vault.UnlockResult.Unlocked, SecretChars.use("sandi-panjang-uji") { dalam = it; v.unlock(it) })
            assertTrue(nol(dalam!!))
            assertTrue(v.isUnlocked())
        } finally {
            dir.deleteRecursively()
        }
    }
}
