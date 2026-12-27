package app.dumulbungkus.adblock

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.36.297: karakterisasi keputusan tahan-pengalihan dan catatan navigasi, dipindah apa adanya dari AdBlock ke [NavHold]/[NavLog].
 * Env palsu menggantikan Uri/prefs/ekstraktor; yang dikunci: urutan cek, hubung-singkat (bacaan mahal tidak dipanggil kalau sudah
 * pasti), pencocokan akhiran daftar tepercaya, dan format laporan.
 */
class NavHoldTest {
    private class Env(
        val allowed: Set<String> = emptySet(),
        val share: Set<String> = emptySet(),
        val neverList: List<String> = listOf("cloudfront.net"),
    ) : NavHold.Env {
        val calls = ArrayList<String>()
        override fun hostOf(url: String): String { calls.add("host"); return if ("://" in url) url.substringAfter("://").substringBefore('/') else "" }
        override fun sameSite(a: String, b: String): Boolean { calls.add("site"); return site(a) == site(b) }
        private fun site(h: String) = h.split('.').takeLast(2).joinToString(".")
        override fun isAllowed(host: String): Boolean { calls.add("allowed"); return host in allowed }
        override fun isShare(url: String): Boolean { calls.add("share"); return url in share }
        override fun never(host: String): Boolean = neverList.any { host == it || host.endsWith(".$it") }
    }

    private fun hold(
        url: String = "https://iklan.example/landing",
        page: String = "video.situs.test",
        onLink: Boolean = false,
        gesture: Boolean = true,
        redirect: Boolean = false,
        enabled: Boolean = true,
        guard: Boolean = true,
        env: Env = Env(),
        spam: Boolean = false,
    ) = NavHold.decide(url, page, onLink, gesture, redirect, enabled, guard, env, spamSite = spam)

    @Test fun ketukanBukanTautanKeSitusLainDitahan() {
        assertTrue(hold())
    }

    @Test fun saklarMatiTidakMenahan() {
        assertFalse(hold(enabled = false))
        assertFalse(hold(guard = false))
    }

    @Test fun tautanSungguhanLompatanServerDanTanpaKetukanLolos() {
        assertFalse(hold(onLink = true))
        assertFalse(hold(redirect = true))
        assertFalse(hold(gesture = false))
    }

    // v0.36.658: saudara satu tab anchor overlay; situs spam menahan tautan lintas situs,
    // pagar se-situs/diizinkan/share/tepercaya tetap menang
    @Test fun anchorOverlaySitusSpamSatuTabDitahan() {
        assertTrue(hold(onLink = true, spam = true))
        assertFalse(hold(onLink = true, spam = false))
        assertFalse(hold(url = "https://cdn.situs.test/x", onLink = true, spam = true))
        assertFalse(hold(onLink = true, spam = true, env = Env(allowed = setOf("video.situs.test"))))
        assertFalse(hold(url = "https://accounts.google.com/o/oauth", onLink = true, spam = true))
        val u = "https://share.example/s/abc"
        assertFalse(hold(url = u, onLink = true, spam = true, env = Env(share = setOf(u))))
        assertFalse(hold(onLink = true, spam = true, redirect = true))
        assertFalse(hold(onLink = true, spam = true, gesture = false))
    }

    @Test fun cekAwalHubungSingkatTanpaMembacaEnv() {
        val e = Env()
        assertFalse(hold(gesture = false, env = e))
        assertEquals(emptyList<String>(), e.calls)
    }

    @Test fun situsSamaAtauDiizinkanLolos() {
        assertFalse(hold(url = "https://cdn.situs.test/x", page = "video.situs.test"))
        assertFalse(hold(env = Env(allowed = setOf("video.situs.test"))))
    }

    @Test fun hostAtauAsalKosongLolos() {
        assertFalse(hold(url = "about:blank"))
        assertFalse(hold(page = ""))
    }

    @Test fun linkShareYangDikenalEkstraktorLolos() {
        val u = "https://share.example/s/abc"
        assertFalse(hold(url = u, env = Env(share = setOf(u))))
    }

    @Test fun layananTepercayaTidakDitahanSebagaiTujuanMaupunAsal() {
        assertFalse(hold(url = "https://accounts.google.com/o/oauth"))
        assertFalse(hold(url = "https://m.paypal.com/pay"))
        assertFalse(hold(page = "www.microsoft.com"))
        assertFalse(hold(url = "https://xyz.cloudfront.net/a")) // daftar NEVER AdBlock ikut tepercaya
    }

    @Test fun trustedLoginSempitTanpaNeverUtuh() {
        // v0.36.524: pagar bajak tab hanya login/pembayaran; domain NEVER utuh bukan halaman login
        assertTrue(NavHold.trustedLogin("accounts.google.com"))
        assertTrue(NavHold.trustedLogin("m.paypal.com"))
        assertTrue(NavHold.trustedLogin("facebook.com"))
        assertTrue(NavHold.trustedLogin("github.com"))
        assertFalse(NavHold.trustedLogin("google.com"))
        assertFalse(NavHold.trustedLogin("www.google.com"))
        assertFalse(NavHold.trustedLogin("youtube.com"))
        assertFalse(NavHold.trustedLogin("terabox.com"))
        assertFalse(NavHold.trustedLogin("notpaypal.com"))
        assertFalse(NavHold.trustedLogin("paypal.com.evil.example"))
        // trusted() lama tidak berubah: NEVER tetap tepercaya buat decide()/AdShape
        val e = Env(neverList = listOf("google.com"))
        assertTrue(NavHold.trusted("www.google.com", e))
        assertFalse(hold(url = "https://www.google.com/search?q=x", env = e))
    }

    @Test fun akhiranHarusBatasTitik() {
        assertTrue(hold(url = "https://notpaypal.com/x"))
        assertTrue(hold(url = "https://evilx.com/x"))
        assertTrue(hold(url = "https://paypal.com.evil.example/x"))
    }

    @Test fun urutanBacaanSesuaiAslinya() {
        val e = Env()
        assertTrue(hold(env = e))
        assertEquals(listOf("host", "site", "allowed", "share"), e.calls)
    }

    @Test fun catatanKosongDanFormat() {
        val log = NavLog()
        assertEquals("(belum ada)", log.report(now = 0))
        log.note("https://a.example/p?q=1#frag", gesture = true, redirect = false, onLink = true, verdict = "TAHAN", at = 1_000)
        log.note("https://b.example/", gesture = false, redirect = true, onLink = false, verdict = "ok", at = 4_500)
        assertEquals("-9s g-L TAHAN https://a.example/p?q=1\n-5s -r- ok https://b.example/", log.report(now = 10_000))
    }

    @Test fun alamatPanjangDipotong120DanDiberiTitik() {
        val log = NavLog()
        log.note("https://x.example/" + "a".repeat(200), false, false, false, "ok", at = 0)
        val line = log.report(now = 0).removePrefix("-0s --- ok ")
        assertEquals(123, line.length)
        assertTrue(line.endsWith("..."))
    }

    @Test fun alamatPenyamaranDisensorVonisTetap() {
        // v0.36.567: Diagnosa bisa dibagikan; alamat tab penyamaran tidak boleh ikut, vonisnya saja
        val log = NavLog()
        log.note("https://rahasia.example/jalur?token=1", true, false, false, "TAHAN", at = 0, incognito = true)
        log.note("https://biasa.example/", false, false, false, "ok", at = 0)
        val r = log.report(now = 0)
        assertEquals("-0s g-- TAHAN (penyamaran)\n-0s --- ok https://biasa.example/", r)
        assertFalse(r.contains("rahasia"))
    }

    @Test fun catatanMenyimpan14Terakhir() {
        val log = NavLog()
        for (i in 1..20) log.note("https://h$i.example/", false, false, false, "ok", at = 0)
        val rows = log.report(now = 0).split("\n")
        assertEquals(14, rows.size)
        assertTrue(rows.first().endsWith("https://h7.example/"))
        assertTrue(rows.last().endsWith("https://h20.example/"))
    }
}
