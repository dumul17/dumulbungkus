package app.dumulbungkus

import app.dumulbungkus.browser.UrlSuggest
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** v0.36.238: rute reel Facebook mematikan tarik-ke-bawah; feed dan situs lain tidak ikut mati. */
class ReelRouteTest {
    @Test fun reelDanReelsTertangkap() {
        assertTrue(UrlSuggest.isFbReel("https://www.facebook.com/reel/123456"))
        assertTrue(UrlSuggest.isFbReel("https://m.facebook.com/reels/"))
        assertTrue(UrlSuggest.isFbReel("https://facebook.com/reel"))
    }
    @Test fun feedFacebookTidakIkut() {
        assertFalse(UrlSuggest.isFbReel("https://www.facebook.com/"))
        assertFalse(UrlSuggest.isFbReel("https://www.facebook.com/watch/?v=1"))
        assertFalse(UrlSuggest.isFbReel("https://www.facebook.com/groups/1/reel/2"))
    }
    @Test fun hostLainTidakIkut() {
        assertFalse(UrlSuggest.isFbReel("https://www.youtube.com/reel/1"))
        assertFalse(UrlSuggest.isFbReel("https://facebook.com.evil.example/reel/1"))
        assertFalse(UrlSuggest.isFbReel("https://evilfacebook.com/reel/1"))
    }
    @Test fun alamatKosongAman() {
        assertFalse(UrlSuggest.isFbReel(null))
        assertFalse(UrlSuggest.isFbReel(""))
        assertFalse(UrlSuggest.isFbReel("about:blank"))
    }
}
