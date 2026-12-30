package app.dumulbungkus.adblock

import app.dumulbungkus.AkarSumber
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.36.396 (adblock adaptif, patch 1): skor bayangan [AdScore] dikunci: ambang dan bit alasan, token UTUH (bukan substring), bobot
 * label pertama vs tengah vs domain, path/query/POST/media, batas scan, tahap 2 (satu situs/izin/NEVER) dan would-block. Plus pagar
 * sumber: skor hanya boleh masuk [BlockPolicy.decide] lewat satu fungsi (v0.36.429) dan tidak boleh mengalokasi lewat `split`/regex. Nilai skor korpus kalibrasi
 * dikunci apa adanya (BUKAN karena sudah ideal: yang lolos di tes Dumul belum >= 70 oleh sinyal patch 1, itu data buat ambang patch 2).
 */
class AdScoreTest {
    private fun p(url: String, method: String = "GET") = AdScore.of(url, method)
    private fun s(url: String, method: String = "GET") = AdScore.scoreOf(p(url, method))
    private fun r(url: String, method: String = "GET") = AdScore.reasonsOf(p(url, method))
    private fun has(url: String, bit: Int, method: String = "GET") = r(url, method) and bit != 0

    // ---------- konstanta ----------

    @Test fun ambangDanBitDikunci() {
        assertEquals(-1, AdScore.UNRATED)
        assertEquals(40, AdScore.WATCH)
        assertEquals(70, AdScore.BLOCK)
        assertEquals(40, AdBlock.SHADOW_WATCH)
        assertEquals(70, AdBlock.SHADOW_BLOCK)
        assertEquals(listOf(1, 2, 4, 8, 16, 32, 64, 128, 256, 512, 1024), listOf(AdScore.LABEL_TRACK, AdScore.HOST_TOKEN, AdScore.PATH_STRONG, AdScore.PATH_TOKEN, AdScore.QUERY_TOKEN, AdScore.POST, AdScore.MEDIA_EXT, AdScore.THIRD_PARTY, AdScore.SAME_SITE, AdScore.ALLOWED, AdScore.NEVER))
    }

    @Test fun emberBatas39_40_69_70() {
        assertEquals(0, AdScore.bucket(39))
        assertEquals(1, AdScore.bucket(40))
        assertEquals(1, AdScore.bucket(69))
        assertEquals(2, AdScore.bucket(70))
        assertEquals(-1, AdScore.bucket(-1))
        assertEquals(-1, AdScore.scoreOf(-1))
        assertEquals(0, AdScore.reasonsOf(-1))
    }

    // ---------- gerbang ----------

    @Test fun bukanHttpAtauAuthorityKosongTidakDinilai() {
        for (u in listOf("ftp://ads.example.com/a", "data:text/html,x", "about:blank", "blob:https://a.com/x", "https://", "https:///x", "http://?x=1", "", "javascript:void(0)")) {
            assertEquals(u, AdScore.UNRATED, p(u))
        }
    }

    @Test fun skemaDanHostTidakPeduliHurufBesar() {
        assertEquals(50, s("HTTPS://ADS.EXAMPLE.COM/x.js"))
        assertEquals(35, s("https://cdn.example.com/COLLECT"))
    }

    // ---------- host ----------

    @Test fun labelPertamaSubdomainBobotPenuh() {
        assertEquals(50, s("https://ads.example.com/x.js"))
        assertTrue(has("https://ads.example.com/x.js", AdScore.LABEL_TRACK))
        assertFalse(has("https://ads.example.com/x.js", AdScore.HOST_TOKEN))
        assertEquals(50, s("https://track.example.com/x.js"))
        assertEquals(50, s("https://pixel.example.com/x.js"))
        assertEquals(50, s("https://telemetry.example.com/x.js"))
    }

    @Test fun adsDiDepanLebihBerbobotDaripadaAdsDiTengahDanDomain() {
        assertEquals(50, s("https://ads.x.com/x.js"))
        assertEquals(15, s("https://x.ads.com/x.js")) // label domain
        assertEquals(15, s("https://ads.com/x.js"))
        assertEquals(30, s("https://edge.ads.twitch.tv/x.js")) // label tengah
        assertTrue(has("https://edge.ads.twitch.tv/x.js", AdScore.HOST_TOKEN))
        assertFalse(has("https://edge.ads.twitch.tv/x.js", AdScore.LABEL_TRACK))
        assertTrue(s("https://ads.x.com/x.js") > s("https://x.ads.com/x.js"))
    }

    @Test fun tokenHostHarusUtuhBukanSubstring() {
        for (h in listOf("badminton", "address", "trackerx", "adobe", "pixelart", "download", "advance", "metricsx")) {
            assertEquals(h, 0, s("https://$h.example.com/x.js"))
        }
        assertEquals(0, s("https://example.ads/x.js")) // TLD tidak dinilai
    }

    @Test fun userinfoDanPortTidakMengganggu() {
        assertEquals(50, s("https://user:pw@ads.example.com:8443/x.js"))
        assertEquals(50, s("https://ads.example.com:8443"))
        assertEquals(50, s("https://ads.example.com?x=1"))
        assertEquals(0, s("http://192.168.1.1/a.js"))
    }

    // ---------- path / query ----------

    @Test fun tokenPathUtuh() {
        assertEquals(35, s("https://cdn.example.com/collect"))
        assertTrue(has("https://cdn.example.com/collect", AdScore.PATH_STRONG))
        assertEquals(40, s("https://cdn.example.com/ads/banner.js")) // dua token lemah 20 + 20
        assertTrue(has("https://cdn.example.com/ads/banner.js", AdScore.PATH_TOKEN))
        assertEquals(20, s("https://cdn.example.com/ad_slot.js"))
        assertEquals(40, s("https://cdn.example.com/ad-banner_x.js"))
        for (path in listOf("/collective", "/download", "/address", "/badminton", "/trackerx", "/pagead2", "/adobe/x.js", "/login", "/auth/callback", "/payment/confirm", "/maps/api")) {
            assertEquals(path, 0, s("https://cdn.example.com$path"))
        }
    }

    @Test fun tokenPathKuatDibatasiCap60() {
        assertEquals(60, s("https://cdn.example.com/a/collect/b/beacon"))
    }

    @Test fun tokenQueryHanyaKuatDanBerbobotKecil() {
        assertEquals(0, s("https://cdn.example.com/a.js?q=ad"))
        assertEquals(10, s("https://cdn.example.com/a.js?tracking=1"))
        assertTrue(has("https://cdn.example.com/a.js?tracking=1", AdScore.QUERY_TOKEN))
        assertEquals(20, s("https://cdn.example.com/a.js?collect=1&beacon=2&pixel=3")) // cap 20
        assertEquals(0, s("https://cdn.example.com/a.js#collect")) // fragment bukan query
        assertEquals(0, s("https://cdn.example.com/f.png?X-Amz-Signature=3a9f0c11d2&X-Amz-Credential=AKIAXXXX%2F2026%2Fus"))
    }

    @Test fun pathDanQueryTerpisahDanTerjumlah() {
        // host 50 + path kuat 35 = 85; query tidak menggeser path
        assertEquals(85, s("https://ads.example.com/collect?x=1"))
        assertEquals(100, s("https://ads.example.com/collect/beacon/pagead?collect=1&beacon=1")) // 50 + 60 + 20 = 130 -> 100
    }

    @Test fun batasScanPathDanQuery() {
        val jauh = "https://cdn.example.com/" + "a/".repeat(600) + "collect"
        assertEquals(0, s(jauh))
        val queryJauh = "https://cdn.example.com/a.js?" + "x".repeat(600) + "&collect=1"
        assertEquals(0, s(queryJauh))
        assertEquals(10, s("https://cdn.example.com/a.js?" + "x".repeat(100) + "&collect=1"))
    }

    // ---------- POST dan media ----------

    @Test fun postHanyaMenguatkanSinyalLain() {
        assertEquals(35, s("https://cdn.example.com/collect"))
        assertEquals(45, s("https://cdn.example.com/collect", "POST"))
        assertTrue(has("https://cdn.example.com/collect", AdScore.POST, "post"))
        assertFalse(has("https://cdn.example.com/collect", AdScore.POST))
        assertEquals(0, s("https://cdn.example.com/x.js", "POST"))
        assertFalse(has("https://cdn.example.com/x.js", AdScore.POST, "POST"))
    }

    @Test fun ekstensiMediaMenurunkanBukanMenaikkan() {
        assertEquals(20, s("https://ads.example.com/seg1.ts"))
        assertEquals(20, s("https://ads.example.com/seg1.ts?x=1"))
        assertEquals(20, s("https://ads.example.com/v/clip.mp4"))
        assertTrue(has("https://ads.example.com/seg1.ts", AdScore.MEDIA_EXT))
        val polos = p("https://cdn.example.com/x.mp4")
        assertEquals(0, AdScore.scoreOf(polos))
        assertTrue(AdScore.reasonsOf(polos) and AdScore.MEDIA_EXT != 0)
        assertTrue(polos >= 0)
        assertFalse(has("https://ads.example.com/x.js", AdScore.MEDIA_EXT))
    }

    @Test fun segmenMediaDenganSinyalSedangTidakWouldBlock() {
        val seg = AdScore.withContext(p("https://ads.example.com/seg/ads/ad.m4s"), true, false, false, false)
        assertFalse(AdScore.wouldBlock(seg))
    }

    // ---------- tahap 2 ----------

    @Test fun wouldBlockButuhPihakKetigaDanTidakDitekan() {
        val tinggi = p("https://ads.example.com/collect") // 85
        assertEquals(85, AdScore.scoreOf(tinggi))
        assertFalse("tanpa konteks tidak would-block", AdScore.wouldBlock(tinggi))
        assertFalse("halaman tidak diketahui", AdScore.wouldBlock(AdScore.withContext(tinggi, false, false, false, false)))
        val ketiga = AdScore.withContext(tinggi, true, false, false, false)
        assertTrue(AdScore.wouldBlock(ketiga))
        assertEquals(85, AdScore.scoreOf(ketiga)) // konteks tidak mengubah skor
        assertTrue(AdScore.reasonsOf(ketiga) and AdScore.THIRD_PARTY != 0)
        val satuSitus = AdScore.withContext(tinggi, true, true, false, false)
        assertFalse(AdScore.wouldBlock(satuSitus))
        assertTrue(AdScore.reasonsOf(satuSitus) and AdScore.SAME_SITE != 0)
        assertFalse(AdScore.reasonsOf(satuSitus) and AdScore.THIRD_PARTY != 0)
        assertFalse(AdScore.wouldBlock(AdScore.withContext(tinggi, true, false, true, false)))
        assertFalse(AdScore.wouldBlock(AdScore.withContext(tinggi, true, false, false, true)))
        assertFalse("di bawah 70", AdScore.wouldBlock(AdScore.withContext(p("https://ads.example.com/x.js"), true, false, false, false)))
        assertEquals(AdScore.UNRATED, AdScore.withContext(AdScore.UNRATED, true, false, false, false))
        assertFalse(AdScore.wouldBlock(AdScore.UNRATED))
    }

    // ---------- teks (hanya panel/Diagnosa) ----------

    @Test fun teksAlasanDanLabelStabil() {
        val tinggi = p("https://ads.example.com/collect")
        assertEquals("label-pelacak+token-path-kuat", AdScore.reasonText(tinggi))
        assertEquals("skor 85 [label-pelacak+token-path-kuat]", AdScore.label(tinggi))
        assertEquals("skor 0", AdScore.label(p("https://cdn.example.com/x.js")))
        assertEquals("", AdScore.label(AdScore.UNRATED))
        val penuh = AdScore.withContext(tinggi, true, false, false, false)
        assertEquals("label-pelacak+token-path-kuat+pihak-ketiga", AdScore.reasonText(penuh))
    }

    @Test fun hostDariUrlUntukServiceWorker() {
        assertEquals("ads.example.com", AdScore.hostOf("https://User:pw@WWW.Ads.Example.com.:8080/x"))
        assertEquals("", AdScore.hostOf("ftp://x.com/a"))
    }

    // ---------- korpus ----------

    /** Yang lolos di tes Dumul 2026-12-18: nilai dikunci apa adanya; belum >= 70 oleh sinyal patch 1 (itu data ambang patch 2). */
    @Test fun korpusKalibrasiTesDumul() {
        assertEquals(0, s("https://prebid.a-mo.net/x.js"))
        assertEquals(50, s("https://ads.ebay.com/x.js"))
        assertEquals(30, s("https://edge.ads.twitch.tv/x.js"))
        assertEquals(0, s("https://cdn.mxpnl.com/libs/mixpanel-2-latest.min.js"))
        assertEquals(0, s("https://cdn.logrocket.io/LogRocket.min.js"))
        assertEquals(50, s("https://ads.roku.com/x.js"))
    }

    @Test fun korpusAntiSalahSemuaNol() {
        for (u in listOf(
            "https://cdn.example.com/static/app.js", "https://api.example.com/v1/users", "https://fonts.gstatic.com/s/roboto/v30/x.woff2",
            "https://images.example.com/a/b.jpg", "https://accounts.example.com/login", "https://maps.example.com/maps/api/js",
            "https://user.github.io/index.html", "https://user.blogspot.com/2026/12/post.html", "http://192.168.1.1/a.js",
            "https://xn--80ak6aa92e.com/", "https://cdn.example.com/dl/signed?Expires=1700000000&Signature=Zm9vYmFy&Key-Pair-Id=APKA",
        )) assertEquals(u, 0, s(u))
    }

    @Test fun semuaSkorDalam0Sampai100DanTerkemasTakNegatif() {
        for (u in listOf("https://ads.example.com/collect/beacon/pagead?collect=1&beacon=1", "https://cdn.example.com/x.mp4", "https://a.b/")) {
            val v = p(u, "POST")
            assertTrue(u, v >= 0)
            assertTrue(u, AdScore.scoreOf(v) in 0..100)
        }
    }

    // ---------- pagar sumber ----------

    private fun kode(name: String): List<String> {
        val d = checkNotNull(AkarSumber.folderOrNull("adblock"))
        return File(d, name).readLines().filterNot {
            val t = it.trim()
            t.isEmpty() || t.startsWith("*") || t.startsWith("//") || t.startsWith("/*")
        }
    }

    @Test fun adScoreMurniTanpaImporAppDanTanpaAlokasiBerat() {
        val src = kode("AdScore.kt")
        assertTrue("AdScore harus murni, tanpa impor app", src.none { it.startsWith("import app.") })
        for (k in listOf("Regex(", ".split(", "Uri.parse", "NetLog", "Site.", "AdPrefs", "Log.")) assertTrue("AdScore memuat $k", src.none { k in it })
    }

    @Test fun hanyaScoreBlocksYangMembacaSkorDiKeputusanBlokir() {
        assertTrue("BlockedResponses membaca AdScore", kode("BlockedResponses.kt").none { "AdScore" in it })
        val src = kode("BlockPolicy.kt")
        val awal = src.indexOfFirst { "private fun scoreBlocks(" in it }
        assertTrue("scoreBlocks hilang", awal >= 0)
        val akhir = src.drop(awal).indexOfFirst { it == "    }" } + awal
        for ((i, baris) in src.withIndex()) if ("AdScore" in baris) assertTrue("AdScore dibaca di luar scoreBlocks: $baris", i in awal..akhir)
        assertEquals("scoreBlocks dipanggil sekali (plus definisinya)", 2, src.count { "scoreBlocks(" in it })
        assertTrue("hanya sumber daya halaman non-media", src.any { "return sub && !media && env.scoreAktif() && scoreBlocks(url, h, pageHost, method, env)" in it })
    }

    @Test fun requestTapMenghitungVonisDuluBaruSkorBayanganDanMengirimMetode() {
        val tap = File(checkNotNull(AkarSumber.folderOrNull("browser")), "page/RequestTap.kt").readText()
        val vonis = tap.indexOf("AdBlock.shouldBlock(")
        val skor = tap.indexOf("AdBlock.shadowScore(")
        val log = tap.indexOf("NetLog.add(")
        assertTrue("skor bayangan dihitung sesudah vonis final", vonis in 0 until skor)
        assertTrue("skor bayangan dicatat, bukan dipakai memutuskan", skor < log)
        assertEquals("skor bayangan tidak dipakai di tempat lain di RequestTap", 1, Regex("shadowScore\\(").findAll(tap).count())
        assertTrue("metode masuk vonis", tap.contains("host = hostName, method = method)"))
        val sw = File(checkNotNull(AkarSumber.folderOrNull("browser")), "ads/AdServiceWorker.kt").readText()
        // v0.36.531: sub SW mengikuti isForMainFrame, metode tetap masuk vonis
        assertTrue("Service Worker juga mengirim metode", sw.contains("sub = sub, method = m)"))
    }
}
