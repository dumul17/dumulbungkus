package app.dumulbungkus.browser.ads

import app.dumulbungkus.adblock.BlockPolicy
import app.dumulbungkus.adblock.BlockedResponses
import app.dumulbungkus.core.Site
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.36.531: konteks Service Worker. Klien SW tidak tahu halaman atas; Referer menunjuk asal SW, jadi vonis blokir
 * berjalan tanpa pageHost ([SwKonteks.nilai] meneruskan "" ke [BlockPolicy.decide] asli di sini). Yang dikunci:
 * SW pihak ketiga yang fetch ke host-nya sendiri yang terdaftar tetap diblokir (dulu lolos pengecualian satu situs),
 * situs yang user izinkan ikut kena daftar host lewat SW (ongkos jujur tanpa konteks), answersEmpty paritas lewat
 * asal SW, sub mengikuti isForMainFrame, dan host Referer tercatat di baris log. Pemasangan klien profil
 * penyamaran dan pencatatan dimatikan di sana tidak bisa diuji JVM (butuh WebView), dikunci pagar sumber di bawah.
 */
class SwKonteksTest {
    private class Env(
        val allowed: Set<String> = emptySet(),
        val bundled: Set<String> = emptySet(),
    ) : BlockPolicy.Env {
        override fun hostOf(url: String): String {
            if ("://" !in url) return ""
            return url.substringAfter("://").substringBefore('/').substringBefore('?').substringBefore('#')
                .substringBefore(':').lowercase().removePrefix("www.")
        }
        override fun isAllowed(host: String): Boolean = host in allowed
        override fun isNever(host: String): Boolean = false
        override fun rulesPathHit(text: String, end: Int): Boolean = false
        override fun ruleHosts(): Set<String> = emptySet()
        override fun bundledHosts(): Set<String> = bundled
        override fun extraHosts(): Set<String> = emptySet()
        override fun scoreAktif(): Boolean = true
        override fun aturanTanganAktif(): Boolean = true
    }

    private class EmptyEnv(val allowed: Set<String> = emptySet()) : BlockedResponses.Env {
        override fun hostOf(url: String): String =
            url.substringAfter("://", "").substringBefore('/').substringBefore(':').lowercase().removePrefix("www.")
        override fun isAllowed(host: String): Boolean = host in allowed
        override fun sameSite(a: String, b: String): Boolean = Site.same(a, b)
        override fun emptyHit(pageHost: String, url: String): Boolean =
            Site.under(pageHost, "pornhub.com") && url.contains("/_xa/ads")
    }

    private fun nilai(
        url: String,
        refHost: String,
        mainFrame: Boolean = false,
        media: Boolean = false,
        method: String = "GET",
        env: Env = Env(),
        emptyEnv: EmptyEnv = EmptyEnv(),
    ) = SwKonteks.nilai(
        url, refHost, mainFrame, media, method,
        shouldBlock = { u, ph, m, sub, met -> BlockPolicy.decide(u, ph, m, sub, null, true, false, env, met, false) },
        answersEmpty = { u, ph -> BlockedResponses.answersEmpty(u, ph, null, true, 4, emptyEnv) },
    )

    @Test fun swPihakKetigaFetchHostSendiriTerdaftarTetapDiblokir() {
        // Referer = asal SW itu sendiri; dulu pageHost=refHost memberi pengecualian satu situs dan ini lolos
        val h = nilai(
            "https://ads.example.net/banner.js", refHost = "ads.example.net",
            env = Env(bundled = setOf("ads.example.net")),
        )
        assertTrue(h.block)
        assertFalse(h.emptied)
    }

    @Test fun situsDiizinkanLewatSwIkutKenaDaftarHost() {
        // ongkos jujur tanpa konteks: izin per situs tidak terbaca dari Referer, SW situs yang diizinkan kena daftar
        val h = nilai(
            "https://cdn.example.com/a.js", refHost = "example.com",
            env = Env(allowed = setOf("example.com"), bundled = setOf("cdn.example.com")),
        )
        assertTrue(h.block)
    }

    @Test fun ownAdDanHostPathTetapDiblokirTanpaKonteks() {
        assertTrue(nilai("https://situs.example/widget/ads.js", refHost = "situs.example").block)
        assertTrue(nilai("https://connect.facebook.net/en_US/fbevents.js", refHost = "situs.example").block)
    }

    @Test fun answersEmptyParitasLewatAsalSw() {
        val h = nilai("https://www.pornhub.com/_xa/ads?preroll_type=json", refHost = "pornhub.com")
        assertFalse(h.block)
        assertTrue(h.emptied)
        // asal SW situs lain tidak boleh memicu aturan kosong milik pornhub
        assertFalse(nilai("https://www.pornhub.com/_xa/ads?preroll_type=json", refHost = "lain.example").emptied)
        // situs yang diizinkan: aturan kosong tidak berlaku, sama dengan jalur halaman
        assertFalse(
            nilai(
                "https://www.pornhub.com/_xa/ads?preroll_type=json", refHost = "pornhub.com",
                emptyEnv = EmptyEnv(allowed = setOf("pornhub.com")),
            ).emptied,
        )
    }

    @Test fun mainFrameBukanSubresource() {
        val h = nilai(
            "https://ads.example.net/landing", refHost = "situs.example", mainFrame = true,
            env = Env(bundled = setOf("ads.example.net")),
        )
        assertFalse(h.sub)
        assertTrue(h.block) // daftar host tetap memblokir navigasi utama lewat SW
        // heuristik label subdomain hanya subresource: navigasi utama ke ads.* tidak ditahan karenanya
        assertFalse(nilai("https://ads.example.net/landing", refHost = "situs.example", mainFrame = true).block)
        assertTrue(nilai("https://ads.example.net/x.js", refHost = "situs.example").block)
        // answersEmpty tidak untuk halaman utama, sama dengan RequestTap
        assertFalse(nilai("https://www.pornhub.com/_xa/ads", refHost = "pornhub.com", mainFrame = true).emptied)
    }

    // v0.36.808 (#4): jalur SW tidak boleh memberi kelonggaran media yang sudah dicabut di jalur halaman
    @Test fun swTidakMemberiKelonggaranMedia() {
        val sw = java.io.File(app.dumulbungkus.AkarSumber.akar(), "browser/ads/AdServiceWorker.kt").readText()
        assertTrue(sw.contains("u, refHost, request.isForMainFrame, false, method,"))
        assertFalse(sw.contains("MediaSniffer"))
    }

    @Test fun hostRefererTercatatDiBarisLog() {
        assertEquals(
            "SW POST ref=ads.example.net",
            nilai("https://ads.example.net/p", refHost = "ads.example.net", method = "POST").logMethod,
        )
        assertEquals("SW GET ref=-", nilai("https://ads.example.net/p", refHost = "").logMethod)
    }

    @Test fun pagarSumberKlienPenyamaranDanTanpaAtribusi() {
        val sw = java.io.File(
            app.dumulbungkus.AkarSumber.akar(),
            "browser/ads/AdServiceWorker.kt",
        ).readText()
        // klien profil penyamaran terpasang dengan pencatatan mati eksplisit
        assertTrue(sw.contains("profile.serviceWorkerController.setServiceWorkerClient"))
        assertTrue(sw.contains("intercept(request, record = false)"))
        // tidak ada atribusi HostWatch dari jalur SW, dan vonis tidak menerima refHost sebagai pageHost
        assertFalse(sw.contains("HostWatch.note"))
        assertTrue(sw.contains("shouldBlock(url, \"\", media, sub, method)"))
        val incognito = java.io.File(
            app.dumulbungkus.AkarSumber.akar(),
            "browser/tab/Incognito.kt",
        ).readText()
        assertTrue(incognito.contains("AdServiceWorker.installIncognito(profile, nama())"))
        // bendera pasang dikunci nama profil: generasi baru sesudah wipe ditolak wajib dipasang lagi
        assertTrue(sw.contains("if (incognitoInstalledName == name) return"))
    }
}
