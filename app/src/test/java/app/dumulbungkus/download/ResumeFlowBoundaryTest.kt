package app.dumulbungkus.download

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** v0.36.316: bedah DownloadFlow batch 6. Pintu masuk Lanjutkan + hasil Cek tinggal di [ResumeFlow]; pagar sumber. */
class ResumeFlowBoundaryTest {
    private fun code(name: String): List<String> {
        val d = listOf("src/main/java/app/dumulbungkus/download", "app/src/main/java/app/dumulbungkus/download").map { File(it) }.firstOrNull { it.isDirectory }
        return File(checkNotNull(d) { "sumber tidak ketemu dari ${File(".").absolutePath}" }, name).readLines().filterNot {
            val t = it.trim()
            t.startsWith("*") || t.startsWith("//") || t.startsWith("/*")
        }
    }

    private val gates = listOf("showResumeIntro", "resumeIntroPick", "onOldZipPicked", "resumeFromSession", "resumeKnownGo", "resumeChoose", "resumeCancel", "resumeRetry", "resumeViaHome", "onCheckChanged", "onResumeChecked")
    private val moved = listOf("decideResume", "startAutoResume")

    @Test fun pintuPublikCumaPenerus() {
        val flow = code("DownloadFlow.kt")
        for (n in gates) assertTrue("pintu $n hilang", flow.any { Regex("^\\s*fun $n\\(").containsMatchIn(it) && "resume.$n(" in it })
        assertEquals(emptyList<String>(), flow.filter { l -> moved.any { Regex("\\bfun $it\\(").containsMatchIn(l) } })
    }

    @Test fun badanAdaDiResumeFlow() {
        val r = code("ResumeFlow.kt")
        for (n in gates + moved) assertTrue("$n hilang dari ResumeFlow", r.any { Regex("\\bfun $n\\(").containsMatchIn(it) })
    }

    @Test fun resumeFlowTanpaIkatanTerlarang() {
        val bad = listOf("MainViewModel", "viewModelScope", "lifecycleScope", "ComponentActivity", "Toast", "vm.", "sessionsRev", "PendingDownload")
        assertEquals(emptyList<String>(), code("ResumeFlow.kt").filter { l -> bad.any { it in l } })
    }
}
