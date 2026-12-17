package app.dumulbungkus

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.36.338: pagar sumber (gaya [BrowserBarBoundaryTest]). Pantauan keyboard dipindah dari onCreate
 * [app.dumulbungkus.browser.BrowserActivity] ke [app.dumulbungkus.browser.ImeWatch]; Activity hanya memasangnya.
 * Kalau merah: jangan pasang pendengar tata letak keyboard di Activity lagi, taruh di ImeWatch.
 */
class ImeWatchBoundaryTest {
    private fun code(name: String): String {
        val d = listOf("src/main/java/app/dumulbungkus/browser", "app/src/main/java/app/dumulbungkus/browser").map { File(it) }.firstOrNull { it.isDirectory }
        return checkNotNull(d) { "sumber tidak ketemu dari ${File(".").absolutePath}" }.let { File(it, name) }.readLines().filterNot {
            val t = it.trim()
            t.isEmpty() || t.startsWith("*") || t.startsWith("//") || t.startsWith("/*")
        }.joinToString("\n")
    }

    @Test fun activityTidakMemantauKeyboardSendiri() {
        val a = code("BrowserActivity.kt")
        for (k in listOf("addOnGlobalLayoutListener", "imeShown", "imeVisible", "getWindowVisibleDisplayFrame", "Type.ime()")) {
            assertTrue("BrowserActivity masih memuat $k", k !in a)
        }
        assertEquals(1, Regex("""ImeWatch\(""").findAll(a).count())
        assertTrue(Regex("""\)\.install\(\)""").containsMatchIn(a))
        // dipasang sesudah kolom alamat dibuat BrowserBar, sebelum rute awal
        assertTrue(a.indexOf("urlBox = built.urlBox") < a.indexOf("ImeWatch("))
        assertTrue(a.indexOf("ImeWatch(") < a.indexOf("startup.route("))
    }

    @Test fun pantauanHidupDiImeWatch() {
        val w = code("ImeWatch.kt")
        assertTrue("addOnGlobalLayoutListener" in w)
        assertTrue("if (imeShown && !ime && host.urlBox.hasFocus()) {" in w)
        // urutan lama: fokus dilepas dulu, baru teks dikembalikan ke alamat halaman, lalu status terakhir dicatat
        assertTrue(Regex("""host\.urlBox\.clearFocus\(\)\s+host\.urlBox\.setText\(host\.pageUrl\)\s+\}\s+imeShown = ime""").containsMatchIn(w))
        assertTrue("android.os.Build.VERSION.SDK_INT >= 30" in w)
        assertTrue("d.rootView.height - r.bottom > d.rootView.height * 0.15f" in w)
    }
}
