package app.dumulbungkus.adblock

import app.dumulbungkus.AkarSumber
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.36.455: scriptlet `timer-booster` (aturan pengguna saja). Perilaku JS dibuktikan harness node di luar repo (counter tick, jeda pendek apa adanya,
 * skrip suntikan tidak ikut, clearTimeout, unwind); di sini diuji bagian murninya (sintaks, faktor, baris baku, penyaring) dan sumbernya dikunci.
 */
class ScriptletTimerTest {
    private val js get() = Scriptlets.JS
    private fun src(f: String) = AkarSumber.berkas("adblock/$f").readText()

    @Test fun parseMenerimaFaktorSahDanNamaPendek() {
        for (f in 2..20) {
            val r = checkNotNull(Scriptlets.parse("a.com##+js(timer, $f)")) { "faktor $f" }
            assertEquals(Scriptlets.TIMER, r.name)
            assertEquals(listOf(f.toString()), r.args)
            assertEquals(listOf("a.com"), r.hosts)
        }
        assertEquals(Scriptlets.TIMER, Scriptlets.parse("a.com##+js(timer-booster, 10)")?.name)
        assertEquals(Scriptlets.TIMER, Scriptlets.parse("a.com##+js(timer, '10')")?.name)
    }

    @Test fun parseMenolakFaktorTidakSahDanArgumenSalah() {
        for (bad in listOf("1", "0", "21", "99", "100", "05", "010", "-5", "10.5", "1e1", "ten", "", " ", "+10", "0x10")) {
            assertNull("faktor '$bad'", Scriptlets.parse("a.com##+js(timer, $bad)"))
        }
        assertNull("tanpa faktor", Scriptlets.parse("a.com##+js(timer)"))
        assertNull("dua argumen", Scriptlets.parse("a.com##+js(timer, 10, 20)"))
        assertTrue(Scriptlets.validFactor("2") && Scriptlets.validFactor("20") && Scriptlets.validFactor("10"))
        assertFalse(Scriptlets.validFactor("1") || Scriptlets.validFactor("21") || Scriptlets.validFactor("05") || Scriptlets.validFactor(""))
    }

    @Test fun pengecualianTimerBolehTanpaFaktorDanTanpaSitus() {
        val e = checkNotNull(Scriptlets.parse("a.com#@#+js(timer)"))
        assertTrue(e.exception)
        assertEquals(Scriptlets.TIMER, e.name)
        assertTrue(Scriptlets.parse("#@#+js(timer)")?.exception == true)
    }

    @Test fun barisBakuMemakaiNamaPanjang() {
        val r = checkNotNull(Scriptlets.parse("sfile.mobi, WWW.lain.net ##+js(timer, 10)"))
        assertEquals("sfile.mobi,lain.net##+js(timer-booster, 10)", Scriptlets.line(r))
        assertEquals("a.com##+js(timer-booster, 10)", AdRules.cleanScriptlet("a.com##+js(timer, 10)"))
    }

    @Test fun timerTidakPernahUntukSemuaSitusDanTidakDiPenyaringHostPenting() {
        for (bad in listOf("##+js(timer, 10)", "*##+js(timer, 10)", "terabox.com##+js(timer, 10)", "a.com,x.terabox.com##+js(timer, 10)")) {
            assertNull(bad, AdRules.cleanScriptlet(bad))
        }
        // berkas adrules.json ubahan tangan dengan baris `*` dibuang lagi saat dirakit
        assertEquals(emptyList<Scriptlets.Rule>(), Scriptlets.userRules(listOf("##+js(timer-booster, 10)")))
    }

    @Test fun adaptifTidakPernahMengeluarkanTimer() {
        for (r in Scriptlets.adaptive(listOf("sfile.mobi", "lain.com"))) assertEquals(Scriptlets.WOD, r.name)
        assertEquals(emptyList<Scriptlets.Rule>(), Scriptlets.adaptive(emptyList()))
        assertFalse("[adaptive] tidak menyebut TIMER", src("Scriptlets.kt").substringAfter("fun adaptive").substringBefore("private val ALIAS").contains("TIMER"))
    }

    @Test fun jsMemasangTimerDenganDuaPenjagaDanPelepas() {
        assertTrue(js.contains("'timer-booster': timer"))
        assertTrue("ambang bawah dan atas jeda", js.contains("d >= 1000 && d <= 60000 && !dead"))
        assertTrue("faktor dicek ulang di JS (lapis kedua)", js.contains("if (!(fac >= 2 && fac <= 20) || Math.floor(fac) !== fac) return false;"))
        assertTrue("hanya pemanggil ber-URL http(s)", js.contains("split('\\n')[2]") && js.contains("/https?:\\/\\//.test(cs)"))
        assertTrue("ID asli, this = window, argumen tambahan utuh", js.contains("return orig.apply(window, args);"))
        assertTrue("pelepas mengembalikan keduanya", js.contains("if (window.setTimeout === WT) window.setTimeout = ost;") && js.contains("if (window.setInterval === WI) window.setInterval = osi;"))
        assertTrue("pemasangan jujur kalau penimpaan tidak menempel", js.contains("if (window.setTimeout !== WT || window.setInterval !== WI) {"))
        assertTrue("dihitung untuk Diagnosa", js.contains("boosted: 0") && js.contains("S.boosted++"))
        assertTrue(src("AdScripts.kt").contains("boosted: sl.boosted"))
        assertTrue("pelepas ikut mode tantangan lewat undo yang sudah ada", js.indexOf("var timer = function") > js.indexOf("C.u.push(unwind)"))
        assertFalse("tanpa tanda dolar di string mentah", js.contains("$"))
    }

    @Test fun batasScriptletDiMergeSamaDenganParse() {
        val s = src("AdRules.kt")
        assertTrue(s.contains("if (!room() || nj.size >= MAX_JS) break"))
        assertTrue(s.contains("private fun full(r: Rules): Boolean = r.size >= MAX_TOTAL || r.slets.size >= MAX_JS"))
        assertEquals("kedua jalur memakai full()", 2, Regex(Regex.escape("full(next)")).findAll(s).count())
        assertFalse(s.contains("next.size >= MAX_TOTAL"))
    }
}
