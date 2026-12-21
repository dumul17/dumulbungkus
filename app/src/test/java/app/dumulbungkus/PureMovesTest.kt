package app.dumulbungkus

import app.dumulbungkus.browser.tools.BackTrail
import app.dumulbungkus.browser.tools.PageHost
import app.dumulbungkus.browser.tools.SaveName
import app.dumulbungkus.browser.shell.UrlSuggest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** v0.36.254: daftar Kembali, nama berkas simpan halaman, dan host `java.net.URI` dikunci, supaya pemindahan dari BrowserActivity tidak mengubah hasilnya. */
class PureMovesTest {
    // ---------- BackTrail ----------
    @Test fun alamatWebBaruMasuk() {
        val out = arrayListOf("https://a.com")
        assertTrue(BackTrail.offer(out, "https://b.com"))
        assertEquals(listOf("https://a.com", "https://b.com"), out)
    }

    @Test fun kembaranLangsungDariYangTerakhirDitolak() {
        val out = arrayListOf("https://a.com")
        assertFalse(BackTrail.offer(out, "https://a.com"))
        assertEquals(listOf("https://a.com"), out)
    }

    @Test fun sama_tapiTidakBerurutan_tetapMasuk() {
        val out = arrayListOf<String>()
        for (u in listOf("https://a.com", "https://b.com", "https://a.com")) BackTrail.offer(out, u)
        assertEquals(listOf("https://a.com", "https://b.com", "https://a.com"), out)
    }

    @Test fun nullDanBukanWebDiabaikan() {
        val out = arrayListOf<String>()
        assertFalse(BackTrail.offer(out, null))
        assertFalse(BackTrail.offer(out, ""))
        assertFalse(BackTrail.offer(out, "about:blank"))
        assertFalse(BackTrail.offer(out, "file:///sdcard/a.html"))
        assertFalse(BackTrail.offer(out, "data:text/html,hai"))
        assertTrue(out.isEmpty())
    }

    @Test fun listaKosongSelaluMenerimaAlamatWeb() {
        val out = arrayListOf<String>()
        assertTrue(BackTrail.offer(out, "http://a.com"))
        assertEquals(1, out.size)
    }

    // ---------- SaveName ----------
    @Test fun judulBiasaDipakaiApaAdanya() {
        assertEquals("Resep nasi goreng", SaveName.of("Resep nasi goreng", "situs.id", "halaman"))
    }

    @Test fun judulKosongAtauSpasiSajaPakaiHost() {
        assertEquals("situs.id", SaveName.of(null, "situs.id", "halaman"))
        assertEquals("situs.id", SaveName.of("", "situs.id", "halaman"))
        assertEquals("situs.id", SaveName.of("   ", "situs.id", "halaman"))
    }

    @Test fun karakterTerlarangJadiSatuSpasiLaluDirapikan() {
        assertEquals("a b", SaveName.of("a/\\:*?\"<>|b", "x", "halaman"))
        assertEquals("a b", SaveName.of("a\u0000\u0007b", "x", "halaman"))
        assertEquals("judul", SaveName.of("/judul?", "x", "halaman"))
        assertEquals("a   b", SaveName.of("a //// b", "x", "halaman")) // hanya rentetan terlarang yang dilipat; spasi asli di kiri-kanannya tetap
    }

    @Test fun dipotong80KarakterLaluSpasiUjungDibuang() {
        assertEquals(80, SaveName.of("x".repeat(200), "h", "halaman").length)
        val t = "x".repeat(79) + " " + "y".repeat(50) // potong di 80 meninggalkan spasi di ujung
        assertEquals("x".repeat(79), SaveName.of(t, "h", "halaman"))
    }

    @Test fun hasilKosongJadiHalaman() {
        assertEquals("halaman", SaveName.of("///", "h", "halaman"))
        assertEquals("halaman", SaveName.of(null, "", "halaman"))
        assertEquals(80, SaveName.MAX_LENGTH)
    }

    // ---------- PageHost ----------
    @Test fun hostDariAlamatBiasa() {
        assertEquals("example.com", PageHost.of("https://example.com/a/b?x=1#f"))
        assertEquals("example.com", PageHost.of("http://example.com:8080/x"))
    }

    @Test fun hostMempertahankanHurufDanWww() {
        // beda dengan UrlSuggest.hostOf yang huruf kecil dan membuang "www." — jangan disatukan diam-diam
        assertEquals("WWW.Example.com", PageHost.of("https://WWW.Example.com/x"))
        assertEquals("example.com", UrlSuggest.hostOf("https://WWW.Example.com/x"))
        assertNotEquals(PageHost.of("https://www.example.com"), UrlSuggest.hostOf("https://www.example.com"))
    }

    @Test fun alamatTanpaHostAtauRusakJadiKosong() {
        assertEquals("", PageHost.of(""))
        assertEquals("", PageHost.of("about:blank"))
        assertEquals("", PageHost.of("data:text/html,hai"))
        assertEquals("", PageHost.of("http://a b.com/ruang")) // URISyntaxException ditelan
    }
}
