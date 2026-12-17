package app.dumulbungkus.download

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.36.313: bedah DownloadFlow batch 3. Mode zip tanpa pemilih lokasi tinggal di [AutoZipFlow]; [DownloadFlow] cuma
 * penerus tiga pintunya. Pagar sumber (gaya [QueueControlBoundaryTest]).
 */
class AutoZipFlowBoundaryTest {
    private fun code(name: String): List<String> {
        val d = listOf("src/main/java/app/dumulbungkus/download", "app/src/main/java/app/dumulbungkus/download").map { File(it) }.firstOrNull { it.isDirectory }
        return File(checkNotNull(d) { "sumber tidak ketemu dari ${File(".").absolutePath}" }, name).readLines().filterNot {
            val t = it.trim()
            t.startsWith("*") || t.startsWith("//") || t.startsWith("/*")
        }
    }

    @Test fun alurTidakMemegangBadanZipOtomatisLagi() {
        val flow = code("DownloadFlow.kt")
        assertEquals(emptyList<String>(), flow.filter { "sealed interface AutoZip" in it || Regex("\\bfun prepareAutoZip\\(").containsMatchIn(it) })
        assertEquals(emptyList<String>(), flow.filter { "prepare_stage_zip" in it || "zip_folder_use" in it })
    }

    @Test fun pintuPublikAlurMeneruskanKeAutoZip() {
        val flow = code("DownloadFlow.kt")
        for (n in listOf("startZipAuto", "startZipRetryAuto", "onZipFolderPicked")) {
            assertTrue("pintu $n hilang", flow.any { Regex("^\\s*fun $n\\(").containsMatchIn(it) && "autoZip.$n(" in it })
        }
        assertTrue(flow.any { "AutoZipFlow(" in it })
    }

    @Test fun badanAdaDiAutoZipFlowTanpaIkatanTerlarang() {
        val a = code("AutoZipFlow.kt")
        for (n in listOf("startZipAuto", "startZipRetryAuto", "onZipFolderPicked", "prepareAutoZip")) {
            assertTrue("$n hilang dari AutoZipFlow", a.any { Regex("\\bfun $n\\(").containsMatchIn(it) })
        }
        assertTrue(a.any { "sealed interface AutoZip" in it })
        // kartu persiapan kedua jalur tanpa Batal (job null), zip kosong dibuat di tengah tahap
        assertEquals(2, a.count { "prepare.begin(" in it && it.trim().endsWith("null)") })
        val bad = listOf("MainViewModel", "viewModelScope", "lifecycleScope", "ComponentActivity", "Toast", "vm.", "sessionsRev")
        assertEquals(emptyList<String>(), a.filter { l -> bad.any { it in l } })
    }
}
