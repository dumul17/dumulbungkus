package app.dumulbungkus

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.36.296: pagar sumber (gaya [PageAutoplayBoundaryTest]). Skrip JS adblock ada di
 * [app.dumulbungkus.adblock.AdScripts]. Kalau merah: jangan tulis skrip JS mentah di AdBlock, taruh di AdScripts.
 */
class AdScriptsBoundaryTest {
    private fun lines(name: String): List<String> {
        val d = AkarSumber.folderOrNull("adblock")
        return checkNotNull(d) { "sumber tidak ketemu dari ${File(".").absolutePath}" }.let { File(it, name) }.readLines()
    }

    @Test fun adBlockTanpaStringMentah() {
        assertTrue("AdBlock.kt masih memuat string mentah", lines("AdBlock.kt").none { "\"\"\"" in it })
    }

    @Test fun skripAdaDiAdScripts() {
        val src = lines("AdScripts.kt")
        for (k in listOf("DIAGNET_JS", "NETFAIL_JS", "FB_APPBAR_JS", "COSMETIC_JS", "SWEEP_JS", "COLLAPSE_JS", "FB_BOX_JS", "PUSH_JS", "DIAG_JS")) {
            assertTrue("AdScripts tanpa $k", src.any { "internal const val $k = " in it })
        }
    }
}
