package app.dumulbungkus.download

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.36.315: bedah DownloadFlow batch 5. Lanjutkan bagian folder + rencana (ringkasan folder, zip hilang, rencana, dialog
 * struktur) tinggal di [ResumeFolder]; [DownloadFlow] cuma penerus pintu publiknya. Pagar sumber (gaya [BeginGateBoundaryTest]).
 */
class ResumeFolderBoundaryTest {
    private fun code(name: String): List<String> {
        val d = listOf("src/main/java/app/dumulbungkus/download", "app/src/main/java/app/dumulbungkus/download").map { File(it) }.firstOrNull { it.isDirectory }
        return File(checkNotNull(d) { "sumber tidak ketemu dari ${File(".").absolutePath}" }, name).readLines().filterNot {
            val t = it.trim()
            t.startsWith("*") || t.startsWith("//") || t.startsWith("/*")
        }
    }

    private val gates = listOf("runFolderSummary", "resumeFolderGo", "resumeFolderReselect", "resumeFolderPickOther", "resumeGonePick", "resumeGoneRemove", "structureUseZip", "structureKeepNow")
    private val internalDoors = listOf("continueResume", "applyKeepFromSession")
    private val movedPrivate = listOf("resumeWithPlan", "folderSummary")

    @Test fun alurTidakMemegangBadanResumeFolderLagi() {
        val flow = code("DownloadFlow.kt")
        assertEquals(emptyList<String>(), flow.filter { l -> (gates + internalDoors + movedPrivate).any { Regex("\\bfun $it\\(").containsMatchIn(l) && "folderResume." !in l } })
        assertEquals(emptyList<String>(), flow.filter { "FolderSummaries." in it || "DirReader(" in it || "FolderSink(" in it || "class FolderSummary" in it })
        assertEquals(emptyList<String>(), flow.filter { "dl.peekEntryNames" in it || "PendingDialog.Structure(" in it || "PendingDialog.ResumeFolder(" in it })
    }

    @Test fun pintuPublikDiteruskanDanPintuMasukLewatInstance() {
        val flow = code("DownloadFlow.kt")
        for (n in gates) assertTrue("pintu $n hilang", flow.any { Regex("\\bfun $n\\(").containsMatchIn(it) && "folderResume.$n(" in it })
        assertTrue(flow.any { "ResumeFolder(" in it })
        // pemanggil yang masih di DownloadFlow memanggil lewat instance, tidak ada panggilan telanjang
        assertEquals(emptyList<String>(), flow.filter { Regex("(?<![\\w.])(continueResume|applyKeepFromSession|resumeWithPlan)\\(").containsMatchIn(it) })
        // v0.36.316: pemanggil continueResume pindah ke ResumeFlow (batch 6)
        assertTrue(code("ResumeFlow.kt").count { "folderResume.continueResume(" in it } >= 4)
        // prepareCancel sengaja tidak ikut pindah (urusan kartu persiapan)
        assertTrue(flow.any { Regex("^\\s*fun prepareCancel\\(").containsMatchIn(it) })
    }

    @Test fun badanAdaDiResumeFolderTanpaIkatanTerlarang() {
        val r = code("ResumeFolder.kt")
        for (n in gates + internalDoors + movedPrivate) assertTrue("$n hilang dari ResumeFolder", r.any { Regex("\\bfun $n\\(").containsMatchIn(it) })
        assertTrue(r.none { Regex("\\bfun prepareCancel\\(").containsMatchIn(it) })
        assertTrue(r.any { "askThenPick()" in it })
        // Back dari pemilih membaca resumeBack: harus diset sebelum askThenPick di kedua jalur
        val src = r.joinToString("\n")
        assertTrue(src.indexOf("resumeState.resumeBack = d // v0.35.54: Back") < src.indexOf("askThenPick()"))
        assertEquals(2, r.count { "resumeState.resumeBack = d" in it })
        val bad = listOf("MainViewModel", "viewModelScope", "lifecycleScope", "ComponentActivity", "Toast", "vm.", "sessionsRev", "this@DownloadFlow")
        assertEquals(emptyList<String>(), r.filter { l -> bad.any { it in l } })
    }
}
