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

    @Test fun parseMenerimaSatuSampaiDuaBelasJalurDanNamaPendek() {
        val r = checkNotNull(Scriptlets.parse("youtube.com##+js(prune, adPlacements, adSlots, playerAds)"))
        assertEquals(Scriptlets.PRUNE, r.name)
        assertEquals(listOf("adPlacements", "adSlots", "playerAds"), r.args)
        assertEquals(Scriptlets.PRUNE, Scriptlets.parse("a.com##+js(json-prune, playerResponse.adPlacements)")?.name)
        val duaBelas = (1..12).joinToString(", ") { "k$it" }
        assertEquals(12, Scriptlets.parse("a.com##+js(json-prune, $duaBelas)")?.args?.size)
    }

    @Test fun parseMenolakTanpaJalurTigaBelasJalurDanJalurRusak() {
        assertNull(Scriptlets.parse("a.com##+js(json-prune)"))
        val tigaBelas = (1..13).joinToString(", ") { "k$it" }
        assertNull(Scriptlets.parse("a.com##+js(json-prune, $tigaBelas)"))
        for (bad in listOf("__proto__", "a.__proto__", "constructor.prototype", "a..b", "9a", "a-b", "")) {
            assertNull("jalur '$bad'", Scriptlets.parse("a.com##+js(json-prune, adSlots, $bad)"))
        }
    }

    @Test fun segmenLarikHanyaUntukPruneDanTidakDiUjung() {
        val r = checkNotNull(Scriptlets.parse("youtube.com##+js(json-prune, [].playerResponse.adPlacements, [].playerResponse.playerAds, entries.[].adSlots)"))
        assertEquals(listOf("[].playerResponse.adPlacements", "[].playerResponse.playerAds", "entries.[].adSlots"), r.args)
        assertEquals(
            "youtube.com##+js(json-prune, [].playerResponse.adPlacements)",
            AdRules.cleanScriptlet("youtube.com##+js(prune, [].playerResponse.adPlacements)"),
        )
        for (bad in listOf("[]", "a.[]", "[].a.[].b.[].c", "[].__proto__", "[0].a", "a.[0]", "*")) {
            assertNull("jalur '$bad'", Scriptlets.parse("a.com##+js(json-prune, $bad)"))
        }
        // segmen larik bukan wilayah set-constant/AOPR: jalur window tidak punya arti tiap-elemen
        assertNull(Scriptlets.parse("a.com##+js(set, [].adPlacements, undefined)"))
        assertNull(Scriptlets.parse("a.com##+js(aopr, [].adPlacements)"))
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
        // Badan adaptive saja: sesudahnya ada youtubeAds opt-in 502 yang memang memakai PRUNE, itu bukan adaptif.
        val badanAdaptif = src("Scriptlets.kt").substringAfter("fun adaptive").substringBefore("\n    }\n")
        assertFalse(badanAdaptif.contains("PRUNE"))
        assertFalse(badanAdaptif.contains("youtubeAds"))
    }

    @Test fun jsMembungkusDuaPintuParseDenganPelepasDanHitungan() {
        assertTrue(js.contains("'json-prune': prune"))
        assertTrue("JSON.parse dibungkus", js.contains("JSON.parse = WP;") && js.contains("cut(oParse.apply(JSON, arguments))"))
        assertTrue("Response.json dibungkus", js.contains("RP.json = WJ;") && js.contains("oJson.apply(this, arguments).then(cut)"))
        assertTrue("jalur dicek ulang di JS", js.contains("var pp = ppath(a[pi]); if (pp) paths.push(pp);"))
        assertTrue("paling banyak 12 jalur di JS juga", js.contains("pi < a.length && pi < 12"))
        assertTrue("segmen larik [] di JS", js.contains("seg === '[]'") && js.contains("Array.isArray(node)"))
        assertTrue("dihitung untuk Diagnosa", js.contains("pruned: 0") && js.contains("S.pruned++"))
        assertTrue(src("AdDiagScripts.kt").contains("pruned: sl.pruned || 0"))
        assertTrue("pelepas mengembalikan keduanya", js.contains("if (JSON.parse === WP) JSON.parse = oParse;") && js.contains("if (RP.json === WJ) RP.json = oJson;"))
        assertTrue("sesudah unwind tidak memotong lagi", js.contains("if (!isObj(root) || dead) return root;"))
        assertTrue("pemasangan jujur", js.contains("return installed;"))
        assertFalse("tanpa tanda dolar di string mentah", js.contains("$"))
    }
}
