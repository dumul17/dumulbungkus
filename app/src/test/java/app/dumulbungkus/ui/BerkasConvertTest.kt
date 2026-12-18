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

    /** v0.36.367: ruang dicek SEBELUM nama dan dokumen tujuan dibuat; kurang = dialog, bukan toast. */
    @Test fun ruangDiperiksaSebelumTujuanDibuat() {
        val d = listOf("src/main/java/app/dumulbungkus/ui", "app/src/main/java/app/dumulbungkus/ui")
            .map { java.io.File(it) }.first { it.isDirectory }
        val c = java.io.File(d, "BerkasConvert.kt").readText()
        val body = c.substringAfter("internal fun remuxEntry(").substringBefore("internal fun audioEntry(")
        assertTrue(body.indexOf("TsRemux.spaceShortage(") in 0 until body.indexOf("freeMp4Name("))
        assertTrue(body.indexOf("TsRemux.spaceShortage(") < body.indexOf("DocumentsContract.createDocument("))
        val launch = c.substringAfter("fun launchRemux(").substringBefore("fun launchAudio(")
        assertTrue("BerkasRemux.spaceAlert = short" in launch)
        val r = RemuxOutcome(false, error = "x", space = Pair(200L, 150L))
        assertEquals(Pair(200L, 150L), r.space)
    }
}
