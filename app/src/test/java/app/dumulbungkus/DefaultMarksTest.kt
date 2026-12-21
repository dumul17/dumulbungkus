package app.dumulbungkus

import app.dumulbungkus.adblock.AdPrefs
import app.dumulbungkus.adblock.Privacy
import app.dumulbungkus.browser.ads.AdblockPanel
import app.dumulbungkus.browser.page.FrameRef
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** v0.36.464: bawaan instalasi bersih dan label "Diubah dari bawaan". */
class DefaultMarksTest {
    @Test fun bawaanInstalasiBersih() {
        val nyala = listOf(
            AdPrefs.DEFAULT_ENABLED, AdPrefs.DEFAULT_COSMETIC, AdPrefs.DEFAULT_NAV_GUARD, AdPrefs.DEFAULT_WOD_PERSIST,
            Privacy.DEFAULT_BLOCK_3P, Privacy.DEFAULT_OPT_OUT, Privacy.DEFAULT_NO_RTC, Privacy.DEFAULT_STRIP_PARAMS,
            FrameRef.DEFAULT_HIDE_AV1,
        )
        val mati = listOf(
            AdPrefs.DEFAULT_SWEEP, AdPrefs.DEFAULT_STRICT_VIDEO, AdPrefs.DEFAULT_WORKER_GUARD, AdPrefs.DEFAULT_WS_GUARD,
            AdPrefs.DEFAULT_RUM_GUARD, AdPrefs.DEFAULT_DIAG_NET, Privacy.DEFAULT_FARBLE,
        )
        assertEquals(List(9) { true }, nyala)
        assertEquals(List(7) { false }, mati)
        assertEquals(0, AdPrefs.DEFAULT_EMPTY_MODE)
    }

    @Test fun labelHanyaSaatMenyimpang() {
        assertNull(AdblockPanel.changedLabel(true, true))
        assertNull(AdblockPanel.changedLabel(true, null))
        assertNull(AdblockPanel.changedLabel(null, null, "3", null))
        assertEquals("Diubah dari bawaan (nyala)", AdblockPanel.changedLabel(false, true))
        assertEquals("Diubah dari bawaan (mati)", AdblockPanel.changedLabel(true, false))
        assertNull(AdblockPanel.changedLabel(null, null, "Mati", "Mati"))
        assertEquals("Diubah dari bawaan (mati)", AdblockPanel.changedLabel(null, null, "404", "Mati"))
    }

    @Test fun ringkasan() {
        assertNull(AdblockPanel.changedSummary(0))
        assertEquals("3 saklar diubah dari bawaan", AdblockPanel.changedSummary(3))
    }
}
