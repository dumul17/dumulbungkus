package app.dumulbungkus

import app.dumulbungkus.download.StallGuard
import app.dumulbungkus.download.WakePolicy
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** v0.36.112: [StallGuard] dan [WakePolicy]. */
class DownloadGuardsTest {
    private val min = 16_000L
    private val win = 180_000L

    @Test fun lancarTidakPernahStall() {
        val g = StallGuard(win, min)
        var bytes = 0L
        var t = 0L
        repeat(100) {
            assertFalse(g.check(t, bytes, true))
            t += 15_000
            bytes += 500_000
        }
    }

    @Test fun menetesSatuBytePerMenitDiputus() {
        val g = StallGuard(win, min)
        var hit = false
        var t = 0L
        var bytes = 0L
        while (t <= win + 30_000) {
            if (g.check(t, bytes, true)) hit = true
            t += 15_000
            if (t % 60_000 == 0L) bytes += 1
        }
        assertTrue(hit)
    }

    @Test fun satuPemutusanPerJendela() {
        val g = StallGuard(win, min)
        var n = 0
        var t = 0L
        while (t <= win * 2 + 30_000) {
            if (g.check(t, 0, true)) n++
            t += 15_000
        }
        assertTrue(n == 2)
    }

    @Test fun jedaOfflineRemuxTidakDihitung() {
        val g = StallGuard(win, min)
        assertFalse(g.check(0, 0, true))
        assertFalse(g.check(100_000, 0, false)) // dijeda: jendela dibuang
        assertFalse(g.check(250_000, 0, true)) // lanjut: mulai dari nol, belum 3 menit
        assertFalse(g.check(400_000, 0, true))
        assertTrue(g.check(430_000, 0, true))
    }

    @Test fun hitunganTurunItemBaruMulaiLagi() {
        val g = StallGuard(win, min)
        g.check(0, 1_000_000, true)
        assertFalse(g.check(200_000, 0, true)) // item baru: hitungan kembali ke 0, tanda baru
    }

    @Test fun wakelockDiperpanjangSetelahSeparuhBatas() {
        val h = 6 * 60 * 60 * 1000L
        assertFalse(WakePolicy.renewDue(h / 2 - 1, 0, h))
        assertTrue(WakePolicy.renewDue(h / 2, 0, h))
    }
}
