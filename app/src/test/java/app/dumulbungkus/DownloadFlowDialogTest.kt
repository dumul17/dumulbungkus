package app.dumulbungkus

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.36.217 (Fase 3, murnikan [DownloadFlow], P7): dialog keputusan lewat [DialogSlot], bukan `vm.pendingDialog`/`vm.offerDialog`.
 * Pagar sumber (gaya [DownloadFlowScopeTest]): kalau merah, pakai `dialogs.current` / `dialogs.offer(...)` di [DownloadFlow].
 */
class DownloadFlowDialogTest {
    private fun code(name: String = "DownloadFlow.kt"): List<String> {
        val d = listOf("src/main/java/app/dumulbungkus", "app/src/main/java/app/dumulbungkus").map { File(it) }.firstOrNull { it.isDirectory }
        return File(checkNotNull(d) { "sumber tidak ketemu dari ${File(".").absolutePath}" }, "download/$name").readLines().filterNot {
            val t = it.trim()
            t.startsWith("*") || t.startsWith("//") || t.startsWith("/*")
        }
    }

    @Test fun alurTidakMenyentuhDialogViewModel() {
        assertEquals(emptyList<String>(), code().filter { "vm.pendingDialog" in it || "vm.offerDialog" in it || "vm.drainDialog" in it })
    }

    @Test fun dialogLewatSlot() {
        assertTrue(code().count { "dialogs.current" in it } >= 1)
        assertTrue(code("StartFlow.kt").count { "dialogs.offer(" in it } >= 1)
    }
}
