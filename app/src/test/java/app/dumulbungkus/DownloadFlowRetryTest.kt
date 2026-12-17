package app.dumulbungkus

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.36.219 (Fase 3, murnikan [DownloadFlow], P8b): state coba ulang/gabung zip lewat [RetryState], bukan `vm.retryInfo` dkk.
 * Pagar sumber (gaya [DownloadFlowPrepareTest]): kalau merah, pakai `retryState.<anggota>` di [DownloadFlow].
 */
class DownloadFlowRetryTest {
    private fun code(name: String = "DownloadFlow.kt"): List<String> {
        val d = listOf("src/main/java/app/dumulbungkus", "app/src/main/java/app/dumulbungkus").map { File(it) }.firstOrNull { it.isDirectory }
        return File(checkNotNull(d) { "sumber tidak ketemu dari ${File(".").absolutePath}" }, "download/$name").readLines().filterNot {
            val t = it.trim()
            t.startsWith("*") || t.startsWith("//") || t.startsWith("/*")
        }
    }

    @Test fun alurTidakMenyentuhStateRetryViewModel() {
        val bad = listOf("vm.retryInfo", "vm.autoMerge", "vm.redoSource", "vm.redoName", "vm.pendingName")
        assertEquals(emptyList<String>(), code().filter { l -> bad.any { it in l } })
    }

    @Test fun stateRetryLewatSlot() {
        val c = code()
        assertTrue(code("StartFlow.kt").count { "retryState.retryInfo" in it } >= 1)
        assertTrue(c.count { "retryState.autoMerge" in it } >= 1)
        // v0.36.315: `pendingName` dipasang di resumeWithPlan yang pindah ke ResumeFolder (batch 5); tempat lain tak berubah
        assertTrue(code("ResumeFolder.kt").count { "retryState.pendingName" in it } >= 1)
    }
}
