package app.dumulbungkus

import app.dumulbungkus.browser.page.NavGuard
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** v0.36.283: skema yang boleh dimuat dikunci, supaya pemindahan keputusan navigasi dari BrowserActivity tidak mengubah hasilnya. */
class NavGuardTest {
    @Test fun httpDanHttpsBoleh() {
        assertTrue(NavGuard.isWebScheme("http"))
        assertTrue(NavGuard.isWebScheme("https"))
    }

    @Test fun besarKecilHurufTidakBeda() {
        assertTrue(NavGuard.isWebScheme("HTTPS"))
        assertTrue(NavGuard.isWebScheme("Http"))
    }

    @Test fun skemaLainDitolak() {
        for (s in listOf("intent", "market", "javascript", "file", "content", "ftp", "data", "blob", "")) assertFalse(s, NavGuard.isWebScheme(s))
    }

    @Test fun tanpaSkemaDitolak() {
        assertFalse(NavGuard.isWebScheme(null))
    }
}
