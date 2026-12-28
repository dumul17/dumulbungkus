package app.dumulbungkus

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.36.291: pagar sumber (gaya [BrowserContentBoundaryTest]). Rute hidup parked/restore ada di
 * [app.dumulbungkus.browser.BrowserStartup]. Kalau merah: jangan pilih rute awal di Activity lagi, taruh di BrowserStartup.
 */
class BrowserStartupBoundaryTest {
    private val parts = listOf("restoreTabs(", "Incognito.wipe(context)", "SniffHeaders.lastPage(")

    private fun code(name: String): List<String> {
        val d = AkarSumber.folderOrNull("browser")
        return checkNotNull(d) { "sumber tidak ketemu dari ${File(".").absolutePath}" }.let { File(it, name) }.readLines().filterNot {
            val t = it.trim()
            t.isEmpty() || t.startsWith("*") || t.startsWith("//") || t.startsWith("/*")
        }
    }

    @Test fun activityTidakMemilihRuteAwal() {
        val src = code("BrowserActivity.kt")
        for (k in parts) assertTrue("BrowserActivity masih memuat $k", src.none { k in it })
    }

    @Test fun keadaanPenyamaranTidakMasukBundleSistem() {
        val act = code("BrowserActivity.kt").joinToString("\n")
        val startup = code("BrowserStartup.kt").joinToString("\n")
        assertTrue(act.contains("StartRoute.canSave(StartRoute.Wadah.BUNDLE_SISTEM, curTab().incognito)"))
        assertTrue(act.contains("outState.putBoolean(StartRoute.STATE_WEB_STATE_NORMAL, normal)"))
        assertTrue(act.contains("if (normal) web.saveState(outState)"))
        assertTrue(startup.contains("savedInstanceState.getBoolean(StartRoute.STATE_WEB_STATE_NORMAL, false)"))
        assertTrue(startup.contains("host.curTab().incognito"))
        // v0.36.657 (M7): profil ditolak = tab ditutup sebelum keadaan bekunya dipulihkan, bukan diturunkan jadi biasa
        assertTrue(act.contains("if (profileRejected) {"))
        assertTrue(act.contains("rejectIncognitoTab(t, w)"))
        assertTrue(act.contains("StartRoute.canRestore(StartRoute.Wadah.BEKU_MEMORI, false, t.incognito) && w.restoreState(st) != null"))
        assertTrue(act.contains("ExternalEntry.Pintu.CREATE"))
        assertTrue(act.contains("savedInstanceState != null"))
    }

    @Test fun ruteAwalAdaDiBrowserStartup() {
        val src = code("BrowserStartup.kt")
        for (k in parts) assertTrue("BrowserStartup tanpa $k", src.any { k in it })
    }
}
