package app.dumulbungkus.adblock

import app.dumulbungkus.AkarSumber
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.36.454: penyimpanan aturan pengguna scriptlet (`situs##+js(...)` lewat Aturan iklan saya). Bagian murni (baris baku, penyaring, label,
 * perakitan) diuji langsung; bagian yang memakai Context/JSONObject (addText, berkas adrules.json) dikunci lewat sumbernya, pola yang sama dengan tes aturan lain.
 */
class AdRulesScriptletTest {
    private fun src(f: String) = AkarSumber.berkas("adblock/$f").readText()

    @Test fun barisBakuBolakBalikDenganParse() {
        val a = checkNotNull(Scriptlets.parse("sfile.mobi,WWW.lain.net##+js(wod)"))
        assertEquals("sfile.mobi,lain.net##+js(window-open-defuser)", Scriptlets.line(a))
        val b = checkNotNull(Scriptlets.parse("##+js(aopr, adsBy.push)"))
        assertEquals("##+js(abort-on-property-read, adsBy.push)", Scriptlets.line(b))
        val c = checkNotNull(Scriptlets.parse("a.com##+js(set, 'adBlockDetected', \"false\")"))
        assertEquals("a.com##+js(set-constant, adBlockDetected, false)", Scriptlets.line(c))
        val d = checkNotNull(Scriptlets.parse("a.com#@#+js(wod)"))
        assertEquals("a.com#@#+js(window-open-defuser)", Scriptlets.line(d))
        for (r in listOf(a, b, c, d)) {
            val again = checkNotNull(Scriptlets.parse(Scriptlets.line(r)))
            assertEquals(r.hosts, again.hosts)
            assertEquals(r.name, again.name)
            assertEquals(r.args, again.args)
            assertEquals(r.exception, again.exception)
            assertEquals("baris baku stabil", Scriptlets.line(r), Scriptlets.line(again))
        }
    }

    @Test fun penyaringMenerimaAturanSahDanMembakukannya() {
        assertEquals("a.com##+js(window-open-defuser)", AdRules.cleanScriptlet("a.com##+js(wod)"))
        assertEquals("a.com##+js(window-open-defuser)", AdRules.cleanScriptlet("  WWW.A.com##+js(window-open-defuser)  "))
        assertEquals("a.com,b.net##+js(abort-on-property-read, x.y)", AdRules.cleanScriptlet("a.com,b.net##+js(aopr, x.y)"))
        assertEquals("a.com##+js(set-constant, cfg.countdown, 0)", AdRules.cleanScriptlet("a.com##+js(set, cfg.countdown, 0)"))
    }

    @Test fun penyaringMenolakSemuaSitusKecualiPengecualian() {
        for (bad in listOf("##+js(wod)", "*##+js(wod)", "##+js(aopr, x.y)", "##+js(set, x, true)")) assertNull(bad, AdRules.cleanScriptlet(bad))
        // pengecualian tanpa situs sah: mematikan scriptlet bernama itu di semua situs (tidak memasang apa pun)
        assertEquals("#@#+js(window-open-defuser)", AdRules.cleanScriptlet("#@#+js(wod)"))
    }

    @Test fun penyaringMenerimaEmpatAturanYoutubeDanSubdomainnya() {
        for (line in listOf(
            "youtube.com##+js(set, ytInitialPlayerResponse.playerAds, undefined)",
            "youtube.com##+js(set, ytInitialPlayerResponse.adPlacements, undefined)",
            "youtube.com##+js(set, ytInitialPlayerResponse.adSlots, undefined)",
            "youtube.com##+js(set, playerResponse.adPlacements, undefined)",
        )) assertEquals(line.replace("set,", "set-constant,"), AdRules.cleanScriptlet(line))
        assertEquals(
            "m.youtube.com##+js(set-constant, ytInitialPlayerResponse.adPlacements, undefined)",
            AdRules.cleanScriptlet("m.youtube.com##+js(set, ytInitialPlayerResponse.adPlacements, undefined)"),
        )
        assertEquals("a.com,youtube.com##+js(window-open-defuser)", AdRules.cleanScriptlet("a.com,youtube.com##+js(wod)"))
    }

    @Test fun penyaringMenolakHostPentingDanBarisRusak() {
        assertNull(AdRules.cleanScriptlet("google.com##+js(wod)"))
        assertNull("campuran youtube dengan host penting lain tetap gagal", AdRules.cleanScriptlet("youtube.com,terabox.com##+js(wod)"))
        assertNull(AdRules.cleanScriptlet("terabox.com##+js(wod)"))
        assertNull(AdRules.cleanScriptlet("x.terabox.com##+js(aopr, a.b)"))
        assertNull("satu host penting di daftar menggagalkan seluruh baris", AdRules.cleanScriptlet("a.com,terabox.com##+js(wod)"))
        for (bad in listOf("", "a.com##.iklan", "a.com##+js(tidak-ada)", "a.com##+js(aopr)", "a.com##+js(aopr, a.__proto__.x)", "a.com##+js(set, a.constructor.x, true)", "bukan host##+js(wod)")) {
            assertNull(bad, AdRules.cleanScriptlet(bad))
        }
    }

    @Test fun userRulesMembuangBarisRusakDanAturanSemuaSitusDariBerkasUbahan() {
        val lines = listOf("a.com##+js(window-open-defuser)", "sampah", "##+js(window-open-defuser)", "#@#+js(window-open-defuser)", "b.net##+js(abort-on-property-read, __proto__.x)")
        val r = Scriptlets.userRules(lines)
        assertEquals(listOf("a.com##+js(window-open-defuser)", "#@#+js(window-open-defuser)"), r.map { Scriptlets.line(it) })
        assertEquals(emptyList<Scriptlets.Rule>(), Scriptlets.userRules(emptyList()))
    }

    @Test fun labelEntriScriptlet() {
        val e = AdRules.Entry('j', "", "a.com##+js(window-open-defuser)")
        assertEquals("Scriptlet: a.com##+js(window-open-defuser)", e.label { id, args -> if (id == app.dumulbungkus.R.string.br_rule_label_scriptlet) "Scriptlet: ${args[0]}" else "Blokir sumber: ${args[0]}" })
        assertEquals("Blokir sumber: x.com", AdRules.Entry('h', "", "x.com").label { id, args -> if (id == app.dumulbungkus.R.string.br_rule_label_scriptlet) "Scriptlet: ${args[0]}" else "Blokir sumber: ${args[0]}" })
    }

    @Test fun rakitanMenggabungkanAdaptifDanAturanPengguna() {
        val rules = Scriptlets.adaptive(listOf("sfile.mobi")) + Scriptlets.userRules(listOf("a.com##+js(abort-on-property-read, x.y)", "b.net#@#+js(window-open-defuser)"))
        val json = Scriptlets.json(rules)
        assertEquals(3, Regex("\"n\":").findAll(json).count())
        assertTrue(json.contains("\"n\":\"abort-on-property-read\",\"a\":[\"x.y\"],\"x\":0"))
        assertTrue(json.contains("\"h\":[\"b.net\"],\"n\":\"window-open-defuser\",\"a\":[],\"x\":1"))
        val js = AdFrames.assembleNetFail("[]", "[]", "[[],[]]", "[]", json)
        assertEquals("mesin tetap dipasang sekali", 1, Regex(Regex.escape("window.__dumulSlet = {")).findAll(js).count())
        assertTrue(js.contains("\"a\":[\"x.y\"]"))
    }

    @Test fun penyimpananMemakaiKunciJsDanMenyaringUlangSaatMuat() {
        val s = src("AdRules.kt")
        assertTrue("toJson menulis kunci js hanya kalau ada isinya", s.contains("if (r.slets.isNotEmpty()) o.put(\"js\", JSONArray(r.slets))"))
        assertTrue("parse menyaring ulang tiap baris lewat cleanScriptlet", s.contains("cleanScriptlet(a.optString(i))?.let { if (it !in js) js.add(it) }"))
        assertTrue("batas jumlah", s.contains("private const val MAX_JS = 200"))
        assertTrue("ikut hitungan ukuran daftar", s.contains("+ slets.size"))
        assertTrue("merge membawa scriptlet", s.contains("return Rules(nh, np, ng, ns, ne, slets = nj) to n"))
        assertTrue("hapus satu per satu", s.contains("Rules(nh, np, g, ns, ne, slets = nj)"))
        assertTrue(s.contains("for (j in u.slets) out.add(Entry('j', \"\", j))"))
    }

    @Test fun addTextMemeriksaScriptletSebelumCabangCss() {
        val s = src("AdRules.kt")
        val js = s.indexOf("if (JS_MARK.containsMatchIn(line)) {")
        val css = s.indexOf("} else if (css >= 0) {")
        assertTrue("cabang scriptlet harus ada", js > 0)
        assertTrue("sebelum cabang CSS: kalau tidak, `##+js(...)` tersimpan sebagai selektor", js < css)
        assertTrue(s.contains("Rules(hosts, paths, g, s, e, slets = js)"))
    }

    @Test fun kunciCacheNetFailMemuatIdentitasScriptletPengguna() {
        val frames = src("AdFrames.kt")
        assertTrue(frames.contains("us !== nfSlets"))
        assertTrue(frames.contains("nfSlets = us"))
        assertTrue("saklar YouTube ikut kunci cache", frames.contains("yt !== nfYoutube") && frames.contains("nfYoutube = yt"))
        assertTrue(frames.contains("Scriptlets.merge(Scriptlets.adaptive(wd) + Scriptlets.youtubeAds(yt), Scriptlets.userRules(us))"))
        assertTrue("Env saklar YouTube bawaan mati", frames.contains("val youtubeAds: Boolean get() = false"))
        assertTrue("Env punya bawaan kosong supaya implementasi lain tidak patah", frames.contains("fun scriptlets(): List<String> = emptyList()"))
        assertTrue(src("AdBlock.kt").contains("override fun scriptlets(): List<String> = AdRules.allScriptlets()"))
        assertTrue(src("AdBlock.kt").contains("override val youtubeAds: Boolean get() = this@AdBlock.youtubeAds"))
    }

    @Test fun perubahanAturanLangsungMemasangUlangSkripAwalDokumen() {
        // v0.36.499: tanpa ini aturan baru baru ikut di muatan kedua (installFrames di onPageStarted terlambat
        // untuk dokumen yang sedang mulai); scriptlet YouTube tersimpan tapi Diagnosa tetap on=[] skip=adaptif
        val dlg = AkarSumber.berkas("browser/ads/AdRulesDialogs.kt").readText()
        assertTrue(dlg.contains("if (r.error == null && r.added > 0) onRulesChanged()"))
        assertTrue(dlg.contains("if (r.error == null) onRulesChanged()"))
        assertTrue("hapus satu per satu juga memasang ulang", dlg.contains("AdRules.removeUser(activity, e)\n                    onRulesChanged()"))
        val sheet = AkarSumber.berkas("browser/ads/AdblockSheet.kt").readText()
        assertEquals(2, Regex(Regex.escape("AdRulesDialogs(activity) { AdBlock.installFrames(web) }")).findAll(sheet).count())
    }
}
