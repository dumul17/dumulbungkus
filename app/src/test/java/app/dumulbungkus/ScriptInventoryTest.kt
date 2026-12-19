package app.dumulbungkus

import app.dumulbungkus.adblock.AdFrames
import app.dumulbungkus.adblock.Privacy
import app.dumulbungkus.browser.page.AutoUnmute
import app.dumulbungkus.browser.page.CaptureScript
import app.dumulbungkus.browser.page.FrameRef
import app.dumulbungkus.browser.page.InnerScroll
import app.dumulbungkus.browser.page.NightMode
import app.dumulbungkus.browser.page.PinchZoom
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.36.177 (Fase 0 + 1c): inventaris entri skrip awal dokumen yang sudah lewat [ScriptRegistry].
 * Nama harus unik (nama = kunci pegangan per WebView); entri baru wajib ditambahkan ke daftar ini.
 */
class ScriptInventoryTest {
    private val entries = listOf(PinchZoom.ENTRY, NightMode.ENTRY, FrameRef.ENTRY, FrameRef.AV1_ENTRY, AutoUnmute.ENTRY, InnerScroll.ENTRY, CaptureScript.ENTRY)

    @Test
    fun namaEntriUnik() {
        assertEquals(entries.size, entries.map { it.name }.toSet().size)
    }

    @Test
    fun namaEntriTerkunci() {
        assertEquals(setOf("pinch-zoom", "night-mode", "frame-ref", "hide-av1", "auto-unmute", "inner-scroll", "vault-capture"), entries.map { it.name }.toSet())
    }

    @Test
    fun namaEntriAdBlockTerkunciDanTidakBentrok() {
        assertEquals(
            listOf("adblock-netfail", "adblock-push", "adblock-fb-box", "adblock-fb-appbar", "adblock-diagnet", "adblock-sweep"),
            AdFrames.FRAME_NAMES,
        )
        val all = entries.map { it.name } + AdFrames.FRAME_NAMES
        assertEquals(all.size, all.toSet().size)
    }

    @Test
    fun autoUnmuteHanyaBerlakuDiYoutubeDanIsinyaSkripAsli() {
        assertEquals(setOf("https://*.youtube.com"), AutoUnmute.ENTRY.origins)
        assertEquals(AutoUnmute.script(), AutoUnmute.ENTRY.js)
    }

    @Test
    fun namaEntriPrivacyTidakBentrokDenganYangLain() {
        // Privacy dinamis (isinya bergantung setelan): namanya tetap, jadi ikut dikunci di sini
        assertEquals("privacy", Privacy.SCRIPT_NAME)
        val all = entries.map { it.name } + AdFrames.FRAME_NAMES + Privacy.SCRIPT_NAME
        assertEquals(all.size, all.toSet().size)
    }

    @Test
    fun autoUnmuteBisaDihentikanDiDokumenBerjalan() {
        assertEquals("window.__dumulUnmuteStop&&window.__dumulUnmuteStop();", AutoUnmute.ENTRY.stopJs)
        assertTrue(AutoUnmute.ENTRY.js.contains("window.__dumulUnmuteStop = function"))
        assertTrue(AutoUnmute.ENTRY.js.contains("if (stopped) return;"))
    }

    /** v0.36.400 (batch 5 capture): entri capture berlaku semua origin (situs login mana pun); jembatannya dikunci di BridgeHandlesTest. */
    @Test
    fun captureBerlakuDiSemuaOrigin() {
        assertEquals(setOf("*"), CaptureScript.ENTRY.origins)
        assertTrue(CaptureScript.ENTRY.js.contains("dumulVault"))
        assertEquals(CaptureScript.script(), CaptureScript.ENTRY.js)
    }

    @Test
    fun frameRefBerlakuDiSemuaOriginDanIsinyaDipakaiPelapor() {
        assertEquals(setOf("*"), FrameRef.ENTRY.origins)
        assertTrue(FrameRef.ENTRY.js.contains("dumulFrame"))
        assertEquals(setOf("*"), FrameRef.AV1_ENTRY.origins)
    }
}
