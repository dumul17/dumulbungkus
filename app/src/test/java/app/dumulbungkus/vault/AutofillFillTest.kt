package app.dumulbungkus.vault

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** v0.36.405 (batch 6 autofill): matriks origin persis, vektor escaping, probe tanpa rahasia, mode isi, parser hasil. */
class AutofillFillTest {
    private fun entry(origin: String?, user: String = "dumul", pass: String = "rahasia") =
        VaultEntry("0".repeat(32), "Judul", origin, user, pass, "", 1L, 1L)

    @Test fun originPersisSajaYangCocok() {
        val entries = listOf(
            entry("https://example.com"),
            entry("https://www.example.com"),
            entry("https://accounts.example.com"),
            entry("https://example.com:8443"),
            entry("https://example.com.evil.com"),
            entry(null),
        )
        assertEquals(listOf(entries[0]), AutofillFill.matching(entries, "https://example.com"))
        assertEquals(listOf(entries[1]), AutofillFill.matching(entries, "https://www.example.com"))
        assertTrue(AutofillFill.matching(entries, "http://example.com").isEmpty())
        assertTrue(AutofillFill.matching(entries, "https://EXAMPLE.com").isEmpty())
    }

    @Test fun escapingVektorPersis() {
        assertEquals("\"abc\"", AutofillFill.escapeJsString("abc"))
        assertEquals("\"a\\\"b\\\\c\"", AutofillFill.escapeJsString("a\"b\\c"))
        assertEquals("\"a\\nb\\rc\\td\"", AutofillFill.escapeJsString("a\nb\rc\td"))
        assertEquals("\"\\u0001\\u001f\\u007f\"", AutofillFill.escapeJsString("\u0001\u001F\u007F"))
        assertEquals("\"\\u2028\\u2029\"", AutofillFill.escapeJsString("\u2028\u2029"))
        assertEquals("\"\\ud83d\\ude00\"", AutofillFill.escapeJsString("😀"))
        assertEquals("\"\\ud800x\"", AutofillFill.escapeJsString("\uD800x"))
        assertEquals("\"\\u003c/script\\u003e\"", AutofillFill.escapeJsString("</script>"))
        val long = "x".repeat(1024)
        assertEquals(1026, AutofillFill.escapeJsString(long).length)
        // hasil selalu ASCII murni
        val mixed = AutofillFill.escapeJsString("pässwörd😀\n\"\\")
        assertTrue(mixed.all { it.code in 0x20..0x7E })
    }

    @Test fun probeTanpaRahasiaDanCekOriginPertama() {
        val probe = AutofillFill.probeScript("https://example.com")
        assertTrue(probe.startsWith("(function(){if(location.origin!==\"https://example.com\")return \"origin\";"))
        assertFalse("rahasia" in probe)
    }

    @Test fun modeIsiHanyaMembawaNilaiYangDiisikan() {
        val userOnly = AutofillFill.fillScript("https://example.com", AutofillMode.USER_ONLY, "dumul", "rahasia")!!
        assertTrue("\"dumul\"" in userOnly)
        assertFalse("rahasia" in userOnly)
        val passOnly = AutofillFill.fillScript("https://example.com", AutofillMode.PASS_ONLY, "dumul", "rahasia")!!
        assertTrue("\"rahasia\"" in passOnly)
        assertFalse("\"dumul\"" in passOnly)
        val both = AutofillFill.fillScript("https://example.com", AutofillMode.BOTH, "dumul", "rahasia")!!
        assertTrue("\"dumul\"" in both && "\"rahasia\"" in both)
        for (mode in listOf(AutofillMode.AMBIGUOUS, AutofillMode.NONE, AutofillMode.ORIGIN_MISMATCH, AutofillMode.FAILED, AutofillMode.OK)) {
            assertNull(mode.name, AutofillFill.fillScript("https://example.com", mode, "dumul", "rahasia"))
        }
    }

    @Test fun skripTanpaAutoSubmitListenerAtauFokus() {
        val scripts = listOf(
            AutofillFill.probeScript("https://example.com"),
            AutofillFill.fillScript("https://example.com", AutofillMode.BOTH, "u", "p")!!,
        )
        for (js in scripts) {
            assertFalse("submit(" in js)
            assertFalse("requestSubmit" in js)
            assertFalse("addEventListener" in js)
            assertFalse(".click(" in js)
            assertFalse(".focus(" in js)
            assertTrue("one-time-code" in js)
            assertTrue("new-password" in js)
            assertTrue("current-password" in js)
        }
        val fill = scripts[1]
        assertTrue("HTMLInputElement.prototype" in fill)
        assertTrue("InputEvent('input'" in fill)
        assertTrue("Event('change'" in fill)
    }

    @Test fun scopeUsernameSatuFormAtauKontainerTerdekat() {
        // v0.36.579 (M15): username tidak lagi diambil sedokumen; cari/newsletter/kupon ditolak dan
        // layar username-saja wajib bukti username/login.
        val js = AutofillFill.probeScript("https://example.com")
        assertTrue("function pickUser(all,pw)" in js)
        assertTrue("function pickUserOnly(all)" in js)
        assertTrue("function formOf(el)" in js)
        assertTrue("function commonDepth(a,b)" in js)
        assertTrue("function loginContext(el)" in js)
        assertTrue("newsletter|subscribe|subscription|coupon|kupon|promo|voucher" in js)
        assertTrue("aria-hidden" in js)
        assertTrue("(^|[^a-z])masuk([^a-z]|$)" in js)
        assertTrue("msisdn|hp|ponsel" in js)
        assertTrue("if(pwForm&&!cands.length)cands=loose;" in js)
        assertFalse("if(hasTok(el,'username')||hasTok(el,'email')){user=el;break;}" in js)
    }

    @Test fun formActionLintasOriginTidakDiisi() {
        // v0.36.628: probe+isi menolak form yang action/formaction-nya ke origin lain
        val js = AutofillFill.probeScript("https://example.com")
        assertTrue("function actionOk(el)" in js)
        assertTrue("if(pw&&!actionOk(pw))return{mode:'none',user:null,pw:null};" in js)
        assertTrue("getAttribute('formaction')" in js)
        // r2: relatif lawan document.baseURI (<base href> jahat), tombol luar form form="id" ikut terpindai dokumen
        assertTrue("new URL(raws[i],document.baseURI).origin!==location.origin" in js)
        assertTrue("subs=document.querySelectorAll('button,input')" in js)
        assertTrue("if(subs[i].form!==f)continue;" in js)
        // v0.36.632: <button> tanpa type / type tak dikenal adalah submit bawaan, formaction-nya dicek
        assertTrue("subs[i].tagName==='BUTTON'&&t!=='button'&&t!=='reset'" in js)
    }

    @Test fun parserHasilRusakGagalBersih() {
        assertEquals(AutofillMode.OK, AutofillFill.parseResult("\"ok\""))
        assertEquals(AutofillMode.BOTH, AutofillFill.parseResult("\"both\""))
        assertEquals(AutofillMode.AMBIGUOUS, AutofillFill.parseResult(" \"ambig\" "))
        assertNull(AutofillFill.parseResult(null))
        assertNull(AutofillFill.parseResult("null"))
        assertNull(AutofillFill.parseResult(""))
        assertNull(AutofillFill.parseResult("\"ngawur\""))
        assertNull(AutofillFill.parseResult("{\"ok\":true}"))
    }
}
