package app.dumulbungkus

import app.dumulbungkus.browser.sniff.DownloadSettingsText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** v0.36.255: teks Setelan unduhan browser dikunci. */
class DownloadSettingsTextTest {
    @Test fun labelMemuatJumlahFile() {
        assertEquals("File diunduh bersamaan: 3", DownloadSettingsText.label(3))
    }

    @Test fun satuKoneksiPerFile() {
        val t = DownloadSettingsText.note(2, 1)
        assertTrue("satu koneksi per file" in t)
        assertTrue("Total koneksi = 2 file x 1 koneksi = 2." in t)
    }

    @Test fun paralelDikalikan() {
        val t = DownloadSettingsText.note(3, 4)
        assertTrue("paralel, 4 koneksi per file" in t)
        assertTrue("Total koneksi = 3 file x 4 koneksi = 12." in t)
    }
}
