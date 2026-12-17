package app.dumulbungkus

import app.dumulbungkus.browser.PullGate
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.36.294: karakterisasi keputusan tarik-ke-bawah (dipindah apa adanya dari BrowserActivity). Yang dikunci adalah perilaku
 * SEKARANG, termasuk bug scroll komentar YouTube (2026-12-16): kontainer gulir dalam halaman tidak terlihat, jadi tarik-ke-bawah
 * di sana dibaca "di paling atas". Kalau perbaikan rute komentar nanti mengubah [kontainerDalamTidakTerlihat], itu perubahan
 * disengaja di patch perilaku sendiri: ubah asersinya di sana, bukan di patch ini.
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

    /** BUG YANG DIKETAHUI, dikunci apa adanya: panel komentar YouTube menggulir di kontainer dalam, WebView-nya sendiri "di atas". */
    @Test fun kontainerDalamTidakTerlihat() {
        // /watch (bukan Shorts): verticalFeed false, WebView tidak bisa digulir ke atas karena yang menggulir kontainer komentar.
        assertFalse(PullGate.canScrollUp(webCanScroll = false, fullscreen = false, pinching = false, verticalFeed = false))
    }

    @Test fun semuaKombinasiAdalahAtau() {
        val b = listOf(false, true)
        for (a in b) for (f in b) for (p in b) for (v in b) {
            assertTrue("$a $f $p $v", PullGate.canScrollUp(a, f, p, v) == (a || f || p || v))
        }
    }
}
