package app.dumulbungkus.storage

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * v0.36.233 (Fase 5): package `app.dumulbungkus.storage` (pemilik berkas prefs, riwayat, sesi). Impor dari luar package dikunci di
 * [bolehDariLuar]: boleh menyusut, jangan bertambah tanpa sengaja.
 */
class StoragePackageBoundaryTest {
    private val bolehDariLuar = setOf("extract.BODY_PARSE_MAX", "extract.CookieStore", "extract.DriveAuth", "extract.LinkFinder", "extract.ShareInfo", "extract.Sources", "extract.textCapped")

    private fun dir(): File {
        val d = listOf("src/main/java/app/dumulbungkus/storage", "app/src/main/java/app/dumulbungkus/storage").map { File(it) }.firstOrNull { it.isDirectory }
        return checkNotNull(d) { "sumber tidak ketemu dari ${File(".").absolutePath}" }
    }

    private fun files() = dir().walkTopDown().filter { it.extension == "kt" }.toList()

    @Test fun semuaBerkasBerpaketStorage() {
        for (f in files()) assertEquals(f.name, "package app.dumulbungkus.storage", f.readLines().first { it.startsWith("package ") })
    }

    @Test fun isiStorageLengkap() {
        assertEquals(listOf("AppPrefs.kt", "Backup.kt", "BrowserPrefs.kt", "History.kt", "Prefs.kt", "Sessions.kt", "Updater.kt"), files().map { it.name }.sorted())
    }

    @Test fun imporRootTidakBertambah() {
        val pakai = files().flatMap { it.readLines() }
            .filter { it.startsWith("import app.dumulbungkus.") && !it.startsWith("import app.dumulbungkus.storage.") }
            .map { it.removePrefix("import app.dumulbungkus.").trim() }.toSet()
        assertEquals(emptySet<String>(), pakai - bolehDariLuar)
    }
}
