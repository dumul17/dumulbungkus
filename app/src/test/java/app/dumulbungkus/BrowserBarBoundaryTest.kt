package app.dumulbungkus

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.36.289: pagar sumber (gaya [PageEventsBoundaryTest]). Bar bawah dan bilah kemajuan dibuat oleh
 * [app.dumulbungkus.browser.BrowserBar]; onCreate [app.dumulbungkus.browser.BrowserActivity] hanya memasang hasilnya ke field.
 * Kalau merah: jangan bangun tampilan bar di onCreate lagi, taruh di BrowserBar.
 */
class BrowserBarBoundaryTest {
    private fun code(name: String): List<String> {
        val d = listOf("src/main/java/app/dumulbungkus/browser", "app/src/main/java/app/dumulbungkus/browser").map { File(it) }.firstOrNull { it.isDirectory }
        return checkNotNull(d) { "sumber tidak ketemu dari ${File(".").absolutePath}" }.let { File(it, name) }.readLines().filterNot {
            val t = it.trim()
            t.isEmpty() || t.startsWith("*") || t.startsWith("//") || t.startsWith("/*")
        }
    }

    @Test fun activityTidakMembangunBar() {
        val src = code("BrowserActivity.kt")
        for (k in listOf("SwipeBar(", "EditText(", "ProgressBar(", "BottomBar(", "TextWatcher")) assertTrue("BrowserActivity masih memuat $k", src.none { k in it })
    }

    @Test fun barDibangunDiBrowserBar() {
        val src = code("BrowserBar.kt")
        for (k in listOf("SwipeBar(", "EditText(", "ProgressBar(", "BottomBar(", "TextWatcher")) assertTrue("BrowserBar tanpa $k", src.any { k in it })
    }
}
