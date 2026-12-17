package app.dumulbungkus

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.36.298: pagar sumber (gaya [AdBlockNavBoundaryTest]). Keputusan blokir permintaan dan data polanya ada di
 * [app.dumulbungkus.adblock.BlockPolicy]. Kalau merah: jangan tulis aturan blokir baru di AdBlock, taruh di BlockPolicy.kt.
 */
class AdBlockPolicyBoundaryTest {
    private fun lines(name: String): List<String> {
        val d = listOf("src/main/java/app/dumulbungkus/adblock", "app/src/main/java/app/dumulbungkus/adblock").map { File(it) }.firstOrNull { it.isDirectory }
        return checkNotNull(d) { "sumber tidak ketemu dari ${File(".").absolutePath}" }.let { File(it, name) }.readLines().filterNot {
            val t = it.trim()
            t.isEmpty() || t.startsWith("*") || t.startsWith("//") || t.startsWith("/*")
        }
    }

    @Test fun adBlockTidakMemegangAturanBlokir() {
        val src = lines("AdBlock.kt")
        for (k in listOf("private val PATH_HINTS", "private val OWN_AD_", "private val TRACK_TAILS", "private val HOST_PATH", "private val TRACK_LABELS", "private fun hostListed(", "private fun trackLabel(", "private fun hostPathHit(", "LowPath.of(")) {
            assertTrue("AdBlock masih memuat $k", src.none { k in it })
        }
    }

    @Test fun aturanAdaDiBlockPolicy() {
        val src = lines("BlockPolicy.kt")
        for (k in listOf("fun decide(", "val PATH_HINTS", "val TRACK_TAILS", "val HOST_PATH", "private fun hostListed(", "private fun trackLabel(", "private fun hostPathHit(", "LowPath.of(")) {
            assertTrue("BlockPolicy tanpa $k", src.any { k in it })
        }
    }
}
