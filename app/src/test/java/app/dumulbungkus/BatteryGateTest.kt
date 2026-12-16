package app.dumulbungkus

import app.dumulbungkus.download.BatteryAct
import app.dumulbungkus.download.BatteryGate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** v0.36.127: keputusan jeda saat baterai rendah ([BatteryGate]). */
class BatteryGateTest {
    @Test fun rendahHanyaKalauTidakDiCas() {
        assertTrue(BatteryGate.isLow(15, false, 15))
        assertTrue(BatteryGate.isLow(3, false, 15))
        assertFalse(BatteryGate.isLow(16, false, 15))
        assertFalse(BatteryGate.isLow(5, true, 15))
    }

    @Test fun dijedaSaatRendahDanSedangTransfer() {
        assertEquals(BatteryAct.PAUSE, BatteryGate.next(low = true, paused = false, auto = false, override = false, canPause = true))
    }

    @Test fun tidakDijedaSelagiMenyiapkan() {
        assertEquals(BatteryAct.NONE, BatteryGate.next(low = true, paused = false, auto = false, override = false, canPause = false))
    }

    @Test fun jedaUserTidakDisentuh() {
        // user menjeda sendiri lalu baterai pulih: bukan jeda kita, jangan dilanjutkan
        assertEquals(BatteryAct.NONE, BatteryGate.next(low = false, paused = true, auto = false, override = false, canPause = true))
        assertEquals(BatteryAct.NONE, BatteryGate.next(low = true, paused = true, auto = false, override = false, canPause = true))
    }

    @Test fun lanjutOtomatisKalauPulih() {
        assertEquals(BatteryAct.RESUME, BatteryGate.next(low = false, paused = true, auto = true, override = false, canPause = true))
    }

    @Test fun tetapDijedaSelamaMasihRendah() {
        assertEquals(BatteryAct.NONE, BatteryGate.next(low = true, paused = true, auto = true, override = false, canPause = true))
    }

    @Test fun lanjutManualTidakDijedaLagiSampaiPulih() {
        assertEquals(BatteryAct.NONE, BatteryGate.next(low = true, paused = false, auto = false, override = true, canPause = true))
        assertEquals(BatteryAct.CLEAR_OVERRIDE, BatteryGate.next(low = false, paused = false, auto = false, override = true, canPause = true))
        // sesudah pulih lalu turun lagi: dijeda lagi
        assertEquals(BatteryAct.PAUSE, BatteryGate.next(low = true, paused = false, auto = false, override = false, canPause = true))
    }
}
