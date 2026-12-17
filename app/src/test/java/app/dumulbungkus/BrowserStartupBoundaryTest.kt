package app.dumulbungkus

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.36.291: pagar sumber (gaya [BrowserContentBoundaryTest]). Rute hidup parked/restore ada di
 * [app.dumulbungkus.browser.BrowserStartup]. Kalau merah: jangan pilih rute awal di Activity lagi, taruh di BrowserStartup.
 */
class BrowserStartupBoundaryTest {
    private val parts = listOf("restoreTabs(", "Incognito.wipe()", "SniffHeaders.lastPage(")

    private fun code(name: String): List<String> {
        val d = listOf("src/main/java/app/dumulbungkus/browser", "app/src/main/java/app/dumulbungkus/browser").map { File(it) }.firstOrNull { it.isDirectory }
        return checkNotNull(d) { "sumber tidak ketemu dari ${File(".").absolutePath}" }.let { File(it, name) }.readLines().filterNot {
            val t = it.trim()
            t.isEmpty() || t.startsWith("*") || t.startsWith("//") || t.startsWith("/*")
        }
    }

    @Test fun activityTidakMemilihRuteAwal() {
        val src = code("BrowserActivity.kt")
        for (k in parts) assertTrue("BrowserActivity masih memuat $k", src.none { k in it })
    }

    @Test fun ruteAwalAdaDiBrowserStartup() {
        val src = code("BrowserStartup.kt")
        for (k in parts) assertTrue("BrowserStartup tanpa $k", src.any { k in it })
    }
}
