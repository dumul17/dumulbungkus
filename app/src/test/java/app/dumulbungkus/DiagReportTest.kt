package app.dumulbungkus

import app.dumulbungkus.browser.tools.DiagReport
import app.dumulbungkus.browser.tools.HostWatch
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
                "--- first-party bayangan (tidak memblokir; path tanpa query) ---\n(tidak ada)\n" +
                "--- host pihak ketiga ---\ncdn.test x3 js3\niklan.test x1 dok1 [X]\n",
            out,
        )
    }

    @Test fun modeTesDaftarHostDitandaiDiKepala() {
        val biasa = build(emptyList())
        assertEquals(false, biasa.contains("MODE TES"))
        val tes = DiagReport.build(
            url = "https://situs.test/a", fbReport = "isi-fb", jsReport = "isi-js", navReport = "isi-nav",
            requests = emptyList(), pageHost = "situs.test", listTest = true,
        )
        assertEquals(true, tes.startsWith("Halaman: https://situs.test/a\nMODE TES DAFTAR HOST:"))
    }

    @Test fun queryFragmentDanUserinfoTidakIkutKeluar() {
        val out = DiagReport.build(
            url = "https://user:pass@situs.test/a?token=rahasia#access_token=xyz",
            fbReport = "probe https://fb.test/x?sid=1",
            jsReport = "iframe https://iklan.test/f?clickid=abc dan teks biasa ?bukan-url",
            navReport = "-1s g-L ok https://tujuan.test/l.php?u=https%3A%2F%2Fiklan.test&h=hash",
            requests = listOf(req("https://frame.test/dok?token=rahasia", "dok", blocked = true)),
            pageHost = "situs.test",
            hostOf = { it.substringAfter("://").substringBefore('/') },
            sameSite = { a, b -> a == b },
        )
        assertEquals(false, out.contains("rahasia"))
        assertEquals(false, out.contains("access_token"))
        assertEquals(false, out.contains("user:pass"))
        assertEquals(false, out.contains("clickid"))
        assertEquals(false, out.contains("sid=1"))
        assertEquals(true, out.contains("Halaman: https://situs.test/a\n"))
        assertEquals(true, out.contains("https://tujuan.test/l.php"))
        assertEquals(true, out.contains("[X] https://frame.test/dok"))
        assertEquals(true, out.contains("?bukan-url"))
    }

    @Test fun kurungDanPetikTidakMemotongRedaksi() {
        for (u in listOf(
            "https://a.test/p?a[0]=x&token=rahasia",
            "https://a.test/o'neil?token=rahasia",
            "http://[::1]:8080/p?token=rahasia",
        )) assertEquals(u, false, DiagReport.redact(u).contains("rahasia"))
        assertEquals("http://[::1]:8080/p", DiagReport.redact("http://[::1]:8080/p?token=rahasia"))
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
        val bagian = out.substringAfter("--- shadow score (70+ memblokir sub-sumber daya pihak ketiga) ---\n").substringBefore("--- host pihak ketiga ---")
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

    // ---- v0.36.425: pecahan jenis per host + kandidat host lintas halaman (patch 5a) ----
    private fun jenis(url: String, type: String, method: String = "GET") = NetLog.Entry(method, url, false, false, type)

    @Test fun hostPihakKetigaDipecahPerJenis() {
        val out = build(
            listOf(
                jenis("https://go.jaringan.test/a", "lain"),
                jenis("https://go.jaringan.test/b", "lain", "POST"),
                jenis("https://go.jaringan.test/c", "json"),
                jenis("https://img.cdn.test/1.jpg", "gambar"),
                jenis("https://img.cdn.test/2.webp", "gambar"),
                jenis("https://img.cdn.test/x.js", "js"),
                jenis("https://img.cdn.test/f.woff2", "font"),
            ),
        )
        val bagian = out.substringAfter("--- host pihak ketiga ---\n")
        // diurut dari jumlah terbanyak: img (4) dulu, baru go (3)
        assertEquals("img.cdn.test x4 js1 isi3\ngo.jaringan.test x3 lain3 p1\n", bagian)
    }

    private fun row(host: String, sites: Int, js: Int, lain: Int, dok: Int, isi: Int, post: Int = 0, blocked: Int = 0, tapped: Boolean = false, score: Int = -1, more: Boolean = false) =
        HostWatch.Row(host, sites, more, js, lain, dok, isi, post, blocked, tapped, score)

    private fun buildWatch(rows: List<HostWatch.Row>, isNever: (String) -> Boolean = { false }) = DiagReport.build(
        url = "https://situs.test/a",
        fbReport = "isi-fb",
        jsReport = "isi-js",
        navReport = "isi-nav",
        requests = emptyList(),
        pageHost = "situs.test",
        hostOf = { it.substringAfter("://").substringBefore('/') },
        sameSite = { a, b -> a == b },
        watch = rows,
        isNever = isNever,
    )

    @Test fun tanpaMemoriBagianKandidatTidakAda() {
        assertEquals(false, buildWatch(emptyList()).contains("kandidat host"))
        // tanpa data memori keluarannya sama persis dengan laporan lama
        assertEquals(build(emptyList()), buildWatch(emptyList()))
    }

    @Test fun bagianKandidatUrutanDanPembanding() {
        val out = buildWatch(
            listOf(
                row("go.jaringan.net", 3, 0, 91, 0, 0, post = 3, score = 0),
                row("smart.jaringan.net", 8, 2, 0, 6, 0, score = 45, more = true),
                row("img.cdn.net", 2, 0, 0, 0, 133),
                row("diblok.net", 1, 0, 5, 0, 0, blocked = 5, score = 90),
                row("mitra.com", 2, 0, 2, 0, 40, tapped = true, score = 10),
            ),
        )
        val kepala = "--- kandidat host lintas halaman (belum memblokir) ---\n"
        assertEquals(true, out.contains(kepala))
        val bagian = out.substringAfter(kepala).substringAfter('\n').substringBefore("--- host pihak ketiga ---")
        assertEquals(
            "smart.jaringan.net S8+ js2 lain0 dok6 isi0 p0 X0 ktk0 sk45\n" +
                "go.jaringan.net S3 js0 lain91 dok0 isi0 p3 X0 ktk0 sk0\n" +
                "mitra.com S2 js0 lain2 dok0 isi40 p0 X0 ktk1 sk10\n" +
                "pembanding konten:\n" +
                "img.cdn.net S2 js0 lain0 dok0 isi133 p0 X0 ktk0 sk0\n",
            bagian,
        )
        // sebelum daftar host pihak ketiga, supaya pemotongan dari ekor tidak memakannya
        assertEquals(true, out.indexOf("kandidat host") < out.indexOf("--- host pihak ketiga ---"))
    }

    @Test fun kandidatSatuSitusBatasDelapanDanSemuaKontenTidakAda() {
        val banyak = (1..15).map { row("h$it.net", 1, 0, it, 0, 0) }
        val bagian = buildWatch(banyak).substringAfter("sk=skor bayangan maks\n").substringBefore("--- host pihak ketiga ---")
        val baris = bagian.trim().lines()
        assertEquals(9, baris.size)
        assertEquals("satu situs saja:", baris.first())
        assertEquals("h15.net S1 js0 lain15 dok0 isi0 p0 X0 ktk0 sk0", baris[1])
        val konten = buildWatch(listOf(row("img.cdn.net", 1, 0, 0, 0, 9))).substringAfter("sk=skor bayangan maks\n").substringBefore("--- host pihak ketiga ---")
        assertEquals("(tidak ada)\npembanding konten:\nimg.cdn.net S1 js0 lain0 dok0 isi9 p0 X0 ktk0 sk0\n", konten)
    }

    @Test fun kandidatBanyakSitusBatasDelapan() {
        val banyak = (1..10).map { row("m$it.net", 2, 0, it, 0, 0) }
        val bagian = buildWatch(banyak).substringAfter("sk=skor bayangan maks\n").substringBefore("--- host pihak ketiga ---")
        val baris = bagian.trim().lines()
        assertEquals(8, baris.size)
        assertEquals("m10.net S2 js0 lain10 dok0 isi0 p0 X0 ktk0 sk0", baris.first())
    }

    @Test fun hostNeverBukanKandidatHanyaDihitungDanSatuSitusTidakTergeser() {
        val out = buildWatch(
            listOf(
                row("fonts.googleapis.com", 4, 0, 12, 0, 0),
                row("rr5.googlevideo.com", 1, 0, 58, 0, 0, post = 29),
                row("prebid-server.pbstck.com", 2, 0, 6, 0, 0, post = 4),
                row("go.myavlive.com", 1, 0, 8, 0, 0),
            ),
            isNever = { it == "fonts.googleapis.com" || it.endsWith("googlevideo.com") },
        )
        val bagian = out.substringAfter("sk=skor bayangan maks\n").substringBefore("--- host pihak ketiga ---")
        assertEquals(
            "prebid-server.pbstck.com S2 js0 lain6 dok0 isi0 p4 X0 ktk0 sk0\n" +
                "satu situs saja:\n" +
                "go.myavlive.com S1 js0 lain8 dok0 isi0 p0 X0 ktk0 sk0\n" +
                "(2 host NEVER disembunyikan)\n",
            bagian,
        )
    }

    @Test fun kosongDanJsDiam() {
        val out = build(emptyList(), js = null)
        assertEquals(true, out.contains("(JS tidak membalas)\n"))
        assertEquals(true, out.contains("(jaringan) ---\n(tidak ada)\n"))
    }

    @Test fun dipotongSesuaiBatas() {
        val out = DiagReport.build(
            url = "https://situs.test/a", fbReport = "isi-fb", jsReport = "isi-js", navReport = "n".repeat(20_000),
            requests = emptyList(), pageHost = "situs.test",
        )
        assertEquals(DiagReport.MAX_CHARS, out.length)
    }

    // ---- v0.36.427: bagian JS punya jatah sendiri, ekor laporan tidak ikut terbuang ----
    @Test fun jsRaksasaDipotongDanEkorTetapUtuh() {
        val out = build(
            listOf(req("https://iklan.test/f", "dok", blocked = true), req("https://cdn.test/1.js")),
            js = "x".repeat(20_000),
        )
        assertEquals(true, out.contains("...(laporan JS dipotong, ${20_000 - DiagReport.JS_MAX_CHARS} karakter lagi)"))
        assertEquals(true, out.contains("--- iframe/dokumen non-utama (jaringan) ---\n[X] https://iklan.test/f\n"))
        assertEquals(true, out.endsWith("--- host pihak ketiga ---\niklan.test x1 dok1 [X]\ncdn.test x1 js1\n"))
    }

    // ---- v0.36.534: baris Service Worker terbaca di Diagnosa ----
    private fun sw(method: String, url: String, blocked: Boolean = false, type: String = "lain") =
        NetLog.Entry(method, url, false, blocked, type)

    @Test fun bagianServiceWorkerTampilTanpaPathAtauQuery() {
        val out = build(
            listOf(
                sw("SW GET ref=situs.test", "https://pagead2.googlesyndication.com/pagead/js/ads.js?token=rahasia", blocked = true, type = "js"),
                sw("SW GET ref=situs.test", "https://pagead2.googlesyndication.com/pagead/js/lain.js?token=rahasia", blocked = true, type = "js"),
                sw("SW GET ref=situs.test", "https://pagead2.googlesyndication.com/pagead/js/lolos.js"),
                sw("SW POST ref=-", "https://pelacak.test/kirim?token=rahasia"),
            ),
        )
        val kepala = "--- Service Worker (jaringan) ---\n"
        val bagian = out.substringAfter(kepala).substringBefore("--- host pihak ketiga ---")
        assertEquals(
            "SW GET ref=situs.test pagead2.googlesyndication.com x2 [X]\n" +
                "SW GET ref=situs.test pagead2.googlesyndication.com x1\n" +
                "SW POST ref=- pelacak.test x1\n",
            bagian,
        )
        // host saja: path/query tidak ikut, aman ditempel ke chat
        assertEquals(false, bagian.contains("rahasia"))
        assertEquals(false, bagian.contains("/pagead/"))
        // sebelum daftar host pihak ketiga, supaya pemotongan dari ekor tidak memakannya
        assertEquals(true, out.indexOf(kepala) < out.indexOf("--- host pihak ketiga ---"))
        // tanpa entri SW bagiannya tidak ada sama sekali (susunanLengkap mengunci keluaran persisnya)
        assertEquals(false, build(listOf(req("https://cdn.test/1.js"))).contains("Service Worker"))
    }

    @Test fun postServiceWorkerTerhitungDiHostPihakKetiga() {
        val out = build(
            listOf(
                sw("SW POST ref=situs.test", "https://jaringan.test/a"),
                sw("SW GET ref=situs.test", "https://jaringan.test/b"),
                jenis("https://jaringan.test/c", "lain", "POST"),
            ),
        )
        // "SW POST ref=..." tidak berakhiran POST, tapi tetap POST: p2, bukan p1
        assertEquals("jaringan.test x3 lain3 p2\n", out.substringAfter("--- host pihak ketiga ---\n"))
    }

    @Test fun jsSebatasJatahTidakDiubah() {
        val js = "y".repeat(DiagReport.JS_MAX_CHARS)
        assertEquals(true, build(emptyList(), js = js).contains(js + "\n--- navigasi"))
    }

    @Test fun namaBerkasDariHostDanStempel() {
        assertEquals("diagnosa-www.kompas.com-20261222-224400.txt", DiagReport.fileName("www.kompas.com", "20261222-224400"))
        assertEquals("diagnosa-halaman-20261222-224400.txt", DiagReport.fileName("", "20261222-224400"))
        assertEquals("diagnosa-a-b.test-x-1-20261222.txt", DiagReport.fileName("A/B.test?x=1", "20261222"))
        // v0.36.656 (M6): nama berkas diagnosa penyamaran tidak memuat host
        assertEquals("diagnosa-penyamaran-20261222-224400.txt", DiagReport.fileName("www.kompas.com", "20261222-224400", incognito = true))
    }

    // ---- v0.36.776: ekspor semua baris HostWatch (data latih zero, tanpa saringan kandidat) ----

    @Test fun eksporHostWatchSemuaBarisTanpaSaringan() {
        val rows = listOf(
            row("go.jaringan.net", 3, 0, 91, 0, 0, post = 3, blocked = 91, score = 90),
            row("fonts.googleapis.com", 4, 0, 0, 0, 12, tapped = true),
            row("img.cdn.net", 2, 0, 0, 0, 133, score = 0, more = true),
            row("adserver.net", 1, 5, 0, 1, 0, score = 55),
        )
        val csv = DiagReport.watchExport(
            rows,
            listTest = true,
            isNever = { it == "fonts.googleapis.com" },
            morphOf = { if (it == "adserver.net") "ad+server" else "" },
        )
        assertEquals(
            "# ekspor HostWatch DumulBungkus: semua host pihak ketiga sesi ini, host saja tanpa path/query\n" +
                "# mode_tes=1 baris=4\n" +
                "host,sites,more,js,lain,dok,isi,post,blocked,total,tapped,score,never,morph\n" +
                // urut host; yang keblokir semua, NEVER, dan konten-saja tetap ikut (di kandidat mereka dibuang)
                "adserver.net,1,0,5,0,1,0,0,0,6,0,55,0,ad+server\n" +
                "fonts.googleapis.com,4,0,0,0,0,12,0,0,12,1,-1,1,\n" +
                "go.jaringan.net,3,0,0,91,0,0,3,91,91,0,90,0,\n" +
                "img.cdn.net,2,1,0,0,0,133,0,0,133,0,0,0,\n",
            csv,
        )
    }

    @Test fun eksporHostWatchKosongDanNamaBerkas() {
        val csv = DiagReport.watchExport(emptyList(), isNever = { false }, morphOf = { "" })
        assertEquals(true, csv.contains("# mode_tes=0 baris=0\n"))
        assertEquals(true, csv.endsWith("host,sites,more,js,lain,dok,isi,post,blocked,total,tapped,score,never,morph\n"))
        assertEquals("hostwatch-20261231-091900.csv", DiagReport.watchFileName("20261231-091900"))
        assertEquals("hostwatch-20261231.csv", DiagReport.watchFileName("2026/12/31?x"))
    }
}
