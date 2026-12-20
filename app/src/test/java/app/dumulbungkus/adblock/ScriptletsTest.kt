package app.dumulbungkus.adblock

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** v0.36.442: mesin scriptlet kecil. Perilaku JS dibuktikan harness node di luar repo; di sini model aturan, rakitan, dan syarat mode tantangan dikunci. */
class ScriptletsTest {
    private fun count(s: String, k: String) = Regex(Regex.escape(k)).findAll(s).count()

    @Test fun bawaanHanyaSatuAturanWindowOpenDefuser() {
        assertEquals(1, Scriptlets.BUILTIN.size)
        val r = Scriptlets.BUILTIN[0]
        assertEquals(listOf("*"), r.hosts)
        assertEquals("window-open-defuser", r.name)
        assertTrue(r.args.isEmpty())
        assertFalse(r.exception)
        assertEquals("[{\"h\":[\"*\"],\"n\":\"window-open-defuser\",\"a\":[],\"x\":0}]", Scriptlets.json(Scriptlets.BUILTIN))
    }

    @Test fun barisSahDiurai() {
        val a = checkNotNull(Scriptlets.parse("sfile.mobi,WWW.lain.net##+js(wod)"))
        assertEquals(listOf("sfile.mobi", "lain.net"), a.hosts)
        assertEquals("window-open-defuser", a.name)
        assertFalse(a.exception)
        val b = checkNotNull(Scriptlets.parse("##+js(aopr, adsBy.push)"))
        assertEquals(listOf("*"), b.hosts)
        assertEquals("abort-on-property-read", b.name)
        assertEquals(listOf("adsBy.push"), b.args)
        val c = checkNotNull(Scriptlets.parse("a.com##+js(set, 'adBlockDetected', \"false\")"))
        assertEquals(listOf("adBlockDetected", "false"), c.args)
        val d = checkNotNull(Scriptlets.parse("a.com#@#+js(window-open-defuser)"))
        assertTrue(d.exception)
    }

    @Test fun barisTidakSahDitolak() {
        for (bad in listOf("", "a.com##.iklan", "a.com##+js()", "a.com##+js(tidak-ada)", "a.com##+js(aopr)", "a.com##+js(set, x)", "a.com##+js(wod, x)",
            "bukan host##+js(wod)", "a.com##+js(aopr, ${"x".repeat(201)})", "a.com##+js(wod")) {
            assertNull(bad, Scriptlets.parse(bad))
        }
    }

    @Test fun jsonAturanDariPenggunaDiloloskan() {
        val r = checkNotNull(Scriptlets.parse("a.com##+js(set, q, \"x\")"))
        assertTrue(Scriptlets.json(listOf(r)).contains("\"a\":[\"q\",\"x\"]"))
    }

    @Test fun mesinJsAmanDiStringMentahDanPenandaTunggal() {
        val js = Scriptlets.JS
        assertFalse("tanda dolar tidak boleh ada di string mentah Kotlin", js.contains('$'))
        assertFalse(js.contains("\"\"\""))
        assertEquals(1, count(js, "__SLET__"))
    }

    // syarat mode tantangan Cloudflare: membungkus API bawaan terdeteksi, jadi harus ikut lepas seperti Worker dan attachShadow
    @Test fun scriptletIkutModeTantangan() {
        val js = Scriptlets.JS
        for (k in listOf("window.__dumulChal", "if (C && C.on) { S.skip = 'tantangan'; return; }", "if (C) C.u.push(unwind)", "window.open = oo")) {
            assertTrue("tanpa $k", k in js)
        }
        assertTrue("cek tantangan sebelum pemasangan apa pun", js.indexOf("C.on") < js.indexOf("window.open = W"))
        assertTrue("izin situs dicek sebelum pemasangan", js.indexOf("__dumulAdAllow") < js.indexOf("window.open = W"))
    }

    @Test fun perakitMenempelMesinSesudahPenggantianDanTanpaPenandaSisa() {
        val js = AdFrames.assembleNetFail("[]", "[]", "[[],[]]", AdFrames.jsonList(listOf("/__SLET__/x")))
        assertEquals("mesin dipasang tepat sekali", 1, count(js, "window.__dumulSlet = {"))
        assertTrue(js.contains("\"n\":\"window-open-defuser\""))
        assertEquals("teks pengguna menyerupai penanda tidak diganti", 1, count(js, "/__SLET__/x"))
        assertFalse(AdScripts.NETFAIL_JS.contains("__dumulSlet"))
        assertTrue("shim tantangan (NETFAIL_JS) tetap lebih awal dari mesin", js.indexOf("window.__dumulChal = {") < js.indexOf("window.__dumulSlet = {"))
    }

    @Test fun diagnosaMenampilkanBarisScriptlet() {
        assertTrue(AdScripts.DIAG_JS.contains("'scriptlet=' + (sl ? JSON.stringify({on: sl.on, skip: sl.skip, defused: sl.defused"))
    }
}
