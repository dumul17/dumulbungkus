package app.dumulbungkus

import app.dumulbungkus.browser.tools.HostWatch
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

/** v0.36.425 (adblock adaptif, patch 5a): memori host pihak ketiga lintas halaman, hanya mengamati. */
class HostWatchTest {
    @Before @After fun bersih() = HostWatch.clear()

    private fun baris(host: String) = HostWatch.snapshot().single { it.host == host }

    @Test fun jenisKasar() {
        assertEquals(HostWatch.JS, HostWatch.group("js"))
        assertEquals(HostWatch.LAIN, HostWatch.group("lain"))
        assertEquals(HostWatch.LAIN, HostWatch.group("json"))
        assertEquals(HostWatch.DOK, HostWatch.group("dok"))
        for (t in listOf("gambar", "media", "font", "css")) assertEquals(t, HostWatch.ISI, HostWatch.group(t))
    }

    @Test fun hostSatuSitusDenganHalamanDanDataKosongDiabaikan() {
        HostWatch.note("static.contoh.com", "contoh.com", "js", "GET", false, 0)
        HostWatch.note("contoh.com", "m.contoh.com", "js", "GET", false, 0)
        HostWatch.note("", "contoh.com", "js", "GET", false, 0)
        HostWatch.note("go.jaringan.net", "", "js", "GET", false, 0)
        assertTrue(HostWatch.snapshot().isEmpty())
    }

    @Test fun hitunganPerJenisPostBlokirDanSkorMaks() {
        HostWatch.note("go.jaringan.net", "situs-a.com", "lain", "GET", false, 0)
        HostWatch.note("go.jaringan.net", "situs-a.com", "lain", "POST", false, 45)
        HostWatch.note("go.jaringan.net", "situs-a.com", "js", "GET", true, 20)
        HostWatch.note("go.jaringan.net", "situs-a.com", "gambar", "GET", false, -1)
        val r = baris("go.jaringan.net")
        assertEquals(1, r.js)
        assertEquals(2, r.lain)
        assertEquals(0, r.dok)
        assertEquals(1, r.isi)
        assertEquals(1, r.post)
        assertEquals(1, r.blocked)
        assertEquals(45, r.score)
        assertEquals(3, r.active)
        assertEquals(4, r.total)
        assertFalse(r.tapped)
    }

    @Test fun situsBerbedaDihitungSekaliDanDibatasi() {
        HostWatch.note("go.jaringan.net", "situs1.com", "js", "GET", false, 0)
        HostWatch.note("go.jaringan.net", "m.situs1.com", "js", "GET", false, 0) // subdomain situs yang sama
        assertEquals(1, baris("go.jaringan.net").sites)
        for (i in 2..HostWatch.MAX_SITES + 3) HostWatch.note("go.jaringan.net", "situs$i.com", "js", "GET", false, 0)
        val r = baris("go.jaringan.net")
        assertEquals(HostWatch.MAX_SITES, r.sites)
        assertTrue(r.moreSites)
    }

    @Test fun hostPalingLamaTakTerlihatDibuangSegarkanMenahan() {
        for (i in 1..HostWatch.MAX_HOSTS) HostWatch.note("h$i.net", "situs.com", "js", "GET", false, 0)
        HostWatch.note("h1.net", "situs.com", "js", "GET", false, 0) // h1 terlihat lagi: bukan yang tertua lagi
        HostWatch.note("h${HostWatch.MAX_HOSTS + 1}.net", "situs.com", "js", "GET", false, 0)
        val nama = HostWatch.snapshot().map { it.host }.toSet()
        assertEquals(HostWatch.MAX_HOSTS, nama.size)
        assertTrue("h1.net" in nama)
        assertFalse("h2.net" in nama)
        assertTrue("h${HostWatch.MAX_HOSTS + 1}.net" in nama)
    }

    @Test fun ketukanDicatatPerSitusTanpaMembuatEntriHost() {
        HostWatch.noteTap("mitra.com")
        HostWatch.noteTap("")
        assertTrue(HostWatch.snapshot().isEmpty())
        HostWatch.note("cdn.mitra.com", "situs.com", "js", "GET", false, 0)
        HostWatch.note("go.jaringan.net", "situs.com", "js", "GET", false, 0)
        assertTrue(baris("cdn.mitra.com").tapped)
        assertFalse(baris("go.jaringan.net").tapped)
    }

    @Test fun clearMengosongkanEntriDanKetukan() {
        HostWatch.noteTap("mitra.com")
        HostWatch.note("cdn.mitra.com", "situs.com", "js", "GET", false, 0)
        HostWatch.clear()
        assertTrue(HostWatch.snapshot().isEmpty())
        HostWatch.note("cdn.mitra.com", "situs.com", "js", "GET", false, 0)
        assertFalse(baris("cdn.mitra.com").tapped)
    }

    // ---------- pagar sumber: hanya mengamati ----------

    private fun teks(vararg jalur: String): String {
        val akar = checkNotNull(AkarSumber.folderOrNull(jalur[0]))
        return File(akar, jalur.drop(1).joinToString("/")).readText()
    }

    @Test fun tidakAdaVonisYangMembacaMemoriHost() {
        for (f in listOf("BlockPolicy.kt", "BlockedResponses.kt", "NavHold.kt", "AdBlock.kt", "AdScore.kt")) {
            assertFalse("$f membaca HostWatch", teks("adblock", f).contains("HostWatch"))
        }
    }

    @Test fun pencatatDiRequestTapSesudahLogHanyaTabAktif() {
        val tap = teks("browser", "page", "RequestTap.kt")
        assertEquals(1, Regex("HostWatch\\.note\\(").findAll(tap).count())
        assertTrue("dicatat sesudah NetLog.add", tap.indexOf("NetLog.add(") < tap.indexOf("HostWatch.note("))
        assertTrue("hanya main=false, WebView tab aktif, dan entri log (NetLog.off = penyamaran)", tap.contains("if (logged != null && !main && view != null && view === host.web)"))
    }

    // v0.36.445: navigasi yang ditahan karena bentuk pola (shapeHold) juga bukan bukti sah host, jadi tidak dicatat; v0.36.520: bajak tab asal (hijackHold) sama; v0.36.545: rantai tab tujuan (chainHold) sama; v0.36.598: susulan sesudah TAHAN (susulanHold) sama
    @Test fun ketukanDiNavGuardTidakDicatatDiPenyamaran() {
        val nav = teks("browser", "page", "NavGuard.kt")
        assertEquals(1, Regex("HostWatch\\.noteTap\\(").findAll(nav).count())
        assertTrue(nav.contains("if (!hold && !shapeHold && !hijackHold && !chainHold && !susulanHold && request.hasGesture() && !request.isRedirect && !NetLog.off) HostWatch.noteTap("))
    }

    // v0.36.531: SW tidak lagi dicatat ke HostWatch (kliennya global, tidak tahu tab pemiliknya, jadi atribusi ke
    // halaman aktif menyesatkan); pencatatan NetLog hanya jalur record=true dan log aktif, penyamaran record=false
    @Test fun serviceWorkerTidakMencatatKeHostWatch() {
        val sw = teks("browser", "ads", "AdServiceWorker.kt")
        assertEquals(0, Regex("HostWatch\\.note\\(").findAll(sw).count())
        assertTrue(sw.contains("if (record && !NetLog.off)"))
        assertTrue(sw.contains("intercept(request, record = false)"))
    }

    @Test fun hostWatchHanyaBergantungPadaSite() {
        val impor = teks("browser", "tools", "HostWatch.kt").lines().filter { it.startsWith("import ") }
        assertEquals(listOf("import app.dumulbungkus.core.Site"), impor)
    }
}
