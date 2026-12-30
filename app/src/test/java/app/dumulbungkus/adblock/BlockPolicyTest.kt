package app.dumulbungkus.adblock

import app.dumulbungkus.AkarSumber
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.36.298: karakterisasi keputusan blokir ([BlockPolicy.decide], dipindah apa adanya dari AdBlock.shouldBlock). Env palsu
 * menggantikan Uri/prefs/aturan; yang dikunci: urutan dan hubung-singkat cek, pengecualian satu situs dan izin per situs,
 * pola path pihak ketiga vs berkas iklan milik situs sendiri, mode ketat IMA, pelacak per host campuran, heuristik label
 * subdomain (hanya sumber daya, bukan media, bukan NEVER), daftar host dengan penelusuran induk domain, dan daftar unduhan
 * yang tidak boleh memblokir media.
 */
class BlockPolicyTest {
    private class Env(
        val allowed: Set<String> = emptySet(),
        val never: Set<String> = emptySet(),
        val rulePath: String? = null,
        val rules: Set<String> = emptySet(),
        val bundled: Set<String> = emptySet(),
        val extra: Set<String> = emptySet(),
        val skor: Boolean = true,
        val tangan: Boolean = true,
    ) : BlockPolicy.Env {
        val calls = ArrayList<String>()
        override fun hostOf(url: String): String {
            calls.add("host")
            if ("://" !in url) return ""
            return url.substringAfter("://").substringBefore('/').substringBefore('?').substringBefore('#').substringBefore(':').lowercase().removePrefix("www.")
        }
        override fun isAllowed(host: String): Boolean { calls.add("allowed"); return host in allowed }
        override fun isNever(host: String): Boolean = host in never
        override fun rulesPathHit(text: String, end: Int): Boolean = rulePath != null && text.substring(0, end).contains(rulePath)
        override fun ruleHosts(): Set<String> = rules
        override fun bundledHosts(): Set<String> = bundled
        override fun extraHosts(): Set<String> { calls.add("extra"); return extra }
        override fun scoreAktif(): Boolean = skor
        override fun aturanTanganAktif(): Boolean = tangan
    }

    private fun block(
        url: String,
        page: String = "news.example.com",
        media: Boolean = false,
        sub: Boolean = false,
        host: String? = null,
        enabled: Boolean = true,
        strict: Boolean = false,
        env: Env = Env(),
        method: String = "GET",
        rum: Boolean = false,
    ) = BlockPolicy.decide(url, page, media, sub, host, enabled, strict, env, method, rum)

    // ---------- saklar dan hubung-singkat ----------

    @Test fun matiTidakMemblokirDanTidakMembacaEnv() {
        val e = Env(bundled = setOf("ads.example.net"))
        assertFalse(block("https://ads.example.net/x.js", enabled = false, env = e))
        assertEquals(emptyList<String>(), e.calls)
    }

    @Test fun hostDariPemanggilDipakaiTanpaMembacaUlang() {
        val e = Env(bundled = setOf("ads.example.net"))
        assertTrue(block("https://ads.example.net/x.js", host = "ads.example.net", env = e))
        assertFalse("host" in e.calls)
    }

    // ---------- daftar host ----------

    @Test fun hostDaftarPihakKetigaDiblokir() {
        assertTrue(block("https://ads.example.net/x.js", env = Env(bundled = setOf("ads.example.net"))))
        assertTrue(block("https://ads.example.net/x.js", env = Env(rules = setOf("ads.example.net"))))
    }

    @Test fun modeTesDaftarHostMengosongkanBawaanDanUnduhanSaja() {
        // v0.36.541: saklar mati = daftar utuh (identitas sama), nyala = kosong; aturan pengguna tidak lewat gerbang ini
        val daftar = setOf("ads.example.net")
        assertTrue(BlockPolicy.listOrEmpty(false, daftar) === daftar)
        assertEquals(emptySet<String>(), BlockPolicy.listOrEmpty(true, daftar))
        assertFalse(AdPrefs.DEFAULT_LIST_TEST)
        // env mode tes: host daftar lolos, host aturan pengguna tetap diblokir, adaptif label tetap jalan
        val tes = Env(
            rules = setOf("aturan.example.net"),
            bundled = BlockPolicy.listOrEmpty(true, daftar),
            extra = BlockPolicy.listOrEmpty(true, setOf("unduhan.example.net")),
        )
        assertFalse(block("https://ads.example.net/x.js", env = tes))
        assertFalse(block("https://unduhan.example.net/x.js", env = tes))
        assertTrue(block("https://aturan.example.net/x.js", env = tes))
        assertTrue(block("https://ads.jaringan.test/x.js", sub = true, env = tes))
    }

    @Test fun subdomainDariHostDaftarIkutDiblokir() {
        assertTrue(block("https://a.b.tracker.net/p", env = Env(bundled = setOf("tracker.net"))))
    }

    @Test fun tingkatTeratasTidakPernahDicocokkan() {
        val e = Env(bundled = setOf("net"))
        assertFalse(block("https://ads.net/x", env = e))
        assertFalse(block("https://a.b.net/x", env = e))
    }

    @Test fun situsSendiriDanSitusDiizinkanTidakDiblokir() {
        val e = Env(bundled = setOf("cdn.example.com"))
        assertFalse(block("https://cdn.example.com/a.js", page = "news.example.com", env = e))
        assertFalse(block("https://cdn.example.com/a.js", page = "other.example.org", env = Env(bundled = setOf("cdn.example.com"), allowed = setOf("other.example.org"))))
    }

    @Test fun limaHostAdtech505AdaDiBawaanDiblokirPihakKetigaDanSatuSitusLolos() {
        val berkas = File(AkarSumber.akar().parentFile.parentFile.parentFile, "res/raw/adhosts.txt")
        val bawaan = BundledHosts.parse(berkas.readLines().asSequence())
        for (h in listOf("amxrtb.com", "genieesspv.jp", "jixie.io", "pbstck.com", "pxltag.com")) {
            assertTrue("$h belum masuk adhosts.txt", h in bawaan)
            assertFalse("$h tidak boleh masuk NEVER", ListParser.isNever(h))
            assertTrue("$h pihak ketiga harus diblokir", block("https://$h/x.js", env = Env(bundled = bawaan)))
            assertTrue("subdomain $h pihak ketiga harus diblokir", block("https://cdn.$h/x.js", env = Env(bundled = bawaan)))
            assertFalse("$h satu situs harus lolos", block("https://$h/x.js", page = h, env = Env(bundled = bawaan)))
            assertFalse("subdomain $h satu situs harus lolos", block("https://cdn.$h/x.js", page = "www.$h", env = Env(bundled = bawaan)))
        }
    }

    @Test fun halamanKosongTetapMemblokirHostDaftar() {
        assertTrue(block("https://ads.example.net/x", page = "", env = Env(bundled = setOf("ads.example.net"))))
    }

    @Test fun hostKosongTidakDiblokirDaftar() {
        assertFalse(block("about:blank", env = Env(bundled = setOf("ads.example.net"))))
    }

    @Test fun daftarUnduhanTidakBolehMemblokirMedia() {
        val e = Env(extra = setOf("bigads.net"))
        assertTrue(block("https://bigads.net/v.js", media = false, env = e))
        val m = Env(extra = setOf("bigads.net"))
        assertFalse(block("https://bigads.net/v.mp4", media = true, env = m))
        assertFalse("extra" in m.calls) // daftar unduhan tidak dibaca sama sekali untuk media
    }

    @Test fun daftarBawaanDanAturanTetapMemblokirMedia() {
        assertTrue(block("https://ads.example.net/v.mp4", media = true, env = Env(bundled = setOf("ads.example.net"))))
        assertTrue(block("https://ads.example.net/v.mp4", media = true, env = Env(rules = setOf("ads.example.net"))))
    }

    // ---------- pola path ----------

    @Test fun potonganPathJaringanIklanHanyaPihakKetiga() {
        val u = "https://other.example.org/bn/alternative/x.js"
        assertTrue(block(u))
        assertFalse(block(u, page = "other.example.org")) // satu situs
        assertFalse(block(u, env = Env(allowed = setOf("news.example.com")))) // situs diizinkan
        assertTrue(block(u, page = "")) // halaman kosong: tetap diblokir
    }

    @Test fun ujungPathPelacakHarusDiAkhirPath() {
        assertTrue(block("https://t.example.org/matomo.php?x=1"))
        assertTrue(block("https://t.example.org/analytics/tr"))
        assertFalse(block("https://t.example.org/analytics/trends"))
    }

    @Test fun aturanPathDariRepoDanPenggunaIkutPihakKetiga() {
        val e = Env(rulePath = "/custom-ad/")
        assertTrue(block("https://t.example.org/custom-ad/a.js", env = e))
        assertFalse(block("https://t.example.org/custom-ad/a.js", page = "t.example.org", env = Env(rulePath = "/custom-ad/")))
    }

    @Test fun berkasIklanMilikSitusSendiriHanyaUntukSumberDayaHalaman() {
        assertTrue(block("https://news.example.com/pagead.js", sub = true))
        assertFalse("mode tes tanpa aturan tangan", block("https://news.example.com/pagead.js", sub = true, env = Env(tangan = false)))
        assertFalse(block("https://news.example.com/pagead.js", sub = false)) // navigasi/popup tidak ditahan
        assertFalse(block("https://news.example.com/pagead.js", sub = true, env = Env(allowed = setOf("news.example.com"))))
        assertTrue(block("https://news.example.com/pagead.js", page = "", sub = true))
        assertTrue(block("https://news.example.com/x_ads_banner.png", sub = true))
        assertTrue(block("https://news.example.com/widget/ads.js?v=2", sub = true))
        assertFalse(block("https://news.example.com/widget/ads.json", sub = true))
    }

    // ---------- mode ketat, host campuran, label subdomain ----------

    @Test fun sdkIklanVideoImaHanyaDiModeKetat() {
        val u = "https://imasdk.googleapis.com/js/sdkloader/ima3.js"
        assertTrue(block(u, strict = true))
        assertTrue(block("https://x.imasdk.googleapis.com/a.js", strict = true))
        assertFalse(block(u, strict = false))
        assertFalse(block(u, page = "imasdk.googleapis.com", strict = true))
    }

    @Test fun pelacakPerPathDiHostCampuran() {
        assertTrue(block("https://connect.facebook.net/en_US/fbevents.js"))
        assertFalse(block("https://connect.facebook.net/en_US/sdk.js"))
        assertTrue(block("https://www.facebook.com/tr/?id=1"))
        assertTrue(block("https://www.facebook.com/tr?id=1"))
        assertFalse(block("https://www.facebook.com/trending"))
        assertFalse(block("https://www.facebook.com/tr/?id=1", page = "facebook.com"))
        assertTrue(block("https://s.pinimg.com/ct/core.js"))
        assertTrue(block("https://www.redditstatic.com/ads/pixel.js"))
    }

    @Test fun labelSubdomainPelacakHanyaSumberDayaBukanMediaBukanNever() {
        val u = "https://ads.trackerexample.com/p.gif"
        assertTrue(block(u, sub = true))
        assertFalse(block(u, sub = false)) // tautan yang diketuk
        assertFalse(block(u, sub = true, media = true))
        assertFalse(block(u, sub = true, env = Env(never = setOf("ads.trackerexample.com"))))
        assertFalse(block("https://ads.com/x", sub = true)) // bukan subdomain
        assertFalse(block("https://ad.example.org/x", sub = true)) // label terlalu pendek
        assertFalse(block("https://adserverx.example.org/x", sub = true)) // bukan label baku
        assertTrue(block("https://adserver.example.org/x", sub = true))
        assertTrue(block("https://telemetry.example.org/x", sub = true))
        assertFalse(block(u, page = "trackerexample.com", sub = true)) // satu situs
    }

    // ---------- vonis skor (v0.36.429, adblock adaptif patch 3) ----------
    // Label metrics/px bukan label pelacak baku ([BlockPolicy.TRACK_LABELS]) dan host-nya tidak masuk daftar mana pun, jadi satu-satunya
    // yang bisa memblokirnya hanya skor [AdScore]: host label pertama 50, path kuat +35, path biasa +20, query +10, POST +10.

    @Test fun skorDiAtasAtauTepatDiAmbangDiblokirUntukSumberDayaPihakKetiga() {
        assertTrue(block("https://metrics.example.org/collect", sub = true)) // 50 + 35 = 85
        assertFalse("mode standar skor cuma indikator", block("https://metrics.example.org/collect", sub = true, env = Env(skor = false)))
        assertTrue(block("https://px.example.org/event", sub = true)) // 50 + 20 = 70, tepat di ambang
    }

    @Test fun skorDiBawahAmbangTidakDiblokir() {
        assertFalse(block("https://metrics.example.org/x.js", sub = true)) // 50
        assertFalse(block("https://px.example.org/x?track=1", sub = true)) // 50 + 10 = 60
        assertFalse(block("https://cdn.example.org/ad/ads/sponsor.js", sub = true)) // path saja 20+20+20 = 60 (bukan banner.js: itu ekor TRACK_TAILS)
    }

    @Test fun postMenguatkanSkorSampaiAmbang() {
        val u = "https://px.example.org/x?track=1" // GET 60, POST 70
        assertFalse(block(u, sub = true))
        assertTrue(block(u, sub = true, method = "POST"))
        assertFalse("POST tidak berdiri sendiri", block("https://cdn.example.org/x.js", sub = true, method = "POST"))
    }

    @Test fun navigasiDanTemuanPengintaiTidakKenaVonisSkor() {
        val u = "https://metrics.example.org/collect"
        assertFalse(block(u, sub = false)) // tautan yang diketuk / popup
        assertFalse(block(u, sub = true, media = true)) // dikenali pengintai sebagai media
    }

    @Test fun segmenMediaBerekstensiDilewatiMeskiSkorTinggi() {
        // host 50 + path kuat (cap 60) = 110, ekstensi .ts menurunkan 30 jadi 80 (>= 70), tapi alasan media membuatnya dilewati
        assertFalse(block("https://metrics.example.org/collect/beacon/seg.ts", sub = true))
        assertTrue(block("https://metrics.example.org/collect/beacon/seg.js", sub = true))
    }

    @Test fun satuSitusIzinNeverDanHalamanTidakDikenalMenekanVonisSkor() {
        val u = "https://metrics.example.org/collect"
        assertTrue(block(u, sub = true))
        assertFalse("satu situs", block(u, page = "example.org", sub = true))
        assertFalse("situs diizinkan", block(u, sub = true, env = Env(allowed = setOf("news.example.com"))))
        assertFalse("NEVER", block(u, sub = true, env = Env(never = setOf("metrics.example.org"))))
        assertFalse("halaman tidak diketahui tidak pernah memblokir, seperti cermin JS", block(u, page = "", sub = true))
    }

    @Test fun daftarHostTetapMenangDanSkorRendahTidakMembacaIzin() {
        assertTrue(block("https://metrics.example.org/x.js", sub = true, env = Env(bundled = setOf("metrics.example.org")))) // skor 50 tapi terdaftar
        val e = Env()
        assertFalse(block("https://cdn.example.org/app.js", sub = true, env = e))
        assertFalse("skor rendah tidak membaca izin situs", "allowed" in e.calls)
    }

    @Test fun matiTetapTidakMemblokirWalauSkorTinggi() {
        assertFalse(block("https://metrics.example.org/collect", sub = true, enabled = false))
    }

    // ---------- saklar RUM/analitik/replay (v0.36.430, adblock adaptif patch 6) ----------

    @Test fun rumMatiTidakMemblokirDomainTelemetri() {
        assertFalse(block("https://o1.ingest.sentry.io/api/1/envelope/", sub = true))
        assertFalse(block("https://static.hotjar.com/c/hotjar-1.js", sub = true))
    }

    @Test fun rumNyalaMemblokirDomainDanSubdomainPihakKetiga() {
        assertTrue(block("https://o1.ingest.sentry.io/api/1/envelope/", sub = true, rum = true))
        assertTrue(block("https://static.hotjar.com/c/hotjar-1.js", sub = true, rum = true))
        assertTrue(block("https://cdn.mxpnl.com/libs/mixpanel-2-latest.min.js", sub = true, rum = true))
        assertTrue(block("https://bam.nr-data.net/events/1/abc", sub = true, rum = true))
        assertTrue(block("https://x.clarity.ms/collect", sub = true, rum = true))
        assertFalse("akhiran nama bukan subdomain", block("https://notsentry.io/x", sub = true, rum = true))
        assertFalse("domain lain yang memuat nama layanan di depan", block("https://clarity.ms.contoh.net/x.js", sub = true, rum = true))
        assertFalse("host biasa tidak tersentuh", block("https://cdn.example.org/app.js", sub = true, rum = true))
    }

    @Test fun rumHanyaSumberDayaHalamanBukanNavigasiAtauMedia() {
        val u = "https://o1.ingest.sentry.io/api/1/envelope/"
        assertFalse("tautan yang diketuk / popup", block(u, sub = false, rum = true))
        assertFalse("dikenali pengintai sebagai media", block(u, sub = true, media = true, rum = true))
    }

    @Test fun rumDitekanSatuSitusIzinNeverHalamanKosongDanAdblockMati() {
        val u = "https://o1.ingest.sentry.io/api/1/envelope/"
        assertTrue(block(u, sub = true, rum = true))
        assertFalse("situs layanan itu sendiri", block(u, page = "sentry.io", sub = true, rum = true))
        assertFalse("situs diizinkan", block(u, sub = true, rum = true, env = Env(allowed = setOf("news.example.com"))))
        assertFalse("NEVER", block(u, sub = true, rum = true, env = Env(never = setOf("o1.ingest.sentry.io"))))
        assertFalse("halaman tidak diketahui tidak memblokir, seperti cermin JS", block(u, page = "", sub = true, rum = true))
        assertFalse("adblock mati", block(u, sub = true, rum = true, enabled = false))
    }

    @Test fun daftarRumBersihBukanNeverDanTidakBacaEnvKalauMati() {
        assertTrue(BlockPolicy.RUM_HOSTS.size >= 40)
        for (h in BlockPolicy.RUM_HOSTS) {
            assertEquals(h, h.lowercase())
            assertTrue("$h harus domain penuh", h.contains('.') && !h.startsWith(".") && !h.endsWith("."))
            assertFalse("$h masuk NEVER", ListParser.isNever(h))
        }
        val e = Env()
        assertFalse(block("https://o1.ingest.sentry.io/x", sub = true, rum = false, env = e))
        assertFalse("saklar mati tidak membaca izin", "allowed" in e.calls)
    }

    @Test fun urutanBacaanEnvTidakBerubah() {
        val e = Env(bundled = setOf("ads.example.net"))
        assertTrue(block("https://ads.example.net/x.js", env = e))
        assertEquals(listOf("host", "extra", "allowed"), e.calls)
    }

    @Test
    fun pasanganQueryDanGaCollectHanyaPihakKetiga() {
        assertTrue(block("https://x.example.net/d?zoneid=3&bannerid=9", sub = true))
        assertFalse(block("https://x.example.net/d?zoneid=3", sub = true))
        assertTrue(block("https://www.google.com/g/collect?v=2", sub = true))
        assertFalse(block("https://www.google.com/search?q=a", sub = true))
    }
}
