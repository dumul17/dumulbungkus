package app.dumulbungkus

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.36.296: pagar sumber (gaya [PageAutoplayBoundaryTest]). Skrip JS adblock ada di
 * [app.dumulbungkus.adblock.AdCollapseScripts] / [app.dumulbungkus.adblock.AdDiagScripts]. Kalau merah: jangan tulis skrip JS mentah di AdBlock.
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
        // v0.36.556 diet batch 5: AdScripts.kt pensiun, collapse di AdCollapseScripts.kt.
        val src = lines("AdCollapseScripts.kt")
        // v0.36.552 diet batch 1: Diagnosa pindah verbatim ke AdDiagScripts.kt.
        val diag = lines("AdDiagScripts.kt")
        for (k in listOf("DIAGNET_JS", "DIAG_JS")) {
            assertTrue("AdDiagScripts tanpa $k", diag.any { "internal const val $k = " in it })
            assertTrue("AdCollapseScripts memuat $k", src.none { "internal const val $k = " in it })
        }
        // v0.36.553 diet: fb pindah verbatim ke AdFbScripts.kt.
        val fb = lines("AdFbScripts.kt")
        for (k in listOf("FB_APPBAR_JS", "FB_BOX_JS")) {
            assertTrue("AdFbScripts tanpa $k", fb.any { "internal const val $k = " in it })
            assertTrue("AdCollapseScripts memuat $k", src.none { "internal const val $k = " in it })
        }
        // v0.36.554 diet: kosmetik pindah verbatim ke AdCosmeticScripts.kt.
        val kosmetik = lines("AdCosmeticScripts.kt")
        for (k in listOf("COSMETIC_JS", "SWEEP_JS", "KEEP_KEY_JS", "KEEP_FN_JS", "HIDDEN_LIST_JS", "HIDDEN_UNDO_ALL_JS")) {
            assertTrue("AdCosmeticScripts tanpa $k", kosmetik.any { "internal const val $k = " in it })
            assertTrue("AdCollapseScripts memuat $k", src.none { "internal const val $k = " in it })
        }
        // v0.36.555 diet: jaringan pindah verbatim ke AdNetScripts.kt.
        val jaringan = lines("AdNetScripts.kt")
        for (k in listOf("CHALLENGE_JS", "NETFAIL_JS", "PUSH_JS")) {
            assertTrue("AdNetScripts tanpa $k", jaringan.any { "internal const val $k = " in it })
            assertTrue("AdCollapseScripts memuat $k", src.none { "internal const val $k = " in it })
        }
        // Susulan 551 + v0.36.556: COLLAPSE_JS bukan const (batas konstanta UTF8 JVM), empat potongan
        // bertema digabung saat object init. Pagarnya memastikan bentuk pecahannya tidak hilang.
        for (k in listOf("COLLAPSE_INTI_JS", "COLLAPSE_MELAYANG_JS", "COLLAPSE_BANNER_JS", "COLLAPSE_OWL_JS")) {
            assertTrue("COLLAPSE potongan $k", src.any { "private const val $k = " in it })
        }
        assertTrue("COLLAPSE_JS gabungan runtime", src.any { "internal val COLLAPSE_JS = COLLAPSE_INTI_JS + COLLAPSE_MELAYANG_JS + COLLAPSE_BANNER_JS + COLLAPSE_OWL_JS" in it })
    }
}
