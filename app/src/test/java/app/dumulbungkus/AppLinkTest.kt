package app.dumulbungkus

import app.dumulbungkus.browser.AppLink
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** v0.36.365: hanya link Telegram yang lolos, dan isi intent: dari halaman tidak diteruskan. */
class AppLinkTest {
    @Test fun skemaTgLolos() {
        assertEquals("tg://resolve?domain=abc", AppLink.parse("tg://resolve?domain=abc")?.url)
        assertEquals("tg:resolve?domain=abc", AppLink.parse("tg:resolve?domain=abc")?.url)
    }

    @Test fun intentTgHanyaAlamatDanFallbackHttps() {
        val t = AppLink.parse(
            "intent://resolve?domain=abc#Intent;scheme=tg;package=org.telegram.messenger;" +
                "S.browser_fallback_url=https%3A%2F%2Ft.me%2Fabc;end",
        )
        assertEquals("tg://resolve?domain=abc", t?.url)
        assertEquals("https://t.me/abc", t?.fallback)
    }

    @Test fun fallbackSelainHttpsDibuang() {
        assertNull(AppLink.parse("intent://x#Intent;scheme=tg;S.browser_fallback_url=javascript%3A1;end")?.fallback)
    }

    @Test fun yangLainDitolak() {
        for (s in listOf(
            null, "", "tg:", "tg://", "market://details?id=a", "https://t.me/abc",
            "intent://x#Intent;scheme=market;end", "intent://x#Intent;scheme=tg", "intent:#Intent;scheme=tg;end",
            "tg://" + "a".repeat(3000),
        )) assertNull(s, AppLink.parse(s))
    }
}
