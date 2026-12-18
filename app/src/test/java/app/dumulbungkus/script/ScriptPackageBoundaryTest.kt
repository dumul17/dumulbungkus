package app.dumulbungkus.script

import app.dumulbungkus.AkarSumber
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.36.357 (arah dependency, batch 4): package `app.dumulbungkus.script` = registry skrip JS (pegangan skrip awal dokumen dan
 * jembatan WebMessageListener), daun baru di bawah `browser` dan `adblock`. Isinya dikunci persis, dan `script/` tidak mengimpor
 * package app lain sama sekali; berkas baru masuk hanya lewat keputusan sengaja (perbarui [isi]). Bukan `core/`: `ScriptRegistry`
 * membawa `WebView` dan androidx.webkit, sedangkan `core/` dijaga murni.
 * v0.36.379 (multi-module, script): ketiga berkas pindah verbatim ke modul Gradle `:script` (`script/src/main/java/...`). Modul ini daun
 * betulan: tanpa `project(...)` (tidak bergantung :core maupun :app), satu-satunya dependensi androidx.webkit, terdaftar di settings.
 */
class ScriptPackageBoundaryTest {
    private val isi = listOf("ScriptBridges.kt", "ScriptHandles.kt", "ScriptRegistry.kt")

    private fun files() = AkarSumber.kt("script").toList()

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

    /** Akar modul = tujuh tingkat di atas berkas (`<modul>/src/main/java/app/dumulbungkus/script/X.kt`). */
    private fun modul(): java.io.File {
        var d = AkarSumber.berkas("script/ScriptRegistry.kt")
        repeat(7) { d = d.parentFile }
        return d
    }

    @Test fun berkasScriptHidupDiModulScript() {
        assertEquals("script", modul().name)
        for (f in files()) assertTrue(f.path, f.absoluteFile.startsWith(modul().absoluteFile))
    }

    @Test fun modulScriptDaunTanpaProjectLain() {
        val build = java.io.File(modul(), "build.gradle.kts").readText()
        assertFalse("modul :script tidak boleh bergantung pada modul lain", Regex("""\bproject\s*\(""").containsMatchIn(build.lines().filterNot { it.trim().startsWith("//") }.joinToString("\n")))
        assertTrue(build.contains("androidx.webkit:webkit"))
        val settings = java.io.File(modul().parentFile, "settings.gradle.kts").readText()
        assertTrue(settings.contains("\":script\""))
    }
}
