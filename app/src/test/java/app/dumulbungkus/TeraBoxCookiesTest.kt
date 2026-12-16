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
