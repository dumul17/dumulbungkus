package app.dumulbungkus.download

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.36.314: bedah DownloadFlow batch 4. Gerbang dialog sebelum antre (MP4, nama bentrok, Wi-Fi, ruang) tinggal di
 * [BeginGate]; [DownloadFlow] cuma penerus jawaban dialognya. Pagar sumber (gaya [AutoZipFlowBoundaryTest]).
 */
class BeginGateBoundaryTest {
    private fun code(name: String): List<String> {
        val d = listOf("src/main/java/app/dumulbungkus/download", "app/src/main/java/app/dumulbungkus/download").map { File(it) }.firstOrNull { it.isDirectory }
        return File(checkNotNull(d) { "sumber tidak ketemu dari ${File(".").absolutePath}" }, name).readLines().filterNot {
            val t = it.trim()
            t.startsWith("*") || t.startsWith("//") || t.startsWith("/*")
        }
    }

    private val answers = listOf("clashChoose", "clashCancel", "spaceContinue", "spaceCancel", "wifiChoose", "wifiCancel", "mp4Choose", "mp4Cancel")

    @Test fun alurTidakMemegangGerbangLagi() {
        val flow = code("DownloadFlow.kt")
        assertEquals(emptyList<String>(), flow.filter { Regex("\\bfun (begin|askClash)\\(").containsMatchIn(it) })
        assertEquals(emptyList<String>(), flow.filter { "mp4Asked" in it || "clashAsked" in it || "PendingDialog.Wifi(" in it || "PendingDialog.Mp4(" in it || "PendingDialog.Clash(" in it })
        assertEquals(emptyList<String>(), flow.filter { "probe.clashingNames" in it || "NetworkCheck." in it })
    }

    @Test fun jawabanDialogDiteruskanKeGerbang() {
        val flow = code("DownloadFlow.kt")
        for (n in answers) {
            assertTrue("pintu $n hilang", flow.any { Regex("^\\s*fun $n\\(").containsMatchIn(it) && "gate.$n(" in it })
        }
        assertTrue(flow.any { "BeginGate(" in it })
        // semua pintu masuk ke gerbang lewat instance, tidak ada begin() telanjang
        assertEquals(emptyList<String>(), flow.filter { Regex("(?<![\\w.])begin\\(").containsMatchIn(it) })
    }

    @Test fun badanAdaDiBeginGateTanpaIkatanTerlarang() {
        val g = code("BeginGate.kt")
        for (n in listOf("begin", "askClash") + answers) {
            assertTrue("$n hilang dari BeginGate", g.any { Regex("\\bfun $n\\(").containsMatchIn(it) })
        }
        // urutan dialog dan flag penjaga pertanyaan ganda ikut apa adanya
        val src = g.joinToString("\n")
        assertTrue(src.indexOf("PendingDialog.Mp4(") < src.indexOf("askClash(uri, info, retry, items, ctx, convertMp4)"))
        assertTrue(src.indexOf("askClash(uri, info, retry, items, ctx, convertMp4)") < src.indexOf("PendingDialog.Wifi(uri"))
        assertTrue(g.any { "!mp4Asked" in it } && g.any { "!clashAsked" in it })
        // kalau batal: autoMerge dikosongkan, zip kosong dibuang hanya di mode zip
        assertEquals(5, g.count { "retryState.autoMerge = null" in it })
        assertEquals(2, g.count { "if (!d.toFolder) probe.discardEmptyZip(d.uri)" in it })
        val bad = listOf("MainViewModel", "viewModelScope", "lifecycleScope", "ComponentActivity", "Toast", "vm.", "sessionsRev")
        assertEquals(emptyList<String>(), g.filter { l -> bad.any { it in l } })
    }
}
