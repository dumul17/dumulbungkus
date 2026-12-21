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
    private val teks: (Int, Array<out Any>) -> String = { id, args ->
        when (id) {
            R.string.br_panel_on -> "nyala"
            R.string.br_panel_off -> "mati"
            R.string.br_panel_changed_summary -> "${args[0]} saklar diubah dari bawaan"
            else -> "Diubah dari bawaan (${args[0]})"
        }
    }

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
        assertNull(AdblockPanel.changedLabel(teks, true, true))
        assertNull(AdblockPanel.changedLabel(teks, true, null))
        assertNull(AdblockPanel.changedLabel(teks, null, null, "3", null))
        assertEquals("Diubah dari bawaan (nyala)", AdblockPanel.changedLabel(teks, false, true))
        assertEquals("Diubah dari bawaan (mati)", AdblockPanel.changedLabel(teks, true, false))
        assertNull(AdblockPanel.changedLabel(teks, null, null, "Mati", "Mati"))
        assertEquals("Diubah dari bawaan (mati)", AdblockPanel.changedLabel(teks, null, null, "404", "Mati"))
    }

    @Test fun ringkasan() {
        assertNull(AdblockPanel.changedSummary(teks, 0))
        assertEquals("3 saklar diubah dari bawaan", AdblockPanel.changedSummary(teks, 3))
    }
}
