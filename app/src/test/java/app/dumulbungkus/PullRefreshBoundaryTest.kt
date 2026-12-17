package app.dumulbungkus

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.36.294: pagar sumber (gaya [PageRecoveryBoundaryTest]). Pembungkus tarik-ke-bawah ada di
 * [app.dumulbungkus.browser.PullRefresh]. Kalau merah: jangan pasang SwipeRefreshLayout di Activity, taruh di PullRefresh.
 */
class PullRefreshBoundaryTest {
    private fun code(name: String): List<String> {
        val d = listOf("src/main/java/app/dumulbungkus/browser", "app/src/main/java/app/dumulbungkus/browser").map { File(it) }.firstOrNull { it.isDirectory }
        return checkNotNull(d) { "sumber tidak ketemu dari ${File(".").absolutePath}" }.let { File(it, name) }.readLines().filterNot {
            val t = it.trim()
            t.isEmpty() || t.startsWith("*") || t.startsWith("//") || t.startsWith("/*")
        }
    }

    @Test fun activityTidakMemegangPembungkus() {
        val src = code("BrowserActivity.kt")
        for (k in listOf("SwipeRefreshLayout", "setOnChildScrollUpCallback", "private fun wrap(", "private fun unmount(")) {
            assertTrue("BrowserActivity masih memuat $k", src.none { k in it })
        }
    }

    @Test fun pembungkusAdaDiPullRefresh() {
        val src = code("PullRefresh.kt")
        for (k in listOf("fun wrap(w: WebView)", "fun unmount(w: WebView)", "setOnChildScrollUpCallback", "object PullGate", "fun canScrollUp(")) {
            assertTrue("PullRefresh tanpa $k", src.any { k in it })
        }
    }
}
