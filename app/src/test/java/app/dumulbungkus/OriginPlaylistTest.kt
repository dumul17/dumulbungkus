package app.dumulbungkus

import app.dumulbungkus.browser.page.FrameRef
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** v0.36.810 (#5): `.m3u` dan playlist samaran lintas origin ikut membawa Origin halaman. */
class OriginPlaylistTest {
    private val halaman = "https://halaman.example/watch"
    private val origin = mapOf("Origin" to "https://halaman.example")

    @Test fun m3uDiperlakukanSepertiM3u8() {
        assertEquals(origin, FrameRef.headersFor("https://cdn.example/daftar.M3U?t=1", halaman))
    }

    @Test fun samaranBaruDapatOriginSesudahDitandai() {
        val url = "https://cdn.example/seg/index-810.txt"
        assertTrue(FrameRef.headersFor(url, halaman).isEmpty())
        FrameRef.markPlaylist(url, false)
        assertEquals(origin, FrameRef.headersFor(url, halaman))
    }

    @Test fun tandaPenyamaranTerpisahDanIkutTerhapus() {
        val url = "https://cdn.example/rahasia-810.css"
        FrameRef.markPlaylist(url, true)
        assertTrue(FrameRef.headersFor(url, halaman).isEmpty())
        assertEquals(origin, FrameRef.headersFor(url, halaman, true))
        FrameRef.clearIncognito()
        assertTrue(FrameRef.headersFor(url, halaman, true).isEmpty())
    }

    @Test fun seoriginTetapTanpaOrigin() {
        val url = "https://halaman.example/a-810.txt"
        FrameRef.markPlaylist(url, false)
        assertTrue(FrameRef.headersFor(url, halaman).isEmpty())
    }
}
