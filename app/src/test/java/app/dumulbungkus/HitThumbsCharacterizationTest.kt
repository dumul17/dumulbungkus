package app.dumulbungkus

import app.dumulbungkus.browser.sniff.HitThumbs
import org.junit.Assert.assertEquals
import org.junit.Test

/** Batch refactor 1 (karakterisasi saja): format durasi thumbnail dikunci apa adanya. */
class HitThumbsCharacterizationTest {
    @Test fun durTextMembulatkanKeDetikTerdekat() {
        assertEquals("0:00", HitThumbs.durText(0L))
        assertEquals("0:00", HitThumbs.durText(499L))
        assertEquals("0:01", HitThumbs.durText(500L))
        assertEquals("0:32", HitThumbs.durText(32_000L))
        assertEquals("12:05", HitThumbs.durText(725_000L))
        assertEquals("1:02:03", HitThumbs.durText(3_723_000L))
    }

    @Test fun sisaMsSatuPintuHitungan() {
        val ms = 1_000_000L
        assertEquals(5_000L, HitThumbs.sisaMs(deadline = 10_000L * ms, extraNs = 0L, now = 5_000L * ms))
        assertEquals(35_000L, HitThumbs.sisaMs(deadline = 10_000L * ms, extraNs = 30_000L * ms, now = 5_000L * ms))
        assertEquals(-1_000L, HitThumbs.sisaMs(deadline = 10_000L * ms, extraNs = 0L, now = 11_000L * ms))
    }
}
