package app.dumulbungkus

import app.dumulbungkus.browser.page.ErrorPageHtml
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** v0.36.390: klasifikasi galat, pengisian token (escape HTML), dan pagar templat halaman galat custom. */
class ErrorPageHtmlTest {
    @Test fun klasifikasiGalat() {
        assertEquals("off", ErrorPageHtml.kind(-2, "net::ERR_INTERNET_DISCONNECTED"))
        assertEquals("dns", ErrorPageHtml.kind(-2, "net::ERR_NAME_NOT_RESOLVED"))
        assertEquals("http", ErrorPageHtml.kind(-1, "net::ERR_HTTP_RESPONSE_CODE_FAILURE"))
        assertEquals("time", ErrorPageHtml.kind(-8, "net::ERR_CONNECTION_TIMED_OUT"))
        assertEquals("ssl", ErrorPageHtml.kind(-11, "net::ERR_SSL_PROTOCOL_ERROR"))
        assertEquals("loop", ErrorPageHtml.kind(-9, "net::ERR_TOO_MANY_REDIRECTS"))
        assertEquals("conn", ErrorPageHtml.kind(-6, "net::ERR_CONNECTION_REFUSED"))
        assertEquals("x", ErrorPageHtml.kind(-1, "net::ERR_FAILED"))
        assertTrue(ErrorPageHtml.skip(-10))
        assertFalse(ErrorPageHtml.skip(-2))
    }

    @Test fun pesanHttpMengikutiStatus() {
        assertEquals(R.string.br_errpage_http429_title, ErrorPageHtml.message("http", 429).titleRes)
        assertEquals(R.string.br_errpage_http403_title, ErrorPageHtml.message("http", 403).titleRes)
        assertEquals(R.string.br_errpage_http5xx_title, ErrorPageHtml.message("http", 503).titleRes)
        assertEquals(R.string.br_errpage_httpreject_text_http, ErrorPageHtml.message("http", 418).textRes)
        assertEquals(R.string.br_errpage_httpreject_text, ErrorPageHtml.message("http", 0).textRes)
    }

    @Test fun renderMengisiSemuaTokenDanEscape() {
        val t = "{{TITLE}}|{{MSG}}|{{HINT}}|{{URL}}|{{HOST}}|{{CODE}}|{{DESC}}|{{HTTP}}|{{KIND}}"
        val out = ErrorPageHtml.render(t, "https://a.com/x?q=\"<b>&'", -1, "net::ERR_HTTP_RESPONSE_CODE_FAILURE", 429) { "teks" }
        assertFalse("{{" in out)
        assertTrue("https://a.com/x?q=&quot;&lt;b&gt;&amp;&#39;" in out)
        assertTrue("|a.com|-1|net::ERR_HTTP_RESPONSE_CODE_FAILURE|429|http" in out)
        assertFalse("<b>" in out)
    }

    @Test fun hostDiambilDariAlamat() {
        assertEquals("www.instagram.com", ErrorPageHtml.hostOf("https://www.instagram.com/accounts/login/?e=1"))
        assertEquals("a.com:8080", ErrorPageHtml.hostOf("http://a.com:8080#x"))
    }

    private fun asset(): File {
        val root = AkarSumber.akarSemua().first { it.path.replace('\\', '/').contains("app/src/main/java") }
        return File(root.parentFile.parentFile.parentFile, "assets/error_page.html")
    }

    @Test fun templatRinganTanpaDependensi() {
        val f = asset()
        assertTrue("aset tidak ada: $f", f.isFile)
        val s = f.readText()
        assertTrue("templat ${s.length} byte, batas 24 KB", s.length < 24_000)
        for (k in listOf("TITLE", "MSG", "HINT", "URL", "HOST", "CODE", "DESC", "HTTP", "KIND")) assertTrue("token $k hilang", "{{$k}}" in s)
        assertTrue("<title>${ErrorPageHtml.TITLE}</title>" in s)
        assertFalse("tidak boleh memuat sumber luar", Regex("""(src|href)\s*=\s*["']https?://|url\(\s*["']?https?:|@import|<link|<script[^>]*\ssrc=""").containsMatchIn(s.replace("""<a href="{{URL}}">""", "")))
    }
}
