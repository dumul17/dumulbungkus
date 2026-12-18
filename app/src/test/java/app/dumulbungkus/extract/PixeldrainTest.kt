package app.dumulbungkus.extract

import app.dumulbungkus.core.RemoteFile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import app.dumulbungkus.core.LinkFinder
import app.dumulbungkus.core.Sources
import app.dumulbungkus.core.SourceRouter
import app.dumulbungkus.core.PixeldrainRef
import app.dumulbungkus.core.PixeldrainLinks
import app.dumulbungkus.core.PixeldrainSource
import app.dumulbungkus.core.HeadProbe

/** v0.36.130: sumber Pixeldrain: pengenalan link, kunci, dan pemilihan sumber ([PixeldrainLinks], [PixeldrainSource]). */
class PixeldrainTest {
    @Test
    fun linkFileDanDaftarDikenali() {
        assertEquals(PixeldrainRef("AbCd1234", false), PixeldrainLinks.parse("https://pixeldrain.com/u/AbCd1234"))
        assertEquals(PixeldrainRef("AbCd1234", true), PixeldrainLinks.parse("https://pixeldrain.com/l/AbCd1234#item=2"))
        assertEquals(PixeldrainRef("AbCd1234", false), PixeldrainLinks.parse("https://www.pixeldrain.net/u/AbCd1234?x=1"))
        assertEquals(PixeldrainRef("AbCd1234", false), PixeldrainLinks.parse("https://pixeldrain.com/api/file/AbCd1234?download"))
        assertEquals(PixeldrainRef("AbCd1234", true), PixeldrainLinks.parse("https://pixeldrain.com/api/list/AbCd1234"))
        assertNotNull(PixeldrainLinks.parse("http://pixeldra.in/u/AbCd1234"))
    }

    @Test
    fun bukanLinkPixeldrain() {
        assertNull(PixeldrainLinks.parse("https://pixeldrain.com/"))
        assertNull(PixeldrainLinks.parse("https://pixeldrain.com/u/"))
        assertNull(PixeldrainLinks.parse("https://pixeldrain.com/u/a,b,c")) // daftar ID API tidak didukung
        assertNull(PixeldrainLinks.parse("https://pixeldrain.com/d/folder")) // sistem berkas belum didukung
        assertNull(PixeldrainLinks.parse("https://pixeldrain.com.evil.example/u/AbCd1234"))
        assertNull(PixeldrainLinks.parse("https://example.com/u/AbCd1234"))
        assertNull(PixeldrainLinks.parse("bukan url"))
    }

    @Test
    fun kunciSamaUntukBentukLinkBeda() {
        val a = PixeldrainSource.keyOf("https://pixeldrain.com/u/AbCd1234")
        assertEquals(a, PixeldrainSource.keyOf("https://pixeldrain.net/u/AbCd1234?download"))
        assertFalse(a == PixeldrainSource.keyOf("https://pixeldrain.com/l/AbCd1234"))
        assertTrue(a.startsWith("pixeldrain:"))
    }

    @Test
    fun sumberDipilihSebelumLinkLangsung() {
        assertSame(PixeldrainSource, Sources.forUrl("https://pixeldrain.com/u/AbCd1234"))
        assertEquals("pixeldrain", Sources.idOf("salin ini https://pixeldrain.com/l/AbCd1234 ya"))
        assertEquals("https://pixeldrain.com/l/AbCd1234", LinkFinder.find("lihat https://pixeldrain.com/l/AbCd1234."))
        assertNotNull(SourceRouter.match("https://pixeldrain.com/u/AbCd1234"))
        assertFalse(PixeldrainSource.needsLogin)
    }

    @Test
    fun alamatUnduhDanIdBolakBalik() {
        assertEquals("https://pixeldrain.com/api/file/AbCd1234?download", PixeldrainLinks.downloadUrl("AbCd1234"))
        assertEquals("AbCd1234", PixeldrainLinks.idOf(PixeldrainLinks.downloadUrl("AbCd1234")))
    }

    @Test
    fun galatDijelaskan() {
        assertTrue(PixeldrainLinks.explain("not_found").contains("tidak ditemukan"))
        assertTrue(PixeldrainLinks.explain("file_rate_limited_captcha_required").contains("captcha"))
        assertEquals("pesan server", PixeldrainLinks.explain("kode_baru", "pesan server"))
    }

    /** v0.36.155 (audit #13): nama dari server tidak boleh jadi path berbahaya atau entri zip `..`. */
    @Test
    fun namaDariServerDibersihkan() {
        assertEquals("a_b_c.txt", PixeldrainLinks.safeName("a/b\\c.txt"))
        assertEquals("", PixeldrainLinks.safeName(".."))
        assertEquals("", PixeldrainLinks.safeName("."))
        assertEquals("", PixeldrainLinks.safeName("  ...  "))
        assertEquals("_.._x", PixeldrainLinks.safeName("/../x")) // pemisah jadi _, bukan lagi path
        assertEquals("a_b", PixeldrainLinks.safeName("a\u0000b"))
        assertEquals("..x", PixeldrainLinks.safeName("..x")) // bukan hanya titik: tetap sah
        assertEquals(200, PixeldrainLinks.safeName("x".repeat(500)).length)
    }

    @Test
    fun idDariServerDivalidasi() {
        assertTrue(PixeldrainLinks.validId("AbCd1234"))
        assertFalse(PixeldrainLinks.validId("ab/../x"))
        assertFalse(PixeldrainLinks.validId("a?download=1"))
        assertFalse(PixeldrainLinks.validId("a,b,c"))
        assertFalse(PixeldrainLinks.validId(""))
        assertFalse(PixeldrainLinks.validId("abc")) // di bawah 4 huruf
    }

    @Test
    fun retryAfterDibatasi() {
        assertEquals(5000L, PixeldrainLinks.retryAfterMs("5"))
        assertEquals(5000L, PixeldrainLinks.retryAfterMs(" 5 "))
        assertEquals(30_000L, PixeldrainLinks.retryAfterMs("3600"))
        assertEquals(0L, PixeldrainLinks.retryAfterMs("0"))
        assertEquals(0L, PixeldrainLinks.retryAfterMs("-3"))
        assertEquals(0L, PixeldrainLinks.retryAfterMs("Wed, 21 Oct 2026 07:28:00 GMT")) // bentuk tanggal: pakai jeda bawaan
        assertEquals(0L, PixeldrainLinks.retryAfterMs(null))
    }

    /** v0.36.155 (audit #6): halaman captcha 200 tidak boleh ditulis ke `.part`; file .html sungguhan tetap boleh. */
    @Test
    fun unduhanDijagaDariHalamanWeb() {
        val ex = PixeldrainExtractor()
        fun file(name: String) = RemoteFile("/$name", name, 10L, PixeldrainLinks.downloadUrl("AbCd1234"), "", PixeldrainSource.id)
        val bin = ex.resolveDownload(file("a.zip"), HeadProbe { _, _ -> null }).single()
        assertNotNull(bin.explainHtml)
        assertTrue(bin.explainHtml!!("<html>captcha</html>").contains("captcha"))
        val html = ex.resolveDownload(file("halaman.html"), HeadProbe { _, _ -> null }).single()
        assertNull(html.explainHtml)
        assertNull(ex.resolveDownload(file("halaman.HTM"), HeadProbe { _, _ -> null }).single().explainHtml)
    }
}
