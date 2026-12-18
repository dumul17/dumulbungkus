package app.dumulbungkus.media

import org.junit.Assert.assertEquals
import org.junit.Test

/** v0.36.148 (audit #12): progres subtitle tidak menghitung dobel byte yang sudah tertulis saat Lanjutkan. */
class HlsVttAheadTest {
    @Test fun unduhanBaruSemuaDihitungSebagaiAhead() {
        assertEquals(500L, HlsVtt.aheadFor(total = 500L, done = 0L))
    }

    @Test fun lanjutkanTidakMenghitungDobelByteYangSudahTertulis() {
        val done = 300L
        val ahead = HlsVtt.aheadFor(total = 500L, done = done)
        assertEquals(200L, ahead)
        assertEquals(500L, done + ahead) // yang tampil = total, bukan 800
    }

    @Test fun sudahTertulisLebihBanyakDariYangDiambilTidakNegatif() {
        assertEquals(0L, HlsVtt.aheadFor(total = 100L, done = 300L))
    }
}
