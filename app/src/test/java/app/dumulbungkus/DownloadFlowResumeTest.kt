package app.dumulbungkus

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.36.220 (Fase 3, murnikan [DownloadFlow], P8c): state dan pekerjaan Lanjutkan lewat [ResumeState], bukan `vm.resumeCtx` dkk.
 * Pagar sumber (gaya [DownloadFlowRetryTest]): kalau merah, pakai `resumeState.<anggota>` di [DownloadFlow].
 */
class DownloadFlowResumeTest {
    private fun code(name: String = "DownloadFlow.kt"): List<String> {
        val d = listOf("src/main/java/app/dumulbungkus", "app/src/main/java/app/dumulbungkus").map { File(it) }.firstOrNull { it.isDirectory }
        return File(checkNotNull(d) { "sumber tidak ketemu dari ${File(".").absolutePath}" }, "download/$name").readLines().filterNot {
            val t = it.trim()
            t.startsWith("*") || t.startsWith("//") || t.startsWith("/*")
        }
    }

    @Test fun alurTidakMenyentuhStateLanjutkanViewModel() {
        val bad = listOf(
            "vm.resumeCtx", "vm.resumeUi", "vm.pendingResume", "vm.pendingReselect", "vm.resumeBack", "vm.reselect",
            "vm.resumeFolder", "vm.reselectFolder", "vm.forcePickFolder", "vm.startResumeJob", "vm.cancelResumeJob",
        )
        assertEquals(emptyList<String>(), code().filter { l -> bad.any { it in l } })
    }

    @Test fun lanjutkanLewatSlot() {
        val c = code()
        assertTrue(code("StartFlow.kt").count { "resumeState.resumeCtx" in it } >= 1)
        assertTrue(c.count { "resumeState.resumeUi" in it } >= 1)
        // v0.36.316: startResumeJob ikut pindah ke ResumeFlow (batch 6)
        assertTrue(code("ResumeFlow.kt").count { "resumeState.startResumeJob(" in it } >= 1)
    }
}
