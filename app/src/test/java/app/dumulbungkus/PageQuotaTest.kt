package app.dumulbungkus

import app.dumulbungkus.browser.tools.FrameMediaKind
import app.dumulbungkus.browser.tools.PageQuota
import app.dumulbungkus.browser.sniff.SniffKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** v0.36.266: jatah per halaman dan jenis temuan dari laporan frame dikunci, supaya pemindahan dari BrowserActivity tidak mengubah hasilnya. */
class PageQuotaTest {
    @Test fun jatahPengukuranHabisSetelahBatas() {
        val q = PageQuota(3, 10)
        repeat(3) { assertTrue(q.takeProbe()) }
        assertFalse(q.takeProbe())
        assertFalse(q.takeProbe())
    }

    @Test fun jatahUnduhOtomatisHabisSetelahBatas() {
        val q = PageQuota(30, 2)
        assertTrue(q.takeAutoStart())
        assertTrue(q.takeAutoStart())
        assertFalse(q.takeAutoStart())
    }

    @Test fun keduaJatahBerdiriSendiri() {
        val q = PageQuota(1, 1)
        assertTrue(q.takeProbe())
        assertFalse(q.takeProbe())
        assertTrue(q.takeAutoStart())
    }

    @Test fun resetMengisiUlangKeduanya() {
        val q = PageQuota(1, 1)
        q.takeProbe(); q.takeProbe(); q.takeAutoStart(); q.takeAutoStart()
        q.reset()
        assertTrue(q.takeProbe())
        assertTrue(q.takeAutoStart())
        assertFalse(q.takeProbe())
        assertFalse(q.takeAutoStart())
    }

    @Test fun jatahNolLangsungDitolak() {
        val q = PageQuota(0, 0)
        assertFalse(q.takeProbe())
        assertFalse(q.takeAutoStart())
    }

    @Test fun jenisHasilKlasifikasiMenang() {
        assertEquals(SniffKind.DASH, FrameMediaKind.of(SniffKind.DASH, 'a'))
        assertEquals(SniffKind.HLS, FrameMediaKind.of(SniffKind.HLS, 'v'))
    }

    @Test fun tanpaKlasifikasiMemakaiHurufLaporan() {
        assertEquals(SniffKind.AUDIO, FrameMediaKind.of(null, 'a'))
        assertEquals(SniffKind.HLS, FrameMediaKind.of(null, 'h'))
        assertEquals(SniffKind.VIDEO, FrameMediaKind.of(null, 'v'))
        assertEquals(SniffKind.VIDEO, FrameMediaKind.of(null, 'x'))
    }
}
