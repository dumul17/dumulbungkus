package app.dumulbungkus

import app.dumulbungkus.browser.tab.SniffHit
import app.dumulbungkus.browser.sniff.HitProbe
import app.dumulbungkus.browser.sniff.PopupAuth
import app.dumulbungkus.browser.sniff.SniffKind
import app.dumulbungkus.browser.shell.UrlSuggest
import app.dumulbungkus.browser.page.UserAgents
import app.dumulbungkus.browser.tools.SpaCapReset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** v0.36.252: pengukuran temuan, popup login, UA tab, dan pembukaan alamat dikunci, supaya pemindahan dari BrowserActivity tidak mengubah hasilnya. */
class BrowserPureMovesTest {
    // ---------- HitProbe ----------
    @Test fun balasan206MemakaiTotalDariContentRange() {
        val r = HitProbe.read(206, "video/mp4", "bytes 0-0/12345678", 1L)
        assertEquals(12345678L, r.size)
        assertFalse(r.bad)
    }

    @Test fun contentRangeRusakJadiNol() {
        assertEquals(0L, HitProbe.read(206, "video/mp4", "bytes 0-0/*", 1L).size)
        assertEquals(0L, HitProbe.read(206, "video/mp4", null, 1L).size)
    }

    @Test fun balasanBiasaMemakaiPanjangBadan() {
        assertEquals(900_000L, HitProbe.read(200, "video/mp4", null, 900_000L).size)
        assertEquals(0L, HitProbe.read(200, "video/mp4", null, -1L).size)
        assertEquals(0L, HitProbe.read(200, "video/mp4", null, null).size)
    }

    @Test fun halamanWebDitandaiBadWalauHurufBesar() {
        assertTrue(HitProbe.read(200, "text/html; charset=utf-8", null, 10L).bad)
        assertTrue(HitProbe.read(200, "TEXT/HTML", null, 10L).bad)
        assertFalse(HitProbe.read(200, "application/octet-stream", null, 10L).bad)
        assertFalse(HitProbe.read(200, null, null, 10L).bad)
    }

    @Test fun ambangDisembunyikanTetap256KB() {
        assertEquals(256L * 1024, HitProbe.MIN_SIZE)
        fun hide(size: Long, bad: Boolean = false, kind: SniffKind = SniffKind.VIDEO) = HitProbe.shouldHide(HitProbe.Reading(size, bad), kind)
        assertTrue(hide(1))
        assertTrue(hide(HitProbe.MIN_SIZE - 1))
        assertFalse(hide(HitProbe.MIN_SIZE))
        assertFalse(hide(0)) // ukuran tak diketahui tetap tampil
        assertTrue(hide(5_000_000, bad = true))
    }

    /** v0.36.766 */
    @Test fun temuanIklanTidakTampilWalauCumaItu() {
        fun hit(u: String, iklan: Boolean) = SniffHit(u, SniffKind.VIDEO, "", u, 1, halaman = "").also { it.listed = iklan }
        val video = hit("https://a.example/v.mp4", false)
        val iklan = hit("https://b.example/i.mp4", true)
        assertTrue(HitProbe.shown(listOf(video, iklan)) == listOf(video))
        assertTrue(HitProbe.shown(listOf(iklan)).isEmpty())
    }

    @Test fun fbDashTidakPernahDisembunyikan() {
        assertFalse(HitProbe.shouldHide(HitProbe.Reading(10, true), SniffKind.FBDASH))
        assertFalse(HitProbe.shouldHide(HitProbe.Reading(10, false), SniffKind.FBDASH))
    }

    // ---------- PopupAuth ----------
    private val same = { a: String, b: String -> a == b }

    @Test fun popupSitusSamaDiizinkan() {
        assertTrue(PopupAuth.allows("example.com", "example.com", same))
        assertFalse(PopupAuth.allows("iklan.net", "example.com", same))
    }

    @Test fun popupLayananLoginDiizinkanTermasukSubdomain() {
        assertTrue(PopupAuth.allows("accounts.google.com", "situs.id", same))
        assertTrue(PopupAuth.allows("m.facebook.com", "situs.id", same))
        assertFalse(PopupAuth.allows("notfacebook.com", "situs.id", same))
        assertFalse(PopupAuth.allows("facebook.com.evil.net", "situs.id", same))
    }

    @Test fun popupHostKosongSelaluDitolak() {
        assertFalse(PopupAuth.allows("", "", same))
        assertFalse(PopupAuth.allows("", "example.com", same))
    }

    @Test fun popupTanpaHostHalamanHanyaLewatDaftarLogin() {
        assertFalse(PopupAuth.allows("example.com", "", same))
        assertTrue(PopupAuth.allows("github.com", "", same))
    }

    @Test fun daftarLoginTidakBerubah() {
        assertEquals(14, PopupAuth.HOSTS.size)
        assertTrue("id.twitch.tv" in PopupAuth.HOSTS && "tiktok.com" in PopupAuth.HOSTS)
    }

    // ---------- UserAgents.compose ----------
    private val base = "Mozilla/5.0 (Linux; Android 13; Pixel 7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.6478.71 Mobile Safari/537.36"

    @Test fun bawaanTanpaDesktopMemakaiUaAsli() {
        assertEquals(base, UserAgents.compose(base, 0, false))
    }

    @Test fun modeDesktopMemakaiLinuxDenganVersiChromeDariBase() {
        assertEquals(
            "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.6478.71 Safari/537.36",
            UserAgents.compose(base, 0, true),
        )
    }

    @Test fun versiChromeHilangDipakaiCadangan120() {
        assertTrue(UserAgents.compose("UA aneh", 0, true).contains("Chrome/120.0.0.0"))
    }

    @Test fun presetMenangDariDesktopDanMemakaiVersiChrome() {
        val win = UserAgents.compose(base, 3, false)
        assertEquals(win, UserAgents.compose(base, 3, true))
        assertTrue(win.contains("Windows NT 10.0") && win.contains("Chrome/126.0.6478.71"))
        assertTrue(UserAgents.compose(base, 6, false).contains("iPhone"))
    }

    @Test fun presetDiLuarDaftarJatuhKeBawaan() {
        assertEquals(base, UserAgents.compose(base, 99, false))
        assertEquals(UserAgents.compose(base, 0, true), UserAgents.compose(base, 99, true))
    }

    // ---------- UrlSuggest.toUrl ----------
    private val search = { q: String -> "https://cari.test/?q=$q" }

    @Test fun alamatHttpApaAdanya() {
        assertEquals("http://a.b/c", UrlSuggest.toUrl("http://a.b/c", search))
        assertEquals("HTTPS://A.B", UrlSuggest.toUrl("HTTPS://A.B", search))
    }

    @Test fun miripAlamatDiberiHttps() {
        assertEquals("https://example.com/x", UrlSuggest.toUrl("example.com/x", search))
    }

    @Test fun alamatPerangkatSendiriDiberiHttp() {
        assertEquals("http://localhost:8080/tes-popup.html", UrlSuggest.toUrl("localhost:8080/tes-popup.html", search))
        assertEquals("http://127.0.0.1:8000", UrlSuggest.toUrl("127.0.0.1:8000", search))
        assertEquals("http://LOCALHOST/x?a=1#b", UrlSuggest.toUrl("LOCALHOST/x?a=1#b", search))
        assertTrue(UrlSuggest.looksLikeUrl("localhost:8080"))
        assertTrue(UrlSuggest.looksLikeUrl(" 127.0.0.1:8000/x "))
        // skema yang diketik user dihormati apa adanya
        assertEquals("https://localhost:8443/", UrlSuggest.toUrl("https://localhost:8443/", search))
    }

    @Test fun miripLocalhostTapiBukanTetapDiperlakukanBiasa() {
        assertEquals("https://cari.test/?q=localhost", UrlSuggest.toUrl("localhost", search)) // tanpa port/jalur: tetap dicari
        assertEquals("https://localhost.evil.com/x", UrlSuggest.toUrl("localhost.evil.com/x", search))
        assertEquals("https://127.0.0.1.evil.com", UrlSuggest.toUrl("127.0.0.1.evil.com", search))
        assertEquals("https://cari.test/?q=localhost 8080", UrlSuggest.toUrl("localhost 8080", search))
        assertEquals("https://192.168.1.1:8080", UrlSuggest.toUrl("192.168.1.1:8080", search)) // IP jaringan lokal lain tidak ikut
        assertFalse(UrlSuggest.looksLikeUrl("localhost"))
    }

    @Test fun selainItuDicari() {
        assertEquals("https://cari.test/?q=resep nasi", UrlSuggest.toUrl("resep nasi", search))
        assertEquals("https://cari.test/?q=kucing", UrlSuggest.toUrl("kucing", search))
        assertEquals("https://cari.test/?q=a b.c", UrlSuggest.toUrl("a b.c", search)) // ada spasi: dicari, bukan alamat
    }

    // v0.36.578 (M5): rem penambah jatah pindai SPA.
    @Test fun spaCapResetRuteBaruBolehHashSajaTidak() {
        val g = SpaCapReset()
        val tab = Any()
        g.seed(tab, "https://contoh.id/feed")
        assertFalse("rute sama", g.allow(tab, "https://contoh.id/feed", null, 1_000L))
        assertFalse("hash saja bukan rute baru", g.allow(tab, "https://contoh.id/feed#komentar", null, 2_000L))
        assertTrue("rute baru", g.allow(tab, "https://contoh.id/artikel/1", null, 3_000L))
        assertFalse("query berubah tapi jeda belum lewat", g.allow(tab, "https://contoh.id/artikel/1?hal=2", null, 5_000L))
        assertFalse("rute tertahan jeda tidak menagih belakangan", g.allow(tab, "https://contoh.id/artikel/1?hal=2#x", null, 20_000L))
        assertTrue("rute berikutnya sesudah jeda", g.allow(tab, "https://contoh.id/artikel/2", null, 21_000L))
    }

    @Test fun spaCapResetRouterHashDihitungRute() {
        val g = SpaCapReset()
        val tab = Any()
        g.seed(tab, "https://contoh.id/#/beranda")
        assertFalse("rute hash sama", g.allow(tab, "https://contoh.id/#/beranda", null, 0L))
        assertTrue("rute #/ baru", g.allow(tab, "https://contoh.id/#/bab/1", null, 1_000L))
        assertTrue("rute #! baru", g.allow(tab, "https://contoh.id/#!/bab/2", null, 12_000L))
    }

    @Test fun spaCapResetTabBaruDibandingkanAlamatAwalDanBukanHttpDitolak() {
        val g = SpaCapReset()
        val tabA = Any(); val tabB = Any()
        g.seed(tabA, "https://a.id/")
        assertTrue(g.allow(tabA, "https://a.id/rute", null, 0L))
        // tab lain: dibandingkan ke alamat muat awalnya, bukan rute tab sebelumnya; jeda tab lama tidak ikut
        assertFalse(g.allow(tabB, "https://b.id/feed", "https://b.id/feed", 1_000L))
        assertTrue(g.allow(tabB, "https://b.id/artikel", "https://b.id/feed", 2_000L))
        assertFalse("bukan http", g.allow(tabB, "about:blank", null, 30_000L))
        assertFalse("null", g.allow(tabB, null, null, 31_000L))
        // dokumen baru di tab yang sama: catatan mulai lagi, rute pertama sesudah muat boleh
        g.seed(tabB, "https://b.id/baru")
        assertTrue(g.allow(tabB, "https://b.id/baru/lanjut", null, 32_000L))
    }
}
