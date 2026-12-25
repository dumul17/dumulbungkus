package app.dumulbungkus

import android.webkit.WebView
import app.dumulbungkus.browser.tools.FreshLoadGuard
import app.dumulbungkus.browser.tools.PageReferer
import app.dumulbungkus.browser.tools.TapTarget
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** v0.36.267: sasaran ketukan, Referer sub-sumber daya, dan anti-loop muat segar dikunci, supaya pemindahan dari BrowserActivity tidak mengubah hasilnya. */
class TapAndRefererTest {
    private val anchor = WebView.HitTestResult.SRC_ANCHOR_TYPE
    private val imageAnchor = WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE

    // ---------- TapTarget ----------
    @Test fun hanyaDuaJenisTautanYangDianggapAnchor() {
        assertTrue(TapTarget.isAnchor(anchor))
        assertTrue(TapTarget.isAnchor(imageAnchor))
        assertFalse(TapTarget.isAnchor(WebView.HitTestResult.IMAGE_TYPE))
        assertFalse(TapTarget.isAnchor(WebView.HitTestResult.UNKNOWN_TYPE))
    }

    @Test fun tautanSungguhanButuhAlamatHttp() {
        assertTrue(TapTarget.onHttpLink(anchor, "https://a.com/x"))
        assertTrue(TapTarget.onHttpLink(imageAnchor, "HTTP://A.COM"))
        assertFalse(TapTarget.onHttpLink(anchor, "javascript:void(0)"))
        assertFalse(TapTarget.onHttpLink(anchor, null))
        assertFalse(TapTarget.onHttpLink(anchor, ""))
    }

    @Test fun ketukanTautanAplikasiDikenali() {
        // v0.36.599: link tg/intent yang diketuk user bukti ambil alih; skrip location intent bukan
        assertTrue(TapTarget.onAppLink(anchor, "tg://resolve?domain=abc"))
        assertTrue(TapTarget.onAppLink(imageAnchor, "INTENT://x#Intent;scheme=tg;end"))
        assertTrue(TapTarget.onAppLink(anchor, "magnet:?xt=urn:btih:abcdef"))
        assertTrue(TapTarget.onAppLink(imageAnchor, "intent://?xt=urn:btih:abcdef#Intent;scheme=magnet;end"))
        assertFalse(TapTarget.onAppLink(WebView.HitTestResult.UNKNOWN_TYPE, "magnet:?xt=urn:btih:abcdef"))
        assertFalse(TapTarget.onAppLink(anchor, "https://t.me/abc"))
        assertFalse(TapTarget.onAppLink(anchor, "javascript:void(0)"))
        assertFalse(TapTarget.onAppLink(WebView.HitTestResult.UNKNOWN_TYPE, "tg://resolve?domain=abc"))
        assertFalse(TapTarget.onAppLink(anchor, null))
    }

    @Test fun bukanAnchorTidakPernahTautan() {
        assertFalse(TapTarget.onHttpLink(WebView.HitTestResult.IMAGE_TYPE, "https://a.com/x.png"))
        assertFalse(TapTarget.onHttpLink(WebView.HitTestResult.UNKNOWN_TYPE, "https://a.com"))
    }

    @Test fun anchorSamaSitusDenganTujuanBaruBuktiSungguhan() {
        // v0.36.618 lapangan sebokep: anchor satu situs, window.open lintas situs = skrip
        fun hostOf(u: String) = u.substringAfter("://").substringBefore('/')
        fun sameSite(a: String, b: String) = a.split('.').takeLast(2) == b.split('.').takeLast(2)
        assertFalse(TapTarget.genuineLink(anchor, "https://www.sebokep.com/video-1/", "https://kykay.com/sopis.php", ::hostOf, ::sameSite))
        assertFalse(TapTarget.genuineLink(imageAnchor, "https://www.sebokep.com/video-1/", "https://kykay.com/x", ::hostOf, ::sameSite))
        // target=_blank sungguhan: anchor dan tujuan se-situs (termasuk subdomain saudara)
        assertTrue(TapTarget.genuineLink(anchor, "https://tujuan.example/artikel", "https://www.tujuan.example/artikel", ::hostOf, ::sameSite))
        assertTrue(TapTarget.genuineLink(anchor, "https://www.sebokep.com/video-1/", "https://cdn.sebokep.com/video-2/", ::hostOf, ::sameSite))
        // anchor bukan http / bukan anchor tidak pernah bukti
        assertFalse(TapTarget.genuineLink(anchor, "javascript:void(0)", "https://kykay.com/x", ::hostOf, ::sameSite))
        assertFalse(TapTarget.genuineLink(WebView.HitTestResult.IMAGE_TYPE, "https://a.com/x.png", "https://a.com/x", ::hostOf, ::sameSite))
        assertFalse(TapTarget.genuineLink(anchor, null, "https://a.com/x", ::hostOf, ::sameSite))
    }

    @Test fun ketukanTeksMailtoTelDikenaliDariExtraTanpaSkema() {
        // v0.36.621 r2: WebView melaporkan teks mailto/tel sebagai EMAIL/PHONE_TYPE, extra tanpa skema
        val email = WebView.HitTestResult.EMAIL_TYPE
        val phone = WebView.HitTestResult.PHONE_TYPE
        assertTrue(TapTarget.schemeTap(email, "halo@situs.test", "mailto:halo@situs.test"))
        assertTrue(TapTarget.schemeTap(email, "halo@situs.test", "MAILTO:halo@situs.test?subject=Hai"))
        assertTrue(TapTarget.schemeTap(phone, "+628123456789", "tel:+628123456789"))
        assertTrue(TapTarget.schemeTap(phone, "+628123456789", "tel:+628123456789;ext=9"))
        // skrip melempar alamat/nomor lain sesudah ketukan: tidak cocok, tetap mencurigakan
        assertFalse(TapTarget.schemeTap(email, "halo@situs.test", "mailto:iklan@situs.test"))
        assertFalse(TapTarget.schemeTap(phone, "+628123456789", "tel:+629999999999"))
        assertFalse(TapTarget.schemeTap(email, "halo@situs.test", "tel:halo@situs.test"))
        assertFalse(TapTarget.schemeTap(anchor, "halo@situs.test", "mailto:halo@situs.test"))
        assertFalse(TapTarget.schemeTap(email, null, "mailto:halo@situs.test"))
        assertFalse(TapTarget.schemeTap(email, "", "mailto:"))
    }

    // ---------- PageReferer ----------
    @Test fun headerRefererDipakaiKalauAda() {
        assertEquals("https://r/", PageReferer.of(mapOf("Referer" to "https://r/"), "https://page/"))
    }

    @Test fun kosongNullAtauTanpaHeaderMemakaiHalaman() {
        assertEquals("https://page/", PageReferer.of(mapOf("Referer" to ""), "https://page/"))
        assertEquals("https://page/", PageReferer.of(emptyMap(), "https://page/"))
        assertEquals("https://page/", PageReferer.of(null, "https://page/"))
        assertEquals("", PageReferer.of(null, ""))
    }

    @Test fun namaHeaderMembedakanHurufBesarKecil() {
        assertEquals("https://page/", PageReferer.of(mapOf("referer" to "https://r/"), "https://page/"))
    }

    // ---------- FreshLoadGuard ----------
    @Test fun pertamaKaliBoleh() {
        assertTrue(FreshLoadGuard(15_000L).allow(Any(), "https://a/", 100L))
    }

    @Test fun kembaranDalamJendelaDitolak() {
        val g = FreshLoadGuard(15_000L)
        val tab = Any()
        assertTrue(g.allow(tab, "https://a/", 1_000L))
        assertFalse(g.allow(tab, "https://a/", 15_999L))
    }

    @Test fun lewatJendelaBolehLagiDanJendelaMulaiUlang() {
        val g = FreshLoadGuard(15_000L)
        val tab = Any()
        assertTrue(g.allow(tab, "https://a/", 1_000L))
        assertTrue(g.allow(tab, "https://a/", 16_000L))
        assertFalse(g.allow(tab, "https://a/", 30_999L))
    }

    @Test fun tabAtauAlamatBedaBolehDanMenggantiCatatan() {
        val g = FreshLoadGuard(15_000L)
        val t1 = Any()
        val t2 = Any()
        assertTrue(g.allow(t1, "https://a/", 1_000L))
        assertTrue(g.allow(t2, "https://a/", 2_000L))
        assertTrue(g.allow(t2, "https://b/", 3_000L))
        assertTrue(g.allow(t1, "https://a/", 4_000L))
    }

    @Test fun penolakanTidakMemperpanjangJendela() {
        val g = FreshLoadGuard(15_000L)
        val tab = Any()
        assertTrue(g.allow(tab, "https://a/", 1_000L))
        assertFalse(g.allow(tab, "https://a/", 10_000L))
        assertTrue(g.allow(tab, "https://a/", 16_000L))
    }
}
