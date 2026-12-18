package app.dumulbungkus

import app.dumulbungkus.extract.TeraBoxCookies
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TeraBoxCookiesTest {
    @Test
    fun setiapCookieDimatikanVersiDomainDanHost() {
        assertEquals(
            listOf("ndus=; Max-Age=0; Path=/; Secure; Domain=.terabox.com", "ndus=; Max-Age=0; Path=/; Secure"),
            TeraBoxCookies.expire("ndus=abc==", "terabox.com"),
        )
    }

    @Test
    fun headerKosongTidakMenghasilkanApaApa() {
        assertTrue(TeraBoxCookies.expire("", "terabox.com").isEmpty())
    }
}

/** v0.36.366: ndus dari login dioper ke domain share; hanya nilai yang aman yang dipasang ulang. */
class TeraBoxNdusBridgeTest {
    @org.junit.Test fun ndusDiambilDariCookieGabungan() {
        org.junit.Assert.assertEquals("abc-1_2==", TeraBoxCookies.ndusOf("lang=id; ndus=abc-1_2==; ndut_fmt=x"))
    }

    @org.junit.Test fun tanpaNdusAtauKosongNull() {
        org.junit.Assert.assertNull(TeraBoxCookies.ndusOf("lang=id"))
        org.junit.Assert.assertNull(TeraBoxCookies.ndusOf(""))
        org.junit.Assert.assertNull(TeraBoxCookies.ndusOf(null))
    }

    @org.junit.Test fun nilaiTidakAmanDitolak() {
        org.junit.Assert.assertNull(TeraBoxCookies.ndusOf("ndus=a b"))
        org.junit.Assert.assertNull(TeraBoxCookies.ndusOf("ndus="))
        org.junit.Assert.assertNull(TeraBoxCookies.ndusOf("ndus=" + "a".repeat(600)))
    }

    @org.junit.Test fun cookieJembatanBerdomainRoot() {
        org.junit.Assert.assertEquals("ndus=abc; Domain=.1024terabox.com; Path=/; Secure", TeraBoxCookies.bridgeCookie("abc", "1024terabox.com"))
    }
}
