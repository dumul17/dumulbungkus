package app.dumulbungkus

import app.dumulbungkus.browser.page.UaHints
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** v0.36.372: UA-CH diturunkan dari string UA akhir, supaya merek/mobile/platform tidak bertentangan dengan UA yang dikirim. */
class UaHintsTest {
    private val phone = "Mozilla/5.0 (Linux; Android 11; Redmi 9A) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.6099.230 Mobile Safari/537.36"

    @Test fun androidSeluler() {
        val s = UaHints.spec(phone)!!
        assertEquals("Android", s.platform)
        assertEquals("11.0.0", s.platformVersion)
        assertEquals("Redmi 9A", s.model)
        assertTrue(s.mobile)
        assertEquals("120.0.6099.230", s.fullVersion)
        assertEquals(listOf("Not_A Brand", "Chromium", "Google Chrome"), s.brands.map { it.brand })
        assertEquals("120", s.brands[2].major)
        assertFalse(s.brands.any { it.brand.contains("WebView") })
    }

    @Test fun tabletAndroidBukanSeluler() {
        val ua = "Mozilla/5.0 (Linux; Android 13; SM-X700) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"
        val s = UaHints.spec(ua)!!
        assertFalse(s.mobile)
        assertEquals("SM-X700", s.model)
        assertEquals("13.0.0", s.platformVersion)
    }

    @Test fun modeDesktopLinuxDanWindows() {
        val lin = UaHints.spec("Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.6099.230 Safari/537.36")!!
        assertEquals("Linux", lin.platform); assertFalse(lin.mobile); assertEquals("", lin.model)
        val win = UaHints.spec("Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.6099.230 Safari/537.36")!!
        assertEquals("Windows", win.platform); assertEquals(64, win.bitness)
    }

    @Test fun bukanChromeTanpaMetadata() {
        assertNull(UaHints.spec("Mozilla/5.0 (iPhone; CPU iPhone OS 17_4 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.4 Mobile/15E148 Safari/604.1"))
        assertNull(UaHints.spec("Mozilla/5.0 (Windows NT 10.0; WOW64; Trident/7.0; rv:11.0) like Gecko"))
        assertNull(UaHints.spec(""))
    }

    @Test fun padVersi() {
        assertEquals("11.0.0", UaHints.padVersion("11"))
        assertEquals("13.1.0", UaHints.padVersion("13.1"))
        assertEquals("12.1.2", UaHints.padVersion("12.1.2.9"))
    }
}
