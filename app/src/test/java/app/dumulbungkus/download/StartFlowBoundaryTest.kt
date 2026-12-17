package app.dumulbungkus.download

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** v0.36.318: bedah DownloadFlow batch 7. Mulai unduhan + coba ulang tinggal di [StartFlow]; pagar sumber. */
class StartFlowBoundaryTest {
    private fun code(name: String): List<String> {
        val d = listOf("src/main/java/app/dumulbungkus/download", "app/src/main/java/app/dumulbungkus/download").map { File(it) }.firstOrNull { it.isDirectory }
        return File(checkNotNull(d) { "sumber tidak ketemu dari ${File(".").absolutePath}" }, name).readLines().filterNot {
            val t = it.trim()
            t.startsWith("*") || t.startsWith("//") || t.startsWith("/*")
        }
    }

    private val gates = listOf("startZip", "startFolderAt", "startFolderRetry", "redoZipName", "redoFull", "retryZipName", "startFolder")

    @Test fun pintuPublikCumaPenerus() {
        val flow = code("DownloadFlow.kt")
        for (n in gates) assertTrue("pintu $n hilang", flow.any { Regex("^\\s*fun $n\\(").containsMatchIn(it) && "start.$n(" in it })
    }

    @Test fun badanAdaDiStartFlow() {
        val r = code("StartFlow.kt")
        for (n in gates) assertTrue("$n hilang dari StartFlow", r.any { Regex("\\bfun $n\\(").containsMatchIn(it) })
    }

    @Test fun startFlowTanpaIkatanTerlarang() {
        val bad = listOf("MainViewModel", "viewModelScope", "lifecycleScope", "ComponentActivity", "Toast", "vm.", "sessionsRev", "PendingDownload", "this@DownloadFlow")
        assertEquals(emptyList<String>(), code("StartFlow.kt").filter { l -> bad.any { it in l } })
    }
}
