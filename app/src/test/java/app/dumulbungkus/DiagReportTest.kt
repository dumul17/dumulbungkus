package app.dumulbungkus

import app.dumulbungkus.browser.tools.DiagReport
import app.dumulbungkus.browser.tools.NetLog
import org.junit.Assert.assertEquals
import org.junit.Test

/** v0.36.246: susunan laporan Diagnosa dikunci, supaya pemindahan dari BrowserActivity tidak mengubah isinya. */
class DiagReportTest {
    private fun req(url: String, type: String = "js", blocked: Boolean = false, main: Boolean = false) =
        NetLog.Entry("GET", url, main, blocked, type)

    private fun build(requests: List<NetLog.Entry>, js: String? = "isi-js") = DiagReport.build(
        url = "https://situs.test/a",
        fbReport = "isi-fb",
        jsReport = js,
        navReport = "isi-nav",
        requests = requests,
        pageHost = "situs.test",
        hostOf = { it.substringAfter("://").substringBefore('/') },
        sameSite = { a, b -> a == b },
    )

    @Test fun susunanLengkap() {
        val out = build(
            listOf(
                req("https://situs.test/", "dok", main = true),
                req("https://iklan.test/f", "dok", blocked = true),
                req("https://cdn.test/1.js"),
                req("https://cdn.test/2.js"),
                req("https://cdn.test/3.js"),
                req("https://situs.test/app.js"),
            ),
        )
        assertEquals(
            "Halaman: https://situs.test/a\n" +
                "--- watchdog beranda FB ---\nisi-fb\n" +
                "isi-js\n" +
                "--- navigasi halaman utama (terbaru; g=ketukan r=lompatan server L=pada tautan) ---\nisi-nav\n" +
                "--- iframe/dokumen non-utama (jaringan) ---\n[X] https://iklan.test/f\n" +
                "--- host pihak ketiga ---\ncdn.test x3\niklan.test x1 [X]\n",
            out,
        )
    }

    @Test fun kosongDanJsDiam() {
        val out = build(emptyList(), js = null)
        assertEquals(true, out.contains("(JS tidak membalas)\n"))
        assertEquals(true, out.contains("(jaringan) ---\n(tidak ada)\n"))
    }

    @Test fun dipotongSesuaiBatas() {
        assertEquals(DiagReport.MAX_CHARS, build(emptyList(), js = "x".repeat(10_000)).length)
    }
}
