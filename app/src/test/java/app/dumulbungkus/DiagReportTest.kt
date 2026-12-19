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

    // ---- v0.36.396: bagian shadow score ----
    private fun shadow(url: String, score: Int, blocked: Boolean = false) =
        NetLog.Entry("GET", url, false, blocked, "js", shadow = score)

    private fun buildShadow(requests: List<NetLog.Entry>) = DiagReport.build(
        url = "https://situs.test/a",
        fbReport = "isi-fb",
        jsReport = "isi-js",
        navReport = "isi-nav",
        requests = requests,
        pageHost = "situs.test",
        hostOf = { it.substringAfter("://").substringBefore('/') },
        sameSite = { a, b -> a == b },
        shadowScoreOf = { it },
        shadowWouldBlock = { it >= 70 },
        shadowReasons = { "alasan$it" },
    )

    @Test fun tanpaSkorKeluaranTidakBerubah() {
        val out = build(listOf(req("https://cdn.test/1.js")))
        assertEquals(false, out.contains("shadow score"))
    }

    @Test fun bagianShadowEmberDanHostWouldBlock() {
        val out = buildShadow(
            listOf(
                shadow("https://a.test/1", 10),
                shadow("https://a.test/2", 45),
                shadow("https://b.test/1", 82),
                shadow("https://b.test/2", 91),
                shadow("https://c.test/1", 75, blocked = true),
                shadow("https://c.test/2", 20, blocked = true),
            ),
        )
        val bagian = out.substringAfter("--- shadow score (belum memblokir) ---\n").substringBefore("--- host pihak ketiga ---")
        assertEquals(
            "lolos 0-39=1 40-69=1 70+=2\n" +
                "diblokir 0-39=1 40-69=0 70+=1\n" +
                "would-block (host, skor maks, jumlah, alasan):\nb.test s91 x2 alasan91\n",
            bagian,
        )
        // diletakkan sebelum daftar host pihak ketiga, supaya pemotongan dari ekor tidak memakannya
        assertEquals(true, out.indexOf("shadow score") < out.indexOf("--- host pihak ketiga ---"))
    }

    @Test fun shadowTanpaWouldBlock() {
        val out = buildShadow(listOf(shadow("https://a.test/1", 10)))
        assertEquals(true, out.contains("would-block: (tidak ada)\n"))
    }

    @Test fun shadowTidakMemuatPathAtauQuery() {
        val out = buildShadow(listOf(shadow("https://b.test/rahasia?token=abc", 90)))
        assertEquals(false, out.substringAfter("would-block (host").contains("rahasia"))
    }

    @Test fun shadowBatasLimaBelasHostDanUrutSkor() {
        val l = (1..20).map { shadow("https://h$it.test/x", 70 + it) }
        val bagian = buildShadow(l).substringAfter("alasan):\n").substringBefore("--- host pihak ketiga ---")
        val baris = bagian.trim().lines()
        assertEquals(15, baris.size)
        assertEquals("h20.test s90 x1 alasan90", baris.first())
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
