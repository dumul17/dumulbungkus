package app.dumulbungkus

import app.dumulbungkus.browser.page.JsConsole
import org.junit.Assert.assertEquals
import org.junit.Test

/** v0.36.292: bentuk baris log "JS ..." dikunci, supaya pemindahan dari BrowserActivity tidak mengubah hasilnya. */
class JsConsoleTest {
    private fun line(m: String): String = JsConsole.parse(m)?.let { it.method + "/" + it.text } ?: "-"

    @Test fun hanyaPesanAppYangDikenali() {
        assertEquals(true, JsConsole.ours("__dumul|UNMUTE|x"))
        assertEquals(false, JsConsole.ours("halo __dumul|x"))
        assertEquals(false, JsConsole.ours(""))
    }

    @Test fun jenisDanIsi() {
        assertEquals("JS fetch/https://a", line("__dumul|fetch|https://a"))
        assertEquals("JS fetch/https://a  [blok|lagi]", line("__dumul|fetch|https://a|blok|lagi"))
        assertEquals("-", line("__dumul|fetch"))
    }
}
