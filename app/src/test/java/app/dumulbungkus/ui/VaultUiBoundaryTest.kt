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

    private val berkasVault = listOf("VaultActivity.kt", "VaultClip.kt", "VaultHolder.kt", "VaultScreen.kt")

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
    }

    @Test fun semuaDialogMemakaiSecureOn() {
        val k = kode("VaultScreen.kt")
        val dialog = Regex("AlertDialog\\(").findAll(k).count()
        val aman = Regex("properties\\s*=\\s*SecureDialog").findAll(k).count()
        assertTrue(dialog > 0)
        assertEquals("tiap AlertDialog wajib properties = SecureDialog", dialog, aman)
        assertTrue("SecureFlagPolicy.SecureOn" in k)
    }

    @Test fun rahasiaTidakMasukSavedState() {
        for (n in berkasVault) assertFalse("$n memakai rememberSaveable", "rememberSaveable" in kode(n))
    }

    @Test fun kataSandiUtamaHanyaLewatSecretChars() {
        for (n in berkasVault) assertFalse("$n memanggil toCharArray langsung", "toCharArray" in kode(n))
        val h = kode("VaultHolder.kt")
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
        val k = kode("VaultClip.kt")
        assertTrue("android.content.extra.IS_SENSITIVE" in k)
        assertTrue("ClipGuard" in k && "evaluate(" in k)
        assertTrue("clearPrimaryClip" in k)
        assertTrue("onFocus" in kode("ComposeHostActivity.kt") && "VaultClip.onFocus" in kode("ComposeHostActivity.kt"))
    }

    @Test fun tidakAdaLogDiBerkasVault() {
        for (n in berkasVault) assertFalse(n, Regex("\\b(Log\\.|println\\(|printStackTrace)").containsMatchIn(kode(n)))
    }
}
