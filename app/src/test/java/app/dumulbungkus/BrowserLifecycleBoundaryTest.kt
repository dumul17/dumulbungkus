package app.dumulbungkus

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.36.287: pagar sumber (gaya [PageEventsBoundaryTest]). Siklus hidup [app.dumulbungkus.browser.BrowserActivity] hanya meneruskan
 * ke [app.dumulbungkus.browser.BrowserLifecycle], dan klien pengaman WebView yang dititipkan hanya punya satu rumah di
 * [app.dumulbungkus.browser.page.HeldWebs]. Kalau merah: jangan isi logika di override Activity dan jangan pasang klien pengaman baru di sana.
 */
class BrowserLifecycleBoundaryTest {
    private fun browserDir(): File {
        val d = AkarSumber.folderOrNull("browser")
        return checkNotNull(d) { "sumber tidak ketemu dari ${File(".").absolutePath}" }
    }

    private fun code(name: String): List<String> = File(browserDir(), name).readLines().filterNot {
        val t = it.trim()
        t.isEmpty() || t.startsWith("*") || t.startsWith("//") || t.startsWith("/*")
    }

    private fun body(lines: List<String>, header: String): List<String> {
        val from = lines.indexOfFirst { header in it }
        assertTrue("$header tidak ketemu", from >= 0)
        val out = ArrayList<String>()
        for (l in lines.drop(from + 1)) {
            if (l.startsWith("    }")) break // penutup fungsi tingkat kelas
            out.add(l)
        }
        return out
    }

    @Test fun overrideSiklusHidupHanyaMeneruskan() {
        val src = code("BrowserActivity.kt")
        assertEquals(listOf("        life.paused()", "        super.onPause()"), body(src, "override fun onPause()"))
        assertEquals(listOf("        super.onResume()", "        life.resumed()", "        CaptureScript.host.set(captureHost) // activity lain yang sempat memasang host lalu hancur tidak mematikan capture di sini"), body(src, "override fun onResume()"))
        assertEquals(listOf("        super.onTrimMemory(level)", "        life.trim(level)"), body(src, "override fun onTrimMemory"))
        assertEquals(listOf("        CaptureScript.host.clear(captureHost)", "        life.destroyed()", "        super.onDestroy()"), body(src, "override fun onDestroy()"))
    }

    @Test fun klienPengamanHanyaDiHeldWebs() {
        assertTrue(code("BrowserActivity.kt").none { "object : WebViewClient()" in it })
        assertTrue(code("page/HeldWebs.kt").any { "object : WebViewClient()" in it })
    }
}
