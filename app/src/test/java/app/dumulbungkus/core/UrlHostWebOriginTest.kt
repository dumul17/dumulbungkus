package app.dumulbungkus.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * v0.36.394 (password manager, batch 1): karakterisasi [UrlHost.webOrigin], dasar kecocokan origin untuk vault nanti (capture dan
 * autofill hanya untuk origin persis). Mengunci perilaku SEKARANG, nol perubahan produksi. Yang sengaja belum dikunci karena
 * perlu keputusan di batch 6: host dengan titik ekor ("example.com.") dan host IPv6 (tanda kurung); lihat peta batch.
 */
class UrlHostWebOriginTest {
    private fun o(u: String) = UrlHost.webOrigin(u)

    @Test fun jalurQueryFragmentDanUserinfoDibuang() {
        assertEquals("https://example.com", o("https://example.com/login?next=/a#x"))
        assertEquals("https://example.com", o("https://user:pw@example.com/"))
    }

    @Test fun skemaDanHostDijadikanHurufKecil() {
        assertEquals("https://example.com", o("HTTPS://EXAMPLE.Com/Masuk"))
    }

    @Test fun portBawaanDibuangPortLainDipertahankan() {
        assertEquals("https://example.com", o("https://example.com:443/"))
        assertEquals("https://example.com:8443", o("https://example.com:8443/"))
        assertEquals("http://example.com", o("http://example.com:80/"))
        assertEquals("http://example.com:8080", o("http://example.com:8080/"))
        // port 443 di http dan 80 di https BUKAN port bawaan skemanya
        assertEquals("http://example.com:443", o("http://example.com:443/"))
        assertEquals("https://example.com:80", o("https://example.com:80/"))
    }

    @Test fun skemaMembedakanOrigin() {
        assertEquals(false, o("http://example.com") == o("https://example.com"))
    }

    @Test fun subdomainTidakDisamakan() {
        assertEquals("https://accounts.example.com", o("https://accounts.example.com/x"))
        assertEquals(false, o("https://accounts.example.com") == o("https://example.com"))
    }

    @Test fun idnDijadikanPunycode() {
        assertEquals("https://xn--bcher-kva.example", o("https://b\u00fccher.example/"))
    }

    @Test fun bukanHttpAtauBukanAlamatMenghasilkanNull() {
        assertNull(o("ftp://example.com/"))
        assertNull(o("javascript:alert(1)"))
        assertNull(o("data:text/html,hai"))
        assertNull(o("file:///sdcard/a.html"))
        assertNull(o("about:blank"))
        assertNull(o("example.com"))
        assertNull(o(""))
    }

    @Test fun originIpv6Berkurung() {
        org.junit.Assert.assertEquals("http://[::1]:8080", o("http://[::1]:8080/x"))
    }
}
