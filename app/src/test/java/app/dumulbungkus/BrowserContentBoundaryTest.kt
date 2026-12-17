package app.dumulbungkus

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.36.290: pagar sumber (gaya [BrowserBarBoundaryTest]). Lapisan konten halaman dirakit
 * [app.dumulbungkus.browser.BrowserContent]; onCreate [app.dumulbungkus.browser.BrowserActivity] hanya memasang hasilnya ke field.
 * Kalau merah: jangan rakit spanduk/panel di onCreate lagi, taruh di BrowserContent.
 */
class BrowserContentBoundaryTest {
    // \b: hanya konstruktor, supaya penerus seperti `updateGrabBanner(` tidak ikut terhitung
    private val parts = listOf("DownloadBanner", "GrabBanner", "PopupBar", "FindBar", "SuggestPanel", "StartPage").map { Regex("\\b$it\\(") }

    private fun code(name: String): List<String> {
        val d = listOf("src/main/java/app/dumulbungkus/browser", "app/src/main/java/app/dumulbungkus/browser").map { File(it) }.firstOrNull { it.isDirectory }
        return checkNotNull(d) { "sumber tidak ketemu dari ${File(".").absolutePath}" }.let { File(it, name) }.readLines().filterNot {
            val t = it.trim()
            t.isEmpty() || t.startsWith("*") || t.startsWith("//") || t.startsWith("/*")
        }
    }

    @Test fun activityTidakMerakitLapisan() {
        val src = code("BrowserActivity.kt")
        for (k in parts) assertTrue("BrowserActivity masih memuat ${k.pattern}", src.none { k.containsMatchIn(it) })
    }

    @Test fun lapisanDirakitDiBrowserContent() {
        val src = code("BrowserContent.kt")
        for (k in parts) assertTrue("BrowserContent tanpa ${k.pattern}", src.any { k.containsMatchIn(it) })
    }
}
