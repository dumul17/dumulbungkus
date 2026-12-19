package app.dumulbungkus

import app.dumulbungkus.browser.page.AutoUnmute
import app.dumulbungkus.browser.page.CaptureScript
import app.dumulbungkus.script.BridgeEntry
import app.dumulbungkus.script.BridgeHandles
import app.dumulbungkus.browser.page.FrameRef
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** v0.36.183 (Fase 1e): [BridgeEntry] (batas origin) dan [BridgeHandles] (pembukuan jembatan per WebView). */
class BridgeHandlesTest {
    private class Rec {
        val added = mutableListOf<String>()
        val dropped = mutableListOf<String>()
        var failAdd = false
        var failDrop = false
        val handles = BridgeHandles<Any, String>(
            add = { _, e, l ->
                if (failAdd) error("add gagal")
                added += e.name + ":" + l
            },
            drop = { _, n ->
                dropped += n
                if (failDrop) error("drop gagal")
            },
        )
    }

    private val w = Any()
    private fun entry(name: String = "b", vararg origins: String) =
        BridgeEntry(name, if (origins.isEmpty()) setOf("https://*.example.com") else origins.toSet())

    @Test
    fun pasangPertamaBerhasilDanDuplikatDiabaikanTanpaMemanggilAdd() {
        val r = Rec()
        assertTrue(r.handles.install(w, entry(), "L1"))
        assertFalse(r.handles.install(w, entry(), "L2"))
        assertEquals(listOf("b:L1"), r.added)
        assertTrue(r.handles.isInstalled(w, "b"))
        assertEquals(setOf("b"), r.handles.names(w))
    }

    @Test
    fun gagalPasangTidakDicatatDanBolehDicobaLagi() {
        val r = Rec()
        r.failAdd = true
        assertFalse(r.handles.install(w, entry(), "L"))
        assertFalse(r.handles.isInstalled(w, "b"))
        r.failAdd = false
        assertTrue(r.handles.install(w, entry(), "L"))
    }

    @Test
    fun lepasMenghapusCatatanWalauDropMelempar() {
        val r = Rec()
        r.handles.install(w, entry(), "L")
        r.failDrop = true
        assertTrue(r.handles.remove(w, "b"))
        assertFalse(r.handles.isInstalled(w, "b"))
        assertFalse(r.handles.remove(w, "b"))
        assertEquals(listOf("b"), r.dropped)
    }

    @Test
    fun webViewBerbedaTidakSalingMengganggu() {
        val r = Rec()
        val w2 = Any()
        assertTrue(r.handles.install(w, entry(), "L"))
        assertTrue(r.handles.install(w2, entry(), "L"))
        assertEquals(2, r.added.size)
    }

    @Test
    fun originBintangHanyaUntukJembatanYangDiizinkan() {
        BridgeEntry("dumulFrame", setOf("*")) // boleh
        assertTrue(runCatching { BridgeEntry("lain", setOf("*")) }.isFailure)
        assertTrue(runCatching { BridgeEntry("dumulFrame", setOf("*", "https://a.com")) }.isFailure) // tidak dicampur
    }

    @Test
    fun namaDanOriginTidakBolehKosong() {
        assertTrue(runCatching { BridgeEntry("", setOf("https://a.com")) }.isFailure)
        assertTrue(runCatching { BridgeEntry("a b", setOf("https://a.com")) }.isFailure)
        assertTrue(runCatching { BridgeEntry("a", emptySet()) }.isFailure)
    }

    @Test
    fun batasOriginJembatanNyataTerkunci() {
        assertEquals("dumulFrame", FrameRef.BRIDGE.name)
        assertEquals(setOf("*"), FrameRef.BRIDGE.origins)
        assertEquals("dumulUnmute", AutoUnmute.BRIDGE.name)
        assertEquals(setOf("https://*.youtube.com"), AutoUnmute.BRIDGE.origins)
        // v0.36.400 (batch 5 capture): nama ketiga masuk WIDE_ALLOWED dengan sadar (keputusan keamanan, lihat CaptureScript)
        assertEquals("dumulVault", CaptureScript.BRIDGE.name)
        assertEquals(setOf("*"), CaptureScript.BRIDGE.origins)
        assertEquals(setOf("dumulFrame", "dumulScroll", "dumulVault"), BridgeEntry.WIDE_ALLOWED)
    }
}
