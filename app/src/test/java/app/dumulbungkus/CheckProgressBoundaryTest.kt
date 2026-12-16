package app.dumulbungkus

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.36.225 (Fase 4, P4b langkah 1): extractor tidak boleh menulis `CheckProgress` (state global layar) langsung; progres Cek
 * masuk lewat lambda `onProgress` yang disambung `Extractors`. Penulis `CheckProgress.set` sah hanya `MainViewModel` dan
 * penyambung di `Extractor.kt`. Pagar sumber (gaya [PrefsBoundaryTest]): kalau merah, teruskan lewat lambda, jangan balikkan ke global.
 */
class CheckProgressBoundaryTest {
    private fun dir(): File {
        val d = listOf("src/main/java/app/dumulbungkus", "app/src/main/java/app/dumulbungkus").map { File(it) }.firstOrNull { it.isDirectory }
        return checkNotNull(d) { "sumber tidak ketemu dari ${File(".").absolutePath}" }
    }

    private fun code(f: File): List<String> = f.readLines().filterNot {
        val t = it.trim()
        t.startsWith("*") || t.startsWith("//") || t.startsWith("/*")
    }

    @Test fun driveExtractorTidakTahuCheckProgress() {
        assertEquals(emptyList<String>(), code(File(dir(), "DriveExtractor.kt")).filter { "CheckProgress" in it })
        assertTrue(code(File(dir(), "DriveExtractor.kt")).count { "onProgress(" in it } == 2)
    }

    @Test fun penulisProgresHanyaViewModelDanPenyambung() {
        val writers = dir().walkTopDown().filter { it.extension == "kt" && it.name != "CheckProgress.kt" }
            .filter { f -> code(f).any { "CheckProgress.set(" in it } }
            .map { it.name }.sorted().toList()
        assertEquals(listOf("Extractor.kt", "MainViewModel.kt"), writers)
    }
}
