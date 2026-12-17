package app.dumulbungkus

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.36.293: pagar sumber (gaya [PageChromeBoundaryTest]). Pemulihan halaman ada di
 * [app.dumulbungkus.browser.PageRecovery]. Kalau merah: jangan tambah pengawas di Activity, taruh di PageRecovery.
 */
class PageRecoveryBoundaryTest {
    private val parts = listOf("fun armRestore", "fun freshLoad(w: W)", "fun watchParked(", "RESTORE_WATCH_MS")

    private fun code(name: String): List<String> {
        val d = listOf("src/main/java/app/dumulbungkus/browser", "app/src/main/java/app/dumulbungkus/browser").map { File(it) }.firstOrNull { it.isDirectory }
        return checkNotNull(d) { "sumber tidak ketemu dari ${File(".").absolutePath}" }.let { File(it, name) }.readLines().filterNot {
            val t = it.trim()
            t.isEmpty() || t.startsWith("*") || t.startsWith("//") || t.startsWith("/*")
        }
    }

    @Test fun activityTidakMemegangPengawas() {
        val src = code("BrowserActivity.kt")
        for (k in listOf("restoreSeq", "RESTORE_WATCH_MS", "private var restoreDone", "private var restoreBack")) {
            assertTrue("BrowserActivity masih memuat $k", src.none { k in it })
        }
    }

    @Test fun pengawasAdaDiPageRecovery() {
        val src = code("PageRecovery.kt")
        for (k in parts) assertTrue("PageRecovery tanpa $k", src.any { k in it })
    }
}
