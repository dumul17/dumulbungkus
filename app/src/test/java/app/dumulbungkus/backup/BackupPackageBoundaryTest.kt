package app.dumulbungkus.backup

import app.dumulbungkus.AkarSumber
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.36.356 (arah dependency, batch 3c): package `app.dumulbungkus.backup` (ekspor dan impor cadangan) berdiri sendiri, di atas
 * `storage` dan `extract`, bukan di dalam `storage` (persistensi harus daun). Isinya dikunci persis, dan impor dari luar package
 * dikunci di [bolehDariLuar]: boleh menyusut, jangan bertambah tanpa sengaja.
 */
class BackupPackageBoundaryTest {
    private val bolehDariLuar = setOf("extract.CookieStore", "extract.DriveAuth", "storage.Envelope", "storage.History", "storage.Prefs")

    private fun files() = AkarSumber.kt("backup").toList()

    @Test fun semuaBerkasBerpaketBackup() {
        for (f in files()) assertEquals(f.name, "package app.dumulbungkus.backup", f.readLines().first { it.startsWith("package ") })
    }

    @Test fun isiBackupLengkap() {
        assertEquals(listOf("Backup.kt"), files().map { it.name }.sorted())
    }

    @Test fun pbkdf2CadanganSekuatVaultDanBerkasLamaTetapTerbaca() {
        // v0.36.628: cadangan login dulu 120 ribu iterasi, vault 600 ribu/1,3 juta
        val k = files().single().readText()
        assertTrue("ITERATIONS_SHA256 = 600_000" in k)
        assertTrue("ITERATIONS_SHA1 = 1_300_000" in k)
        assertTrue("iter in 100_000..2_000_000" in k) // berkas lama 120 ribu masuk, SHA-1 baru 1,3 juta masuk
    }

    @Test fun imporRootTidakBertambah() {
        val pakai = files().flatMap { it.readLines() }
            .filter { it.startsWith("import app.dumulbungkus.") && !it.startsWith("import app.dumulbungkus.backup.") }
            .map { it.removePrefix("import app.dumulbungkus.").trim() }.toSet()
        assertEquals(emptySet<String>(), pakai - bolehDariLuar)
    }
}
