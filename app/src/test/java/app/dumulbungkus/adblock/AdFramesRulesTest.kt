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

    @Test fun beriklanSendiriPlatformDanAkhiranDariSumber() {
        assertTrue(json.contains("\"own\":[" + AdFrames.jsonList(BlockPolicy.OWN_AD_TAIL.sorted()) + "," + AdFrames.jsonList(BlockPolicy.OWN_AD_PART.sorted()) + "]"))
        assertTrue(json.contains("\"plat\":" + AdFrames.jsonList(BlockPolicy.platforms().sorted())))
        assertTrue(json.contains("\"github.io\""))
        assertTrue(json.endsWith("\"sld\":" + AdFrames.jsonList(AdFrames.NF_SLD) + "}"))
    }

    @Test fun jsonSeimbangDanTanpaPenandaGanti() {
        assertEquals(json.count { it == '{' }, json.count { it == '}' })
        assertEquals(json.count { it == '[' }, json.count { it == ']' })
        for (k in listOf("__HOSTS__", "__HP__", "__TAILS__", "__RULES__")) assertFalse(json.contains(k))
    }

    @Test fun sumberNetFailMemuatTransportDanSemuaFrame() {
        val js = AdScripts.NETFAIL_JS
        assertFalse("tidak lagi hanya frame utama", js.contains("window.top !== window) return"))
        for (k in listOf("ancestorOrigins", "XP.open", "'about:blank'", "NP.sendBeacon", "return false;", "R.own[0]", "mkBad.toString()")) assertTrue("tanpa $k", k in js)
        assertFalse("shim worker tidak boleh memuat bad() dengan variabel bebas", js.contains("bad.toString()"))
    }
}
