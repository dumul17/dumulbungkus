package app.dumulbungkus

import app.dumulbungkus.download.BatteryAct
import app.dumulbungkus.download.ScheduleGate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** v0.36.128: jendela jadwal unduh ([ScheduleGate]). */
class ScheduleGateTest {
    private val malam = 23 * 60
    private val pagi = 6 * 60

    @Test fun jendelaMelewatiTengahMalam() {
        assertTrue(ScheduleGate.isOpen(23 * 60, malam, pagi))
        assertTrue(ScheduleGate.isOpen(0, malam, pagi))
        assertTrue(ScheduleGate.isOpen(5 * 60 + 59, malam, pagi))
        assertFalse(ScheduleGate.isOpen(6 * 60, malam, pagi))
        assertFalse(ScheduleGate.isOpen(12 * 60, malam, pagi))
        assertFalse(ScheduleGate.isOpen(22 * 60 + 59, malam, pagi))
    }

    @Test fun jendelaDalamSatuHari() {
        assertTrue(ScheduleGate.isOpen(13 * 60, 13 * 60, 15 * 60))
        assertTrue(ScheduleGate.isOpen(14 * 60 + 59, 13 * 60, 15 * 60))
        assertFalse(ScheduleGate.isOpen(15 * 60, 13 * 60, 15 * 60))
        assertFalse(ScheduleGate.isOpen(12 * 60 + 59, 13 * 60, 15 * 60))
    }

    @Test fun mulaiSamaDenganSelesaiBerartiTanpaBatas() {
        assertTrue(ScheduleGate.isOpen(0, 8 * 60, 8 * 60))
        assertTrue(ScheduleGate.isOpen(12 * 60, 8 * 60, 8 * 60))
    }

    @Test fun menitSampaiTerbuka() {
        assertEquals(0, ScheduleGate.minutesUntilOpen(23 * 60 + 30, malam, pagi))
        assertEquals(30, ScheduleGate.minutesUntilOpen(22 * 60 + 30, malam, pagi))
        assertEquals(11 * 60, ScheduleGate.minutesUntilOpen(12 * 60, malam, pagi))
        // sesudah selesai pagi: terbuka lagi nanti malam, melewati tengah malam tidak mengubah hitungan
        assertEquals(17 * 60, ScheduleGate.minutesUntilOpen(6 * 60, malam, pagi))
        assertEquals(60, ScheduleGate.minutesUntilOpen(12 * 60, 13 * 60, 15 * 60))
        assertEquals(22 * 60, ScheduleGate.minutesUntilOpen(15 * 60, 13 * 60, 15 * 60))
    }

    @Test fun aturanJedaSamaDenganBaterai() {
        assertEquals(BatteryAct.PAUSE, ScheduleGate.next(open = false, paused = false, auto = false, override = false, canPause = true))
        assertEquals(BatteryAct.RESUME, ScheduleGate.next(open = true, paused = true, auto = true, override = false, canPause = true))
        assertEquals(BatteryAct.NONE, ScheduleGate.next(open = true, paused = true, auto = false, override = false, canPause = true))
        assertEquals(BatteryAct.NONE, ScheduleGate.next(open = false, paused = false, auto = false, override = true, canPause = true))
        assertEquals(BatteryAct.CLEAR_OVERRIDE, ScheduleGate.next(open = true, paused = false, auto = false, override = true, canPause = true))
    }

    @Test fun format() {
        assertEquals("23:05", ScheduleGate.fmt(23 * 60 + 5))
        assertEquals("00:00", ScheduleGate.fmt(0))
    }
}
