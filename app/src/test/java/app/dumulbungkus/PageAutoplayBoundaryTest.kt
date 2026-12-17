package app.dumulbungkus

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.36.295: pagar sumber (gaya [PullRefreshBoundaryTest]). Pemasangan kebijakan autoplay ada di
 * [app.dumulbungkus.browser.PageAutoplay]. Kalau merah: jangan set mediaPlaybackRequiresUserGesture di Activity.
 */
class PageAutoplayBoundaryTest {
    private fun code(name: String): List<String> {
        val d = listOf("src/main/java/app/dumulbungkus/browser", "app/src/main/java/app/dumulbungkus/browser").map { File(it) }.firstOrNull { it.isDirectory }
        return checkNotNull(d) { "sumber tidak ketemu dari ${File(".").absolutePath}" }.let { File(it, name) }.readLines().filterNot {
            val t = it.trim()
            t.isEmpty() || t.startsWith("*") || t.startsWith("//") || t.startsWith("/*")
        }
    }

    @Test fun activityTidakMemasangAutoplay() {
        val src = code("BrowserActivity.kt")
        for (k in listOf("mediaPlaybackRequiresUserGesture", "private fun applyAutoplay")) {
            assertTrue("BrowserActivity masih memuat $k", src.none { k in it })
        }
    }

    @Test fun pemasanganAdaDiPageAutoplay() {
        val src = code("PageAutoplay.kt")
        for (k in listOf("fun apply(w: WebView", "fun forHistory(", "fun forCurrent(", "mediaPlaybackRequiresUserGesture", "MediaPolicy.requiresGesture")) {
            assertTrue("PageAutoplay tanpa $k", src.any { k in it })
        }
    }
}
