package app.dumulbungkus

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.36.221 (Fase 3, murnikan [DownloadFlow], P8d): hasil Cek/link Beranda lewat [CheckState], bukan `vm.check` dkk.
 * Pagar sumber (gaya [DownloadFlowResumeTest]): kalau merah, pakai `checkState.<anggota>` di [DownloadFlow].
 */
class DownloadFlowCheckTest {
    private fun code(name: String = "DownloadFlow.kt"): List<String> {
        val d = listOf("src/main/java/app/dumulbungkus", "app/src/main/java/app/dumulbungkus").map { File(it) }.firstOrNull { it.isDirectory }
        return File(checkNotNull(d) { "sumber tidak ketemu dari ${File(".").absolutePath}" }, "download/$name").readLines().filterNot {
            val t = it.trim()
            t.startsWith("*") || t.startsWith("//") || t.startsWith("/*")
        }
    }

    @Test fun alurTidakMenyentuhStateCekViewModel() {
        val bad = listOf(
            "vm.check", "vm.tree", "vm.currentLink", "vm.selectedInfo", "vm.unionCount", "vm.selectOnly",
            "vm.clipOffer", "vm.linkText", "vm.rescan",
        )
        assertEquals(emptyList<String>(), code().filter { l -> bad.any { it in l } })
    }

    @Test fun cekLewatSlot() {
        assertTrue(code("SubmitFlow.kt").count { "checkState.check.value" in it } >= 1)
        // v0.36.316: Cek lewat Beranda ikut pindah ke ResumeFlow (batch 6)
        assertTrue(code("ResumeFlow.kt").count { "checkState.check(" in it } >= 1)
        assertTrue(code("StartFlow.kt").count { "checkState.selectedInfo(" in it } >= 1)
        assertTrue(code("SubmitFlow.kt").count { "checkState.currentLink" in it } >= 1)
    }
}
