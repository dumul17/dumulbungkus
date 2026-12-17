package app.dumulbungkus

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.36.303: pagar sumber (gaya [AdBlockExtraBoundaryTest]). Saklar, izin situs, dan kuncinya ada di AdPrefs.kt.
 * Kalau merah: jangan buka prefs di AdBlock, taruh di AdPrefs.kt dan beri penerus.
 */
class AdBlockPrefsBoundaryTest {
    private fun lines(name: String): List<String> {
        val d = listOf("src/main/java/app/dumulbungkus/adblock", "app/src/main/java/app/dumulbungkus/adblock").map { File(it) }.firstOrNull { it.isDirectory }
        return checkNotNull(d) { "sumber tidak ketemu dari ${File(".").absolutePath}" }.let { File(it, name) }.readLines().filterNot {
            val t = it.trim()
            t.isEmpty() || t.startsWith("*") || t.startsWith("//") || t.startsWith("/*")
        }
    }

    @Test fun adBlockTidakMemegangPrefs() {
        val src = lines("AdBlock.kt")
        for (k in listOf("BrowserPrefs", "const val KEY_", "JSONArray", "private var allow")) {
            assertTrue("AdBlock masih memuat $k", src.none { k in it })
        }
        assertTrue(src.any { "AdPrefs.load(ctx)" in it })
    }
}
