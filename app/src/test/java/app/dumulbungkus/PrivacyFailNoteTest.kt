package app.dumulbungkus

import app.dumulbungkus.adblock.Privacy
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** v0.36.176: [Privacy.FailNote], satu catatan per setelan yang gagal. */
class PrivacyFailNoteTest {
    @Test
    fun gagalPertamaDicatatYangSamaBerikutnyaDiam() {
        val n = Privacy.FailNote()
        assertTrue(n.shouldLog(true, "true/false"))
        assertFalse(n.shouldLog(true, "true/false")) // halaman berikutnya, setelan sama
        assertFalse(n.shouldLog(true, "true/false"))
    }

    @Test
    fun setelanBerubahDicatatLagi() {
        val n = Privacy.FailNote()
        assertTrue(n.shouldLog(true, "true/false"))
        assertTrue(n.shouldLog(true, "true/true"))
        assertFalse(n.shouldLog(true, "true/true"))
    }

    @Test
    fun berhasilMengosongkanSehinggaGagalLagiDicatat() {
        val n = Privacy.FailNote()
        assertTrue(n.shouldLog(true, "true/false"))
        assertFalse(n.shouldLog(false, "true/false")) // berhasil: tidak ada catatan
        assertTrue(n.shouldLog(true, "true/false")) // gagal lagi setelah pernah berhasil
    }

    @Test
    fun berhasilTidakPernahDicatat() {
        val n = Privacy.FailNote()
        assertFalse(n.shouldLog(false, "true/false"))
        assertFalse(n.shouldLog(false, "false/false"))
    }
}
