package app.dumulbungkus

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.36.218 (Fase 3, murnikan [DownloadFlow], P8a): kartu "Menyiapkan unduhan" lewat [PrepareSlot], bukan `vm.beginPrepare` dkk.
 * Pagar sumber (gaya [DownloadFlowDialogTest]): kalau merah, pakai `prepare.begin/stage/end/current` di [DownloadFlow].
 */
class DownloadFlowPrepareTest {
    private fun code(name: String = "DownloadFlow.kt"): List<String> {
        val d = listOf("src/main/java/app/dumulbungkus", "app/src/main/java/app/dumulbungkus").map { File(it) }.firstOrNull { it.isDirectory }
        return File(checkNotNull(d) { "sumber tidak ketemu dari ${File(".").absolutePath}" }, "download/$name").readLines().filterNot {
            val t = it.trim()
            t.startsWith("*") || t.startsWith("//") || t.startsWith("/*")
        }
    }

    @Test fun alurTidakMenyentuhPersiapanViewModel() {
        val bad = listOf("vm.beginPrepare", "vm.stagePrepare", "vm.endPrepare", "vm.preparing")
        assertEquals(emptyList<String>(), code().filter { l -> bad.any { it in l } })
    }

    @Test fun persiapanLewatSlot() {
        val c = code()
        assertTrue(code("StartFlow.kt").count { "prepare.begin(" in it } >= 1)
        assertTrue(c.count { "prepare.end(" in it } >= 1)
    }
}
