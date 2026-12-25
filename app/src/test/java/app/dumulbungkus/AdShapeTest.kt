package app.dumulbungkus

import app.dumulbungkus.browser.tools.AdShape
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.36.445: bentuk redirector `/4/<hex32>` ([AdShape.redirector]) dari bukti lapangan (vertueuse.org dan araplhn.org), pagar konteks
 * ([AdShape.held]), dan urutan sumber di PopupWindows. Urutan sumber NavGuard dikunci NavGuardTest.
 */
class AdShapeTest {
    private val hex = "c9b81f57a7bb6c1f3993fb62a0846c95"
    private fun r(u: String) = AdShape.redirector(u)

    // ---------- tata bahasa ----------

    @Test fun duaAlamatBuktiPersisCocok() {
        assertTrue(r("https://vertueuse.org/4/c9b81f57a7bb6c1f3993fb62a0846c95"))
        assertTrue(r("https://araplhn.org/4/f309df489211ccc95dea14377d2e69ae?refer=https%3A%2F%2Fsuryatunnel.biz.id%2F&kw=%5B%22download%22%5D"))
    }

    @Test fun queryFragmenHttpDanHurufBesar() {
        assertTrue(r("https://h.example/4/$hex?x=1"))
        assertTrue(r("https://h.example/4/$hex#frag"))
        assertTrue(r("https://h.example/4/$hex?x=1#frag"))
        assertTrue(r("http://h.example/4/$hex"))
        assertTrue(r("HTTPS://h.example/4/$hex"))
        assertTrue(r("https://h.example/4/${hex.uppercase()}"))
        assertTrue(r("https://h.example/4/C9b81F57a7bb6c1f3993fb62a0846C95"))
        assertTrue(r("https://h.example:8443/4/$hex"))
    }

    @Test fun panjangHexSalahDitolak() {
        assertFalse(r("https://h.example/4/${hex.dropLast(1)}")) // 31
        assertFalse(r("https://h.example/4/${hex}a")) // 33
        assertFalse(r("https://h.example/4/${hex.take(16)}"))
        assertFalse(r("https://h.example/4/$hex$hex"))
        assertFalse(r("https://h.example/4/"))
    }

    @Test fun bukanHexDitolak() {
        assertFalse(r("https://h.example/4/${hex.dropLast(1)}g"))
        assertFalse(r("https://h.example/4/${hex.dropLast(1)}z"))
        assertFalse(r("https://h.example/4/${"x".repeat(32)}"))
        assertFalse(r("https://h.example/4/${hex.dropLast(1)}-"))
    }

    @Test fun segmenLainDitolak() {
        assertFalse(r("https://h.example/44/$hex"))
        assertFalse(r("https://h.example/v4/$hex"))
        assertFalse(r("https://h.example/5/$hex"))
        assertFalse(r("https://h.example/blog/4/$hex"))
        assertFalse(r("https://h.example/4/$hex/ekstra"))
        assertFalse(r("https://h.example/4/$hex/")) // slash ekor: tidak ada di bukti, keputusan rasa
        assertFalse(r("https://h.example//4/$hex"))
        assertFalse(r("https://h.example/4//$hex"))
        assertFalse(r("https://h.example/$hex"))
        assertFalse(r("https://h.example/?p=/4/$hex"))
    }

    @Test fun persenEncodedDitolak() {
        assertFalse(r("https://h.example/%34/$hex"))
        assertFalse(r("https://h.example/4/%63${hex.drop(1)}"))
        assertFalse(r("https://h.example/4%2F$hex"))
    }

    @Test fun skemaDanHostTidakSah() {
        assertFalse(r("ftp://h.example/4/$hex"))
        assertFalse(r("intent://h.example/4/$hex"))
        assertFalse(r("javascript:/4/$hex"))
        assertFalse(r("//h.example/4/$hex"))
        assertFalse(r("h.example/4/$hex"))
        assertFalse(r("https:///4/$hex"))
        assertFalse(r("https://:80/4/$hex"))
        assertFalse(r("https://.x/4/$hex"))
        assertFalse(r("https://@x/4/$hex"))
        assertFalse(r(""))
    }

    @Test fun alamatSangatPanjangDitolak() {
        assertFalse(r("https://h.example/4/$hex?x=" + "a".repeat(5000)))
    }

    // ---------- pagar konteks ----------

    private fun held(
        url: String,
        pageHost: String,
        enabled: Boolean = true,
        same: (String, String) -> Boolean = { a, b -> a == b },
        allowed: Set<String> = emptySet(),
        never: Set<String> = emptySet(),
        trusted: Set<String> = emptySet(),
    ) = AdShape.held(
        url, pageHost, enabled,
        hostOf = { it.substringAfter("://").takeWhile { c -> c != '/' && c != '?' && c != '#' }.substringBefore(':') },
        sameSite = same,
        isAllowed = { it in allowed },
        isNever = { it in never },
        trustedNav = { it in trusted },
    )

    @Test fun bentukBedaSitusDitahan() {
        assertTrue(held("https://vertueuse.org/4/$hex", "sfile.co"))
        assertTrue(held("https://araplhn.org/4/$hex?refer=x", "suryatunnel.biz.id"))
    }

    @Test fun bukanBentukLolos() {
        assertFalse(held("https://vertueuse.org/4/${hex.dropLast(1)}", "sfile.co"))
        assertFalse(held("https://vertueuse.org/blog/4/$hex", "sfile.co"))
    }

    @Test fun satuSitusDenganAsalLolos() {
        assertFalse(held("https://sfile.co/4/$hex", "sfile.co"))
        assertFalse(held("https://cdn.sfile.co/4/$hex", "sfile.co", same = { a, b -> a.endsWith(b) || b.endsWith(a) }))
    }

    @Test fun asalAtauTujuanDiizinkanLolos() {
        assertFalse(held("https://vertueuse.org/4/$hex", "sfile.co", allowed = setOf("sfile.co")))
        assertFalse(held("https://vertueuse.org/4/$hex", "sfile.co", allowed = setOf("vertueuse.org")))
    }

    @Test fun tujuanNeverDanLoginLolos() {
        assertFalse(held("https://google.com/4/$hex", "sfile.co", never = setOf("google.com")))
        assertFalse(held("https://id.example/4/$hex", "sfile.co", trusted = setOf("id.example")))
        assertFalse(held("https://accounts.google.com/4/$hex", "sfile.co")) // PopupAuth.HOSTS
        assertFalse(held("https://x.paypal.com/4/$hex", "sfile.co"))
    }

    @Test fun saklarMatiDanAsalTakDiketahuiLolos() {
        assertFalse(held("https://vertueuse.org/4/$hex", "sfile.co", enabled = false))
        assertFalse(held("https://vertueuse.org/4/$hex", ""))
    }

    @Test fun bukanBentukTidakMenanyaiBacaanLain() {
        var dipanggil = 0
        val hasil = AdShape.held(
            "https://example.com/halaman", "sfile.co", true,
            hostOf = { dipanggil++; "example.com" },
            sameSite = { _, _ -> dipanggil++; false },
            isAllowed = { dipanggil++; false },
            isNever = { dipanggil++; false },
            trustedNav = { dipanggil++; false },
        )
        assertFalse(hasil)
        assertEquals("jalur murah: bentuk dinilai sebelum bacaan apa pun", 0, dipanggil)
    }

    @Test fun labelDiagnosa() {
        assertEquals("POPUP-POLA", AdShape.POPUP_LABEL)
        assertEquals("TAHAN-POLA", AdShape.NAV_LABEL)
    }

    // ---------- urutan sumber di PopupWindows ----------

    private fun popup(): String = AkarSumber.berkas("browser/shell/PopupWindows.kt").readText()

    @Test fun popupPolaSesudahVonisIklanSebelumBurstDanTidakMemanggilAdmit() {
        val s = popup()
        val ad = s.indexOf("val ad = AdBlock.shouldBlock(u, openerHost)")
        val verdict = s.indexOf("val verdict = PopupVerdict.of(")
        val shape = s.indexOf("val shapeHeld = !ad && ")
        val burst = s.indexOf("val burstHeld = ")
        val scripted = s.indexOf("val scripted = ")
        assertTrue("sumber tidak ketemu", ad >= 0 && verdict >= 0 && shape >= 0 && burst >= 0 && scripted >= 0)
        assertTrue("ad dulu", ad < shape)
        assertTrue("shapeHeld sebelum burst", shape < burst)
        assertTrue("burst sebelum scripted", burst < scripted)
        assertTrue("shapeHeld menahan burst.admit (hubung-singkat)", s.substring(burst).startsWith("val burstHeld = !shapeHeld && "))
        // v0.36.614: fallback app-link popup adalah jalur kembar kedua yang sah memanggil burst.admit,
        // dengan penjaga pola yang sama (backShape) sebelum admit; bukan jalur ketiga diam-diam.
        val backShape = s.indexOf("val backShape = ")
        val backBurst = s.indexOf("val burstHeld = back != null")
        val backTab = s.indexOf("page.openTab(back, openerKey, openerIncognito, openerGen)")
        assertTrue("jalur fallback tidak ketemu", backShape >= 0 && backBurst > backShape && backTab > backBurst)
        assertTrue(
            "backShape menahan burst.admit fallback (hubung-singkat)",
            s.substring(backBurst).startsWith("val burstHeld = back != null && !backAd && !backShape && backVerdict == PopupVerdict.TAB &&"),
        )
        assertEquals("burst.admit hanya popup biasa + fallback app-link", 2, Regex("""burst\.admit\(""").findAll(s).count())
    }

    @Test fun popupPolaJalurSpandukSamaDenganScriptDanLabelBaru() {
        val s = popup()
        assertTrue(s.contains("val scripted = verdict == PopupVerdict.SCRIPT || burstHeld || shapeHeld"))
        assertTrue(s.contains("if (shapeHeld) AdShape.POPUP_LABEL else if (burstHeld) PopupBurst.LABEL else verdict.label"))
        // tujuan terbungkus ikut dinilai, saklar popup = adblock nyala
        assertTrue(s.contains("wrapped.any { NavGuard.shapeHeld(it, openerHost, AdBlock.enabled) }"))
        assertTrue(s.contains("NavGuard.shapeHeld(u, openerHost, AdBlock.enabled)"))
    }
}
