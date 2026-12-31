package app.dumulbungkus

import app.dumulbungkus.adblock.AdFrames
import app.dumulbungkus.browser.page.FrameRef
import app.dumulbungkus.browser.page.NightMode
import app.dumulbungkus.browser.page.PinchZoom
import app.dumulbungkus.script.ScriptEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.36.180 (Fase 1c): [AdFrames.buildFrameEntries] memecah skrip komposit AdBlock jadi entri registry. Mengunci nama, urutan,
 * saklar, dan awalan daftar izin. Isi tiap skrip dikenali lewat penjaga `window.__dumul*` miliknya.
 */
class AdBlockFrameEntriesTest {
    private val allow = "[\"a.example\",\"b.example\"]"
    private val pre = "window.__dumulAdAllow=$allow;"

    private fun build(cosmetic: Boolean = false, diag: Boolean = false, sweep: Boolean = false, wg: Boolean = true) =
        AdFrames.buildFrameEntries("NET;", allow, cosmetic, diag, sweep, wg)

    @Test
    fun penandaBakuFrameIkutMode() {
        val on = AdFrames.buildFrameEntries("NET;", allow, false, false, true, true, false, false, "", true).last().js
        val off = AdFrames.buildFrameEntries("NET;", allow, false, false, true, true, false, false, "", false).last().js
        assertTrue("true ? document.querySelectorAll('ins.adsbygoogle" in on)
        assertTrue("false ? document.querySelectorAll('ins.adsbygoogle" in off)
        assertFalse("__PENANDA__" in on)
        assertFalse("__PENANDA__" in off)
    }

    @Test
    fun typingBigFrameFrameIkutMode() {
        val off = AdFrames.buildFrameEntries("NET;", allow, true, false, false, true, false, false, "", false).first { it.name == "adblock-push" }.js
        assertTrue("var hand = false" in off)
        assertTrue("if (!hand) return;" in off)
        assertFalse("__TYPING__" in off)
        assertTrue("sponsored" in off)
        assertTrue("attachShadow" in off)
        assertTrue("badgeWhy" in off)
    }

    @Test
    fun hanyaPenggagalFetchKalauSaklarMati() {
        val e = build()
        assertEquals(listOf("adblock-netfail"), e.map { it.name })
        assertEquals(pre + "window.__dumulWG=true;NET;", e[0].js)
    }

    // ---- v0.36.430 (adblock adaptif patch 6): saklar analitik/RUM/replay ----
    @Test
    fun penjagaRumHanyaDitulisKalauNyala() {
        val on = AdFrames.buildFrameEntries("NET;", allow, false, false, false, true, false, true)
        assertEquals(pre + "window.__dumulWG=true;window.__dumulRUM=true;NET;", on[0].js)
        val both = AdFrames.buildFrameEntries("NET;", allow, false, false, false, true, true, true)
        assertEquals(pre + "window.__dumulWG=true;window.__dumulWSG=true;window.__dumulRUM=true;NET;", both[0].js)
        val off = AdFrames.buildFrameEntries("NET;", allow, false, false, false, true, true, false)
        assertEquals(pre + "window.__dumulWG=true;window.__dumulWSG=true;NET;", off[0].js)
        assertFalse(off[0].js.contains("__dumulRUM"))
        assertEquals(build()[0].js, AdFrames.buildFrameEntries("NET;", allow, false, false, false, true, false, false)[0].js) // bawaan parameter = mati
    }

    @Test
    fun penjagaRumTidakMenambahEntri() {
        val e = AdFrames.buildFrameEntries("NET;", allow, true, true, true, true, true, true)
        assertEquals(AdFrames.FRAME_NAMES, e.map { it.name })
        for (x in e.drop(1)) assertFalse(x.name, x.js.contains("__dumulRUM"))
    }

    // ---- v0.36.406 (adblock adaptif 2b): saklar WebSocket/EventSource ----
    @Test
    fun penjagaWebSocketHanyaDitulisKalauNyala() {
        val on = AdFrames.buildFrameEntries("NET;", allow, false, false, false, true, true)
        assertEquals(pre + "window.__dumulWG=true;window.__dumulWSG=true;NET;", on[0].js)
        val off = AdFrames.buildFrameEntries("NET;", allow, false, false, false, true, false)
        assertEquals(pre + "window.__dumulWG=true;NET;", off[0].js) // mati: awalan sama persis dengan sebelum 2b
        assertFalse(off[0].js.contains("__dumulWSG"))
        assertEquals(off[0].js, build()[0].js) // bawaan parameter = mati
    }

    @Test
    fun penjagaWebSocketTidakMenambahEntri() {
        val e = AdFrames.buildFrameEntries("NET;", allow, true, true, true, true, true)
        assertEquals(AdFrames.FRAME_NAMES, e.map { it.name })
        for (x in e.drop(1)) assertFalse(x.name, x.js.contains("__dumulWSG"))
    }

    @Test
    fun penjagaWorkerIkutSaklar() {
        assertTrue(build(wg = false)[0].js.contains("window.__dumulWG=false;"))
    }

    @Test
    fun semuaSaklarNyalaUrutanSamaDenganKomposit() {
        val e = build(cosmetic = true, diag = true, sweep = true)
        assertEquals(
            listOf("adblock-netfail", "adblock-push", "adblock-fb-box", "adblock-fb-appbar", "adblock-diagnet", "adblock-sweep"),
            e.map { it.name },
        )
        assertEquals(AdFrames.FRAME_NAMES, e.map { it.name })
    }

    @Test
    fun urutanSebagianTetapMengikutiDaftarNama() {
        val e = build(cosmetic = true, sweep = true)
        val order = AdFrames.FRAME_NAMES.filter { n -> e.any { it.name == n } }
        assertEquals(order, e.map { it.name })
    }

    @Test
    fun saklarKosmetikMenyalakanTigaPemburu() {
        val e = build(cosmetic = true)
        assertEquals(listOf("adblock-netfail", "adblock-push", "adblock-fb-box", "adblock-fb-appbar"), e.map { it.name })
        assertTrue(e[1].js.contains("__dumulAdPush"))
        assertTrue(e[2].js.contains("__dumulFbBox"))
        assertTrue(e[3].js.contains("__dumulFbApp"))
    }

    @Test
    fun penyapuDanDiagnostikPunyaSaklarSendiri() {
        val e = build(diag = true, sweep = true)
        assertEquals(listOf("adblock-netfail", "adblock-diagnet", "adblock-sweep"), e.map { it.name })
        assertTrue(e[1].js.contains("__dumulDiagNet"))
        assertTrue(e[2].js.contains("__dumulSweep"))
    }

    @Test
    fun daftarIzinDiawaliKecualiPencatatDiagnostik() {
        val e = build(cosmetic = true, diag = true, sweep = true)
        for (x in e) {
            if (x.name == "adblock-diagnet") assertFalse(x.js.startsWith("window.__dumulAdAllow=")) else assertTrue(x.name, x.js.startsWith(pre))
        }
    }

    @Test
    fun semuaBerlakuDiSemuaOriginDanNamaUnikTidakBentrokDenganEntriLain() {
        val e = build(cosmetic = true, diag = true, sweep = true)
        assertTrue(e.all { it.origins == setOf("*") })
        val others = listOf(PinchZoom.ENTRY, NightMode.ENTRY, FrameRef.ENTRY, FrameRef.AV1_ENTRY).map { it.name }
        val all = others + e.map { it.name }
        assertEquals(all.size, all.toSet().size)
    }

    @Test
    fun isiSamaDianggapSamaIsiBedaDianggapBeda() {
        val a = build(cosmetic = true)
        val b = build(cosmetic = true)
        assertTrue(a.indices.all { a[it].sameContent(b[it]) })
        val c = AdFrames.buildFrameEntries("NET;", "[\"c.example\"]", true, false, false, true)
        assertFalse(a[0].sameContent(c[0]))
    }

    @Test
    fun skripHentiAdaUntukPemburuHidupSajaDanMenunjukFungsiYangAda() {
        val e = build(cosmetic = true, diag = true, sweep = true).associateBy { it.name }
        assertEquals(null, e.getValue("adblock-netfail").stopJs) // pembungkus fetch tidak bisa dilepas dari dokumen berjalan
        assertEquals(null, e.getValue("adblock-diagnet").stopJs)
        // tiap skrip henti memanggil fungsi yang memang didefinisikan skrip pasangannya
        assertTrue(e.getValue("adblock-push").js.contains("window.__dumulAdPushStop = function"))
        assertEquals(AdFrames.PUSH_STOP, e.getValue("adblock-push").stopJs)
        assertTrue(e.getValue("adblock-sweep").js.contains("window.__dumulSweepUndo = function"))
        assertEquals(AdFrames.SWEEP_STOP, e.getValue("adblock-sweep").stopJs)
        assertTrue(e.getValue("adblock-fb-box").js.contains("window.__dumulFbBoxUndo = function"))
        assertEquals(AdFrames.FB_BOX_STOP, e.getValue("adblock-fb-box").stopJs)
        assertTrue(e.getValue("adblock-fb-appbar").js.contains("S.undo = function"))
        assertEquals(AdFrames.FB_APPBAR_STOP, e.getValue("adblock-fb-appbar").stopJs)
    }

    @Test
    fun pemburuBerhentiSetelahStopTidakMenjadwalPindaiBaru() {
        val push = build(cosmetic = true)[1].js
        assertTrue(push.contains("if (off || timer) return;"))
        assertTrue(push.contains("iv = setTimeout("))
    }

    @Test
    fun stopJsTidakMengubahPerbandinganIsi() {
        val a = build(cosmetic = true)[1]
        val b = ScriptEntry(a.name, a.js, a.origins, null)
        assertTrue(a.sameContent(b))
    }
}
