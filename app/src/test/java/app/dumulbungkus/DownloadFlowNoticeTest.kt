package app.dumulbungkus

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * v0.36.214 (Fase 3, murnikan [DownloadFlow], P4): pesan singkat ke user lewat lambda `onNotice` dari host, bukan `Toast` langsung.
 * Pagar sumber (sama gaya [DownloadLauncherTest]): kalau merah, pakai `say(...)` di [DownloadFlow], jangan panggil Toast lagi.
 */
class DownloadFlowNoticeTest {
    private fun flowSource(): File {
        val d = listOf("src/main/java/app/dumulbungkus", "app/src/main/java/app/dumulbungkus").map { File(it) }.firstOrNull { it.isDirectory }
        return File(checkNotNull(d) { "sumber tidak ketemu dari ${File(".").absolutePath}" }, "download/DownloadFlow.kt")
    }

    private fun code(): List<String> = flowSource().readLines().filterNot {
        val t = it.trim()
        t.startsWith("*") || t.startsWith("//") || t.startsWith("/*")
    }

    @Test fun alurTidakMemanggilToast() {
        assertEquals(emptyList<String>(), code().filter { "Toast" in it })
    }

    @Test fun alurTidakMengimporWidget() {
        assertEquals(emptyList<String>(), code().filter { it.startsWith("import android.widget.") })
    }
}
