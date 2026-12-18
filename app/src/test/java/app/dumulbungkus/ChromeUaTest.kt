package app.dumulbungkus

import app.dumulbungkus.browser.page.UserAgents
import org.junit.Assert.assertEquals
import org.junit.Test

/** v0.36.284: pembersihan UA bawaan WebView jadi Chrome seluler dikunci, supaya pemindahan dari BrowserActivity tidak mengubah hasilnya. */
class ChromeUaTest {
    private val raw = "Mozilla/5.0 (Linux; Android 13; Pixel 7 Build/TQ3A; wv) AppleWebKit/537.36 (KHTML, like Gecko) Version/4.0 Chrome/120.0.6099.230 Mobile Safari/537.36"

    @Test fun tandaWebViewDibuang() {
        assertEquals(
            "Mozilla/5.0 (Linux; Android 13; Pixel 7 Build/TQ3A) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.6099.230 Mobile Safari/537.36",
            UserAgents.chrome(raw),
        )
    }

    @Test fun uaSudahBersihTidakBerubah() {
        val clean = UserAgents.chrome(raw)
        assertEquals(clean, UserAgents.chrome(clean))
    }

    @Test fun versiChromeTetapTerbacaSesudahDibersihkan() {
        assertEquals("Chrome/120.0.6099.230", Regex("Chrome/[\\d.]+").find(UserAgents.chrome(raw))?.value)
    }
}
