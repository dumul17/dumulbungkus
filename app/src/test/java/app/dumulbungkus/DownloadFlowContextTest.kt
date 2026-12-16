package app.dumulbungkus

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.36.216 (Fase 3, murnikan [DownloadFlow], P6): alur cuma butuh `Context`, bukan `ComponentActivity`.
 * Pagar sumber (gaya [DownloadFlowScopeTest]): kalau merah, pakai `ctx` di [DownloadFlow], jangan ambil Activity lagi.
 */
class DownloadFlowContextTest {
    private fun code(): List<String> {
        val d = listOf("src/main/java/app/dumulbungkus", "app/src/main/java/app/dumulbungkus").map { File(it) }.firstOrNull { it.isDirectory }
        return File(checkNotNull(d) { "sumber tidak ketemu dari ${File(".").absolutePath}" }, "download/DownloadFlow.kt").readLines().filterNot {
            val t = it.trim()
            t.startsWith("*") || t.startsWith("//") || t.startsWith("/*")
        }
    }

    @Test fun alurTidakMenyebutComponentActivity() {
        assertEquals(emptyList<String>(), code().filter { "ComponentActivity" in it })
    }

    @Test fun konstruktorCtxBertipeContext() {
        assertTrue(code().any { "private val ctx: Context" in it })
    }
}
