package app.dumulbungkus

import app.dumulbungkus.browser.page.PageAutoplay
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.36.295: nilai yang dipasang trio autoplay dikunci sebelum/sesudah pemindahan dari BrowserActivity. `hostOf` disuntik
 * (aslinya AdBlock.hostOf, butuh android.net.Uri) supaya jalan di JVM.
 */
class PageAutoplayTest {
    private val host: (String) -> String = { u -> u.substringAfter("://", "").substringBefore('/').removePrefix("www.").lowercase() }

    @Test fun alamatKosongAtauNullButuhKetukan() {
        assertTrue(PageAutoplay.need(null, host))
        assertTrue(PageAutoplay.need("", host))
    }

    @Test fun youtubeBebasKetukan() {
        assertFalse(PageAutoplay.need("https://m.youtube.com/watch?v=1", host))
        assertFalse(PageAutoplay.need("https://youtu.be/abc", host))
    }

    @Test fun situsBiasaButuhKetukan() {
        assertTrue(PageAutoplay.need("https://news.example/artikel", host))
        assertTrue(PageAutoplay.need("https://youtube.com.evil.example/", host))
    }

    @Test fun ruteFeedVertikalBebasKetukan() {
        assertFalse(PageAutoplay.need("https://www.facebook.com/reel/1", host))
        assertFalse(PageAutoplay.need("https://www.instagram.com/reels/", host))
        assertFalse(PageAutoplay.need("https://www.facebook.com/", host)) // v0.36.371: FB/IG longgar semua rute
    }
}
