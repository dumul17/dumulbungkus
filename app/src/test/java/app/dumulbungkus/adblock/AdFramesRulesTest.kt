package app.dumulbungkus.adblock

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.36.402 (adblock adaptif 2a): JSON aturan yang ditanam ke penggagal transport JS ([AdFrames.rulesJson]) HARUS sama dengan
 * konstanta pemiliknya (pagar anti-drift: tanpa ini placeholder cuma memindahkan salinan tangan), plus penanda sumber NETFAIL_JS.
 * Eksekusi JS-nya tidak bisa dibuktikan di JVM (dibuktikan lewat harness node scratch + HP/Blockmeter).
 */
class AdFramesRulesTest {
    private val json = AdFrames.rulesJson()

    @Test fun ambangSkorIkutMode() {
        assertTrue(AdFrames.rulesJson(false).contains("\"block\":101"))
        assertTrue(AdFrames.rulesJson(true).contains("\"block\":70"))
        assertTrue(AdFrames.rulesJson(true, false).contains("\"lab\":[]"))
    }

    @Test fun jsonListMeloloskanKutipDanGarisMiring() {
        assertEquals("[]", AdFrames.jsonList(emptyList()))
        assertEquals("[\"a\",\"b\"]", AdFrames.jsonList(listOf("a", "b")))
        assertEquals("[\"a\\\"b\",\"c\\\\d\"]", AdFrames.jsonList(listOf("a\"b", "c\\d")))
    }

    @Test fun labelDanNeverDariSumber() {
        assertTrue(json.startsWith("{\"lab\":" + AdFrames.jsonList(BlockPolicy.TRACK_LABELS.sorted()) + ","))
        assertTrue(json.contains("\"nev\":[" + AdFrames.jsonList(ListParser.NEVER.sorted()) + "," + AdFrames.jsonList(ListParser.NEVER_EXACT.sorted()) + "]"))
    }

    @Test fun skorKataBobotDanAmbangDariSumber() {
        for ((k, l) in listOf("host" to AdScore.HOST_LIST, "ps" to AdScore.PATH_STRONG_LIST, "p" to AdScore.PATH_LIST, "q" to AdScore.QUERY_LIST, "m" to AdScore.MEDIA_LIST)) {
            assertTrue("sc.$k", json.contains("\"$k\":" + AdFrames.jsonList(l.sorted())))
        }
        assertTrue(json.contains("\"w\":[50,30,15,35,20,60,10,20,10,30]")) // urutan dibaca JS: indeks 0..9
        assertTrue(json.contains("\"block\":70"))
    }

    @Test fun daftarRumDariSumberDanSaklarBawaanMati() {
        assertTrue(json.contains("\"rum\":" + AdFrames.jsonList(BlockPolicy.RUM_HOSTS.sorted())))
        val js = AdNetScripts.NETFAIL_JS
        for (k in listOf("rm: !!window.__dumulRUM", "cfg.rm && !strong && !never(h)", "set(R.rum)")) assertTrue("tanpa $k", k in js)
        assertFalse("saklar RUM dibaca di cfg, bukan di mkBad (shim Worker memuatnya lewat toString)", js.substringAfter("var mkBad").substringBefore("var bad = mkBad").contains("__dumulRUM"))
        val d = checkNotNull(app.dumulbungkus.AkarSumber.folderOrNull("adblock"))
        val prefs = java.io.File(d, "AdPrefs.kt").readText()
        assertTrue(prefs.contains("private const val KEY_RUMGUARD = \"adblock_rum_guard\""))
        assertTrue(Regex("var rumGuard = DEFAULT_RUM_GUARD\\s+private set").containsMatchIn(prefs))
        assertTrue(prefs.contains("const val DEFAULT_RUM_GUARD = false"))
        assertTrue(prefs.contains("rumGuard = p.getBoolean(KEY_RUMGUARD, DEFAULT_RUM_GUARD)"))
        assertFalse("kunci prefs milik AdPrefs, bukan fasad", java.io.File(d, "AdBlock.kt").readText().contains("adblock_rum_guard"))
        assertTrue("saklar masuk kunci cache frame", java.io.File(d, "AdFrames.kt").readText().contains("or (if (rumGuard) 32 else 0)"))
    }

    @Test fun beriklanSendiriPlatformDanAkhiranDariSumber() {
        assertTrue(json.contains("\"own\":[" + AdFrames.jsonList(BlockPolicy.OWN_AD_TAIL.sorted()) + "," + AdFrames.jsonList(BlockPolicy.OWN_AD_PART.sorted()) + "]"))
        assertTrue(json.contains("\"plat\":" + AdFrames.jsonList(BlockPolicy.platforms().sorted())))
        assertTrue(json.contains("\"github.io\""))
        assertTrue(json.endsWith("\"sld\":" + AdFrames.jsonList(AdFrames.NF_SLD) + ",\"sldId\":" + AdFrames.jsonList(AdFrames.NF_SLD_ID) + "}"))
    }

    @Test fun jsonSeimbangDanTanpaPenandaGanti() {
        assertEquals(json.count { it == '{' }, json.count { it == '}' })
        assertEquals(json.count { it == '[' }, json.count { it == ']' })
        for (k in listOf("__HOSTS__", "__HP__", "__TAILS__", "__RULES__", "__RPATHS__")) assertFalse(json.contains(k))
    }

    @Test fun sumberNetFailMemuatPenjagaWebSocketDiBelakangSaklar() {
        val js = AdNetScripts.NETFAIL_JS
        for (k in listOf("window.__dumulWSG", "wrapCtor('WebSocket')", "wrapCtor('EventSource')", "Reflect.construct(O, arguments, new.target)", "'SecurityError'", "function (u, m, strong)", "bad(String(url), 'GET', true)")) {
            assertTrue("tanpa $k", k in js)
        }
        // mode kuat melewati berkas iklan baku, ekor path, pasangan query, dan skor: semuanya dijaga `!strong`; v0.36.430 menambah daftar RUM (saklar sendiri), v0.36.510 pasangan query
        assertEquals(5, Regex("!strong").findAll(js).count())
        assertTrue("saklar WS tidak boleh dibaca sebagai bawaan nyala", js.contains("if (window.__dumulWSG &&"))
    }

    @Test fun saklarWebSocketBawaanMatiDanKunciSendiri() {
        val d = checkNotNull(app.dumulbungkus.AkarSumber.folderOrNull("adblock"))
        val prefs = java.io.File(d, "AdPrefs.kt").readText()
        assertTrue(prefs.contains("private const val KEY_WSGUARD = \"adblock_ws_guard\""))
        assertTrue(Regex("var wsGuard = DEFAULT_WS_GUARD\\s+private set").containsMatchIn(prefs))
        assertTrue(prefs.contains("const val DEFAULT_WS_GUARD = false"))
        assertTrue(prefs.contains("wsGuard = p.getBoolean(KEY_WSGUARD, DEFAULT_WS_GUARD)"))
        assertFalse("kunci tidak boleh dipakai bersama saklar worker", prefs.contains("KEY_WSGUARD = \"adblock_worker_guard\""))
        val facade = java.io.File(d, "AdBlock.kt").readText()
        assertFalse("kunci prefs milik AdPrefs, bukan fasad", facade.contains("adblock_ws_guard"))
    }

    @Test fun sumberNetFailMemuatTransportDanSemuaFrame() {
        val js = AdNetScripts.NETFAIL_JS
        assertFalse("tidak lagi hanya frame utama", js.contains("window.top !== window) return"))
        for (k in listOf("ancestorOrigins", "XP.open", "'about:blank'", "NP.sendBeacon", "return false;", "R.own[0]", "mkBad.toString()")) assertTrue("tanpa $k", k in js)
        assertFalse("shim worker tidak boleh memuat bad() dengan variabel bebas", js.contains("bad.toString()"))
    }

    // ---- v0.36.408 (adblock adaptif 2c): aturan path ke JS + pembersih ping ----

    @Test fun jsonPathAturanUrutDanMeloloskanKutip() {
        assertEquals("[]", AdFrames.rulePathsJson(emptyList()))
        assertEquals("[\"/a/bbb\",\"/z/yyy\"]", AdFrames.rulePathsJson(listOf("/z/yyy", "/a/bbb")))
        assertEquals("[\"/a\\\"b/ccc\"]", AdFrames.rulePathsJson(listOf("/a\"b/ccc")))
    }

    @Test fun perakitMenyisipkanPathAturanTepatSekaliDanTanpaPenandaSisa() {
        val js = AdFrames.assembleNetFail("[\"h.example\"]", "[]", "[[],[]]", AdFrames.rulePathsJson(listOf("/bn/alternative/")))
        assertTrue(js.contains("rp: [\"/bn/alternative/\"]"))
        assertTrue(js.contains("h: [\"h.example\"]"))
        for (k in listOf("__HOSTS__", "__HP__", "__TAILS__", "__RULES__", "__RPATHS__")) assertFalse("sisa $k", js.contains(k))
        assertTrue("tanpa aturan = daftar kosong", AdFrames.assembleNetFail("[]", "[]", "[[],[]]", "[]").contains("rp: []"))
    }

    // path dari pengguna disisipkan TERAKHIR: teks yang menyerupai penanda lain tidak boleh ikut diganti
    @Test fun pathAturanBerisiTeksPenandaTidakDiganti() {
        val js = AdFrames.assembleNetFail("[]", "[]", "[[],[]]", AdFrames.jsonList(listOf("/__HOSTS__/x", "/__RULES__/y")))
        assertTrue(js.contains("rp: [\"/__HOSTS__/x\",\"/__RULES__/y\"]"))
        assertEquals(1, Regex("/__HOSTS__/x").findAll(js).count())
    }

    @Test fun sumberNetFailMencocokkanPathAturanSebagaiContainsNonKuat() {
        val js = AdNetScripts.NETFAIL_JS
        for (k in listOf("rp: __RPATHS__", "rp = cfg.rp || []", "pl.indexOf(rp[a]) >= 0")) assertTrue("tanpa $k", k in js)
        // dijaga `!strong` di blok yang sama dengan ekor path (jumlah `!strong` = 5: berkas iklan baku, ekor+petunjuk+aturan, pasangan query v0.36.510, daftar RUM v0.36.430, skor)
        assertEquals(5, Regex("!strong").findAll(js).count())
        val blok = js.substring(js.indexOf("if (!strong) {\n            for (a = 0; a < tails[0]"))
        assertTrue("pencocok path aturan harus di blok !strong", blok.indexOf("rp[a]") in 0 until blok.indexOf("trackLabel(h)"))
    }

    @Test fun pembersihPingTidakMembatalkanNavigasiDanFormTidakDisentuh() {
        val js = AdNetScripts.NETFAIL_JS
        for (k in listOf("composedPath", "an.removeAttribute('ping')", "bad(ps[pj], 'POST')", "window.addEventListener('click', pingClean, true)", "window.addEventListener('auxclick', pingClean, true)")) {
            assertTrue("tanpa $k", k in js)
        }
        assertFalse("pembersih ping tidak boleh membatalkan navigasi", js.contains("preventDefault"))
        assertFalse("form submit sengaja tidak dibungkus (navigasi ketukan user, Kotlin sub=false)", js.contains("HTMLFormElement"))
        assertFalse(js.contains("requestSubmit"))
    }

    @Test fun kunciCacheNetFailMemuatIdentitasPathAturan() {
        val d = checkNotNull(app.dumulbungkus.AkarSumber.folderOrNull("adblock"))
        val frames = java.io.File(d, "AdFrames.kt").readText()
        assertTrue(frames.contains("rp !== nfRulePaths"))
        assertTrue(frames.contains("nfRulePaths = rp"))
        val facade = java.io.File(d, "AdBlock.kt").readText()
        assertTrue(facade.contains("override fun rulePaths(): List<String> = AdRules.allPaths()"))
    }
}
