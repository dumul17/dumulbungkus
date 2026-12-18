package app.dumulbungkus.storage

import app.dumulbungkus.AkarSumber
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * v0.36.233 (Fase 5): package `app.dumulbungkus.storage` (pemilik berkas prefs, riwayat, sesi). Impor dari luar package dikunci di
 * [bolehDariLuar]: boleh menyusut, jangan bertambah tanpa sengaja.
 * v0.36.360: `SniffHeaders` (header titipan per URL, dulu di browser) masuk storage (batch 5); daun, nol impor package app.
 */
class StoragePackageBoundaryTest {
    private val bolehDariLuar = setOf("core.BODY_PARSE_MAX", "core.LinkFinder", "core.ShareInfo", "core.Sources", "core.textCapped")

    private fun files() = AkarSumber.kt("storage").toList()

    @Test fun semuaBerkasBerpaketStorage() {
        for (f in files()) assertEquals(f.name, "package app.dumulbungkus.storage", f.readLines().first { it.startsWith("package ") })
    }

    @Test fun isiStorageLengkap() {
        assertEquals(listOf("AppPrefs.kt", "BrowserPrefs.kt", "History.kt", "Prefs.kt", "Sessions.kt", "SniffHeaders.kt", "Updater.kt"), files().map { it.name }.sorted())
    }

    @Test fun imporRootTidakBertambah() {
        val pakai = files().flatMap { it.readLines() }
            .filter { it.startsWith("import app.dumulbungkus.") && !it.startsWith("import app.dumulbungkus.storage.") }
            .map { it.removePrefix("import app.dumulbungkus.").trim() }.toSet()
        assertEquals(emptySet<String>(), pakai - bolehDariLuar)
    }
}
