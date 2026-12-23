package app.dumulbungkus

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.36.567: sisa penyamaran sesudah 566 — catatan Diagnosa menyensor alamat penyamaran (dikunci perilaku
 * di NavHoldTest), popup ditahan dari tab penyamaran dilupakan saat sesi berakhir, dan tab penuh beda
 * mode tidak membuang popup yang ditahan. Jalur Android-nya dikunci dari teks sumber.
 */
class SisaPenyamaranTest {

    @Test fun wipePenyamaranMelupakanPopupDitahan() {
        val ops = AkarSumber.berkas("browser/tab/TabOps.kt").readText()
        assertTrue(ops.contains("if (tabs.none { it.incognito }) { Incognito.wipe(); host.incognitoWiped() }"))
        val tabs = AkarSumber.berkas("browser/tab/IncognitoTabs.kt").readText()
        val wipe = tabs.indexOf("Incognito.wipe()")
        assertTrue("exit penyamaran memberi tahu activity", wipe >= 0 && tabs.indexOf("host.incognitoWiped()", wipe) > wipe)
        val act = AkarSumber.berkas("browser/BrowserActivity.kt").readText()
        assertTrue(act.contains("override fun incognitoWiped() = forgetIncognitoPopup()"))
        val lupa = act.substring(act.indexOf("private fun forgetIncognitoPopup()"), act.indexOf("private fun openBlockedPopup()"))
        assertTrue(lupa.contains("if (lastBlockedPopupIncognito)"))
        assertTrue(lupa.contains("lastBlockedPopup = null"))
        assertTrue(lupa.contains("popup?.forgetIncognito()"))
        // popup tab biasa tidak ikut dibuang saat sesi penyamaran berakhir
        assertFalse(lupa.contains("else"))
    }

    @Test fun tabPenuhBedaModeTidakMembuangPopupDitahan() {
        val ops = AkarSumber.berkas("browser/tab/TabOps.kt").readText()
        assertTrue(ops.contains("fun newTab(url: String? = null, fromLink: Boolean = false, incognito: Boolean = host.curTab().incognito, popup: Boolean = false): Boolean"))
        assertTrue(ops.contains("if (url != null && incognito == host.curTab().incognito) { host.go(url); return true }"))
        assertTrue(ops.contains("return false"))
        val act = AkarSumber.berkas("browser/BrowserActivity.kt").readText()
        val buka = act.substring(act.indexOf("private fun openBlockedPopup()"), act.indexOf("private fun updateNav()"))
        // alamat hanya dibuang sesudah terbukti terbuka
        val coba = buka.indexOf("if (tabOps.newTab(u, fromLink = true, incognito = lastBlockedPopupIncognito))")
        assertTrue(coba >= 0 && buka.indexOf("lastBlockedPopup = null", coba) > coba)
        val sheet = AkarSumber.berkas("browser/ads/AdblockSheet.kt").readText()
        assertTrue(sheet.contains("if (page.openBlocked(u)) lastBlockedPopup = null"))
    }

    @Test fun semuaCatatanNavigasiMembawaModeAsal() {
        // tiap noteNav beralamat wajib menyebut mode tab asalnya; satu-satunya pengecualian placeholder Privacy
        for (rel in listOf(
            "browser/page/NavGuard.kt", "browser/page/PageEvents.kt", "browser/shell/PopupWindows.kt",
            "browser/shell/PopupBar.kt", "browser/BrowserActivity.kt",
        )) {
            val s = AkarSumber.berkas(rel).readText()
            for (line in s.lines().filter { "AdBlock.noteNav(" in it }) {
                assertTrue("$rel: $line", "incognito" in line)
            }
        }
    }
}
