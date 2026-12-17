package app.dumulbungkus.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** v0.36.324: karakterisasi hasil converter Berkas (bedah BerkasScreen batch 4). Yang butuh SAF/codec tidak ikut. */
class BerkasConvertTest {
    @Test fun hasilBerhasilTanpaBatalDanGalat() {
        val r = RemuxOutcome(true)
        assertTrue(r.ok)
        assertFalse(r.cancelled)
        assertEquals("", r.error)
    }

    @Test fun hasilBatalBukanGalat() {
        val r = RemuxOutcome(false, cancelled = true)
        assertFalse(r.ok)
        assertTrue(r.cancelled)
        assertEquals("", r.error)
    }

    @Test fun hasilGagalMembawaPesan() {
        val r = RemuxOutcome(false, error = "ruang habis")
        assertFalse(r.ok)
        assertFalse(r.cancelled)
        assertEquals("ruang habis", r.error)
    }
}
