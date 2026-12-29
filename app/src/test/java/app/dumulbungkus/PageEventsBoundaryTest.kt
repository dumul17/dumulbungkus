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
        assertEquals(8, idx.size) // v0.36.731: +onReceivedError penanda galat riwayat; v0.36.708: -halaman galat custom
        for (i in idx) {
            val l = body[i] + " " + body.getOrElse(i + 1) { "" } // penerusnya boleh di baris sesudah tanda tangan
            assertTrue("bukan penerus: $l", listOf("requestTap.", "navGuard.", "pageEvents.").any { it in l })
        }
    }

    @Test fun clientTanpaLogika() {
        val body = clientBody().joinToString("\n")
        for (k in listOf("evaluateJavascript", "curTab()", "if (", "BrowserStore.")) assertTrue("Client memuat $k", k !in body)
    }

    // v0.36.578 (M5): historyUpdated menambah jatah pindai kosmetik untuk rute SPA baru,
    // hanya tab aktif dan bukan muat ulang; started menyemai catatan rutenya.
    @Test fun historyUpdatedMenambahJatahPindaiSpa() {
        val src = code(File(browserDir(), "page/PageEvents.kt")).joinToString("\n")
        val hist = src.substringAfter("fun historyUpdated").substringBefore("fun finished")
        assertTrue("rem rute SPA", "spaCapReset.allow(host.curTab(), url, host.pageUrl" in hist)
        assertTrue("hanya tab aktif bukan muat ulang", "view === host.web && !isReload" in hist)
        assertTrue("penambah dipanggil", "AdBlock.spaCapReset(host.web)" in hist)
        val started = src.substringAfter("fun started").substringBefore("fun historyUpdated")
        assertTrue("started menyemai rute", "spaCapReset.seed(host.curTab(), url)" in started)
    }

    @Test fun limaPanggilanBalikAdaDiPageEvents() {
        val src = code(File(browserDir(), "page/PageEvents.kt")).joinToString("\n")
        for (f in listOf("fun renderGone", "fun commitVisible", "fun started", "fun historyUpdated", "fun finished")) assertTrue("PageEvents tanpa $f", f in src)
    }
}
