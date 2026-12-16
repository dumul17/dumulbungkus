package app.dumulbungkus.media

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.36.230 (Fase 5, pilot 1): package `app.dumulbungkus.media` (pilot TS v230; parser HLS/DASH + `AudioExtract` menyusul v231) berisi kode murni JDK/Android
 * yang tidak tahu sisa app. Pagar sumber (gaya [app.dumulbungkus.PrefsBoundaryTest]): berkas di folder `media/` harus berpaket
 * `app.dumulbungkus.media` dan tidak boleh mengimpor apa pun dari package induk `app.dumulbungkus` (kecuali sub-package media sendiri).
 * Kalau merah karena butuh tipe dari root, jangan buka impornya: bawa tipenya masuk ke `media` atau teruskan lewat parameter/lambda.
 */
class MediaPackageBoundaryTest {
    private fun dir(): File {
        val d = listOf("src/main/java/app/dumulbungkus/media", "app/src/main/java/app/dumulbungkus/media").map { File(it) }.firstOrNull { it.isDirectory }
        return checkNotNull(d) { "sumber tidak ketemu dari ${File(".").absolutePath}" }
    }

    private fun files() = dir().walkTopDown().filter { it.extension == "kt" }.toList()

    @Test fun semuaBerkasBerpaketMedia() {
        assertTrue(files().isNotEmpty())
        for (f in files()) assertEquals(f.name, "package app.dumulbungkus.media", f.readLines().first { it.startsWith("package ") })
    }

    @Test fun mediaTidakMengimporRoot() {
        val bad = files().flatMap { f ->
            f.readLines().filter { it.startsWith("import app.dumulbungkus.") && !it.startsWith("import app.dumulbungkus.media.") }.map { "${f.name}: $it" }
        }
        assertEquals(emptyList<String>(), bad)
    }

    @Test fun isiMediaLengkap() {
        assertEquals(listOf("AudioExtract.kt", "FbDash.kt", "HlsBudget.kt", "HlsIndex.kt", "HlsIo.kt", "HlsParser.kt", "RemuxCheck.kt", "TsMp4.kt", "TsRemux.kt"), files().map { it.name }.sorted())
    }
}
