package app.dumulbungkus

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.36.300: pagar sumber (gaya [AdBlockPolicyBoundaryTest]). Rakitan skrip semua-frame ada di AdFrames.kt.
 * Kalau merah: jangan rakit/pasang entri frame di AdBlock, taruh di AdFrames.kt.
 */
class AdBlockFramesBoundaryTest {
    private fun lines(name: String): List<String> {
        val d = listOf("src/main/java/app/dumulbungkus/adblock", "app/src/main/java/app/dumulbungkus/adblock").map { File(it) }.firstOrNull { it.isDirectory }
        return checkNotNull(d) { "sumber tidak ketemu dari ${File(".").absolutePath}" }.let { File(it, name) }.readLines().filterNot {
            val t = it.trim()
            t.isEmpty() || t.startsWith("*") || t.startsWith("//") || t.startsWith("/*")
        }
    }

    @Test fun adBlockTidakMerakitEntriFrame() {
        val src = lines("AdBlock.kt")
        for (k in listOf("ScriptEntry(", "ScriptRegistry.", "private fun netFailJs(", "private fun frameEntries(", "nfPathJson", "FRAME_NAMES")) {
            assertTrue("AdBlock masih memuat $k", src.none { k in it })
        }
        assertTrue(src.any { "fun installFrames(w: WebView) = AdFrames.install(w, frameEnv)" in it })
    }
}
