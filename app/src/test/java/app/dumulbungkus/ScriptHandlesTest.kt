package app.dumulbungkus

import app.dumulbungkus.browser.page.PinchZoom
import app.dumulbungkus.script.ScriptEntry
import app.dumulbungkus.script.ScriptHandles
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** v0.36.172 (Fase 1a): pembukuan pegangan skrip per WebView ([ScriptHandles]) dan entri PinchZoom di registry. */
class ScriptHandlesTest {
    private class Rec {
        val added = mutableListOf<String>()
        val dropped = mutableListOf<String>()
        var failAdd = false
        var nullAdd = false
        var failDrop = false
        val handles = ScriptHandles<Any, String>(
            add = { _, e ->
                added += e.name
                if (failAdd) error("add gagal")
                if (nullAdd) null else "h-" + e.name
            },
            drop = {
                dropped += it
                if (failDrop) error("drop gagal")
            },
        )
    }

    private fun entry(name: String) = ScriptEntry(name, "(function(){})();", setOf("*"))

    @Test
    fun pasangPertamaBerhasilYangKeduaDiabaikan() {
        val r = Rec()
        val w = Any()
        assertTrue(r.handles.install(w, entry("a")))
        assertFalse(r.handles.install(w, entry("a")))
        assertEquals(listOf("a"), r.added) // tidak dipasang dua kali
        assertTrue(r.handles.isInstalled(w, "a"))
    }

    @Test
    fun gagalPasangTidakDicatatDanBolehDicobaLagi() {
        val r = Rec()
        val w = Any()
        r.nullAdd = true
        assertFalse(r.handles.install(w, entry("a")))
        r.nullAdd = false
        r.failAdd = true
        assertFalse(r.handles.install(w, entry("a"))) // melempar = sama dengan gagal, bukan crash
        assertFalse(r.handles.isInstalled(w, "a"))
        r.failAdd = false
        assertTrue(r.handles.install(w, entry("a")))
        assertTrue(r.handles.isInstalled(w, "a"))
    }

    @Test
    fun lepasSatuMemanggilDropSekaliDanBolehDipasangLagi() {
        val r = Rec()
        val w = Any()
        r.handles.install(w, entry("a"))
        assertTrue(r.handles.remove(w, "a"))
        assertEquals(listOf("h-a"), r.dropped)
        assertFalse(r.handles.remove(w, "a"))
        assertFalse(r.handles.isInstalled(w, "a"))
        assertTrue(r.handles.install(w, entry("a")))
    }

    @Test
    fun namaBerbedaDiWebViewSamaBerdiriSendiri() {
        val r = Rec()
        val w = Any()
        assertTrue(r.handles.install(w, entry("a")))
        assertTrue(r.handles.install(w, entry("b")))
        assertEquals(setOf("a", "b"), r.handles.names(w))
        assertTrue(r.handles.remove(w, "a"))
        assertEquals(setOf("b"), r.handles.names(w))
    }

    @Test
    fun lepasSemuaHanyaMilikWebViewItu() {
        val r = Rec()
        val w1 = Any()
        val w2 = Any()
        r.handles.install(w1, entry("a"))
        r.handles.install(w1, entry("b"))
        r.handles.install(w2, entry("a"))
        assertEquals(2, r.handles.removeAll(w1))
        assertEquals(emptySet<String>(), r.handles.names(w1))
        assertTrue(r.handles.isInstalled(w2, "a"))
        assertEquals(0, r.handles.removeAll(w1)) // sudah kosong
    }

    @Test
    fun dropYangMelemparTidakMenahanSkripLain() {
        val r = Rec()
        val w = Any()
        r.handles.install(w, entry("a"))
        r.handles.install(w, entry("b"))
        r.failDrop = true
        assertEquals(2, r.handles.removeAll(w))
        assertEquals(listOf("h-a", "h-b"), r.dropped) // dua-duanya dicoba
        assertEquals(emptySet<String>(), r.handles.names(w))
    }

    @Test
    fun entriMenolakNamaIsiDanOriginYangRusak() {
        assertThrows(IllegalArgumentException::class.java) { ScriptEntry("", "x", setOf("*")) }
        assertThrows(IllegalArgumentException::class.java) { ScriptEntry("a b", "x", setOf("*")) }
        assertThrows(IllegalArgumentException::class.java) { ScriptEntry("a", " ", setOf("*")) }
        assertThrows(IllegalArgumentException::class.java) { ScriptEntry("a", "x", emptySet()) }
    }

    @Test
    fun entriPinchZoomMembawaSkripAsliUntukSemuaOrigin() {
        assertEquals("pinch-zoom", PinchZoom.ENTRY.name)
        assertEquals(setOf("*"), PinchZoom.ENTRY.origins)
        assertEquals(PinchZoom.JS, PinchZoom.ENTRY.js)
    }
}
