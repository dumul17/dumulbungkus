package app.dumulbungkus

import app.dumulbungkus.browser.page.NavGuard
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertEquals
import org.junit.Test

/** v0.36.283: skema yang boleh dimuat dikunci, supaya pemindahan keputusan navigasi dari BrowserActivity tidak mengubah hasilnya. */
class NavGuardTest {
    @Test fun httpDanHttpsBoleh() {
        assertTrue(NavGuard.isWebScheme("http"))
        assertTrue(NavGuard.isWebScheme("https"))
    }

    @Test fun besarKecilHurufTidakBeda() {
        assertTrue(NavGuard.isWebScheme("HTTPS"))
        assertTrue(NavGuard.isWebScheme("Http"))
    }

    @Test fun skemaLainDitolak() {
        for (s in listOf("intent", "market", "javascript", "file", "content", "ftp", "data", "blob", "")) assertFalse(s, NavGuard.isWebScheme(s))
    }

    @Test fun tanpaSkemaDitolak() {
        assertFalse(NavGuard.isWebScheme(null))
    }

    // ---------- v0.36.444 (debounce): urutan keputusan di blok navigasi utama, dikunci dari teks sumber ----------

    private fun badan(): String = AkarSumber.berkas("browser/page/NavGuard.kt").readText()

    @Test fun debounceSesudahBlokDanTahanSebelumBuangPelacak() {
        val s = badan()
        val blok = s.indexOf("AdBlock.shouldBlock(u, host.pageHost)")
        val tahan = s.indexOf("val hold = AdBlock.shouldHoldNav(")
        val panggil = s.indexOf("if (!hold && debounce(view, request, u, onLink)) return true")
        val strip = s.indexOf("val clean = Privacy.strip(u)")
        assertTrue("BLOK tidak ketemu", blok >= 0 && tahan >= 0 && panggil >= 0 && strip >= 0)
        assertTrue("BLOK harus lebih dulu dari debounce", blok < panggil)
        assertTrue("TAHAN harus dihitung sebelum debounce", tahan < panggil)
        assertTrue("debounce harus sebelum buang-pelacak", panggil < strip)
        assertEquals("hold dihitung sekali saja", 1, Regex("val hold = ").findAll(s).count())
    }

    @Test fun debounceMemegangSemuaPagarKonteks() {
        val s = badan()
        val fn = s.substring(s.indexOf("private fun debounce("), s.indexOf("companion object"))
        for (k in listOf(
            "Privacy.stripParams", "AdBlock.enabled", "request.method != \"GET\"", "!request.hasGesture()", "request.isRedirect", "!onLink",
            "AdBlock.isAllowed(host.pageHost)", "AdBlock.isAllowed(mid)", "AdBlock.isShare(u)", "AdBlock.sameSite(destHost, mid)",
            "AdBlock.shouldBlock(dest, host.pageHost)", "\"DEBOUNCE\"", "Privacy.strip(dest)",
        )) assertTrue("pagar hilang: $k", k in fn)
        // BLOK atas tujuan: perantara juga tidak dimuat
        assertTrue(fn.indexOf("AdBlock.shouldBlock(dest, host.pageHost)") < fn.indexOf("view.loadUrl("))
    }
}
