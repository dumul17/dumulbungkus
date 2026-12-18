package app.dumulbungkus

import app.dumulbungkus.browser.page.NightMode
import app.dumulbungkus.browser.page.PinchZoom
import app.dumulbungkus.script.ScriptEntry
import app.dumulbungkus.script.ScriptHandles
import app.dumulbungkus.script.SyncResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** v0.36.174 (Fase 1, semantik replace): [ScriptHandles.sync] dan [ScriptEntry.sameContent]. [ScriptHandlesTest] tidak disentuh. */
class ScriptSyncTest {
    private class Rec {
        val added = mutableListOf<String>() // "nama:isi"
        val dropped = mutableListOf<String>()
        var failAdd = false
        var failDrop = false
        private var n = 0
        val handles = ScriptHandles<Any, String>(
            add = { _, e ->
                added += e.name + ":" + e.js
                if (failAdd) error("add gagal")
                "h" + (++n)
            },
            drop = {
                dropped += it
                if (failDrop) error("drop gagal")
            },
        )
    }

    private fun entry(js: String, vararg origins: String) =
        ScriptEntry("s", js, if (origins.isEmpty()) setOf("*") else origins.toSet())

    @Test
    fun isiSamaDanOriginSamaDianggapSama() {
        assertTrue(entry("a").sameContent(entry("a")))
        assertTrue(entry("a", "x", "y").sameContent(entry("a", "y", "x"))) // urutan origin tidak berarti
        assertFalse(entry("a").sameContent(entry("b")))
        assertFalse(entry("a", "x").sameContent(entry("a", "y")))
    }

    @Test
    fun syncPertamaMemasangDanSamaIsiTidakMemasangLagi() {
        val r = Rec()
        val w = Any()
        assertEquals(SyncResult.INSTALLED, r.handles.sync(w, "s", entry("a")))
        assertEquals(SyncResult.UNCHANGED, r.handles.sync(w, "s", entry("a")))
        assertEquals(listOf("s:a"), r.added)
        assertEquals(emptyList<String>(), r.dropped)
    }

    @Test
    fun beredaIsiMenggantiBaruDipasangDuluBaruLamaDilepas() {
        val r = Rec()
        val w = Any()
        r.handles.sync(w, "s", entry("a"))
        assertEquals(SyncResult.REPLACED, r.handles.sync(w, "s", entry("b")))
        assertEquals(listOf("s:a", "s:b"), r.added)
        assertEquals(listOf("h1"), r.dropped) // hanya yang lama
        assertEquals(setOf("s"), r.handles.names(w))
        assertEquals(SyncResult.UNCHANGED, r.handles.sync(w, "s", entry("b"))) // yang baru jadi acuan
    }

    @Test
    fun beredaOriginSajaJugaMengganti() {
        val r = Rec()
        val w = Any()
        r.handles.sync(w, "s", entry("a", "https://x.test"))
        assertEquals(SyncResult.REPLACED, r.handles.sync(w, "s", entry("a", "https://y.test")))
    }

    @Test
    fun gantiYangGagalMempertahankanYangLamaDanBolehDicobaLagi() {
        val r = Rec()
        val w = Any()
        r.handles.sync(w, "s", entry("a"))
        r.failAdd = true
        assertEquals(SyncResult.FAILED, r.handles.sync(w, "s", entry("b")))
        assertEquals(emptyList<String>(), r.dropped) // yang lama tidak disentuh
        assertTrue(r.handles.isInstalled(w, "s"))
        r.failAdd = false
        assertEquals(SyncResult.REPLACED, r.handles.sync(w, "s", entry("b"))) // acuan masih "a", jadi tetap dianggap beda
    }

    @Test
    fun pasangAwalYangGagalTidakDicatat() {
        val r = Rec()
        val w = Any()
        r.failAdd = true
        assertEquals(SyncResult.FAILED, r.handles.sync(w, "s", entry("a")))
        assertFalse(r.handles.isInstalled(w, "s"))
        r.failAdd = false
        assertEquals(SyncResult.INSTALLED, r.handles.sync(w, "s", entry("a")))
    }

    @Test
    fun entriNullMelepasYangAdaDanAbaikanYangTidakAda() {
        val r = Rec()
        val w = Any()
        assertEquals(SyncResult.ABSENT, r.handles.sync(w, "s", null))
        r.handles.sync(w, "s", entry("a"))
        assertEquals(SyncResult.REMOVED, r.handles.sync(w, "s", null))
        assertEquals(listOf("h1"), r.dropped)
        assertFalse(r.handles.isInstalled(w, "s"))
        assertEquals(SyncResult.ABSENT, r.handles.sync(w, "s", null))
        assertEquals(SyncResult.INSTALLED, r.handles.sync(w, "s", entry("a"))) // bisa pasang lagi
    }

    @Test
    fun dropLamaYangMelemparTidakMembatalkanGanti() {
        val r = Rec()
        val w = Any()
        r.handles.sync(w, "s", entry("a"))
        r.failDrop = true
        assertEquals(SyncResult.REPLACED, r.handles.sync(w, "s", entry("b")))
        assertEquals(SyncResult.UNCHANGED, r.handles.sync(w, "s", entry("b")))
    }

    @Test
    fun syncHanyaMenyentuhWebViewDanNamaItu() {
        val r = Rec()
        val w1 = Any()
        val w2 = Any()
        r.handles.sync(w1, "s", entry("a"))
        r.handles.sync(w2, "s", entry("a"))
        r.handles.sync(w1, "s", entry("b"))
        assertEquals(SyncResult.UNCHANGED, r.handles.sync(w2, "s", entry("a"))) // w2 tidak ikut berubah
        val other = ScriptEntry("t", "x", setOf("*"))
        assertEquals(SyncResult.INSTALLED, r.handles.sync(w1, "t", other))
        assertEquals(setOf("s", "t"), r.handles.names(w1))
    }

    @Test
    fun installTetapMengabaikanNamaYangSamaWalauIsiBeda() {
        // Perilaku lama install dikunci di sini sebagai peringatan: untuk isi bergantung setelan, pakai sync.
        val r = Rec()
        val w = Any()
        assertTrue(r.handles.install(w, entry("a")))
        assertFalse(r.handles.install(w, entry("b")))
        assertEquals(listOf("s:a"), r.added)
    }

    @Test
    fun namaYangTidakCocokDenganEntriDitolak() {
        val r = Rec()
        assertThrows(IllegalArgumentException::class.java) { r.handles.sync(Any(), "lain", entry("a")) }
    }

    @Test
    fun entriNightModeDanPinchZoomBerbedaIsiJadiSyncTidakSalingMenimpa() {
        assertFalse(NightMode.ENTRY.sameContent(PinchZoom.ENTRY))
    }
}
