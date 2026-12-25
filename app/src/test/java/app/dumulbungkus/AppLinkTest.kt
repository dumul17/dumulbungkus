package app.dumulbungkus

import app.dumulbungkus.browser.page.AppLink
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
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

    @Test fun magnetSahDilemparSebagaiTorrent() {
        val m = "magnet:?xt=urn:btih:0123456789abcdef0123456789abcdef01234567&dn=Contoh&tr=udp%3A%2F%2Ftracker.example%3A80"
        val t = AppLink.parse(m)
        assertEquals(m, t?.url)
        assertTrue(t?.torrent == true)
        assertEquals(null, t?.fallback)
        // v2 dan huruf besar/kecil skema/xt
        assertTrue(AppLink.parse("MAGNET:?XT=urn:btmh:1220abcdef")?.torrent == true)
        assertTrue(AppLink.parse("magnet:?xt=urn%3Abtih%3Aabcdef")?.torrent == true)
    }

    @Test fun magnetBerspasiDiEncodeBukanDitolak() {
        assertEquals(
            "magnet:?xt=urn:btih:abcdef&dn=Judul%20Panjang",
            AppLink.parse("magnet:?xt=urn:btih:abcdef&dn=Judul Panjang")?.url,
        )
    }

    @Test fun magnetTanpaInfohashDitolak() {
        for (s in listOf(
            "magnet:", "magnet:?", "magnet:?dn=tanpa-xt", "magnet:?xt=urn:sha1:abcdef",
            "magnet:?xt=urn:btih:", "magnet:?xt=urn:btih:abc def",
            "magnet:?xt=urn:btih:" + "a".repeat(9000),
        )) assertNull(s, AppLink.parse(s))
    }

    @Test fun intentMagnetHanyaAlamatDanFallbackHttps() {
        val t = AppLink.parse(
            "intent://?xt=urn:btih:abcdef#Intent;scheme=magnet;package=org.example.torrent;" +
                "S.browser_fallback_url=https%3A%2F%2Fexample.com%2Ffile.torrent;end",
        )
        assertEquals("magnet:?xt=urn:btih:abcdef", t?.url)
        assertEquals("https://example.com/file.torrent", t?.fallback)
        assertTrue(t?.torrent == true)
        // bentuk intent:?xt=... tanpa // juga dikenal; package tetap dibuang
        assertEquals(
            "magnet:?xt=urn:btih:abcdef",
            AppLink.parse("intent:?xt=urn:btih:abcdef#Intent;scheme=magnet;package=org.example.torrent;end")?.url,
        )
        assertNull(AppLink.parse("intent://?dn=x#Intent;scheme=magnet;end"))
    }

    // v0.36.614: bukti anchor aplikasi yang sama untuk Telegram dan torrent; gestur saja tidak cukup.
    @Test fun anchorAplikasiHarusYangSama() {
        val anchor = android.webkit.WebView.HitTestResult.SRC_ANCHOR_TYPE
        val imageAnchor = android.webkit.WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE
        val tg = AppLink.parse("tg://resolve?domain=abc")!!
        assertTrue(AppLink.sameAnchor(anchor, "tg://resolve?domain=abc", tg))
        assertTrue(AppLink.sameAnchor(imageAnchor,
            "intent://resolve?domain=abc#Intent;scheme=tg;S.browser_fallback_url=https%3A%2F%2Ft.me%2Fabc;end", tg))
        // anchor lain / bukan anchor / anchor http: skrip tidak dapat izin dari ketukan itu
        assertFalse(AppLink.sameAnchor(anchor, "tg://resolve?domain=spam", tg))
        assertFalse(AppLink.sameAnchor(anchor, "https://example.com/", tg))
        assertFalse(AppLink.sameAnchor(android.webkit.WebView.HitTestResult.UNKNOWN_TYPE, "tg://resolve?domain=abc", tg))
        assertFalse(AppLink.sameAnchor(anchor, null, tg))
        val magnet = AppLink.parse("magnet:?xt=urn:btih:abcdef")!!
        assertTrue(AppLink.sameAnchor(imageAnchor, "magnet:?xt=urn:btih:abcdef", magnet))
        assertFalse(AppLink.sameAnchor(anchor, "magnet:?xt=urn:btih:lain", magnet))
        assertFalse(AppLink.sameAnchor(anchor, "tg://resolve?domain=abc", magnet))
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
