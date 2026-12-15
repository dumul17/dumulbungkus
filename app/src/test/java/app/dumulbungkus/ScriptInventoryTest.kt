package app.dumulbungkus

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.36.177 (Fase 0 + 1c): inventaris entri skrip awal dokumen yang sudah lewat [ScriptRegistry].
 * Nama harus unik (nama = kunci pegangan per WebView); entri baru wajib ditambahkan ke daftar ini.
 */
class ScriptInventoryTest {
    private val entries = listOf(PinchZoom.ENTRY, NightMode.ENTRY, FrameRef.ENTRY, FrameRef.AV1_ENTRY)

    @Test
    fun namaEntriUnik() {
        assertEquals(entries.size, entries.map { it.name }.toSet().size)
    }

    @Test
    fun namaEntriTerkunci() {
        assertEquals(setOf("pinch-zoom", "night-mode", "frame-ref", "hide-av1"), entries.map { it.name }.toSet())
    }

    @Test
    fun namaEntriAdBlockTerkunciDanTidakBentrok() {
        assertEquals(
            listOf("adblock-netfail", "adblock-push", "adblock-fb-box", "adblock-fb-appbar", "adblock-diagnet", "adblock-sweep"),
            AdBlock.FRAME_NAMES,
        )
        val all = entries.map { it.name } + AdBlock.FRAME_NAMES
        assertEquals(all.size, all.toSet().size)
    }

    @Test
    fun frameRefBerlakuDiSemuaOriginDanIsinyaDipakaiPelapor() {
        assertEquals(setOf("*"), FrameRef.ENTRY.origins)
        assertTrue(FrameRef.ENTRY.js.contains("dumulFrame"))
        assertEquals(setOf("*"), FrameRef.AV1_ENTRY.origins)
    }
}
