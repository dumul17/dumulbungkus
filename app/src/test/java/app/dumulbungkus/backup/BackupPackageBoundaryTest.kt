package app.dumulbungkus.backup

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * v0.36.356 (arah dependency, batch 3c): package `app.dumulbungkus.backup` (ekspor dan impor cadangan) berdiri sendiri, di atas
 * `storage` dan `extract`, bukan di dalam `storage` (persistensi harus daun). Isinya dikunci persis, dan impor dari luar package
 * dikunci di [bolehDariLuar]: boleh menyusut, jangan bertambah tanpa sengaja.
 */
class BackupPackageBoundaryTest {
    private val bolehDariLuar = setOf("extract.CookieStore", "extract.DriveAuth", "storage.History", "storage.Prefs")

    private fun dir(): File {
        val d = listOf("src/main/java/app/dumulbungkus/backup", "app/src/main/java/app/dumulbungkus/backup").map { File(it) }.firstOrNull { it.isDirectory }
        return checkNotNull(d) { "sumber tidak ketemu dari ${File(".").absolutePath}" }
    }

    private fun files() = dir().walkTopDown().filter { it.extension == "kt" }.toList()

    @Test fun semuaBerkasBerpaketBackup() {
        for (f in files()) assertEquals(f.name, "package app.dumulbungkus.backup", f.readLines().first { it.startsWith("package ") })
    }

    @Test fun isiBackupLengkap() {
        assertEquals(listOf("Backup.kt"), files().map { it.name }.sorted())
    }

    @Test fun imporRootTidakBertambah() {
        val pakai = files().flatMap { it.readLines() }
            .filter { it.startsWith("import app.dumulbungkus.") && !it.startsWith("import app.dumulbungkus.backup.") }
            .map { it.removePrefix("import app.dumulbungkus.").trim() }.toSet()
        assertEquals(emptySet<String>(), pakai - bolehDariLuar)
    }
}
