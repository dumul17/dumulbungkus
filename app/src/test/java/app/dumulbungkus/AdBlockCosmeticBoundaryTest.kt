package app.dumulbungkus

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.36.301: pagar sumber (gaya [AdBlockFramesBoundaryTest]). CSS halaman utama ada di CosmeticJs.kt.
 * Kalau merah: jangan muat adcss atau rakit CSS di AdBlock, taruh di CosmeticJs.kt.
 */
class AdBlockCosmeticBoundaryTest {
    private fun lines(name: String): List<String> {
        val d = listOf("src/main/java/app/dumulbungkus/adblock", "app/src/main/java/app/dumulbungkus/adblock").map { File(it) }.firstOrNull { it.isDirectory }
        return checkNotNull(d) { "sumber tidak ketemu dari ${File(".").absolutePath}" }.let { File(it, name) }.readLines().filterNot {
            val t = it.trim()
            t.isEmpty() || t.startsWith("*") || t.startsWith("//") || t.startsWith("/*")
        }
    }

    @Test fun adBlockTidakMerakitCss() {
        val src = lines("AdBlock.kt")
        for (k in listOf("R.raw.adcss", "__CSS__", "private fun loadCss(", "CosmCache", "private var cssGlobal", "private var cssSite")) {
            assertTrue("AdBlock masih memuat $k", src.none { k in it })
        }
        assertTrue(src.any { "fun cosmeticJs(pageUrl: String): String? = CosmeticJs.build(pageUrl, cosmeticEnv)" in it })
    }
}
