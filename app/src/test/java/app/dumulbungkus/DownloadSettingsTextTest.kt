package app.dumulbungkus

import app.dumulbungkus.browser.sniff.DownloadSettingsText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** v0.36.255: teks Setelan unduhan browser dikunci. */
class DownloadSettingsTextTest {
    @Test fun labelMemuatJumlahFile() {
        assertEquals("File diunduh bersamaan: 3", DownloadSettingsText.label("File diunduh bersamaan: %1\$d", 3))
    }

    @Test fun satuKoneksiPerFile() {
        val t = DownloadSettingsText.note("satu koneksi per file. Total koneksi = %2\$d file x %3\$d koneksi = %4\$d.", "satu koneksi per file", 2, 1)
        assertTrue("satu koneksi per file" in t)
        assertTrue("Total koneksi = 2 file x 1 koneksi = 2." in t)
    }

    @Test fun paralelDikalikan() {
        val t = DownloadSettingsText.note("%1\$s. Total koneksi = %2\$d file x %3\$d koneksi = %4\$d.", "paralel, 4 koneksi per file", 3, 4)
        assertTrue("paralel, 4 koneksi per file" in t)
        assertTrue("Total koneksi = 3 file x 4 koneksi = 12." in t)
    }
}
