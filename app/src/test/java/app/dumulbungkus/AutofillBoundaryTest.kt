package app.dumulbungkus

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.36.405 (password manager, batch 6 autofill ketuk): pagar sumber autofill, gaya [CaptureBoundaryTest]. Perilaku
 * WebView/dialog tidak bisa diuji JVM, jadi aturan keamanannya dikunci di teks sumber:
 * - dimulai hanya dari menu native, tidak lewat jembatan capture, tanpa skrip registry baru;
 * - pemilih/unlock FLAG_SECURE di slot bersama capture, label tanpa password, tanpa Log/clipboard/rememberSaveable;
 * - master CharArray di-wipe di helper bersama, cek ulang origin/tab/penyamaran sebelum isi;
 * - tepat dua evaluateJavascript (probe+isi) di berkas prompt autofill.
 */
class AutofillBoundaryTest {
    private fun kode(jalur: String) = AkarSumber.berkas(jalur).readText()
        .replace(Regex("/\\*.*?\\*/", RegexOption.DOT_MATCHES_ALL), "")
        .replace(Regex("//.*"), "")

    private val prompt = "browser/shell/AutofillPrompt.kt"
    private val helper = "browser/shell/VaultUnlockDialog.kt"

    @Test fun tanpaJembatanClipboardLogAtauSavedState() {
        for (f in listOf(prompt, helper)) {
            val k = kode(f)
            assertFalse(f, "dumulVault" in k)
            assertFalse(f, "Clipboard" in k)
            assertFalse(f, "rememberSaveable" in k)
            assertFalse(f, Regex("\\b(Log\\.|println\\(|printStackTrace)").containsMatchIn(k))
        }
    }

    @Test fun flagSecureSlotBersamaDanWipeMaster() {
        val h = kode(helper)
        assertTrue("FLAG_SECURE" in h)
        assertTrue("text.clear()" in h)
        assertTrue("chars.fill('\\u0000')" in h)
        assertTrue("VaultHolder.unlockCharsEpoch(" in h)
        assertTrue("IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS" in h)
        // capture dan autofill memakai helper/slot yang sama, bukan dialog unlock kedua
        assertTrue("VaultUnlockDialog" in kode("browser/shell/CapturePrompt.kt"))
        assertTrue("unlock.showSecure(dialog)" in kode(prompt).replace("unlock.showSecure(dialog) {", "unlock.showSecure(dialog)"))
    }

    @Test fun kunciTabStabilSatuBentuk() {
        // v0.36.671 r2: tawaran simpan, autofill, dan pindah halaman wajib kunci tab yang sama;
        // sebagian identityHashCode membuat username tertahan tidak ketemu lagi.
        val k = kode("browser/BrowserActivity.kt")
        assertFalse("identityHashCode(curTab())" in k)
        // v0.36.692: +1 activeTab capture (kunci tab aktif yang tampil)
        assertEquals(4, Regex("curTab\\(\\)\\.key").findAll(k).count())
    }

    @Test fun cekUlangSebelumIsiDanDuaEvaluate() {
        val k = kode(prompt)
        assertEquals(2, Regex("evaluateJavascript\\(").findAll(k).count()) // probe + isi
        assertTrue("VaultOrigin.of(it)" in k)
        assertTrue("web.url?.let { VaultOrigin.of(it) } != origin" in k)
        assertTrue("host.incognito" in k)
        assertTrue("host.tabKey != pendingTab" in k)
        assertTrue("AutofillFill.probeScript(origin)" in k)
        assertTrue("AutofillFill.fillScript(origin" in k)
        assertTrue("AutofillFill.matching(entries, origin)" in k)
    }

    @Test fun pickerTidakMelewatiAutoLockDanBusyBersama() {
        // v0.36.560 H3: cek vault masih terbuka (tanpa touch) sebelum probe dan sebelum isi lewat checkedWeb
        val k = kode(prompt)
        val checked = k.substringAfter("private fun checkedWeb").substringBefore("private fun finish")
        assertTrue("VaultHolder.get(activity).isOpen()" in checked)
        assertTrue("br_autofill_locked_again" in k)
        // M7: autofill mengklaim busy bersama yang sama dengan capture dan melepasnya di finish
        assertTrue("unlock.tryClaimFlow()" in k)
        assertTrue("unlock.flowBusy" in k)
        assertTrue("unlock.releaseFlow()" in k.substringAfter("private fun finish"))
        assertTrue("if (!busy || gen != generation) return false" in k.substringAfter("private fun finish"))
    }

    @Test fun labelPemilihTanpaPassword() {
        val k = kode(prompt)
        val label = k.substringAfter("val labels").substringBefore("var decided")
        assertTrue("e.username" in label)
        assertFalse("e.password" in label)
        // toast hasil tidak membawa password
        assertFalse(Regex("toast\\([^)]*entry\\.password").containsMatchIn(k))
    }

    @Test fun menuTanpaIsiPasswordPintuBrankasAda() {
        // v0.36.413: isi password hanya lewat bar native (menu tidak lagi punya item isi_password); menu punya pintu ke brankas
        val menu = kode("browser/shell/BrowserMenu.kt")
        assertFalse("MenuDef(\"isi_password\"" in menu)
        assertFalse("fillPassword" in menu)
        assertTrue("host.openVault()" in menu)
        assertTrue("R.drawable.ic_key" in menu)
    }

    @Test fun barFokusNetralTanpaPemilihOtomatis() {
        val k = kode(prompt)
        assertTrue("fun barView()" in k)
        assertTrue("fun onLoginFocus(origin: String)" in k)
        assertTrue("host.incognito" in k)
        assertTrue("host.tapOk()" in k)
        // sinyal fokus tidak menyentuh sesi/entri: unlock/pemilih hanya sesudah ketukan bar/menu (start)
        val fokus = k.substringAfter("fun onLoginFocus").substringBefore("fun onLoginBlur")
        assertFalse("entries()" in fokus)
        assertFalse("showPicker" in fokus)
        assertFalse("showUnlock" in fokus)
        assertTrue("exists()" in fokus)
        // bar ketuk memakai alur menu yang sama, bukan jalur isi kedua
        assertTrue("setOnClickListener { start() }" in k)
    }

    @Test fun konteksDicekSebelumUnlockDanPemilih() {
        // v0.36.692: tab/origin berganti selagi baca entri = unlock/pemilih tidak muncul di konteks salah
        val k = kode(prompt)
        val muat = k.substringAfter("private fun loadEntries").substringBefore("private fun showPicker")
        fun posisi(penanda: String): Int {
            val i = muat.indexOf(penanda)
            assertTrue("penanda hilang: $penanda", i >= 0)
            return i
        }
        assertTrue(posisi("if (!contextStill(origin))") < posisi("unlock.showUnlock("))
        assertTrue(posisi("if (!contextStill(origin))") < posisi("showPicker(origin"))
        assertTrue("host.tabKey == pendingTab" in k)
        // label pemilih dibersihkan satu baris; bar terikat tab asal sinyal fokus
        assertTrue("PromptText.oneLine(e.username)" in k)
        assertTrue("PromptText.oneLine(e.title)" in k)
        assertTrue("barTab != host.tabKey" in k)
    }
}
