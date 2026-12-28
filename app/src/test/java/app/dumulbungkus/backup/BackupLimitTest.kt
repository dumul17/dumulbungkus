package app.dumulbungkus.backup

import app.dumulbungkus.AkarSumber
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** v0.36.691: hasil akhir ekspor cadangan wajib muat batas baca impor (1.000.000 byte UTF-8). */
class BackupLimitTest {
    @Test fun persisDiBatasBolehLewatSatuByteTidak() {
        assertTrue(Backup.fitsLimit("a".repeat(1_000_000)))
        assertFalse(Backup.fitsLimit("a".repeat(1_000_001)))
    }

    @Test fun kartuCadanganMengecekHasilAkhirSebelumPemilihDibuka() {
        val src = AkarSumber.berkas("ui/BackupCard.kt").readText()
        fun posisi(penanda: String): Int {
            val i = src.indexOf(penanda)
            assertTrue("penanda hilang: $penanda", i >= 0)
            return i
        }
        assertTrue(posisi("Backup.fitsLimit(out)") < posisi("create.launch(backupFileName(login))"))
    }

    @Test fun dihitungByteUtf8BukanKarakter() {
        // "é" dua byte UTF-8: 500.000 karakter persis di batas, satu karakter lagi lewat
        assertTrue(Backup.fitsLimit("é".repeat(500_000)))
        assertFalse(Backup.fitsLimit("é".repeat(500_001)))
    }
}
