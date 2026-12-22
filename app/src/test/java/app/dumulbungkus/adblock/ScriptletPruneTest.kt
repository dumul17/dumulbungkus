package app.dumulbungkus.adblock

import app.dumulbungkus.AkarSumber
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.36.500: scriptlet `json-prune` (aturan pengguna saja). Perilaku JS dibuktikan harness node di luar repo (JSON.parse,
 * Response.json, jalur bertingkat, objek beku, unwind); di sini diuji bagian murninya dan sumbernya dikunci.
 */
class ScriptletPruneTest {
    private val js get() = Scriptlets.JS
    private fun src(f: String) = AkarSumber.berkas("adblock/$f").readText()

    @Test fun parseMenerimaSatuSampaiDelapanJalurDanNamaPendek() {
        val r = checkNotNull(Scriptlets.parse("youtube.com##+js(prune, adPlacements, adSlots, playerAds)"))
        assertEquals(Scriptlets.PRUNE, r.name)
        assertEquals(listOf("adPlacements", "adSlots", "playerAds"), r.args)
        assertEquals(Scriptlets.PRUNE, Scriptlets.parse("a.com##+js(json-prune, playerResponse.adPlacements)")?.name)
        val delapan = (1..8).joinToString(", ") { "k$it" }
        assertEquals(8, Scriptlets.parse("a.com##+js(json-prune, $delapan)")?.args?.size)
    }

    @Test fun parseMenolakTanpaJalurSembilanJalurDanJalurRusak() {
        assertNull(Scriptlets.parse("a.com##+js(json-prune)"))
        val sembilan = (1..9).joinToString(", ") { "k$it" }
        assertNull(Scriptlets.parse("a.com##+js(json-prune, $sembilan)"))
        for (bad in listOf("__proto__", "a.__proto__", "constructor.prototype", "a..b", "9a", "a-b", "")) {
            assertNull("jalur '$bad'", Scriptlets.parse("a.com##+js(json-prune, adSlots, $bad)"))
        }
    }

    @Test fun pengecualianPruneBolehTanpaJalurDanNamaAsingTetapDitolak() {
        val e = checkNotNull(Scriptlets.parse("youtube.com#@#+js(prune)"))
        assertTrue(e.exception)
        assertEquals(Scriptlets.PRUNE, e.name)
        assertNull(Scriptlets.parse("a.com#@#+js(nama-asing)"))
        assertNull(Scriptlets.parse("a.com##+js(nama-asing, adSlots)"))
    }

    @Test fun barisBakuMemakaiNamaPanjangDanYoutubeLolosPenyaring() {
        val r = checkNotNull(Scriptlets.parse("youtube.com##+js(prune, adPlacements, adSlots)"))
        assertEquals("youtube.com##+js(json-prune, adPlacements, adSlots)", Scriptlets.line(r))
        assertEquals(
            "youtube.com##+js(json-prune, adPlacements, adSlots, playerAds)",
            AdRules.cleanScriptlet("youtube.com##+js(prune, adPlacements, adSlots, playerAds)"),
        )
    }

    @Test fun pruneTidakPernahUntukSemuaSitusDanHostPentingLainTetapDitolak() {
        for (bad in listOf("##+js(json-prune, adSlots)", "*##+js(json-prune, adSlots)", "terabox.com##+js(json-prune, adSlots)", "google.com##+js(json-prune, adSlots)")) {
            assertNull(bad, AdRules.cleanScriptlet(bad))
        }
        assertEquals(emptyList<Scriptlets.Rule>(), Scriptlets.userRules(listOf("##+js(json-prune, adSlots)")))
    }

    @Test fun adaptifTidakPernahMengeluarkanPrune() {
        for (r in Scriptlets.adaptive(listOf("sfile.mobi", "lain.com"))) assertEquals(Scriptlets.WOD, r.name)
        assertFalse(src("Scriptlets.kt").substringAfter("fun adaptive").substringBefore("private val ALIAS").contains("PRUNE"))
    }

    @Test fun jsMembungkusDuaPintuParseDenganPelepasDanHitungan() {
        assertTrue(js.contains("'json-prune': prune"))
        assertTrue("JSON.parse dibungkus", js.contains("JSON.parse = WP;") && js.contains("cut(oParse.apply(JSON, arguments))"))
        assertTrue("Response.json dibungkus", js.contains("RP.json = WJ;") && js.contains("oJson.apply(this, arguments).then(cut)"))
        assertTrue("jalur dicek ulang di JS", js.contains("var pp = path(a[pi]); if (pp) paths.push(pp);"))
        assertTrue("paling banyak 8 jalur di JS juga", js.contains("pi < a.length && pi < 8"))
        assertTrue("dihitung untuk Diagnosa", js.contains("pruned: 0") && js.contains("S.pruned++"))
        assertTrue(src("AdScripts.kt").contains("pruned: sl.pruned || 0"))
        assertTrue("pelepas mengembalikan keduanya", js.contains("if (JSON.parse === WP) JSON.parse = oParse;") && js.contains("if (RP.json === WJ) RP.json = oJson;"))
        assertTrue("sesudah unwind tidak memotong lagi", js.contains("if (!isObj(root) || dead) return root;"))
        assertTrue("pemasangan jujur", js.contains("return installed;"))
        assertFalse("tanpa tanda dolar di string mentah", js.contains("$"))
    }
}
