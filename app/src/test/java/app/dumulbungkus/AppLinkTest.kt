package app.dumulbungkus

import app.dumulbungkus.browser.page.AppLink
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

    /** v0.36.369: Diagnosa HP Dumul 2026-12-18: halaman kosong, satu-satunya jejak SKEMA-TOLAK intent://native_post/... */
    @Test fun nativePostFbJadiStoryWeb() {
        assertEquals(
            "https://m.facebook.com/story.php?story_fbid=1011392168231803&id=935259669178387",
            AppLink.webFor("intent://native_post/UzpfSTkzNTI1OTY2OTE3ODM4NzoxMDExMzkyMTY4MjMxODAz?wtsid=rdr_048WO5afAGMvejnUD"),
        )
        assertEquals(
            "https://m.facebook.com/story.php?story_fbid=1011392168231803&id=935259669178387",
            AppLink.webFor("intent://native_post/UzpfSTkzNTI1OTY2OTE3ODM4NzoxMDExMzkyMTY4MjMxODAz?x=1#Intent;scheme=fb;package=com.facebook.katana;end"),
        )
    }

    @Test fun fallbackHttpsDariIntentDipakai() {
        assertEquals(
            "https://m.facebook.com/a?b=1",
            AppLink.webFor("intent://native_post/xx#Intent;scheme=fb;S.browser_fallback_url=https%3A%2F%2Fm.facebook.com%2Fa%3Fb%3D1;end"),
        )
    }

    @Test fun webForMenolakYangBukanAlamatWebSah() {
        for (s in listOf(
            null, "", "tg://resolve?domain=a", "https://x.com/", "intent://market/x#Intent;scheme=market;end",
            "intent://native_post/!!!!", "intent://native_post/YWJj", // "abc" bukan S:_I<uid>:<post>
            "intent://x#Intent;scheme=fb;S.browser_fallback_url=javascript%3A1;end",
            "intent://native_post/" + "A".repeat(3000),
        )) assertNull(s, AppLink.webFor(s))
    }
}
