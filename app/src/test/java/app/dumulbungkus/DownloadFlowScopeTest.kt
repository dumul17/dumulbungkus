package app.dumulbungkus

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.36.215 (Fase 3, murnikan [DownloadFlow], P5): kerja berjalan di `uiScope` yang disuntik host, bukan `activity.lifecycleScope`.
 * Pagar sumber (gaya [DownloadFlowNoticeTest]): kalau merah, pakai `uiScope.launch` di [DownloadFlow].
 */
class DownloadFlowScopeTest {
    private fun code(name: String = "DownloadFlow.kt"): List<String> {
        val d = listOf("src/main/java/app/dumulbungkus", "app/src/main/java/app/dumulbungkus").map { File(it) }.firstOrNull { it.isDirectory }
        return File(checkNotNull(d) { "sumber tidak ketemu dari ${File(".").absolutePath}" }, "download/$name").readLines().filterNot {
            val t = it.trim()
            t.startsWith("*") || t.startsWith("//") || t.startsWith("/*")
        }
    }

    @Test fun alurTidakMengambilLifecycleScopeDariActivity() {
        assertEquals(emptyList<String>(), code().filter { "lifecycleScope" in it })
    }

    @Test fun launchAktivitasLewatUiScope() {
        assertTrue(code("StartFlow.kt").count { "uiScope.launch" in it } >= 1)
        assertEquals(emptyList<String>(), code().filter { "activity.lifecycleScope" in it })
    }
}
