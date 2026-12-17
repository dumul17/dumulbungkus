package app.dumulbungkus

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.36.292: pagar sumber (gaya [BrowserStartupBoundaryTest]). [android.webkit.WebChromeClient] browser ada di
 * [app.dumulbungkus.browser.PageChrome]. Kalau merah: jangan tambah panggilan balik chrome di Activity, taruh di PageChrome.
 */
class PageChromeBoundaryTest {
    private val parts = listOf("fun onConsoleMessage", "fun onProgressChanged", "fun onShowFileChooser", "fun onCreateWindow", "fun getDefaultVideoPoster")

    private fun code(name: String): List<String> {
        val d = listOf("src/main/java/app/dumulbungkus/browser", "app/src/main/java/app/dumulbungkus/browser").map { File(it) }.firstOrNull { it.isDirectory }
        return checkNotNull(d) { "sumber tidak ketemu dari ${File(".").absolutePath}" }.let { File(it, name) }.readLines().filterNot {
            val t = it.trim()
            t.isEmpty() || t.startsWith("*") || t.startsWith("//") || t.startsWith("/*")
        }
    }

    @Test fun activityTidakPunyaPanggilanChrome() {
        val src = code("BrowserActivity.kt")
        for (k in parts) assertTrue("BrowserActivity masih memuat $k", src.none { k in it })
    }

    @Test fun panggilanChromeAdaDiPageChrome() {
        val src = code("PageChrome.kt")
        for (k in parts) assertTrue("PageChrome tanpa $k", src.any { k in it })
    }
}
