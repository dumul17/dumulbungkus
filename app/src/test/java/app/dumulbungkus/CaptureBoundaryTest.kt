package app.dumulbungkus

import app.dumulbungkus.browser.page.CaptureScript
import app.dumulbungkus.browser.shell.PromptText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.36.400 (password manager, batch 5 capture): pagar sumber capture. Perilaku WebView/dialog tidak bisa diuji JVM, jadi
 * aturan keamanannya dikunci di teks sumber supaya tidak hilang diam-diam saat refaktor:
 * - jembatan satu arah: berkas capture tanpa kanal balasan dan tanpa evaluateJavascript (tidak ada oracle ke halaman);
 * - penolakan iframe/http/penyamaran ada di jalur native (isMainFrame + VaultOrigin.of(sourceOrigin) + cek penyamaran
 *   saat pesan tiba), bukan hanya guard JS;
 * - prompt: FLAG_SECURE jendela dialog, tanpa Log, master CharArray di-wipe, PBKDF2 di thread IO;
 * - skrip: guard frame teratas, isTrusted di handler, tanpa listener input pengintip ketikan.
 */
class CaptureBoundaryTest {
    private fun src(jalur: String) = AkarSumber.berkas(jalur).readText()

    private fun kode(jalur: String) = src(jalur)
        .replace(Regex("/\\*.*?\\*/", RegexOption.DOT_MATCHES_ALL), "")
        .replace(Regex("//.*"), "")

    private val skrip = "browser/page/CaptureScript.kt"
    private val prompt = "browser/shell/CapturePrompt.kt"

    @Test fun jembatanSatuArahTanpaKanalBalasan() {
        for (f in listOf(skrip, prompt)) {
            val k = kode(f)
            assertFalse(f, "replyProxy" in k)
            assertFalse(f, "JavaScriptReplyProxy" in k)
            assertFalse(f, "evaluateJavascript" in k)
        }
        // listener membuang parameter kelima (kanal balasan)
        assertTrue("isMainFrame, _ ->" in kode(skrip))
    }

    @Test fun penolakanIframeDanHttpDiNative() {
        val k = kode(skrip)
        assertTrue("if (!isMainFrame) return@installBridge" in k)
        assertTrue("VaultOrigin.of(sourceOrigin.toString())" in k)
        assertTrue("CapturePayload.parse(data)" in k)
    }

    @Test fun penyamaranDitolakSaatPesanTiba() {
        val k = kode("browser/BrowserActivity.kt")
        assertTrue("!curTab().incognito" in k)
        assertTrue("view === web" in k)
        assertTrue("CaptureScript.host.set(captureHost)" in k)
        assertTrue("CaptureScript.host.clear(captureHost)" in k)
    }

    @Test fun promptFlagSecureWipeDanTanpaLog() {
        val k = kode(prompt)
        assertFalse(Regex("\\b(Log\\.|println\\(|printStackTrace)").containsMatchIn(k))
        assertFalse("rememberSaveable" in k)
        // v0.36.405: dialog unlock+FLAG_SECURE pindah ke helper bersama autofill; pagarnya ikut ke sana
        val h = kode("browser/shell/VaultUnlockDialog.kt")
        assertTrue("FLAG_SECURE" in h)
        assertTrue("text.clear()" in h)
        assertTrue("chars.fill('\\u0000')" in h)
        assertTrue("VaultHolder.unlockCharsEpoch(" in h)
        assertTrue("IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS" in h)
        // satu slot: prompt kedua selagi sibuk/tampil dibuang, bukan diantre
        assertTrue("busy || unlock.flowBusy || unlock.isShowing" in k) // v0.36.560 M7 busy bersama
    }

    @Test fun unlockSesudahDismissDanBatalDihormatiDanBusyBersama() {
        // v0.36.560 B1: showUnlock dari listener positif wajib ditunda main.post sesudah dialog konfirmasi
        // dismiss; panggilan sinkron ditolak slot sendiri lalu onCancel memute 24 jam
        val k = kode(prompt)
        val confirm = k.substringAfter("private fun showConfirm").substringBefore("private fun showUnlock")
        assertFalse("if (cls == null) showUnlock" in confirm)
        assertTrue(confirm.indexOf("main.post {") in 0 until confirm.indexOf("showUnlock(tabKey, origin"))
        // H2: dismiss selagi PBKDF2 jalan membatalkan hasil IO, sesi yang keburu terbuka dikunci lagi
        val h = kode("browser/shell/VaultUnlockDialog.kt")
        assertTrue("var cancelled = false" in h)
        assertTrue("cancelled = true" in h)
        assertTrue("if (cancelled || activity.isFinishing || activity.isDestroyed)" in h)
        assertTrue("if (!dialog.isShowing) cancelled = true" in h)
        assertTrue("if (!busy || gen != generation) return false" in k.substringAfter("private fun endFlow").substringBefore("private fun showConfirm"))
        assertTrue("VaultHolder.get(activity).lockIfEpoch(epoch)" in h) // NB-M4: kunci-balik hanya sesi unlock itu
        // M7: satu busy bersama di helper, capture mengklaim dan melepasnya
        assertTrue("fun tryClaimFlow()" in h)
        assertTrue("fun releaseFlow()" in h)
        assertTrue("unlock.tryClaimFlow()" in k)
        assertTrue("unlock.releaseFlow()" in k)
        assertTrue("unlock.flowBusy" in k)
    }

    @Test fun captureTidakMemperpanjangSesiDanGateDuluan() {
        // v0.36.561 M1: klasifikasi capture snapshot tanpa touch; gate diintip sebelum klaim/baca entri
        val k = kode(prompt)
        assertFalse(".entries()" in k)
        assertEquals(2, Regex("entriesSnapshot\\(\\)").findAll(k).count())
        assertTrue(k.indexOf("gate.canPrompt(now)") in 0 until k.indexOf("unlock.tryClaimFlow()"))
        assertTrue(k.indexOf("gate.canPrompt(now)") in 0 until k.indexOf("entriesSnapshot()"))
        val v = kode("vault/Vault.kt")
        assertTrue("fun entriesSnapshot()" in v)
        assertTrue("autoLock.sessionStarted()" in v) // H1: sesi baru buang catatan latar basi
    }

    @Test fun holderTanpaLogDanSecretCharsUtuh() {
        val k = kode("vaultsession/VaultHolder.kt")
        assertFalse(Regex("\\b(Log\\.|println\\(|printStackTrace)").containsMatchIn(k))
        assertFalse("toCharArray" in k)
        assertEquals(4, Regex("SecretChars\\.use\\(").findAll(k).count()) // create, unlock, changeMaster (2)
        assertTrue("fun unlockChars(" in k)
    }

    @Test fun skripGuardTopIsTrustedTanpaPengintipKetikan() {
        val js = CaptureScript.script()
        assertTrue(js.contains("if (window.top !== window || window.__dumulVaultCapture) return;"))
        assertEquals(5, Regex("isTrusted").findAll(js).count()) // submit, klik, Enter, focusin, focusout (v0.36.407)
        assertFalse("addEventListener('input'" in js)
        assertFalse("addEventListener(\"input\"" in js)
        // payload tanpa origin/URL: native yang menentukan origin dari sourceOrigin; location hanya
        // dipakai membandingkan tujuan submit form (v0.36.628), tidak pernah masuk payload
        assertTrue("new URL(raw, document.baseURI).origin === location.origin" in js)
        // v0.36.632: Enter memakai default button (submit pertama, <button> tanpa type termasuk)
        assertTrue("subs[i].form === form && isSubmit(subs[i])" in js)
        assertTrue("el.tagName === 'BUTTON' && t !== 'button' && t !== 'reset'" in js)
        assertTrue("function actionOk(form, submitter, implicit)" in js)
        assertTrue("if (!actionOk(formOf(pw), submitter, implicit)) return;" in js)
        // v0.36.636: submitter null bukan Enter; default button hanya untuk keydown Enter eksplisit
        assertTrue("if (raw === null && implicit && form)" in js)
        assertTrue("collect(scopeOf(el), el, null, true)" in js)
        assertFalse("!submitter && form" in js)
        // v0.36.638: klik button type invalid di dalam form adalah submit (isSubmit yang sama);
        // submit/image eksplisit di luar form tetap submitLike (login SPA tanpa teks login)
        assertTrue("var submitLike = inForm ? isSubmit(btn) : (t === 'submit' || t === 'image');" in js)
        assertFalse("type === '' && btn.tagName === 'BUTTON'" in js)
        assertTrue(js.contains("JSON.stringify({ k: kind, u: user, p: pass })"))
        // v0.36.407 sinyal fokus tanpa nilai field
        assertTrue(js.contains("send('focus', '', '')"))
        assertTrue(js.contains("send('blur', '', '')"))
    }

    @Test fun scopeUsernameCaptureSamaDenganAutofill() {
        // v0.36.579 (M15): capture tidak menempel username dari kotak cari/newsletter/kupon;
        // password ber-form mengunci username ke form itu, SPA memakai kontainer bersama terdekat.
        val js = CaptureScript.script()
        assertTrue("function pickUser(pw)" in js)
        assertTrue("function pickUserOnly(scope, trigger)" in js)
        assertTrue("function formOf(el)" in js)
        assertTrue("function commonDepth(a, b)" in js)
        assertTrue("function loginContext(el)" in js)
        assertTrue("newsletter|subscribe|subscription|coupon|kupon|promo|voucher" in js)
        assertTrue("usernameFor(pw)" in js)
        assertFalse("t === 'search') best" in js)
        assertFalse("usernameFor(scope, pw)" in js)
        // r2: kata utuh, nomor HP tetap dikenali, aria-hidden leluhur tidak mematikan form
        assertTrue("(^|[^a-z])masuk([^a-z]|$)" in js)
        assertTrue("msisdn|hp|ponsel" in js)
        assertTrue("n === el && (st.visibility === 'hidden'" in js)
        assertTrue("(user|account)([^a-z]|$)/.test(meta(el))) return 75" in js)
    }

    @Test fun teksPromptSatuBarisBersih() {
        // v0.36.692: username dari halaman tidak boleh menyelipkan baris/kontrol/bidi ke dialog native
        assertEquals("dumul@example.com", PromptText.oneLine("dumul@example.com"))
        assertEquals("a Simpan password bank", PromptText.oneLine("a\nSimpan password bank"))
        assertEquals("a b c", PromptText.oneLine("a\u0000\u202E b\u200B\u2066c\u2069"))
        assertEquals("", PromptText.oneLine("\n\u0007\u202E"))
        // karakter format di luar BMP (tag U+E0041, tak kelihatan) ikut dilipat, bukan lolos per Char
        assertEquals("a b", PromptText.oneLine("a\uDB40\uDC41b"))
        // spasi non-breaking ikut dilipat seperti versi per Char lama
        assertEquals("a b", PromptText.oneLine("a\u00A0\u202Fb"))
        assertEquals("x".repeat(79) + "…", PromptText.oneLine("x".repeat(200)))
        // pasangan surrogate tidak dibelah di batas potong
        assertEquals("x".repeat(78) + "…", PromptText.oneLine("x".repeat(78) + "\uD83D\uDE00" + "y".repeat(50)))
    }

    @Test fun alurCaptureTerikatTabAsal() {
        val k = kode(prompt)
        fun posisi(penanda: String): Int {
            val i = k.indexOf(penanda)
            assertTrue("penanda hilang: $penanda", i >= 0)
            return i
        }
        assertTrue("activeTab() == tabKey" in k)
        // cek konteks sebelum prompt pertama, sebelum unlock, dan di pintu simpan
        assertTrue(posisi("if (!contextStill(tabKey))") < posisi("showConfirm(tabKey, origin"))
        assertTrue(posisi("showUnlock(tabKey, origin") > posisi("main.post {"))
        val simpan = k.substringAfter("private fun save(tabKey")
        assertTrue("penanda hilang: contextStill di save", simpan.indexOf("if (!contextStill(tabKey))") >= 0)
        assertTrue(simpan.indexOf("if (!contextStill(tabKey))") < simpan.indexOf("io.execute"))
        // username yang ditampilkan hasil pembersihan, bukan mentah dari halaman
        // konteks hilang sesudah user setuju wajib berkabar (4 cabang), sebelum dialog pertama tetap diam
        assertEquals(4, Regex("batalSetelahSetuju\\(gen\\)").findAll(k).count())
        assertTrue("PromptText.oneLine(username)" in k)
        assertFalse("br_capture_username, username" in k)
        // host memasang kunci tab aktif yang tampil, bukan tab sembarang
        val host = kode("browser/BrowserActivity.kt")
        assertTrue("if (webReady() && tapOk() && !curTab().incognito) curTab().key else null" in host)
    }
}
