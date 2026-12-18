package app.dumulbungkus

import app.dumulbungkus.browser.page.PageRecovery
import org.junit.Assert.assertEquals
import org.junit.Test

/** v0.36.293: perilaku pemulihan halaman dikunci, supaya pemindahan dari BrowserActivity tidak mengubah hasilnya. */
class PageRecoveryTest {
    private class Fake : PageRecovery.Host<String> {
        val log = ArrayList<String>()
        val timers = ArrayList<() -> Unit>()
        var web = "a"
        var alive = true
        var url = "https://x"
        var empty = false

        override fun shown(w: String) = w == web
        override fun current(w: String) = w == web && alive
        override fun later(w: String, delayMs: Long, block: () -> Unit) {
            log.add("tunda $delayMs")
            timers.add(block)
        }
        override fun probeEmpty(w: String, act: (Boolean) -> Unit) = act(empty)
        override fun reload(w: String) { log.add("reload $w") }
        override fun tabUrl() = url
        override fun loadFresh(w: String, url: String, back: List<String>) { log.add("segar $url $back") }
        override fun armFbHome(w: String) { log.add("fb $w") }

        fun fire() = timers.removeAt(0).invoke()
    }

    private val host = Fake()
    private val r = PageRecovery(host)

    @Test fun restoreYangMacetDimuatSegar() {
        r.armRestore("a", listOf("https://lama"))
        assertEquals(false, r.done)
        host.fire()
        assertEquals(listOf("tunda 10000", "segar https://x [https://lama]"), host.log)
        assertEquals(true, r.done)
    }

    @Test fun restoreYangSelesaiAtauBatalDibiarkan() {
        r.armRestore("a", emptyList())
        r.done = true
        host.fire()
        r.armRestore("a", emptyList())
        r.cancel()
        host.fire()
        r.armRestore("a", emptyList())
        host.alive = false
        host.fire()
        assertEquals(listOf("tunda 10000", "tunda 10000", "tunda 10000"), host.log)
    }

    @Test fun alamatBukanHttpCumaDireload() {
        host.url = ""
        r.freshLoad("a")
        assertEquals(listOf("reload a"), host.log)
    }

    @Test fun titipanKosongDimuatSegar() {
        host.empty = true
        r.watchParked("a")
        host.fire()
        assertEquals(listOf("tunda 600", "fb a", "segar https://x []"), host.log)
    }

    @Test fun titipanSehatAtauSudahDiganti() {
        r.watchParked("a")
        host.fire()
        host.empty = true
        r.watchParked("a")
        r.cancel()
        host.fire()
        assertEquals(listOf("tunda 600", "fb a", "tunda 600", "fb a"), host.log)
    }

    @Test fun muatUlang() {
        r.reload("b")
        r.reload("a")
        host.empty = true
        r.reload("a")
        host.empty = false
        r.armRestore("a", emptyList())
        r.reload("a")
        assertEquals(listOf("reload b", "reload a", "segar https://x []", "tunda 10000", "segar https://x []"), host.log)
    }
}
