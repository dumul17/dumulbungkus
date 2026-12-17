package app.dumulbungkus.adblock

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** v0.36.303: aturan daftar izin situs ([AdPrefs.allowedIn], [AdPrefs.withAllowed]). */
class AdPrefsAllowTest {
    @Test fun subdomainIkutIndukYangDiizinkan() {
        val allow = setOf("contoh.com")
        assertTrue(AdPrefs.allowedIn(allow, "contoh.com"))
        assertTrue(AdPrefs.allowedIn(allow, "a.b.contoh.com"))
        assertFalse(AdPrefs.allowedIn(allow, "bukancontoh.com"))
    }

    @Test fun pencarianIndukBerhentiSebelumTld() {
        assertFalse(AdPrefs.allowedIn(setOf("com"), "contoh.com"))
        assertTrue(AdPrefs.allowedIn(setOf("localhost"), "localhost"))
        assertFalse(AdPrefs.allowedIn(emptySet(), ""))
    }

    @Test fun mencabutMembuangIndukJugaTapiBukanSubdomain() {
        val allow = setOf("contoh.com", "a.contoh.com", "x.a.contoh.com", "lain.com")
        assertEquals(setOf("x.a.contoh.com", "lain.com"), AdPrefs.withAllowed(allow, "a.contoh.com", false))
    }

    @Test fun mengizinkanMenambahHostPersisDiSetBaru() {
        val allow = setOf("lain.com")
        val next = AdPrefs.withAllowed(allow, "a.contoh.com", true)
        assertEquals(setOf("lain.com", "a.contoh.com"), next)
        assertNotSame(allow, next)
    }
}
