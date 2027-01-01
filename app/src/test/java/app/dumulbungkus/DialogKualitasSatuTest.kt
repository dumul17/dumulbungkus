package app.dumulbungkus

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** v0.36.812 (M12): dialog kualitas HLS hanya boleh dibuka lewat gerbang satu-dialog. */
class DialogKualitasSatuTest {
    private val sumber = AkarSumber.berkas("browser/sniff/HitDownloads.kt").readText()

    @Test fun dialogKualitasLewatGerbang() {
        assertTrue("qualityGate.withLock" in sumber)
        // satu deklarasi + satu pemanggilan (di dalam gerbang); jalur lain tidak boleh memanggil langsung
        assertEquals(2, Regex("""\bshowQualityDialog\(""").findAll(sumber).count())
    }
}
