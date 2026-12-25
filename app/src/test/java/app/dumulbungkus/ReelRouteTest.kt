package app.dumulbungkus

import app.dumulbungkus.browser.shell.UrlSuggest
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

/** v0.36.240: watchdog skeleton hanya untuk rute beranda FB, dan hanya skeleton yang tidak bergerak yang nyangkut. */
class FbHomeWatchTest {
    @Test fun berandaFacebookTertangkap() {
        assertTrue(UrlSuggest.isFbHome("https://m.facebook.com/"))
        assertTrue(UrlSuggest.isFbHome("https://www.facebook.com"))
        assertTrue(UrlSuggest.isFbHome("https://facebook.com/home.php"))
        assertTrue(UrlSuggest.isFbHome("https://m.facebook.com/?ref=bookmarks"))
    }
    @Test fun ruteLainTidakIkut() {
        assertFalse(UrlSuggest.isFbHome("https://m.facebook.com/watch/"))
        assertFalse(UrlSuggest.isFbHome("https://m.facebook.com/reel/1"))
        assertFalse(UrlSuggest.isFbHome("https://m.facebook.com/groups/1"))
        assertFalse(UrlSuggest.isFbHome("https://www.instagram.com/"))
        assertFalse(UrlSuggest.isFbHome("https://facebook.com.evil.example/"))
        assertFalse(UrlSuggest.isFbHome(null))
        assertFalse(UrlSuggest.isFbHome(""))
    }
    @Test fun skeletonTidakBergerakNyangkut() {
        assertTrue(app.dumulbungkus.browser.shell.FbSkeleton.stuck("skeleton:120", "skeleton:120"))
        assertTrue(app.dumulbungkus.browser.shell.FbSkeleton.stuck("skeleton:120", "skeleton:90"))
    }
    @Test fun skeletonBergerakAtauSehatTidakNyangkut() {
        assertFalse(app.dumulbungkus.browser.shell.FbSkeleton.stuck("skeleton:120", "skeleton:400"))
        assertFalse(app.dumulbungkus.browser.shell.FbSkeleton.stuck("skeleton:120", "feed:900"))
        assertFalse(app.dumulbungkus.browser.shell.FbSkeleton.stuck("busy", "skeleton:120"))
        assertFalse(app.dumulbungkus.browser.shell.FbSkeleton.stuck(null, "skeleton:120"))
        assertFalse(app.dumulbungkus.browser.shell.FbSkeleton.stuck("skeleton:120", null))
    }
}

/** v0.36.241: masuk rute vertikal lewat SPA dari dokumen ketat muat segar sekali; geser antar-reel tidak. */
class VerticalEntryTest {
    private fun gate() = app.dumulbungkus.browser.shell.VerticalEntry.Gate()

    @Test fun masukReelDariFeedKetatMuatSegar() {
        val g = gate()
        g.pageStarted(vertical = false, loose = false) // dokumen feed FB/IG: autoplay butuh ketukan
        assertTrue(g.history(vertical = true, routeNeedsFresh = true))
    }

    @Test fun geserAntarReelTidakMuatSegar() {
        val g = gate()
        g.pageStarted(vertical = false, loose = false)
        assertTrue(g.history(vertical = true, routeNeedsFresh = true))
        g.pageStarted(vertical = true, loose = true) // dokumen hasil muat segar
        assertFalse(g.history(vertical = true, routeNeedsFresh = true))
        assertFalse(g.history(vertical = true, routeNeedsFresh = true))
    }

    @Test fun masukReelLangsungTidakMuatSegar() {
        val g = gate()
        g.pageStarted(vertical = true, loose = true) // dimuat langsung sebagai reel: setelan longgar sejak awal
        assertFalse(g.history(vertical = true, routeNeedsFresh = true))
    }

    @Test fun shortsYoutubeTidakMuatSegar() {
        val g = gate()
        g.pageStarted(vertical = false, loose = true) // host YouTube longgar di semua rute
        assertFalse(g.history(vertical = true, routeNeedsFresh = false))
    }

    @Test fun keluarLaluMasukLagiMuatSegarLagi() {
        val g = gate()
        g.pageStarted(vertical = true, loose = true)
        assertFalse(g.history(vertical = false, routeNeedsFresh = false)) // balik ke feed: setelan diketatkan
        assertTrue(g.history(vertical = true, routeNeedsFresh = true))
    }

    @Test fun placeholderTanpaPenandaLoadingJugaNyangkut() {
        assertTrue(app.dumulbungkus.browser.shell.FbSkeleton.stuck("thin:0", "thin:0"))
        assertFalse(app.dumulbungkus.browser.shell.FbSkeleton.stuck("thin:10", "ok"))
    }
    @Test fun overlayDanAktifTidakNyangkut() {
        assertFalse(app.dumulbungkus.browser.shell.FbSkeleton.stuck("thin:154", "overlay"))
        assertFalse(app.dumulbungkus.browser.shell.FbSkeleton.stuck("overlay", "thin:154"))
        assertFalse(app.dumulbungkus.browser.shell.FbSkeleton.stuck("skeleton:100", "active"))
        assertFalse(app.dumulbungkus.browser.shell.FbSkeleton.stuck("active", "skeleton:100"))
    }
}
