package app.dumulbungkus

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.36.225 (Fase 4, langkah 1) dan v0.36.227 (langkah 2): progres Cek yang lama bukan global lagi. Extractor menerimanya
 * sebagai lambda `onProgress`; `Extractors` meneruskannya; `MainViewModel` yang memegang state-nya (`checkProgress`) dan
 * layar membacanya dari ViewModel. Objek global `CheckProgress` sudah dihapus.
 * Pagar sumber (gaya [PrefsBoundaryTest]): kalau merah, jangan hidupkan lagi state global; teruskan lewat lambda/ViewModel.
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

    @Test fun objekGlobalCheckProgressSudahTiada() {
        assertFalse(File(dir(), "CheckProgress.kt").exists())
        val hit = dir().walkTopDown().filter { it.extension == "kt" }
            .flatMap { f -> code(f).filter { "CheckProgress" in it }.asSequence() }.toList()
        assertEquals(emptyList<String>(), hit)
    }

    @Test fun driveExtractorHanyaMemakaiLambdaOnProgress() {
        assertEquals(2, code(File(dir(), "extract/DriveExtractor.kt")).count { "onProgress(" in it })
    }

    @Test fun progresDiteruskanFactoryDanDipegangViewModel() {
        assertTrue(code(File(dir(), "extract/Extractor.kt")).any { "onProgress = onProgress" in it })
        val vm = code(File(dir(), "ui/MainViewModel.kt"))
        assertTrue(vm.any { "Extractors(app, onProgress" in it })
        assertTrue(vm.any { "val checkProgress: StateFlow<String>" in it })
        // service membuat Extractors tanpa progres: tidak ada layar Cek di sana
        assertTrue(code(File(dir(), "download/DownloadService.kt")).any { "Extractors(this)" in it })
    }
}
