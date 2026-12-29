package app.dumulbungkus

import app.dumulbungkus.browser.page.FrameGuard
import app.dumulbungkus.browser.page.FrameRef
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** v0.36.118: [FrameGuard]. */
class FrameGuardTest {
    @Test fun originOfNormalizesAndRejectsNonHttp() {
        assertEquals("https://example.com", FrameGuard.originOf("https://EXAMPLE.com/a/b?x=1#f"))
        assertEquals("http://example.com:8080", FrameGuard.originOf("http://example.com:8080/x"))
        assertEquals("https://example.com", FrameGuard.originOf("https://example.com:443/"))
        assertNull(FrameGuard.originOf("about:blank"))
        assertNull(FrameGuard.originOf("data:text/html,x"))
        assertNull(FrameGuard.originOf(null))
    }

    // v0.36.747: player frame utama / tanpa laporan frame: Origin halaman dititipkan hanya
    // untuk playlist lintas origin, tidak ke seorigin, tidak turun HTTPS ke HTTP, file biasa kosong
    @Test fun originHalamanDititipkanPlaylistLintasOriginSaja() {
        assertEquals(
            mapOf("Origin" to "https://halaman.example"),
            FrameRef.headersFor("https://cdn.example/playlist.m3u8", "https://halaman.example/watch"),
        )
        assertEquals(
            mapOf("Origin" to "https://halaman.example"),
            FrameRef.headersFor("https://cdn.example/manifest.mpd?token=1", "https://halaman.example/watch"),
        )
        assertTrue(FrameRef.headersFor("https://cdn.example/a.mp4", "https://halaman.example/watch").isEmpty())
        assertTrue(FrameRef.headersFor("https://halaman.example/playlist.m3u8", "https://halaman.example/watch").isEmpty())
        assertTrue(FrameRef.headersFor("http://cdn.example/playlist.m3u8", "https://halaman.example/watch").isEmpty())
        assertTrue(FrameRef.headersFor("https://cdn.example/playlist.m3u8", "").isEmpty())
        assertTrue(FrameRef.headersFor("bukan-url", "https://halaman.example/watch").isEmpty())
    }

    @Test fun mainFrameReportMustMatchCurrentPage() {
        assertTrue(FrameGuard.mainFrameReportCurrent("https://a.example", "https://a.example/page?x=1"))
        assertTrue(FrameGuard.mainFrameReportCurrent("https://a.example/", "https://A.example/other")) // garis miring akhir dan huruf besar
        assertFalse(FrameGuard.mainFrameReportCurrent("https://a.example", "https://b.example/page")) // laporan halaman lama
        assertFalse(FrameGuard.mainFrameReportCurrent("http://a.example", "https://a.example/")) // skema beda = dokumen lain
        assertFalse(FrameGuard.mainFrameReportCurrent("https://a.example:8443", "https://a.example/"))
    }

    @Test fun unknownCurrentPageIsNotJudged() {
        assertTrue(FrameGuard.mainFrameReportCurrent("https://a.example", null))
        assertTrue(FrameGuard.mainFrameReportCurrent("https://a.example", "about:blank"))
    }

    @Test fun mainRequestMatchesCurrentOrOriginalUrlIgnoringFragment() {
        val cur = listOf<String?>("https://b.example/page#top", "https://a.example/go")
        assertTrue(FrameGuard.mainRequestCurrent("https://b.example/page", cur))
        assertTrue(FrameGuard.mainRequestCurrent("https://a.example/go", cur)) // alamat asal sebelum dialihkan
        assertFalse(FrameGuard.mainRequestCurrent("https://c.example/old.mp4", cur))
        assertFalse(FrameGuard.mainRequestCurrent("https://c.example/old.mp4", listOf(null, null)))
    }
}
