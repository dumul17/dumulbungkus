package app.dumulbungkus

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.36.222 (Fase 3, murnikan [DownloadFlow], P8e): sisa ikatan ke ViewModel (scope kerja dan naiknya `sessionsRev`) lewat
 * [DownloadFlow]`.workScope` dan `onSessionsChanged`, jadi alur tidak memegang [MainViewModel] sama sekali.
 * Pagar sumber (gaya [DownloadFlowCheckTest]): kalau merah, pakai `workScope`/`onSessionsChanged` di [DownloadFlow].
 */
class DownloadFlowVmTest {
    private fun code(name: String = "DownloadFlow.kt"): List<String> {
        val d = listOf("src/main/java/app/dumulbungkus", "app/src/main/java/app/dumulbungkus").map { File(it) }.firstOrNull { it.isDirectory }
        return File(checkNotNull(d) { "sumber tidak ketemu dari ${File(".").absolutePath}" }, "download/$name").readLines().filterNot {
            val t = it.trim()
            t.startsWith("*") || t.startsWith("//") || t.startsWith("/*")
        }
    }

    @Test fun alurTidakMemegangViewModel() {
        val vmWord = Regex("""\bvm\b""")
        assertEquals(emptyList<String>(), code().filter { vmWord.containsMatchIn(it) })
        assertEquals(emptyList<String>(), code().filter { "MainViewModel" in it || "viewModelScope" in it || "sessionsRev" in it })
    }

    @Test fun kerjaDanCatatanLewatPintu() {
        // v0.36.311: kerja `workScope.launch` ikut pindah ke QueueControl/OldZipCleanup; alur cuma meneruskan pintunya
        val c = code()
        assertTrue(c.count { "workScope" in it } >= 1)
        assertTrue(code("SubmitFlow.kt").count { "onSessionsChanged()" in it } >= 1)
        assertTrue(code("QueueControl.kt").count { "workScope.launch" in it } >= 1)
        assertTrue(code("QueueControl.kt").count { "onSessionsChanged()" in it } >= 1)
    }
}
