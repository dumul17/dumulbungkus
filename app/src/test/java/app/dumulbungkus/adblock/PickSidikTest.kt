package app.dumulbungkus.adblock

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class PickSidikTest {
    private val s = PickSidik.Sidik("gambar123.com", "/xf/tramp/", 300, 250, "semprot.com", 1000L, 22)

    @Before @After fun bersih() {
        PickSidik.replaceAll(emptyList())
        PickSidik.clearSeen()
    }

    private fun lihat(url: String, page: String, blocked: Boolean = false, main: Boolean = false, allowed: Boolean = false) =
        PickSidik.observe(url, "gambar123.com", page, blocked, main, allowed, 2000L)

    @Test fun simpanBacaUtuh() {
        assertEquals(listOf(s), PickSidik.decode(PickSidik.encode(listOf(s))))
        assertEquals(emptyList<PickSidik.Sidik>(), PickSidik.decode("rusak\n"))
    }

    @Test fun cocokHostDanAwalan() {
        PickSidik.replaceAll(listOf(s))
        lihat("https://gambar123.com/xf/tramp/a.gif?x=1", "lain.com")
        lihat("https://gambar123.com/xf/tramp/b_300x250.gif", "dua.com", blocked = true)
        lihat("https://gambar123.com/xf/tramp/c_1200x90.gif", "tiga.com") // bentuk bertentangan
        lihat("https://gambar123.com/xf/konten/a.gif", "empat.com")
        val r = PickSidik.report()
        assertTrue(r, r.contains("cocok=1 lemah=1 tertahan=1 situs=2 lawan=0"))
    }

    @Test fun contohLawanMenandaiKotor() {
        PickSidik.replaceAll(listOf(s))
        lihat("https://gambar123.com/xf/tramp/a.gif", "lain.com", main = true)
        assertTrue(PickSidik.all().single().dirty)
        assertTrue(PickSidik.report().contains("lawan=1 KOTOR"))
    }

    @Test fun batasSeratusGugurTertuaDanKotorBertahan() {
        var list = listOf<PickSidik.Sidik>()
        for (i in 0..PickSidik.MAX) list = PickSidik.merged(list, s.copy(prefix = "/p$i/abc/", at = i.toLong()))
        assertEquals(PickSidik.MAX, list.size)
        assertTrue(list.none { it.prefix == "/p0/abc/" })
        assertTrue(PickSidik.merged(listOf(s.copy(dirty = true)), s).single().dirty)
    }

    @Test fun sidikGugurBersamaAturanPath() {
        PickSidik.replaceAll(listOf(s))
        PickSidik.keepOnly(listOf("/lain/abc/"))
        assertEquals("", PickSidik.report())
    }

    @Test fun penyamaranTidakMencatat() {
        val tap = java.io.File(checkNotNull(app.dumulbungkus.AkarSumber.folderOrNull("browser")), "page/RequestTap.kt").readText()
        assertTrue(tap.contains("PickSidik.active && !NetLog.off"))
    }
}
