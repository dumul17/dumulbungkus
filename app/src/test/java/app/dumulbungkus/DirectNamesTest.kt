package app.dumulbungkus

import app.dumulbungkus.extract.DirectLinks
import app.dumulbungkus.media.HlsVtt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** v0.36.135: nama unik baris HLS ([DirectLinks.uniqueName]) dan anggaran memori subtitle ([HlsVtt]). */
class DirectNamesTest {
    @Test(timeout = 5000) fun namaPanjangKembarTidakMembuatLoopTakBerhenti() {
        // dulu: nomor (n) ikut terpotong oleh batas 150 karakter, kandidatnya itu-itu juga dan loop tidak berhenti
        val stem = "x".repeat(200) + " (sub id)"
        val used = HashSet<String>()
        val names = (1..6).map { DirectLinks.uniqueName(used, stem, "vtt") }
        assertEquals(6, names.toSet().size)
        assertTrue(names.all { it.length <= 150 && it.endsWith(".vtt") })
        assertEquals(6, used.size)
    }

    @Test fun namaPendekTetapApaAdanyaLaluBernomor() {
        val used = HashSet<String>()
        assertEquals("film (720p).ts", DirectLinks.uniqueName(used, "film (720p)", "ts"))
        assertEquals("film (720p) (2).ts", DirectLinks.uniqueName(used, "film (720p)", "ts"))
        assertEquals("film (720p) (3).ts", DirectLinks.uniqueName(used, "film (720p)", "ts"))
    }

    @Test fun anggaranSubtitleTepatDiBatas() {
        assertTrue(!HlsVtt.overBudget(HlsVtt.TOTAL_MAX_BYTES))
        assertTrue(HlsVtt.overBudget(HlsVtt.TOTAL_MAX_BYTES + 1))
        assertTrue(HlsVtt.UNIT_MAX_BYTES <= HlsVtt.TOTAL_MAX_BYTES)
    }
}
