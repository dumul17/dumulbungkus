package app.dumulbungkus

import app.dumulbungkus.browser.tools.PopupBurst
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** v0.36.440: satu ketukan satu tab, popup susulan dari pembuka yang sama dalam jendela singkat ditahan. */
class PopupBurstTest {
    private val w = PopupBurst.WINDOW_MS

    @Test fun popupPertamaLolos() {
        assertTrue(PopupBurst().admit(1, 10_000))
    }

    @Test fun susulanDalamJendelaDitahan() {
        val b = PopupBurst()
        assertTrue(b.admit(1, 10_000))
        assertFalse(b.admit(1, 10_000))
        assertFalse(b.admit(1, 10_000 + 500))
        assertFalse(b.admit(1, 10_000 + w))
    }

    @Test fun lewatJendelaJadiPopupBaru() {
        val b = PopupBurst()
        assertTrue(b.admit(1, 10_000))
        assertTrue(b.admit(1, 10_000 + w + 1))
        assertFalse(b.admit(1, 10_000 + w + 2))
    }

    @Test fun popupYangDitahanTidakMemperpanjangJendela() {
        val b = PopupBurst()
        assertTrue(b.admit(1, 0))
        assertFalse(b.admit(1, w - 100))
        assertTrue(b.admit(1, w + 100))
    }

    @Test fun pembukaLainAdalahPopupBaru() {
        val b = PopupBurst()
        assertTrue(b.admit(1, 0))
        assertTrue(b.admit(2, 100))
        assertFalse(b.admit(2, 200))
        assertTrue(b.admit(1, 300))
    }

    @Test fun jamMundurDianggapPopupBaru() {
        val b = PopupBurst()
        assertTrue(b.admit(1, 50_000))
        assertTrue(b.admit(1, 1_000))
    }

    @Test fun jendelaPendekDanLabelDiagnosaTetap() {
        val b = PopupBurst(windowMs = 100)
        assertTrue(b.admit(1, 0))
        assertFalse(b.admit(1, 100))
        assertTrue(b.admit(1, 101))
        assertEquals("POPUP-SUSULAN", PopupBurst.LABEL)
        assertEquals(3_000L, PopupBurst.WINDOW_MS)
    }
}
