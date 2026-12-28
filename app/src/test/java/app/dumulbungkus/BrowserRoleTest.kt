package app.dumulbungkus

import app.dumulbungkus.core.ExternalEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * v0.36.449 (peran browser): Bungkus mendaftar sebagai browser (intent-filter VIEW http/https + BROWSABLE di BrowserActivity).
 * [ExternalEntry] menyaring alamat yang masuk (activity ini exported, jadi hanya http/https yang lolos), dan manifest dikunci di sini.
 */
class BrowserRoleTest {
    private val view = ExternalEntry.ACTION_VIEW

    // v0.36.671 (batch refactor 8): penyaring lama ExternalLink.urlOf/forDownloader kini di dalam
    // ExternalEntry.decide; helper ini membaca hasil pintunya supaya ekspektasi lama tidak berubah.
    private fun urlOf(action: String?, data: String?, extra: String?): String? =
        (ExternalEntry.decide(ExternalEntry.Pintu.NEW_INTENT, action, data, extra, false, false)
            as? ExternalEntry.Hasil.Buka)?.url

    private fun forDownloader(url: String): Boolean =
        ExternalEntry.decide(ExternalEntry.Pintu.ALIH, view, url, null, false, false) is ExternalEntry.Hasil.Alihkan

    @Test fun linkDariAppLainDiterima() {
        assertEquals("https://a.com/x?y=1", urlOf(view, "https://a.com/x?y=1", null))
        assertEquals("http://a.com", urlOf(view, "http://a.com", null))
        assertEquals("HTTPS://A.COM", urlOf(view, "HTTPS://A.COM", null))
        assertEquals("https://a.com", urlOf(view, "  https://a.com \n", null))
    }

    @Test fun extraWidgetMenangAtasData() {
        assertEquals("https://widget.id", urlOf(view, "https://lain.id", "https://widget.id"))
        assertEquals("https://widget.id", urlOf(null, null, "https://widget.id")) // widget tidak membawa action VIEW
        assertEquals("https://lain.id", urlOf(view, "https://lain.id", "bukan alamat"))
    }

    @Test fun dataHanyaDibacaUntukActionView() {
        assertNull(urlOf(null, "https://a.com", null))
        assertNull(urlOf("android.intent.action.SEND", "https://a.com", null))
    }

    @Test fun skemaSelainHttpDitolak() {
        for (bad in listOf(
            "intent://x#Intent;scheme=https;end", "javascript:alert(1)", "file:///sdcard/a.html", "content://x/y", "data:text/html,<b>x</b>",
            "ftp://a.com", "httpfoo://a.com", "http://", "https://", "https://a b.com", "", "   ", "about:blank",
        )) {
            assertNull(bad, urlOf(view, bad, null))
            assertNull(bad, urlOf(null, null, bad))
        }
        assertNull(urlOf(view, null, null))
    }

    @Test fun linkBerbagiTeraBoxKeLayarUnduh() {
        for (ok in listOf(
            "https://terabox.com/s/1AbC_d-9", "https://www.terabox.com/s/1AbC", "https://1024tera.com/sharing/link?surl=AbC123",
            "https://www.terabox.com/wap/share/filelist?surl=AbC123", "http://dm.terabox.app/s/1xyz",
        )) assertTrue(ok, forDownloader(ok))
    }

    @Test fun halamanTeraBoxBiasaDanSitusLainTetapDiBrowser() {
        for (no in listOf(
            "https://terabox.com/", "https://www.terabox.com/main?category=all", "https://evil.example/s/1abc", "https://evil.example/?x=terabox.com&surl=abc",
            "https://terabox.com.evil.example/s/1abc", "https://drive.google.com/file/d/abc/view", "https://example.com/",
        )) assertFalse(no, forDownloader(no))
    }

    @Test fun teraBoxDikirimHanyaDariLinkLuarBukanExtraWidget() {
        val src = AkarSumber.berkas("browser/BrowserActivity.kt").readText()
        assertTrue(src.contains("ExternalEntry.Pintu.ALIH, i.action, i.dataString, null")) // extra widget tidak ikut dialihkan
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

    @Test fun browserActivityMemakaiExternalEntryDiKeduaJalur() {
        val src = AkarSumber.berkas("browser/BrowserActivity.kt").readText()
        assertEquals(2, Regex("""intent\.action, intent\.dataString, intent\.getStringExtra\(EXTRA_URL\)""").findAll(src).count())
        assertFalse("jalur lama tanpa penyaring skema kembali", src.contains("""getStringExtra(EXTRA_URL)?.takeIf { it.startsWith("http") }"""))
    }
}
