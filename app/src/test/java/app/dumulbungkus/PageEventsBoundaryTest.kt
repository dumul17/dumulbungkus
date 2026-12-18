package app.dumulbungkus

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.36.286: pagar sumber (gaya [BrowserStoreBoundaryTest]) supaya `BrowserActivity.Client` tetap hanya meneruskan panggilan
 * balik WebView ke [app.dumulbungkus.browser.page.RequestTap], [app.dumulbungkus.browser.page.NavGuard], dan
 * [app.dumulbungkus.browser.page.PageEvents]. Kalau merah: jangan isi logika di Client, taruh di kelas tujuannya.
 */
class PageEventsBoundaryTest {
    private fun browserDir(): File {
        val d = AkarSumber.folderOrNull("browser")
        return checkNotNull(d) { "sumber tidak ketemu dari ${File(".").absolutePath}" }
    }

    private fun code(f: File): List<String> = f.readLines().filterNot {
        val t = it.trim()
        t.isEmpty() || t.startsWith("*") || t.startsWith("//") || t.startsWith("/*")
    }

    private fun clientBody(): List<String> {
        val lines = code(File(browserDir(), "BrowserActivity.kt"))
        val from = lines.indexOfFirst { "private inner class Client" in it }
        val to = lines.indexOfFirst { it.trim().startsWith("private fun refresh()") }
        assertTrue("Client tidak ketemu", from >= 0 && to > from)
        return lines.subList(from + 1, to)
    }

    @Test fun clientHanyaMeneruskan() {
        val body = clientBody()
        val idx = body.indices.filter { body[it].trim().startsWith("override fun") }
        assertEquals(9, idx.size) // v0.36.390: +onReceivedError, +onReceivedHttpError (-> pageErrors)
        for (i in idx) {
            val l = body[i] + " " + body.getOrElse(i + 1) { "" } // penerusnya boleh di baris sesudah tanda tangan
            assertTrue("bukan penerus: $l", listOf("requestTap.", "navGuard.", "pageEvents.", "pageErrors.").any { it in l })
        }
    }

    @Test fun clientTanpaLogika() {
        val body = clientBody().joinToString("\n")
        for (k in listOf("evaluateJavascript", "curTab()", "if (", "BrowserStore.")) assertTrue("Client memuat $k", k !in body)
    }

    @Test fun limaPanggilanBalikAdaDiPageEvents() {
        val src = code(File(browserDir(), "page/PageEvents.kt")).joinToString("\n")
        for (f in listOf("fun renderGone", "fun commitVisible", "fun started", "fun historyUpdated", "fun finished")) assertTrue("PageEvents tanpa $f", f in src)
    }
}
