package app.dumulbungkus.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class CatatanDebugTest {
    @Before fun bersih() = CatatanDebug.hapus()

    @Test fun hostDipangkasKeDomainTerdaftar() {
        CatatanDebug.catat(CatatanDebug.Kategori.UNDUHAN, "gagal", "video.xx.fbcdn.net", status = 404, waktu = 0)
        val t = CatatanDebug.teks()
        assertTrue(t.contains("host=fbcdn.net"))
        assertTrue(t.contains("status=404"))
        assertFalse(t.contains("video.xx"))
    }

    @Test fun jenisBebasDitolakJadiLain() {
        CatatanDebug.catat(CatatanDebug.Kategori.APP, "https://contoh.example/rahasia?token=abc", waktu = 0)
        val t = CatatanDebug.teks()
        assertTrue(t.contains("APP lain"))
        assertFalse(t.contains("rahasia"))
        assertFalse(t.contains("token"))
    }

    @Test fun ringBufferDibatasi200() {
        repeat(250) { CatatanDebug.catat(CatatanDebug.Kategori.APP, "kejadian$it", waktu = it.toLong()) }
        assertEquals(200, CatatanDebug.jumlah())
        assertFalse(CatatanDebug.teks().contains("kejadian49\n"))
        assertTrue(CatatanDebug.teks().contains("kejadian249"))
    }
}
