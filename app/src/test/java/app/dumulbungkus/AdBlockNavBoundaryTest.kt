package app.dumulbungkus

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.36.297: pagar sumber (gaya [AdScriptsBoundaryTest]). Keputusan tahan-pengalihan dan catatan navigasi ada di
 * [app.dumulbungkus.adblock.NavHold]. Kalau merah: jangan tulis aturan/penyimpan navigasi di AdBlock, taruh di NavHold.kt.
 */
class AdBlockNavBoundaryTest {
    private fun lines(name: String): List<String> {
        val d = listOf("src/main/java/app/dumulbungkus/adblock", "app/src/main/java/app/dumulbungkus/adblock").map { File(it) }.firstOrNull { it.isDirectory }
        return checkNotNull(d) { "sumber tidak ketemu dari ${File(".").absolutePath}" }.let { File(it, name) }.readLines().filterNot {
            val t = it.trim()
            t.isEmpty() || t.startsWith("*") || t.startsWith("//") || t.startsWith("/*")
        }
    }

    @Test fun adBlockTidakMemegangAturanNavigasi() {
        val src = lines("AdBlock.kt")
        for (k in listOf("TRUSTED_NAV", "private fun trusted(", "ArrayList<Pair<Long, String>>", "navs.removeAt")) {
            assertTrue("AdBlock masih memuat $k", src.none { k in it })
        }
    }

    @Test fun aturanAdaDiNavHold() {
        val src = lines("NavHold.kt")
        for (k in listOf("val TRUSTED_NAV", "fun decide(", "class NavLog", "fun note(", "fun report(")) {
            assertTrue("NavHold tanpa $k", src.any { k in it })
        }
    }
}
