package app.dumulbungkus.ui

import app.dumulbungkus.AkarSumber
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.36.397 (password manager, batch 3): pagar sumber untuk UI vault. Perilaku Android (FLAG_SECURE, clipboard) tidak bisa diuji di
 * JVM, jadi yang dikunci di sini adalah keberadaan aturan keamanannya di teks sumber supaya tidak hilang diam-diam saat refaktor.
 */
class VaultUiBoundaryTest {
    private fun src(n: String) = AkarSumber.berkas("ui/$n").readText()

    private fun kode(n: String) = src(n).replace(Regex("/\\*.*?\\*/", RegexOption.DOT_MATCHES_ALL), "").replace(Regex("//.*"), "")

    // v0.36.400 (batch 5): VaultHolder pindah ke package vaultsession; pagarnya dibaca dari sana di kataSandiUtamaHanyaLewatSecretChars
    // v0.36.622: VaultClip pindah ke vaultsession (bersama ui+browser) supaya fokus BrowserActivity bisa melaporkannya
    private val berkasVault = listOf("VaultActivity.kt", "VaultScreen.kt", "VaultTransfer.kt")

    private fun manifest(): String {
        val f = AkarSumber.akarSemua().map { File(it, "../../../AndroidManifest.xml") }.firstOrNull { it.isFile }
        return checkNotNull(f) { "AndroidManifest.xml :app tidak ketemu" }.readText()
    }

    @Test fun activityVaultTidakDiekspor() {
        val m = manifest()
        val i = m.indexOf("android:name=\".ui.VaultActivity\"")
        assertTrue("VaultActivity tidak terdaftar", i > 0)
        val tag = m.substring(i, m.indexOf("/>", i))
        assertTrue(tag, "android:exported=\"false\"" in tag)
        assertFalse(tag, "intent-filter" in tag)
    }

    /** String br_capture_saved_not_durable menyuruh tekan Simpan tanpa mengubah apa pun: jalur itu tidak boleh disaring. */
    @Test fun simpanTanpaUbahTetapSampaiKeVault() {
        val k = kode("VaultScreen.kt").replace(Regex("\\s+"), " ")
        assertTrue("tombol Simpan berubah",
            ("MessageText(message) Button( onClick = { when (val r = VaultForm.validate(title, origin, username, password, notes)) { " +
            "is VaultForm.Result.Bad -> bad = r is VaultForm.Result.Ok -> onSave(r.fields) } }, enabled = !busy, " +
            "modifier = Modifier.fillMaxWidth(), ) { Text(stringResource(R.string.vault_save)) }") in k)
        assertTrue("jalur onSave berubah",
            ("onSave = { f -> scope.launch { busy = true message = null try { val r = withContext(Dispatchers.IO) { " +
            "if (p.id == null) { vault.add(f.title, f.origin, f.username, f.password, f.notes) } else { " +
            "vault.update(p.id, f.title, f.origin, f.username, f.password, f.notes, p.updatedAt) } } when (r) {") in k)
        assertTrue("busy layar entri berubah",
            "existing = p.id?.let { id -> entries.firstOrNull { it.id == id } }, busy = busy," in k)
    }

    @Test fun flagSecureDipasangSebelumKonten() {
        val k = kode("VaultActivity.kt")
        val secure = k.indexOf("FLAG_SECURE")
        val konten = k.indexOf("setContent {")
        assertTrue("FLAG_SECURE wajib ada", secure > 0)
        assertTrue("FLAG_SECURE harus sebelum setContent", secure < konten)
        assertTrue("IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS" in k)
    }

    @Test fun finishMengunciVault() {
        val k = kode("VaultActivity.kt")
        assertTrue("isFinishing" in k && ".lock()" in k)
        assertTrue("onBackground()" in k)
        // v0.36.413: "Tidak pernah" menjaga sesi sesudah keluar layar; catatan latar tidak dibuat saat finish
        assertTrue("autoLock.never" in k)
        assertTrue("if (!isFinishing)" in k)
    }

    @Test fun semuaDialogMemakaiSecureOn() {
        for (n in listOf("VaultScreen.kt", "VaultTransfer.kt")) {
            val k = kode(n)
            val dialog = Regex("AlertDialog\\(").findAll(k).count()
            val aman = Regex("properties\\s*=\\s*SecureDialog").findAll(k).count()
            assertTrue("$n tanpa dialog", dialog > 0)
            assertEquals("tiap AlertDialog di $n wajib properties = SecureDialog", dialog, aman)
        }
        assertTrue("SecureFlagPolicy.SecureOn" in kode("VaultScreen.kt"))
    }

    @Test fun rahasiaTidakMasukSavedState() {
        for (n in berkasVault) assertFalse("$n memakai rememberSaveable", "rememberSaveable" in kode(n))
    }

    @Test fun kataSandiUtamaHanyaLewatSecretChars() {
        for (n in berkasVault) assertFalse("$n memanggil toCharArray langsung", "toCharArray" in kode(n))
        val h = AkarSumber.berkas("vaultsession/VaultHolder.kt").readText()
            .replace(Regex("/\\*.*?\\*/", RegexOption.DOT_MATCHES_ALL), "").replace(Regex("//.*"), "")
        assertEquals(4, Regex("SecretChars\\.use\\(").findAll(h).count()) // create, unlock, changeMaster (2)
    }

    @Test fun operasiPbkdf2DiThreadIo() {
        val k = kode("VaultScreen.kt")
        for (op in listOf("VaultHolder.create(", "VaultHolder.unlock(", "VaultHolder.changeMaster(")) {
            val i = k.indexOf(op)
            assertTrue("$op tidak ada", i > 0)
            assertTrue("$op harus di withContext(Dispatchers.IO)", k.substring(maxOf(0, i - 60), i).contains("Dispatchers.IO"))
        }
    }

    @Test fun clipboardSensitifDanDibersihkan() {
        val k = AkarSumber.berkas("vaultsession/VaultClip.kt").readText()
        assertTrue("android.content.extra.IS_SENSITIVE" in k)
        assertTrue("ClipGuard" in k && "evaluate(" in k)
        assertTrue("clearPrimaryClip" in k)
        assertTrue("onFocus" in kode("ComposeHostActivity.kt") && "VaultClip.onFocus" in kode("ComposeHostActivity.kt"))
        val browser = AkarSumber.berkas("browser/BrowserActivity.kt").readText()
        assertTrue("onWindowFocusChanged" in browser && "VaultClip.onFocus" in browser)
    }

    /** v0.36.399 (batch 4b): aturan keamanan UI ekspor/impor yang tidak bisa diuji di JVM dikunci di teks sumbernya. */
    @Test fun eksporDisegelSebelumPemilihDibukaDanDiThreadIo() {
        val k = kode("VaultTransfer.kt")
        val segel = k.indexOf("withContext(Dispatchers.IO) { seal(")
        val pemilih = k.indexOf("launchCreate(TransferFiles.fileName(")
        assertTrue("seal di thread IO tidak ada", segel > 0)
        assertTrue("pemilih berkas tidak ada", pemilih > 0)
        assertTrue("berkas harus disegel SEBELUM pemilih dibuka (kunci otomatis tidak boleh membatalkan ekspor yang sudah jalan)", segel < pemilih)
        assertTrue("vault.export( harus di dalam seal(", k.indexOf("vault.export(") > k.indexOf("private fun seal("))
    }

    @Test fun kataSandiEksporDiperingatkanKalauSamaDenganUtama() {
        val k = kode("VaultTransfer.kt")
        assertTrue("masterMatches(" in k)
        assertTrue("SameAsMaster" in k)
        assertTrue("allowSame" in k)
    }

    @Test fun kataSandiEksporImporLewatSecretCharsDanTanpaIterasiDariUi() {
        val k = kode("VaultTransfer.kt")
        assertTrue(Regex("SecretChars\\.use\\(pass\\)").findAll(k).count() >= 2) // ekspor (seal) dan impor (open)
        assertTrue("VaultExport.open(" in k)
        val buka = k.indexOf("VaultExport.open(")
        assertTrue("VaultExport.open( harus di thread IO", k.substring(maxOf(0, buka - 120), buka).contains("Dispatchers.IO"))
        assertFalse("UI tidak boleh mengoper iterasi sendiri", "iterations" in k || "MIN_ITERATIONS" in k)
    }

    @Test fun imporDiperiksaStrukturDanBatasUkuranSebelumKataSandi() {
        val k = kode("VaultTransfer.kt")
        val baca = k.indexOf("private fun read(")
        assertTrue(baca > 0)
        assertTrue("TransferFiles.readLimited(" in k.substring(baca))
        assertTrue("VaultExport.parse( harus ada di read()", k.indexOf("VaultExport.parse(") > baca)
        assertTrue("read() harus di thread IO", "withContext(Dispatchers.IO) { read(uri) }" in k)
    }

    @Test fun tahapImporDibuangSaatTerkunciDanPemilihDiAkar() {
        val k = kode("VaultTransfer.kt")
        assertTrue("fun clearImport()" in k)
        val root = kode("VaultScreen.kt")
        assertTrue("rememberVaultTransfer(" in root)
        assertTrue("LaunchedEffect(unlocked) { if (!unlocked) transfer.clearImport() }" in root)
        // pemilih SAF dipasang di akar layar vault, bukan di halaman transfer yang bisa tertutup kunci otomatis
        assertTrue("rememberLauncherForActivityResult" in k && "rememberVaultTransfer" in k)
        assertFalse("TransferScreen tidak boleh memasang pemilih sendiri", Regex("fun TransferScreen\\([\\s\\S]*?\\n}\\n").find(k)!!.value.contains("rememberLauncherForActivityResult"))
    }

    @Test fun pratinjauTidakMenampilkanKataSandi() {
        val k = kode("VaultTransfer.kt")
        assertFalse(".password" in k)
        assertFalse(".notes" in k)
        assertTrue("TransferFiles.differences(" in k)
    }

    @Test fun imporCsvSatuJalanTanpaEksporCsv() {
        // v0.36.404: CSV polos boleh masuk (VaultCsv.parse di read), tidak pernah keluar.
        val k = kode("VaultTransfer.kt")
        assertTrue("VaultCsv.parse(" in k)
        assertTrue("vault_csv_warn" in k)
        for (n in berkasVault) {
            assertFalse("$n menyebut mime csv", "text/csv" in kode(n))
            assertFalse("$n mengekspor csv", "\".csv\"" in kode(n))
        }
    }

    @Test fun tidakAdaLogDiBerkasVault() {
        for (n in berkasVault) assertFalse(n, Regex("\\b(Log\\.|println\\(|printStackTrace)").containsMatchIn(kode(n)))
    }
}
