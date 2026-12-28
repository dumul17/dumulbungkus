package app.dumulbungkus

import app.dumulbungkus.browser.page.AppLinkGate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.36.671 (batch refactor 8): matriks AppLinkGate per pintu. Perbedaan bukti antar pintu dikunci
 * apa adanya: navigasi tanpa gestur/anchor sama bukan Buka, popup tanpa anchor sama TolakSkrip,
 * ketik/tahan-lama hanya magnet.
 */
class AppLinkGateTest {
    private val anchor = android.webkit.WebView.HitTestResult.SRC_ANCHOR_TYPE
    private val bukanAnchor = android.webkit.WebView.HitTestResult.UNKNOWN_TYPE
    private val tg = "tg://resolve?domain=abc"
    private val magnet = "magnet:?xt=urn:btih:0123456789abcdef0123456789abcdef01234567"

    private fun hasil(
        pintu: AppLinkGate.Pintu,
        raw: String?,
        gesture: Boolean = true,
        hitType: Int? = anchor,
        anchorHref: String? = raw,
    ): String = when (val h = AppLinkGate.decide(pintu, raw, gesture, hitType, anchorHref)) {
        is AppLinkGate.Hasil.Buka -> "buka ${h.target.url} ${h.target.torrent}"
        is AppLinkGate.Hasil.TolakSkrip -> "tolak ${h.target.url}"
        AppLinkGate.Hasil.Bukan -> "bukan"
    }

    @Test fun navigasiButuhGesturDanAnchorSama() {
        assertEquals("buka $tg false", hasil(AppLinkGate.Pintu.NAVIGASI, tg))
        assertEquals("bukan", hasil(AppLinkGate.Pintu.NAVIGASI, tg, gesture = false))
        assertEquals("bukan", hasil(AppLinkGate.Pintu.NAVIGASI, tg, anchorHref = "tg://resolve?domain=spam"))
        assertEquals("bukan", hasil(AppLinkGate.Pintu.NAVIGASI, tg, hitType = bukanAnchor))
        assertEquals("bukan", hasil(AppLinkGate.Pintu.NAVIGASI, tg, hitType = null, anchorHref = null))
        assertEquals("buka $magnet true", hasil(AppLinkGate.Pintu.NAVIGASI, magnet))
        assertEquals("bukan", hasil(AppLinkGate.Pintu.NAVIGASI, "mailto:a@b.c"))
        assertEquals("bukan", hasil(AppLinkGate.Pintu.NAVIGASI, null))
    }

    @Test fun popupTanpaAnchorSamaDitolakSkrip() {
        assertEquals("buka $tg false", hasil(AppLinkGate.Pintu.POPUP, tg))
        assertEquals("tolak $tg", hasil(AppLinkGate.Pintu.POPUP, tg, anchorHref = "https://example.com/"))
        assertEquals("tolak $tg", hasil(AppLinkGate.Pintu.POPUP, tg, hitType = null, anchorHref = null))
        assertEquals("bukan", hasil(AppLinkGate.Pintu.POPUP, "https://example.com/"))
        assertEquals("bukan", hasil(AppLinkGate.Pintu.POPUP, null))
        // gestur popup sudah dipastikan pemanggil saat lahir; gerbang tidak menilainya lagi
        assertEquals("buka $tg false", hasil(AppLinkGate.Pintu.POPUP, tg, gesture = false))
    }

    @Test fun ketikHanyaMagnet() {
        assertEquals("buka $magnet true", hasil(AppLinkGate.Pintu.KETIK, "  $magnet  ", hitType = null, anchorHref = null))
        assertEquals("bukan", hasil(AppLinkGate.Pintu.KETIK, tg, hitType = null, anchorHref = null))
        assertEquals("bukan", hasil(AppLinkGate.Pintu.KETIK, "https://example.com/", hitType = null, anchorHref = null))
    }

    @Test fun tahanLamaHanyaMagnetDiAnchor() {
        assertEquals("buka $magnet true", hasil(AppLinkGate.Pintu.TAHAN_LAMA, magnet, anchorHref = null))
        assertEquals("bukan", hasil(AppLinkGate.Pintu.TAHAN_LAMA, magnet, hitType = bukanAnchor, anchorHref = null))
        assertEquals("bukan", hasil(AppLinkGate.Pintu.TAHAN_LAMA, tg, anchorHref = null))
        assertEquals("bukan", hasil(AppLinkGate.Pintu.TAHAN_LAMA, null, anchorHref = null))
    }

    /** Pelajaran 670: isi gerbang terkunci belum cukup; jalur mana memakai pintu mana ikut dikunci. */
    @Test fun tiapJalurMemakaiPintunya() {
        fun n(f: String, p: String) = Regex("""AppLinkGate\.Pintu\.$p\b""")
            .findAll(AkarSumber.berkas(f).readText()).count()
        assertEquals(1, n("browser/page/NavGuard.kt", "NAVIGASI"))
        assertEquals(1, n("browser/shell/PopupWindows.kt", "POPUP"))
        assertEquals(1, n("browser/BrowserActivity.kt", "KETIK"))
        assertEquals(1, n("browser/shell/LinkPanel.kt", "TAHAN_LAMA"))
        assertTrue(AkarSumber.berkas("browser/shell/PopupWindows.kt").readText()
            .contains("gerbang is AppLinkGate.Hasil.TolakSkrip"))
    }
}
