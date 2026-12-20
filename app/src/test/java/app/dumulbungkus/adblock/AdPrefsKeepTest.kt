package app.dumulbungkus.adblock

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** v0.36.433 (UI Aturan iklan saya, patch B): pengecualian sembunyi per situs ([AdPrefs.withKeep]). */
class AdPrefsKeepTest {
    private val k1 = "div#s1.slot<div#m.wrap"

    @Test fun menambahMencabutDanMembuangHostKosong() {
        val a = AdPrefs.withKeep(emptyMap(), "ex.com", k1, true)
        assertEquals(mapOf("ex.com" to setOf(k1)), a)
        val b = AdPrefs.withKeep(a, "ex.com", "p.q<body", true)
        assertEquals(setOf(k1, "p.q<body"), b.getValue("ex.com"))
        val c = AdPrefs.withKeep(b, "ex.com", k1, false)
        assertEquals(mapOf("ex.com" to setOf("p.q<body")), c)
        assertEquals(emptyMap<String, Set<String>>(), AdPrefs.withKeep(c, "ex.com", "p.q<body", false))
    }

    @Test fun tidakBerubahKembalikanObjekYangSama() {
        val a = AdPrefs.withKeep(emptyMap(), "ex.com", k1, true)
        assertSame(a, AdPrefs.withKeep(a, "ex.com", k1, true)) // sudah ada
        assertSame(a, AdPrefs.withKeep(a, "ex.com", "lain", false)) // tidak ada
        assertSame(a, AdPrefs.withKeep(a, "lain.com", k1, false))
        assertSame(a, AdPrefs.withKeep(a, "", k1, true))
        assertSame(a, AdPrefs.withKeep(a, "ex.com", "", true))
        assertSame(a, AdPrefs.withKeep(a, "ex.com", "x".repeat(301), true))
        assertNotSame(a, AdPrefs.withKeep(a, "lain.com", k1, true))
    }

    @Test fun batasJumlahKunciDanHost() {
        var m: Map<String, Set<String>> = emptyMap()
        for (i in 0 until 200) m = AdPrefs.withKeep(m, "ex.com", "k$i", true)
        assertEquals(200, m.getValue("ex.com").size)
        assertSame(m, AdPrefs.withKeep(m, "ex.com", "k200", true)) // penuh per host
        var h: Map<String, Set<String>> = emptyMap()
        for (i in 0 until 100) h = AdPrefs.withKeep(h, "h$i.com", k1, true)
        assertEquals(100, h.size)
        assertSame(h, AdPrefs.withKeep(h, "baru.com", k1, true)) // penuh host
        assertTrue(AdPrefs.withKeep(h, "h5.com", "kedua", true).getValue("h5.com").size == 2) // host lama tetap boleh nambah
    }
}
