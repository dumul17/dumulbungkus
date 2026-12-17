package app.dumulbungkus

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.36.299: pagar sumber (gaya [AdBlockPolicyBoundaryTest]). Parser baris daftar dan daftar host penting ada di
 * ListParser.kt. Kalau merah: jangan tulis parser atau daftar host penting di AdBlock.
 */
class AdBlockListParserBoundaryTest {
    private fun lines(name: String): List<String> {
        val d = listOf("src/main/java/app/dumulbungkus/adblock", "app/src/main/java/app/dumulbungkus/adblock").map { File(it) }.firstOrNull { it.isDirectory }
        return checkNotNull(d) { "sumber tidak ketemu dari ${File(".").absolutePath}" }.let { File(it, name) }.readLines().filterNot {
            val t = it.trim()
            t.isEmpty() || t.startsWith("*") || t.startsWith("//") || t.startsWith("/*")
        }
    }

    @Test fun adBlockTidakMemegangParser() {
        val src = lines("AdBlock.kt")
        for (k in listOf("fun parseHostLine(", "fun parseAbpHostLine(", "fun parseCssLine(", "private val NEVER", "private val ABP_", "private val UNSUPPORTED", "private val WHITESPACE")) {
            assertTrue("AdBlock masih memuat $k", src.none { k in it })
        }
    }

    @Test fun duaPenerusHostPentingTetapBeda() {
        val src = lines("AdBlock.kt")
        assertTrue(src.any { "fun isNever(host: String): Boolean = ListParser.isNever(host)" in it })
        assertTrue(src.any { "override fun never(host: String): Boolean = ListParser.isNeverDomain(host)" in it })
    }
}
