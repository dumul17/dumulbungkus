package app.dumulbungkus.vault

import app.dumulbungkus.AkarSumber
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.36.395 (password manager, batch 2): package `app.dumulbungkus.vault` (inti vault, lapisan 3 sejajar `backup`/`download`). Isinya
 * dikunci persis; impor dari package app lain dikunci di [bolehDariLuar] (boleh menyusut, jangan bertambah tanpa sengaja); dan
 * paket ini TIDAK memakai API Android sama sekali (murni JVM: bisa diuji penuh di unit test, tidak bisa membocorkan kunci ke
 * Log/Context). Pemasangan ke Android (folder privat, jam elapsedRealtime, UI) hidup di package lain pada batch berikutnya.
 * v0.36.397 (batch 3): tambah [VaultForm], [VaultSearch], [ClipGuard], [SecretChars] (logika murni yang dipakai UI; pemasangan Android-nya di `ui/`).
 * v0.36.398 (batch 4 inti): tambah [VaultExport], [VaultMerge] (ekspor/impor terenkripsi + gabung deterministik, tanpa UI/SAF).
 * v0.36.399 (batch 4b): tambah [TransferFiles] (nama berkas ekspor, baca berkas impor berbatas, kolom beda bentrokan; bagian murni UI SAF).
 * v0.36.400 (batch 5 capture): tambah [CaptureClassify] (parse payload, klasifikasi, pending username, rem prompt; murni).
 * v0.36.404 (sisipan impor CSV): tambah [VaultCsv] (parser CSV Brave/Chrome murni; impor saja, ekspor CSV tidak ada).
 */
class VaultPackageBoundaryTest {
    private val isi = listOf("AutoLock.kt", "AutofillFill.kt", "CaptureClassify.kt", "ClipGuard.kt", "MasterPolicy.kt", "PasswordGenerator.kt", "SecretChars.kt", "TransferFiles.kt", "Vault.kt", "VaultCodec.kt", "VaultCsv.kt", "VaultEntry.kt", "VaultExport.kt", "VaultFile.kt", "VaultForm.kt", "VaultMerge.kt", "VaultOrigin.kt", "VaultSearch.kt", "VaultStore.kt")
    private val bolehDariLuar = setOf("core.CatatanDebug", "core.UrlHost", "storage.Envelope")

    private fun files() = AkarSumber.kt("vault").toList()

    @Test fun semuaBerkasBerpaketVault() {
        for (f in files()) assertEquals(f.name, "package app.dumulbungkus.vault", f.readLines().first { it.startsWith("package ") })
    }

    @Test fun isiVaultLengkap() {
        assertEquals(isi, files().map { it.name }.sorted())
    }

    @Test fun imporRootTidakBertambah() {
        val pakai = files().flatMap { it.readLines() }
            .filter { it.startsWith("import app.dumulbungkus.") && !it.startsWith("import app.dumulbungkus.vault.") }
            .map { it.removePrefix("import app.dumulbungkus.").trim() }.toSet()
        assertEquals(emptySet<String>(), pakai - bolehDariLuar)
    }

    @Test fun tanpaApiAndroidDanTanpaLog() {
        val android = files().flatMap { f -> f.readLines().filter { it.trim().startsWith("import android.") || it.trim().startsWith("import androidx.") }.map { "${f.name}: ${it.trim()}" } }
        assertEquals(emptyList<String>(), android)
        val log = files().filter { f -> f.readLines().filterNot { it.trim().startsWith("*") || it.trim().startsWith("//") }.any { Regex("""\b(Log\.|println\(|printStackTrace)""").containsMatchIn(it) } }.map { it.name }
        assertEquals(emptyList<String>(), log)
    }

    @Test fun vaultTidakAdaDiLapisanDiBawahBackupDanTidakMengimporBackup() {
        assertTrue(files().none { f -> f.readLines().any { it.startsWith("import app.dumulbungkus.backup.") } })
    }
}
