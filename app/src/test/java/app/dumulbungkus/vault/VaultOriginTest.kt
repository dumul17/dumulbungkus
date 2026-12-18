package app.dumulbungkus.vault

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** v0.36.395 (password manager, batch 2): [VaultOrigin.of], hanya https kanonik yang diterima. */
class VaultOriginTest {
    @Test fun httpsDikanonkan() {
        assertEquals("https://example.com", VaultOrigin.of("https://example.com/login?x=1#a"))
        assertEquals("https://example.com", VaultOrigin.of("  HTTPS://EXAMPLE.COM:443/  "))
        assertEquals("https://example.com:8443", VaultOrigin.of("https://example.com:8443/x"))
        assertEquals("https://xn--bcher-kva.example", VaultOrigin.of("https://b\u00fccher.example"))
        assertEquals("https://example.com", VaultOrigin.of("https://user:pw@example.com"))
    }

    @Test fun selainHttpsDitolak() {
        assertNull(VaultOrigin.of("http://example.com"))
        assertNull(VaultOrigin.of("http://localhost:8080"))
        assertNull(VaultOrigin.of("ftp://example.com"))
        assertNull(VaultOrigin.of("javascript:alert(1)"))
        assertNull(VaultOrigin.of("example.com"))
        assertNull(VaultOrigin.of("https:/example.com"))
        assertNull(VaultOrigin.of(""))
    }

    @Test fun ipv6DitolakDanTitikEkorTidakPernahMenghasilkanOriginBertitik() {
        assertNull(VaultOrigin.of("https://[::1]:8443/"))
        assertNull(VaultOrigin.of("https://[2001:db8::1]/"))
        val r = VaultOrigin.of("https://example.com./")
        assertTrue(r == null || r == "https://example.com") // OkHttp boleh membuang titik ekor; yang pasti tidak ada origin bertitik
        assertNull(VaultOrigin.of("https://example.com.:8443/")?.takeIf { it.substringAfter("https://").substringBefore(':').endsWith(".") })
    }

    @Test fun hasilIdempoten() {
        for (u in listOf("https://Example.com/a", "https://example.com:8443", "https://b\u00fccher.example/x")) {
            val o = VaultOrigin.of(u)!!
            assertEquals(o, VaultOrigin.of(o))
        }
    }
}
