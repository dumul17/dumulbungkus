package app.dumulbungkus

import app.dumulbungkus.browser.tools.RenderDeathBrake
import app.dumulbungkus.browser.tools.RenderDeathBrake.Verdict
import org.junit.Assert.assertEquals
import org.junit.Test

/** v0.36.370: lingkaran muat ulang sesudah proses render mati direm; toast hanya kematian pertama. */
class RenderDeathBrakeTest {
    private val tab = Any()

    @Test fun pertamaToastKeduaDiamKetigaBerhenti() {
        val b = RenderDeathBrake()
        assertEquals(Verdict.RELOAD_TOAST, b.died(tab, 0))
        assertEquals(Verdict.RELOAD_QUIET, b.died(tab, 5_000))
        assertEquals(Verdict.STOP, b.died(tab, 10_000))
    }

    @Test fun sesudahBerhentiHitunganDariNol() {
        val b = RenderDeathBrake()
        b.died(tab, 0); b.died(tab, 1_000); assertEquals(Verdict.STOP, b.died(tab, 2_000))
        assertEquals(Verdict.RELOAD_TOAST, b.died(tab, 3_000))
    }

    @Test fun matiJarangTidakDirem() {
        val b = RenderDeathBrake()
        assertEquals(Verdict.RELOAD_TOAST, b.died(tab, 0))
        assertEquals(Verdict.RELOAD_TOAST, b.died(tab, 61_000)) // di luar jendela: kematian terpisah
        assertEquals(Verdict.RELOAD_QUIET, b.died(tab, 70_000))
        assertEquals(Verdict.RELOAD_TOAST, b.died(tab, 200_000))
    }

    @Test fun tabLainMulaiDariNol() {
        val b = RenderDeathBrake()
        b.died(tab, 0); b.died(tab, 1_000)
        assertEquals(Verdict.RELOAD_TOAST, b.died(Any(), 2_000))
    }
}
