package app.dumulbungkus

import app.dumulbungkus.browser.shell.ExternalLink
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * v0.36.449 (peran browser): Bungkus mendaftar sebagai browser (intent-filter VIEW http/https + BROWSABLE di BrowserActivity).
 * [ExternalLink] menyaring alamat yang masuk (activity ini exported, jadi hanya http/https yang lolos), dan manifest dikunci di sini.
 */
class BrowserRoleTest {
    private val view = ExternalLink.ACTION_VIEW

    @Test fun linkDariAppLainDiterima() {
        assertEquals("https://a.com/x?y=1", ExternalLink.urlOf(view, "https://a.com/x?y=1", null))
        assertEquals("http://a.com", ExternalLink.urlOf(view, "http://a.com", null))
        assertEquals("HTTPS://A.COM", ExternalLink.urlOf(view, "HTTPS://A.COM", null))
        assertEquals("https://a.com", ExternalLink.urlOf(view, "  https://a.com \n", null))
    }

    @Test fun extraWidgetMenangAtasData() {
        assertEquals("https://widget.id", ExternalLink.urlOf(view, "https://lain.id", "https://widget.id"))
        assertEquals("https://widget.id", ExternalLink.urlOf(null, null, "https://widget.id")) // widget tidak membawa action VIEW
        assertEquals("https://lain.id", ExternalLink.urlOf(view, "https://lain.id", "bukan alamat"))
    }

    @Test fun dataHanyaDibacaUntukActionView() {
        assertNull(ExternalLink.urlOf(null, "https://a.com", null))
        assertNull(ExternalLink.urlOf("android.intent.action.SEND", "https://a.com", null))
    }

    @Test fun skemaSelainHttpDitolak() {
        for (bad in listOf(
            "intent://x#Intent;scheme=https;end", "javascript:alert(1)", "file:///sdcard/a.html", "content://x/y", "data:text/html,<b>x</b>",
            "ftp://a.com", "httpfoo://a.com", "http://", "https://", "https://a b.com", "", "   ", "about:blank",
        )) {
            assertNull(bad, ExternalLink.urlOf(view, bad, null))
            assertNull(bad, ExternalLink.urlOf(null, null, bad))
        }
        assertNull(ExternalLink.urlOf(view, null, null))
    }

    @Test fun linkBerbagiTeraBoxKeLayarUnduh() {
        for (ok in listOf(
            "https://terabox.com/s/1AbC_d-9", "https://www.terabox.com/s/1AbC", "https://1024tera.com/sharing/link?surl=AbC123",
            "https://www.terabox.com/wap/share/filelist?surl=AbC123", "http://dm.terabox.app/s/1xyz",
        )) assertTrue(ok, ExternalLink.forDownloader(ok))
    }

    @Test fun halamanTeraBoxBiasaDanSitusLainTetapDiBrowser() {
        for (no in listOf(
            "https://terabox.com/", "https://www.terabox.com/main?category=all", "https://evil.example/s/1abc", "https://evil.example/?x=terabox.com&surl=abc",
            "https://terabox.com.evil.example/s/1abc", "https://drive.google.com/file/d/abc/view", "https://example.com/",
        )) assertFalse(no, ExternalLink.forDownloader(no))
    }

    @Test fun teraBoxDikirimHanyaDariLinkLuarBukanExtraWidget() {
        val src = AkarSumber.berkas("browser/BrowserActivity.kt").readText()
        assertTrue(src.contains("ExternalLink.urlOf(i.action, i.dataString, null)")) // extra widget tidak ikut dialihkan
        assertTrue(src.contains("if (sendToDownloader(intent)) return")) // onNewIntent
        // finish() di onCreate memanggil onDestroy langsung. Isi onDestroy dikunci BrowserLifecycleBoundaryTest (hanya meneruskan), jadi
        // penjaganya di BrowserLifecycle.destroyed lewat Host.forwarded, sebelum menyentuh host.web (lateinit yang belum ada)
        assertTrue(src.contains("override val forwarded: Boolean get() = this@BrowserActivity.forwarded"))
        val life = AkarSumber.berkas("browser/BrowserLifecycle.kt").readText()
        val destroyed = life.substringAfter("fun destroyed() {").trimStart()
        assertTrue(destroyed.startsWith("if (host.forwarded) return"))
        assertTrue(destroyed.indexOf("if (host.forwarded) return") < destroyed.indexOf("host.web"))
    }

    private fun manifest(): String {
        val f = AkarSumber.akarSemua().map { File(it, "../../../AndroidManifest.xml") }.firstOrNull { it.isFile }
        return checkNotNull(f) { "AndroidManifest.xml :app tidak ketemu" }.readText()
    }

    private fun blokBrowser(): String =
        checkNotNull(Regex("""<activity\s+android:name="\.browser\.BrowserActivity".*?</activity>""", RegexOption.DOT_MATCHES_ALL).find(manifest())) {
            "BrowserActivity bukan blok <activity> berisi intent-filter"
        }.value

    @Test fun manifestMendaftarkanPeranBrowser() {
        val b = blokBrowser()
        assertTrue(b.contains("android:exported=\"true\""))
        assertTrue("singleTask: browser hidup dipakai ulang, bukan ditumpuk", b.contains("android:launchMode=\"singleTask\""))
        val filter = Regex("""<intent-filter>.*?</intent-filter>""", RegexOption.DOT_MATCHES_ALL).find(b)!!.value
        for (x in listOf("android.intent.action.VIEW", "android.intent.category.DEFAULT", "android.intent.category.BROWSABLE", "android:scheme=\"http\"", "android:scheme=\"https\"")) {
            assertTrue(x, filter.contains(x))
        }
        // tanpa host/path: filter yang menyempit tidak dihitung Android sebagai browser
        assertFalse(filter.contains("android:host") || filter.contains("android:path") || filter.contains("android:mimeType"))
    }

    @Test fun activityExportedHanyaDuaYangMemangDibuka() {
        val nama = Regex("""<activity\b[^>]*>""").findAll(manifest()).map { it.value }
            .filter { it.contains("android:exported=\"true\"") }
            .map { Regex("""android:name="([^"]+)"""").find(it)!!.groupValues[1] }.toList()
        assertEquals(listOf(".browser.BrowserActivity", ".ui.ComposeHostActivity"), nama.sorted())
    }

    @Test fun browserActivityMemakaiExternalLinkDiKeduaJalur() {
        val src = AkarSumber.berkas("browser/BrowserActivity.kt").readText()
        assertEquals(2, Regex("""ExternalLink\.urlOf\(intent\.action, intent\.dataString, intent\.getStringExtra\(EXTRA_URL\)\)""").findAll(src).count())
        assertFalse("jalur lama tanpa penyaring skema kembali", src.contains("""getStringExtra(EXTRA_URL)?.takeIf { it.startsWith("http") }"""))
    }
}
