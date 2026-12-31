package app.dumulbungkus.adblock

import app.dumulbungkus.AkarSumber
import app.dumulbungkus.adblock.AdFbScripts.FB_APPBAR_JS
import app.dumulbungkus.adblock.AdFbScripts.FB_BOX_JS
import app.dumulbungkus.adblock.AdNetScripts.PUSH_JS
import app.dumulbungkus.adblock.AdCosmeticScripts.SWEEP_JS
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.36.301: gerbang dan cache [CosmeticJs.build]. Jalur dengan selektor tidak diuji di sini (org.json di unit test JVM
 * hanya stub), jadi aturan palsunya selalu kosong dan daftar bawaan tidak dimuat.
 */
class CosmeticJsTest {
    private class Fake(
        override var enabled: Boolean = true,
        override var cosmetic: Boolean = true,
        override var sweep: Boolean = false,
        var allowed: Boolean = false,
        var share: Boolean = false,
        var host: String = "a.example",
        override val listTest: Boolean = false,
    ) : CosmeticJs.Env {
        var rules: Any = Any()
        var cssReads = 0
        override fun hostOf(url: String) = host
        override fun isAllowed(host: String) = allowed
        override fun isShare(url: String) = share
        override fun ruleSnapshot() = rules
        override fun ruleCss(host: String): List<String> {
            cssReads++
            return emptyList()
        }
    }

    private val url = "https://a.example/x"
    private val hunters = PUSH_JS.replace("__TYPING__", "true") + FB_BOX_JS + FB_APPBAR_JS

    @Test fun nullKalauMatiBukanWebDiizinkanAtauShare() {
        assertNull(CosmeticJs.build(url, Fake(enabled = false, sweep = true)))
        assertNull(CosmeticJs.build("about:blank", Fake(sweep = true)))
        assertNull(CosmeticJs.build(url, Fake(host = "")))
        assertNull(CosmeticJs.build(url, Fake(allowed = true, sweep = true)))
        assertNull(CosmeticJs.build(url, Fake(share = true, sweep = true)))
    }

    @Test fun cssMatiHanyaMenyisakanPenyapu() {
        assertNull(CosmeticJs.build(url, Fake(cosmetic = false)))
        assertEquals(SWEEP_JS.replace("__PENANDA__", "true"), CosmeticJs.build(url, Fake(cosmetic = false, sweep = true)))
    }

    @Test fun penandaBakuIkutModeTes() {
        val on = CosmeticJs.build(url, Fake(cosmetic = false, sweep = true, listTest = false))!!
        val off = CosmeticJs.build(url, Fake(cosmetic = false, sweep = true, listTest = true))!!
        assertTrue("true ? document.querySelectorAll('ins.adsbygoogle" in on)
        assertTrue("false ? document.querySelectorAll('ins.adsbygoogle" in off)
    }

    @Test fun typingBigFrameMatiModeTes() {
        val off = CosmeticJs.build(url, Fake(listTest = true))!!
        assertTrue("var hand = false" in off)
        assertTrue("if (!hand) return;" in off)
        assertFalse("__TYPING__" in off)
        assertTrue("sponsored" in off)
        assertTrue("attachShadow" in off)
        assertTrue("badgeWhy" in off)
    }

    @Test fun tanpaSelektorPemburuTetapJalan() {
        assertEquals(hunters, CosmeticJs.build(url, Fake()))
        assertEquals(hunters + SWEEP_JS.replace("__PENANDA__", "true"), CosmeticJs.build(url, Fake(sweep = true)))
    }

    @Test fun hasilDipakaiUlangSampaiAturanBerganti() {
        val env = Fake(host = "cache.example")
        val first = CosmeticJs.build(url, env)
        assertSame(first, CosmeticJs.build(url, env))
        assertEquals(1, env.cssReads)
        env.rules = Any()
        CosmeticJs.build(url, env)
        assertEquals(2, env.cssReads)
    }

    // ---- v0.36.414 (adblock adaptif 4): sweep-lite + runtuhkan slot ----
    private val q = { s: String -> "\"" + s + "\"" }

    @Test fun collapseJsMengisiDaftarSelektorSekali() {
        val js = CosmeticJs.collapseJs(listOf(".ad-slot", "ins.adsbygoogle", "[data-ad-slot]"), quote = q)
        assertTrue(js.contains("var SEL = [\".ad-slot\",\"ins.adsbygoogle\",\"[data-ad-slot]\"];"))
        assertFalse(js.contains("__SEL__"))
        assertTrue(CosmeticJs.collapseJs(emptyList(), quote = q).contains("var SEL = [];"))
    }

    @Test fun selektorTanganIkutSaklarDanPindaiTetapJalan() {
        val on = CosmeticJs.collapseJs(emptyList(), hand = true, quote = q)
        val off = CosmeticJs.collapseJs(emptyList(), hand = false, quote = q)
        for (s in listOf("[id^=\"google_ads_\"]", "[id^=\"aswift_\"]", "[class*=\"nativeads\"]",
                "[class*=\"ol_big\"]", "[class*=\"pushdown\"]", "[class~=\"adsinfo\"]", "[class*=\"ads-slot\"]", "[class*=\"reserved\"]", "[class*=\"anchor\"]", "[id*=\"pushdown\"]", "[id*=\"anchor\"]")) {
            assertTrue(s, s in on)
            assertFalse(s, s in off)
        }
        assertFalse("[class*=\"adsinfo\"]" in on)
        val scan = off.substringAfter("function scan() {").substringBefore("function again()")
        assertTrue("query dijaga", "if (q) {" in scan)
        assertFalse("scan tidak boleh keluar", "catch (e) { return; }" in scan)
    }

    @Test fun selektorYangMemuatPenandaTidakDiganti() {
        val js = CosmeticJs.collapseJs(listOf("__SEL__", ".a"), quote = q)
        assertEquals(1, js.split("__SEL__").size - 1) // hanya kutipan isi selektor itu sendiri, bukan penanda skrip
        assertTrue(js.contains("var SEL = [\"__SEL__\",\".a\"];"))
    }

    // v0.36.564 (M3): selektor memuat teks penanda tidak boleh ikut terganti; satu lintasan, isi tidak dipindai ulang
    @Test fun cosmeticJsSelektorBerpenandaTidakDiganti() {
        val sel = listOf("[data-x=\"__CSS__\"]", "__SEL__", ".ad")
        val css = sel.joinToString("") { "$it{display:none!important}" }
        val js = CosmeticJs.cosmeticJs(sel, css, q)
        assertTrue(js.contains("var SEL = [\"[data-x=\"__CSS__\"]\",\"__SEL__\",\".ad\"];"))
        assertEquals(2, js.split("__CSS__").size - 1) // satu di SEL, satu di CSS, dua-duanya isi selektor
        assertEquals(2, js.split("__SEL__").size - 1)
    }

    // v0.36.564 (M4): daftar SLD sebaris di COLLAPSE/SWEEP harus sama persis NF_SLD pemiliknya.
    // v0.36.573 (NB-L8/L9): label khusus .id dipisah ke SLD_ID supaya web.uk tetap satu situs,
    // dan site() Diagnosa ikut daftar yang sama.
    @Test fun sldSebarisSamaDenganNfSld() {
        val literal = "var SLD = [" + AdFrames.NF_SLD.joinToString(",") { "'$it'" } + "];"
        val literalId = "var SLD_ID = [" + AdFrames.NF_SLD_ID.joinToString(",") { "'$it'" } + "];"
        assertTrue(AdCollapseScripts.COLLAPSE_JS.contains(literal))
        assertTrue(SWEEP_JS.contains(literal))
        assertTrue(AdCollapseScripts.COLLAPSE_JS.contains(literalId))
        assertTrue(SWEEP_JS.contains(literalId))
        assertTrue(AdDiagScripts.DIAG_JS.contains(literal))
        assertTrue(AdDiagScripts.DIAG_JS.contains(literalId))
        for (sld in listOf("web", "my", "desa", "biz", "mil", "ponpes")) {
            assertTrue(sld in AdFrames.NF_SLD_ID)
            assertTrue(sld !in AdFrames.NF_SLD)
        }
    }

    @Test fun collapseJsHanyaDiJalurBerSelektorSesudahCssDanSebelumPenyapu() {
        val src = checkNotNull(AkarSumber.folderOrNull("adblock")) { "sumber tidak ketemu" }.let { java.io.File(it, "CosmeticJs.kt").readText() }
        val iCss = src.indexOf("cosmeticJs(sel, css)")
        val iCol = src.indexOf("collapseJs(sel")
        val iSweep = src.indexOf("+ sweepJs", iCol)
        assertTrue("urutan CSS, collapse, penyapu", iCss in 0 until iCol && iCol < iSweep)
        // v0.36.487: urutan teks saja tidak cukup, rangkaian sempat ketelan komentar // sejak v434 dan pagar tetap hijau;
        // tiap anggota rangkaian harus kode di barisnya, bukan sesudah //
        val baris = src.substring(iCss, src.indexOf('\n', iSweep))
        for (anggota in listOf("collapseJs(sel", "PUSH_JS", "FB_BOX_JS", "FB_APPBAR_JS", "sweepJs")) {
            val i = baris.indexOf(anggota)
            assertTrue("$anggota ada di rangkaian", i >= 0)
            assertFalse("$anggota ketelan komentar", baris.indexOf("//") in 0 until i)
        }
        // jalur tanpa selektor tidak memasang collapse (tidak ada yang dicari)
        val none = src.substring(src.indexOf("if (sel.isEmpty()"), iCss)
        assertFalse(none.contains("collapseJs"))
    }

    // v0.36.507: aturan path ikut menyembunyikan kotaknya (pihak ketiga saja, pembungkus tautan hanya kalau isinya gambar itu)
    @Test fun aturanPathMenandaiGambarPihakKetiga() {
        val j = CosmeticJs.pathHideJs(listOf("/thumbs/nov_")) { "'$it'" }
        assertTrue(j.contains("var PATHS = ['/thumbs/nov_']"))
        assertTrue(!j.contains("__PATHS__") && !j.contains("__SLD__"))
        assertTrue("satu situs dibiarkan", j.contains("base(x.hostname) === base(location.hostname)) return false"))
        assertTrue("tautan hanya kalau sendirian", j.contains("up.tagName === 'A' && alone(up, box)"))
        assertTrue("data-src hanya untuk src kosong/placeholder", j.contains("if (s && s.indexOf('data:') !== 0) return s;"))
        assertTrue("pengecualian menang", j.contains("window.__dumulKept(n)") && j.contains("!kept(img)"))
        assertTrue("dicicil, bukan pindai penuh", j.contains("queue.splice(0, 40)"))
    }
}
