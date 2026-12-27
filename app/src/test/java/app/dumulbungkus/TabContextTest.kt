package app.dumulbungkus

import app.dumulbungkus.browser.tab.BrowserStore
import app.dumulbungkus.browser.tab.TabContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** v0.36.668 (batch refactor 5): fondasi konteks tab, perilaku tidak berubah. */
class TabContextTest {

    @Test fun tangkapanMembawaModeDanGenerasi() {
        val tab = BrowserStore.Tab().apply { incognito = true }
        val ctx = TabContext.capture(tab, 7)
        assertTrue(ctx.incognito)
        assertEquals(7, ctx.gen)
        // mode tab berubah sesudah tangkapan tidak mengubah konteks yang sudah ditangkap
        tab.incognito = false
        assertTrue(ctx.incognito)
    }

    @Test fun sesiPenyamaranBasiSesudahWipeTabBiasaTidak() {
        val privat = TabContext(incognito = true, gen = 3)
        assertTrue(privat.sesiSegar(3))
        assertFalse(privat.sesiSegar(4))
        val biasa = TabContext(incognito = false, gen = 3)
        assertTrue(biasa.sesiSegar(99))
        // sesiSegar delegasi ke KonteksBasi, bukan kembaran logikanya; samaTab/tabKey belum ada pemakai, jangan lahir lagi
        val src = AkarSumber.berkas("browser/tab/TabContext.kt").readText()
        assertTrue(src.contains("KonteksBasi.sesiSegar(incognito, gen, genKini)"))
        assertFalse(src.contains("samaTab"))
        assertFalse(src.contains("tabKey"))
    }

    // Pagar: pintu outward menerima TabContext, bukan lambda incognito masing-masing
    @Test fun pintuOutwardMemakaiTabContext() {
        for (f in listOf(
            "browser/sniff/SniffViews.kt",
            "browser/page/PageActions.kt",
            "browser/page/PageModes.kt",
            "browser/sniff/HitListDialog.kt",
            "browser/ads/AdPicker.kt",
        )) {
            val src = AkarSumber.berkas(f).readText()
            assertTrue(f, src.contains("context: () -> TabContext"))
            assertFalse(f, src.contains("incognito: () -> Boolean"))
        }
        val act = AkarSumber.berkas("browser/BrowserActivity.kt").readText()
        assertTrue(act.contains("private fun tabContext(): TabContext = TabContext.capture(curTab(), incognitoGen)"))
    }
}
