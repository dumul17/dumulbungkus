package app.dumulbungkus

import app.dumulbungkus.browser.sniff.ScanGate
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScanGateTest {
    @Test fun firstCallAlwaysSchedules() {
        assertTrue(ScanGate(1000L).allow(0L, 0))
        assertTrue(ScanGate(1000L).allow(5_000L, 7))
    }

    @Test fun burstInsideWindowSharesOneSchedule() {
        val g = ScanGate(1000L)
        assertTrue(g.allow(10_000L, 1))
        assertFalse(g.allow(10_001L, 1))
        assertFalse(g.allow(10_500L, 1))
        assertFalse(g.allow(10_999L, 1))
    }

    @Test fun laterHitGetsItsOwnSchedule() {
        val g = ScanGate(1000L)
        assertTrue(g.allow(10_000L, 1))
        assertTrue(g.allow(11_000L, 1)) // tepat di tepi jendela: jendela baru
        assertFalse(g.allow(11_400L, 1))
        assertTrue(g.allow(20_000L, 1))
    }

    @Test fun newPageGenerationAlwaysOpensANewWindow() {
        val g = ScanGate(1000L)
        assertTrue(g.allow(10_000L, 1))
        assertTrue(g.allow(10_100L, 2)) // halaman baru: tidak boleh ikut jadwal halaman lama
        assertFalse(g.allow(10_200L, 2))
        assertTrue(g.allow(10_300L, 1)) // kembali ke generasi lama = generasi berbeda dari yang terakhir tercatat
    }

    @Test fun clockGoingBackwardsDoesNotSwallowSchedules() {
        val g = ScanGate(1000L)
        assertTrue(g.allow(10_000L, 1))
        assertTrue(g.allow(9_000L, 1)) // waktu mundur (tidak seharusnya terjadi): jadwalkan saja, jangan menelan
    }
}
