package app.dumulbungkus.extract

import app.dumulbungkus.core.HeadProbe
import app.dumulbungkus.core.PixeldrainLinks
import app.dumulbungkus.core.PixeldrainSource
import app.dumulbungkus.core.RemoteFile
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.36.387: dipisah dari PixeldrainTest (yang pindah ke :core): test ini memakai [PixeldrainExtractor] milik :app,
 * jadi tinggal di :app. Isi test tidak berubah.
 */
class PixeldrainExtractorTest {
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
