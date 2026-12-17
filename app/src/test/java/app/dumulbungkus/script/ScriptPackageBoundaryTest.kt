package app.dumulbungkus.script

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * v0.36.357 (arah dependency, batch 4): package `app.dumulbungkus.script` = registry skrip JS (pegangan skrip awal dokumen dan
 * jembatan WebMessageListener), daun baru di bawah `browser` dan `adblock`. Isinya dikunci persis, dan `script/` tidak mengimpor
 * package app lain sama sekali; berkas baru masuk hanya lewat keputusan sengaja (perbarui [isi]). Bukan `core/`: `ScriptRegistry`
 * membawa `WebView` dan androidx.webkit, sedangkan `core/` dijaga murni.
 */
class ScriptPackageBoundaryTest {
    private val isi = listOf("ScriptBridges.kt", "ScriptHandles.kt", "ScriptRegistry.kt")

    private fun dir(): File {
        val d = listOf("src/main/java/app/dumulbungkus/script", "app/src/main/java/app/dumulbungkus/script").map { File(it) }.firstOrNull { it.isDirectory }
        return checkNotNull(d) { "sumber tidak ketemu dari ${File(".").absolutePath}" }
    }

    private fun files() = dir().walkTopDown().filter { it.extension == "kt" }.toList()

    @Test fun semuaBerkasBerpaketScript() {
        for (f in files()) assertEquals(f.name, "package app.dumulbungkus.script", f.readLines().first { it.startsWith("package ") })
    }

    @Test fun isiScriptLengkap() {
        assertEquals(isi, files().map { it.name }.sorted())
    }

    @Test fun scriptDaunTidakMengimporPackageApp() {
        val pakai = files().flatMap { f -> f.readLines().filter { it.startsWith("import app.dumulbungkus.") }.map { "${f.name}: ${it.trim()}" } }
        assertEquals(emptyList<String>(), pakai)
    }
}
