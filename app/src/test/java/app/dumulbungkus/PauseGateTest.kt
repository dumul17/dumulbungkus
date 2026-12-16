package app.dumulbungkus

import app.dumulbungkus.download.PauseGate
import app.dumulbungkus.download.PauseGate.Gates
import app.dumulbungkus.download.PauseGate.Move
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** v0.36.136: jeda otomatis gabungan baterai + jadwal ([PauseGate]). */
class PauseGateTest {
    private fun step(g: Gates, paused: Boolean, low: Boolean?, closed: Boolean, can: Boolean = true) =
        PauseGate.step(g, paused, low, closed, can)

    @Test fun baterai_rendah_menjeda_unduhan_yang_berjalan() {
        val o = step(Gates(), paused = false, low = true, closed = false)
        assertEquals(Move.PAUSE, o.move)
        assertTrue(o.gates.batteryHold)
        assertFalse(o.gates.schedHold)
    }

    @Test fun tidak_menjeda_kalau_belum_mentransfer() {
        val o = step(Gates(), paused = false, low = true, closed = true, can = false)
        assertEquals(Move.NONE, o.move)
        assertFalse(o.gates.held)
    }

    @Test fun baterai_pulih_tapi_jendela_masih_tertutup_tidak_melanjutkan() {
        // dulu: gerbang baterai me-RESUME dan unduhan jalan di luar jendela sampai tik berikutnya
        var g = step(Gates(), false, low = true, closed = false).gates // ditahan baterai
        val o1 = step(g, true, low = true, closed = true) // jendela menutup selagi dijeda baterai
        assertEquals(Move.REFRESH, o1.move)
        assertTrue(o1.gates.batteryHold && o1.gates.schedHold)
        g = o1.gates
        val o2 = step(g, true, low = false, closed = true) // baterai pulih, jendela masih tertutup
        assertEquals(Move.REFRESH, o2.move)
        assertFalse(o2.gates.batteryHold)
        assertTrue(o2.gates.schedHold)
        val o3 = step(o2.gates, true, low = false, closed = false) // jendela terbuka
        assertEquals(Move.RESUME, o3.move)
        assertFalse(o3.gates.held)
    }

    @Test fun jendela_terbuka_tapi_baterai_masih_rendah_tidak_melanjutkan() {
        val g = step(Gates(), false, low = true, closed = true).gates
        assertTrue(g.batteryHold && g.schedHold)
        val o = step(g, true, low = true, closed = false)
        assertEquals(Move.REFRESH, o.move)
        assertTrue(o.gates.batteryHold)
        assertFalse(o.gates.schedHold)
    }

    @Test fun lanjutkan_dari_user_mengalahkan_semua_kondisi_buruk() {
        val g = step(Gates(), false, low = true, closed = false).gates // ditahan baterai saja
        // user menekan Lanjutkan (paused jadi false) padahal jendela juga tertutup
        val o = step(g, false, low = true, closed = true)
        assertEquals(Move.NONE, o.move)
        assertFalse(o.gates.held)
        assertTrue(o.gates.batteryOverride && o.gates.schedOverride)
        // tik berikutnya tidak menjeda lagi
        val o2 = step(o.gates, false, low = true, closed = true)
        assertEquals(Move.NONE, o2.move)
        assertFalse(o2.gates.held)
    }

    @Test fun lanjutkan_dari_user_tidak_dibaca_sebagai_lanjut_otomatis_oleh_gerbang_lain() {
        var g = step(Gates(), false, low = true, closed = true).gates // dua penahan
        g = step(g, false, low = true, closed = true).gates // user Lanjutkan: dua override
        // baterai pulih: override baterai dilepas, override jadwal tetap sampai jendela terbuka
        val o = step(g, false, low = false, closed = true)
        assertEquals(Move.NONE, o.move)
        assertFalse(o.gates.batteryOverride)
        assertTrue(o.gates.schedOverride)
        assertFalse(o.gates.held)
    }

    @Test fun jeda_manual_tidak_pernah_dipasangi_penahan_dan_tidak_dilanjutkan_sendiri() {
        var g = Gates()
        // user menjeda sendiri, lalu baterai rendah dan jendela tertutup
        var o = step(g, true, low = true, closed = true)
        assertEquals(Move.NONE, o.move)
        assertFalse(o.gates.held)
        g = o.gates
        // semuanya pulih: tetap dijeda
        o = step(g, true, low = false, closed = false)
        assertEquals(Move.NONE, o.move)
        assertFalse(o.gates.held)
    }

    @Test fun saklar_baterai_dimatikan_selagi_ditahan_melepaskan() {
        val g = step(Gates(), false, low = true, closed = false).gates
        val o = step(g, true, low = false, closed = false) // low = false juga berarti saklar mati
        assertEquals(Move.RESUME, o.move)
        assertFalse(o.gates.held)
    }

    @Test fun baterai_tidak_terbaca_membiarkan_penahan_apa_adanya() {
        val g = step(Gates(), false, low = true, closed = false).gates
        val o = step(g, true, low = null, closed = false)
        assertEquals(Move.NONE, o.move)
        assertTrue(o.gates.batteryHold)
    }

    @Test fun jadwal_dimatikan_atau_dilewati_melepaskan_penahan_jadwal() {
        val g = step(Gates(), false, low = false, closed = true).gates
        assertTrue(g.schedHold)
        val o = step(g, true, low = false, closed = false) // Mulai sekarang: scheduleClosed() jadi false
        assertEquals(Move.RESUME, o.move)
        assertFalse(o.gates.held)
    }

    @Test fun penahan_hanya_boleh_dipasang_saat_dijeda_oleh_gerbang_sendiri() {
        // sudah ditahan jadwal, lalu baterai rendah: penahan baterai ikut terpasang tanpa PAUSE kedua
        val g = step(Gates(), false, low = false, closed = true).gates
        val o = step(g, true, low = true, closed = true)
        assertEquals(Move.REFRESH, o.move)
        assertTrue(o.gates.batteryHold && o.gates.schedHold)
    }
}
