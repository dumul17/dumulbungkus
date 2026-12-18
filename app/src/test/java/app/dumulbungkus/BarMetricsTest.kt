package app.dumulbungkus

import app.dumulbungkus.browser.shell.BarMetrics
import org.junit.Assert.assertEquals
import org.junit.Test

/** v0.36.269: padding tombol bar bawah dan pudarnya Maju dikunci, supaya pemindahan dari BrowserActivity tidak mengubah hasilnya. */
class BarMetricsTest {
    @Test fun satuAtauDuaTombolPaddingLonggar() {
        assertEquals(30, BarMetrics.padFor(2, 3f))
        assertEquals(25, BarMetrics.padFor(1, 2.5f))
        assertEquals(10, BarMetrics.padFor(0, 1f))
    }

    @Test fun tigaTombolAtauLebihPaddingRapat() {
        assertEquals(24, BarMetrics.padFor(3, 3f))
        assertEquals(22, BarMetrics.padFor(4, 2.75f))
    }

    @Test fun paddingDibulatkanKeBawah() {
        assertEquals(26, BarMetrics.padFor(2, 2.65f)) // 26,5
        assertEquals(20, BarMetrics.padFor(5, 2.6f)) // 20,8
    }

    @Test fun majuPudarKalauTidakAdaHalamanDiDepan() {
        assertEquals(1f, BarMetrics.forwardAlpha(true), 0f)
        assertEquals(0.35f, BarMetrics.forwardAlpha(false), 0f)
    }
}
