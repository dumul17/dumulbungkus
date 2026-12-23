package app.dumulbungkus.vault

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** v0.36.395 (password manager, batch 2): [AutoLock] dengan jam palsu. */
class AutoLockTest {
    private var t = 10_000L
    private fun baru(menit: Int = 5) = AutoLock({ t }, menit)

    @Test fun bawaanLimaMenitDanPilihanSatuLimaLimaBelasTidak() {
        assertEquals(5 * 60_000L, baru().timeoutMs)
        assertEquals(listOf(1, 5, 15, 0), AutoLock.OPTIONS_MINUTES)
        assertEquals(15 * 60_000L, baru(15).timeoutMs)
        assertEquals(5 * 60_000L, baru(7).timeoutMs) // di luar pilihan = bawaan
    }

    @Test fun kedaluwarsaTepatDiBatas() {
        val a = baru(1)
        t += 59_999
        assertFalse(a.expired())
        assertEquals(1L, a.remainingMs())
        t += 1
        assertTrue(a.expired())
        assertEquals(0L, a.remainingMs())
        t += 10_000
        assertEquals(0L, a.remainingMs())
    }

    @Test fun touchMenggeserBatas() {
        val a = baru(1)
        t += 50_000
        a.touch()
        t += 50_000
        assertFalse(a.expired())
        t += 10_000
        assertTrue(a.expired())
    }

    @Test fun kembaliDariLatarSesudahBatasHarusMengunci() {
        val a = baru(5)
        t += 3 * 60_000L
        a.onBackground()
        t += 4 * 60_000L
        assertFalse(a.onForeground()) // di latar 4 menit < 5
        a.onBackground()
        t += 5 * 60_000L
        assertTrue(a.onForeground())
    }

    @Test fun sesiBaruMembuangCatatanLatarBasi() {
        // v0.36.561 H1: latar > batas -> foreground kedaluwarsa -> unlock (sessionStarted) tidak loop terkunci
        val a = baru(5)
        a.onBackground()
        t += AutoLock.BACKGROUND_LIMIT_MS + 60_000
        assertTrue(a.onForeground())
        assertTrue(a.expired())
        a.sessionStarted()
        assertFalse(a.expired())
        t += 4 * 60_000L
        assertFalse(a.expired()) // batas diam dihitung dari sesi baru
        // batas latar berikutnya tetap berlaku, termasuk opsi "Tidak"
        val b = baru(AutoLock.NEVER_MINUTES)
        b.onBackground()
        t += AutoLock.BACKGROUND_LIMIT_MS
        assertTrue(b.onForeground())
        b.sessionStarted()
        assertFalse(b.expired())
        b.onBackground()
        t += AutoLock.BACKGROUND_LIMIT_MS
        assertTrue(b.expired())
    }

    @Test fun sesiYangLahirDiLatarTetapKenaBatasLatar() {
        // unlock ditekan lalu layar mati selagi PBKDF2 jalan: sesi tidak boleh terbuka selamanya
        val a = baru(AutoLock.NEVER_MINUTES)
        a.onBackground()
        t += 500
        a.sessionStarted()
        assertFalse(a.expired())
        t += AutoLock.BACKGROUND_LIMIT_MS
        assertTrue(a.expired())
        assertTrue(a.onForeground())
    }

    @Test fun setMinutesHanyaMenerimaPilihan() {
        val a = baru(5)
        assertFalse(a.setMinutes(2))
        assertEquals(5 * 60_000L, a.timeoutMs)
        assertTrue(a.setMinutes(15))
        assertEquals(15 * 60_000L, a.timeoutMs)
    }

    @Test fun tidakTanpaBatasWaktuSelamaDiDepan() {
        val a = baru(AutoLock.NEVER_MINUTES)
        assertTrue(a.never)
        t += 24 * 60 * 60_000L
        assertFalse(a.expired())
        assertEquals(Long.MAX_VALUE, a.remainingMs())
        assertTrue(a.setMinutes(5))
        assertFalse(a.never)
        assertTrue(a.setMinutes(AutoLock.NEVER_MINUTES))
        assertTrue(a.never)
    }

    @Test fun tidakTetapKedaluwarsaDiLatarLama() {
        val a = baru(AutoLock.NEVER_MINUTES)
        a.onBackground()
        t += AutoLock.BACKGROUND_LIMIT_MS - 1
        assertFalse(a.onForeground()) // balik sebelum batas latar: catatan latar dibersihkan
        t += 60 * 60_000L
        assertFalse(a.expired()) // di depan lagi: tanpa batas waktu
        a.onBackground()
        t += AutoLock.BACKGROUND_LIMIT_MS
        assertTrue(a.onForeground())
        assertTrue(a.expired())
    }
}
