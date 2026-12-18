package app.dumulbungkus

import app.dumulbungkus.browser.page.PullGate
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.36.294: karakterisasi keputusan tarik-ke-bawah. v0.36.340: bug scroll komentar YouTube diperbaiki lewat sebab kelima
 * (innerScroller).
 */
class PullGateTest {
    @Test fun halamanBisaDigulirKeAtas() {
        assertTrue(PullGate.canScrollUp(webCanScroll = true, fullscreen = false, pinching = false, verticalFeed = false))
    }

    @Test fun layarPenuhMenahTarik() {
        assertTrue(PullGate.canScrollUp(webCanScroll = false, fullscreen = true, pinching = false, verticalFeed = false))
    }

    @Test fun cubitMenahTarik() {
        assertTrue(PullGate.canScrollUp(webCanScroll = false, fullscreen = false, pinching = true, verticalFeed = false))
    }

    @Test fun ruteFeedVertikalMenahTarik() {
        assertTrue(PullGate.canScrollUp(webCanScroll = false, fullscreen = false, pinching = false, verticalFeed = true))
    }

    @Test fun diPalingAtasTanpaSebabLainBolehMuatUlang() {
        assertFalse(PullGate.canScrollUp(webCanScroll = false, fullscreen = false, pinching = false, verticalFeed = false))
    }

    @Test fun kontainerDalamMenahanTarik() {
        assertTrue(PullGate.canScrollUp(webCanScroll = false, fullscreen = false, pinching = false, verticalFeed = false, innerScroller = true))
    }

    @Test fun semuaKombinasiAdalahAtau() {
        val b = listOf(false, true)
        for (a in b) for (f in b) for (p in b) for (v in b) for (i in b) {
            assertTrue("$a $f $p $v $i", PullGate.canScrollUp(a, f, p, v, i) == (a || f || p || v || i))
        }
    }
}
