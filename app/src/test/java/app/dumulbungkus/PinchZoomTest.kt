package app.dumulbungkus

import app.dumulbungkus.browser.page.PinchZoom
import org.junit.Assert.assertEquals
import org.junit.Test

/** v0.36.129: penulisan ulang meta viewport supaya zoom cubit tidak dikunci situs ([PinchZoom.rewriteViewport]). */
class PinchZoomTest {
    @Test
    fun buangKunciZoomDanPasangYangLonggar() {
        assertEquals(
            "width=device-width,initial-scale=1,user-scalable=yes,maximum-scale=10",
            PinchZoom.rewriteViewport("width=device-width, initial-scale=1, maximum-scale=1, user-scalable=no"),
        )
    }

    @Test
    fun titikKomaDanHurufBesarDikenali() {
        assertEquals(
            "width=320,user-scalable=yes,maximum-scale=10",
            PinchZoom.rewriteViewport("width=320; User-Scalable = 0; MINIMUM-SCALE=1"),
        )
    }

    @Test
    fun kosongTetapMenghasilkanIzinZoom() {
        assertEquals("user-scalable=yes,maximum-scale=10", PinchZoom.rewriteViewport(""))
    }

    @Test
    fun hasilSudahBeresTidakBerubahLagi() {
        val once = PinchZoom.rewriteViewport("width=device-width,user-scalable=no")
        assertEquals(once, PinchZoom.rewriteViewport(once))
    }
}
