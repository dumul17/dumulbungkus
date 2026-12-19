package app.dumulbungkus.vault

import app.dumulbungkus.storage.Envelope
import java.io.File
import java.nio.file.Files
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** v0.36.399 (password manager, batch 4b): [Vault.masterMatches], dasar peringatan "kata sandi ekspor sama dengan kata sandi utama". */
class VaultMasterMatchesTest {
    private lateinit var dir: File
    private var jam = 1_000L
    private val master = "kata-sandi-utama-uji".toCharArray()

    @Before fun siap() {
        dir = Files.createTempDirectory("vaultM").toFile()
    }

    @After fun bersih() {
        dir.deleteRecursively()
    }

    private fun bikin(): Vault =
        Vault(VaultStore(dir), Envelope.KDF_SHA256, VaultFile.MIN_ITERATIONS, autoLock = AutoLock({ jam }, 5)).also {
            assertEquals(Vault.CreateResult.Created, it.create(master.copyOf()))
        }

    @Test fun samaDenganSandiUtama() {
        assertEquals(true, bikin().masterMatches(master.copyOf()))
    }

    @Test fun bedaDenganSandiUtama() {
        assertEquals(false, bikin().masterMatches("kata-sandi-ekspor-1".toCharArray()))
    }

    @Test fun kosongTidakSama() {
        assertEquals(false, bikin().masterMatches(CharArray(0)))
    }

    @Test fun terkunciMenghasilkanNull() {
        val v = bikin()
        v.lock()
        assertNull(v.masterMatches(master.copyOf()))
    }

    @Test fun kadaluarsaMenghasilkanNullDanMengunci() {
        val v = bikin()
        jam += 6 * 60_000L
        assertNull(v.masterMatches(master.copyOf()))
        assertFalse(v.isUnlocked())
    }

    @Test fun tidakMengubahIsiAtauSesi() {
        val v = bikin()
        val e = (v.add("Bank", "https://bank.example", "budi", "rahasia", "") as Vault.EditResult.Saved).entry
        assertEquals(true, v.masterMatches(master.copyOf()))
        assertEquals(false, v.masterMatches("kata-sandi-lain-uji1".toCharArray()))
        assertTrue(v.isUnlocked())
        assertEquals(listOf(e), v.entries())
    }

    @Test fun masihBisaDibukaDenganSandiUtamaLamaSesudahDicek() {
        val v = bikin()
        v.masterMatches("kata-sandi-lain-uji1".toCharArray())
        v.lock()
        assertEquals(Vault.UnlockResult.Unlocked, v.unlock(master.copyOf()))
    }
}
