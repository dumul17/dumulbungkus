package app.dumulbungkus.storage

import app.dumulbungkus.AkarSumber
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.36.233 (Fase 5): package `app.dumulbungkus.storage` (pemilik berkas prefs, riwayat, sesi). Impor dari luar package dikunci di
 * [bolehDariLuar]: boleh menyusut, jangan bertambah tanpa sengaja.
 * v0.36.360: `SniffHeaders` (header titipan per URL, dulu di browser) masuk storage (batch 5); daun, nol impor package app.
 * v0.36.382 (multi-module, storage): ketujuh berkas pindah verbatim ke modul Gradle `:storage` (`storage/src/main/java/...`). Satu-satunya
 * perubahan produksi: `Updater.compareVersions` dari `internal` jadi public (dipakai ComposeHostActivity di :app; `internal` tidak tembus modul).
 * v0.36.476 (tema ekspor-impor, patch 3): `TemaStore` (tema tersimpan + satu-satunya penulis `core.ActivePalette.current`) masuk storage; storage>core 7 -> 10.
 * v0.36.477 (tema mode sistem): `TemaStore` membaca `core.TemaMode`/`core.paletBawaan`; storage>core 10 -> 12.
 */
class StoragePackageBoundaryTest {
    private val bolehDariLuar = setOf("core.ActivePalette", "core.BODY_PARSE_MAX", "core.DownloadDns", "core.LinkFinder", "core.OwnedHeaders", "core.ShareInfo", "core.Sources", "core.TemaMode", "core.ThemeJson", "core.ThemePalette", "core.paletBawaan", "core.textCapped")

    private fun files() = AkarSumber.kt("storage").toList()

    @Test fun semuaBerkasBerpaketStorage() {
        for (f in files()) assertEquals(f.name, "package app.dumulbungkus.storage", f.readLines().first { it.startsWith("package ") })
    }

    @Test fun isiStorageLengkap() {
        assertEquals(listOf("AppPrefs.kt", "BrowserPrefs.kt", "Envelope.kt", "History.kt", "Prefs.kt", "SafPerms.kt", "Sessions.kt", "SniffHeaders.kt", "TemaStore.kt", "Updater.kt"), files().map { it.name }.sorted())
    }

    @Test fun imporRootTidakBertambah() {
        val pakai = files().flatMap { it.readLines() }
            .filter { it.startsWith("import app.dumulbungkus.") && !it.startsWith("import app.dumulbungkus.storage.") }
            .map { it.removePrefix("import app.dumulbungkus.").trim() }.toSet()
        assertEquals(emptySet<String>(), pakai - bolehDariLuar)
    }

    /** Akar modul = tujuh tingkat di atas berkas (`<modul>/src/main/java/app/dumulbungkus/storage/X.kt`). */
    private fun modul(): java.io.File {
        var d = AkarSumber.berkas("storage/Prefs.kt")
        repeat(7) { d = d.parentFile }
        return d
    }

    @Test fun berkasStorageHidupDiModulStorage() {
        assertEquals("storage", modul().name)
        for (f in files()) assertTrue(f.path, f.absoluteFile.startsWith(modul().absoluteFile))
    }

    @Test fun modulStorageHanyaBergantungCore() {
        val build = java.io.File(modul(), "build.gradle.kts").readLines().filterNot { it.trim().startsWith("//") }.joinToString("\n")
        val proyek = Regex("""project\s*\(\s*"([^"]+)"\s*\)""").findAll(build).map { it.groupValues[1] }.toList()
        assertEquals(listOf(":core"), proyek)
        // v0.36.384: wajib `api`, bukan `implementation` — tipe core bocor di tanda tangan publik modul ini.
        assertTrue("dependensi :core harus api(project(\":core\"))", build.contains("api(project(\":core\"))"))
        val settings = java.io.File(modul().parentFile, "settings.gradle.kts").readText()
        assertTrue(settings.contains("\":storage\""))
    }
}
