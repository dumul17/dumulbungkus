package app.dumulbungkus.adblock

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** v0.36.447 (WOD adaptif): tanda situs spam popup ([AdPrefs.withWod], [AdPrefs.parseWod]) dan kunci situsnya ([AdBlock.wodSite]). */
class AdPrefsWodTest {
    private val ttl = AdPrefs.WOD_TTL_MS
    private val day = 24L * 60 * 60 * 1000

    @Test fun memoriWodTerpisahPerProfil() {
        val src = java.io.File("src/main/java/app/dumulbungkus/adblock/AdPrefs.kt").readText()
        assertTrue("dua map sesi", "wodMapStandar" in src && "wodMapTes" in src)
        assertTrue("dua kunci prefs", "adblock_wod_sites_tes" in src)
    }

    @Test fun menandaiSitusBaruDenganKedaluwarsaTigaPuluhHari() {
        val m = AdPrefs.withWod(emptyMap(), "sfile.mobi", 1_000)
        assertEquals(mapOf("sfile.mobi" to 1_000 + ttl), m)
    }

    @Test fun situsKosongTidakBerarti() {
        val a = AdPrefs.withWod(emptyMap(), "sfile.mobi", 0)
        assertSame(a, AdPrefs.withWod(a, "", 10))
    }

    @Test fun perpanjanganPalingSeringSekaliSehariKembalikanObjekSama() {
        val a = AdPrefs.withWod(emptyMap(), "sfile.mobi", 0)
        assertSame(a, AdPrefs.withWod(a, "sfile.mobi", 1_000)) // baru saja: tidak menulis prefs lagi
        assertSame(a, AdPrefs.withWod(a, "sfile.mobi", day - 1))
        val b = AdPrefs.withWod(a, "sfile.mobi", day + 1) // lewat sehari: diperpanjang
        assertNotSame(a, b)
        assertEquals(day + 1 + ttl, b.getValue("sfile.mobi"))
    }

    @Test fun entriKedaluwarsaDibuangSaatPetaDiganti() {
        val a = AdPrefs.withWod(emptyMap(), "lama.com", 0)
        val b = AdPrefs.withWod(a, "baru.com", ttl + 5)
        assertEquals(setOf("baru.com"), b.keys)
    }

    @Test fun situsKedaluwarsaDitandaiLagiDariAwal() {
        val a = AdPrefs.withWod(emptyMap(), "sfile.mobi", 0)
        val b = AdPrefs.withWod(a, "sfile.mobi", ttl + 1)
        assertEquals(ttl + 1 + ttl, b.getValue("sfile.mobi"))
    }

    @Test fun batasSeratusBuangYangPalingDekatKedaluwarsa() {
        var m: Map<String, Long> = emptyMap()
        for (i in 0 until AdPrefs.WOD_MAX) m = AdPrefs.withWod(m, "h$i.com", i.toLong()) // kedaluwarsa menaik: h0 paling dekat
        assertEquals(AdPrefs.WOD_MAX, m.size)
        val n = AdPrefs.withWod(m, "baru.com", 1_000L)
        assertEquals(AdPrefs.WOD_MAX, n.size)
        assertTrue("baru.com" in n)
        assertFalse("h0.com" in n) // paling dekat kedaluwarsa
        assertTrue("h1.com" in n)
    }

    @Test fun pruneMembuangKedaluwarsaKosongDanMembatasiJumlah() {
        assertEquals(emptyMap<String, Long>(), AdPrefs.pruneWod(emptyMap(), 0))
        val m = AdPrefs.pruneWod(mapOf("hidup.com" to 2000L, "mati.com" to 500L, "nol.com" to 0L, "" to 9_999L), 1_000)
        assertEquals(mapOf("hidup.com" to 2000L), m)
        assertEquals("tepat di batas = kedaluwarsa", emptyMap<String, Long>(), AdPrefs.pruneWod(mapOf("a.com" to 1_000L), 1_000))
        val big = (0 until 150).associate { "s$it.com" to (10_000L + it) }
        val p = AdPrefs.pruneWod(big, 0)
        assertEquals(AdPrefs.WOD_MAX, p.size)
        assertTrue("s149.com" in p) // yang kedaluwarsanya paling jauh dipertahankan
        assertFalse("s0.com" in p)
    }

    @Test fun parseTanpaIsiKosong() {
        assertEquals(emptyMap<String, Long>(), AdPrefs.parseWod(null, 0))
        assertEquals(emptyMap<String, Long>(), AdPrefs.parseWod("", 0))
    }

    // ---------- kunci situs ----------

    @Test fun kunciSitusAdalahEtldSatuDanCerminSubdomainSatuTanda() {
        assertEquals("sfile.mobi", AdBlock.wodSite("sfile.mobi"))
        assertEquals("sfile.mobi", AdBlock.wodSite("m.sfile.mobi"))
        assertEquals("sfile.mobi", AdBlock.wodSite("SFILE.mobi."))
        assertEquals("situs.co.id", AdBlock.wodSite("a.b.situs.co.id"))
    }

    @Test fun tenantPlatformTetapTerpisah() {
        assertEquals("a.github.io", AdBlock.wodSite("a.github.io"))
        assertEquals("b.github.io", AdBlock.wodSite("x.b.github.io"))
    }

    @Test fun hostTidakLayakDitolak() {
        for (bad in listOf("", "   ", "localhost", "192.168.1.5", "10.0.0.1", "[::1]", "co.id", "github.io", "blogspot.com", "google.com", "m.facebook.com", "terabox.com", "cloudfront.net")) {
            assertEquals("seharusnya ditolak: $bad", "", AdBlock.wodSite(bad))
        }
    }
}
