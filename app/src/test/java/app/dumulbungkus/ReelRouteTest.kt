package app.dumulbungkus

import app.dumulbungkus.browser.UrlSuggest
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** v0.36.238/v0.36.239: rute feed vertikal mematikan tarik-ke-bawah; feed dan situs lain tidak ikut mati. */
class ReelRouteTest {
    @Test fun reelFacebookTertangkap() {
        assertTrue(UrlSuggest.isVerticalFeed("https://www.facebook.com/reel/123456"))
        assertTrue(UrlSuggest.isVerticalFeed("https://m.facebook.com/reels/"))
        assertTrue(UrlSuggest.isVerticalFeed("https://facebook.com/reel"))
    }
    @Test fun shortsYoutubeTertangkap() {
        assertTrue(UrlSuggest.isVerticalFeed("https://www.youtube.com/shorts/abc123"))
        assertTrue(UrlSuggest.isVerticalFeed("https://m.youtube.com/shorts/abc123?feature=share"))
        assertTrue(UrlSuggest.isVerticalFeed("https://youtube.com/shorts"))
    }
    @Test fun reelInstagramTertangkap() {
        assertTrue(UrlSuggest.isVerticalFeed("https://www.instagram.com/reel/abc123/"))
        assertTrue(UrlSuggest.isVerticalFeed("https://www.instagram.com/reels/"))
        assertTrue(UrlSuggest.isVerticalFeed("https://instagram.com/reel"))
    }
    @Test fun feedBiasaTidakIkut() {
        assertFalse(UrlSuggest.isVerticalFeed("https://www.facebook.com/"))
        assertFalse(UrlSuggest.isVerticalFeed("https://www.facebook.com/watch/?v=1"))
        assertFalse(UrlSuggest.isVerticalFeed("https://www.facebook.com/groups/1/reel/2"))
        assertFalse(UrlSuggest.isVerticalFeed("https://www.youtube.com/"))
        assertFalse(UrlSuggest.isVerticalFeed("https://www.youtube.com/watch?v=1"))
        assertFalse(UrlSuggest.isVerticalFeed("https://www.instagram.com/"))
        assertFalse(UrlSuggest.isVerticalFeed("https://www.instagram.com/explore/"))
    }
    @Test fun hostLainDanPalsuTidakIkut() {
        assertFalse(UrlSuggest.isVerticalFeed("https://www.youtube.com/reel/1"))
        assertFalse(UrlSuggest.isVerticalFeed("https://www.facebook.com/shorts/1"))
        assertFalse(UrlSuggest.isVerticalFeed("https://www.instagram.com/shorts/1"))
        assertFalse(UrlSuggest.isVerticalFeed("https://facebook.com.evil.example/reel/1"))
        assertFalse(UrlSuggest.isVerticalFeed("https://evilfacebook.com/reel/1"))
        assertFalse(UrlSuggest.isVerticalFeed("https://youtube.com.evil.example/shorts/1"))
        assertFalse(UrlSuggest.isVerticalFeed("https://instagram.com.evil.example/reel/1"))
    }
    @Test fun alamatKosongAman() {
        assertFalse(UrlSuggest.isVerticalFeed(null))
        assertFalse(UrlSuggest.isVerticalFeed(""))
        assertFalse(UrlSuggest.isVerticalFeed("about:blank"))
    }
}
