package app.dumulbungkus

import app.dumulbungkus.browser.tools.PopupVerdict
import org.junit.Assert.assertEquals
import org.junit.Test

/** v0.36.274: nasib popup dikunci, supaya pemindahan dari BrowserActivity tidak mengubah hasilnya. */
class PopupVerdictTest {
    private fun of(ad: Boolean = false, on: Boolean = true, link: Boolean = false, allowed: Boolean = false, same: Boolean = false) =
        PopupVerdict.of(ad, on, link, { allowed }, { same })

    @Test fun hostIklanSelaluDibuang() {
        assertEquals(PopupVerdict.AD, of(ad = true, on = false, link = true, allowed = true, same = true))
    }

    @Test fun popupSkripKeSitusLainDiblokir() {
        assertEquals(PopupVerdict.SCRIPT, of())
    }

    @Test fun salahSatuPengecualianMembukaTab() {
        assertEquals(PopupVerdict.TAB, of(on = false))
        assertEquals(PopupVerdict.TAB, of(link = true))
        assertEquals(PopupVerdict.TAB, of(allowed = true))
        assertEquals(PopupVerdict.TAB, of(same = true))
    }

    @Test fun labelDiagnosaTetap() {
        assertEquals(listOf("POPUP-IKLAN", "POPUP-SKRIP", "POPUP-TAB"), PopupVerdict.values().map { it.label })
    }
}
