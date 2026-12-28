package app.dumulbungkus

import app.dumulbungkus.adblock.NavHold
import app.dumulbungkus.browser.page.AppLink
import app.dumulbungkus.browser.tools.TahanSusulan
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.36.598: tahan susulan sesudah TAHAN. Karakterisasi lama: [NavHold.decide] menahan percobaan bergestur,
 * percobaan berikutnya tanpa gestur lolos (spam klik pola redirect). Baru: [TahanSusulan] menahan susulannya
 * sampai user mengambil alih tab. Pagar konteksnya sama dengan decide().
 */
class TahanSusulanTest {
    private class Env(
        val allowed: Set<String> = emptySet(),
        val share: Set<String> = emptySet(),
    ) : NavHold.Env {
        override fun hostOf(url: String): String = if ("://" in url) url.substringAfter("://").substringBefore('/') else ""
        override fun sameSite(a: String, b: String): Boolean = site(a) == site(b)
        private fun site(h: String) = h.split('.').takeLast(2).joinToString(".")
        override fun isAllowed(host: String): Boolean = host in allowed
        override fun isShare(url: String): Boolean = url in share
        override fun never(host: String): Boolean = host == "cloudfront.net" || host.endsWith(".cloudfront.net")
    }

    private fun susulan(e: Env, key: Int = 1, asal: String = "video.situs.test"): TahanSusulan {
        val t = TahanSusulan()
        t.noteTahan(key, asal)
        return t
    }

    private fun held(
        t: TahanSusulan,
        url: String = "https://iklan.example/landing",
        key: Int = 1,
        gesture: Boolean = false,
        page: String = "video.situs.test",
        enabled: Boolean = true,
        env: Env = Env(),
    ) = t.held(key, url, gesture, page, enabled, env::hostOf, env::sameSite, env::isAllowed,
        { h -> NavHold.trusted(h, env) }, env::isShare, NavHold::linkThrower)

    @Test fun spamRedirectSesudahTahanDitahan() {
        val e = Env()
        // lama: percobaan bergestur TAHAN, susulan tanpa gestur lolos dari decide()
        assertTrue(NavHold.decide("https://example.com/", "video.situs.test", false, true, false, true, true, e))
        assertFalse(NavHold.decide("https://example.com/", "video.situs.test", false, false, false, true, true, e))
        // baru: susulan tanpa gestur (termasuk lompatan server, held tidak membedakannya) ditahan berulang
        val t = susulan(e)
        assertTrue(held(t, "https://example.com/"))
        assertTrue(held(t, "https://example.com/"))
        assertTrue(held(t, "https://lain.example/x"))
    }

    @Test fun tanpaTahanAtauTabLainTidakDitahan() {
        val e = Env()
        assertFalse(held(TahanSusulan(), env = e))
        assertFalse(held(susulan(e), key = 2, env = e))
    }

    @Test fun gesturLolosTapiTidakMembatalkanAmbilAlihMembatalkan() {
        val e = Env()
        val t = susulan(e)
        assertFalse(held(t, gesture = true, env = e)) // spam klik video: gestur lolos dari susulan...
        assertTrue(held(t, env = e)) // ...tapi pengawasan tetap hidup
        t.userTookOver(1) // ketukan tautan sungguhan/alamat/Kembali/Buka
        assertFalse(held(t, env = e))
    }

    @Test fun hopSatuSitusLolosCatatanHidupRantaiLintasDitahan() {
        val e = Env()
        val t = susulan(e)
        assertFalse(held(t, "https://cdn.situs.test/hop", env = e))
        // halaman kini di subdomain saudara: pageHost berubah tapi satu situs, cross tetap ditahan
        assertTrue(held(t, page = "cdn.situs.test", env = e))
    }

    @Test fun halamanPindahSitusLainReset() {
        val e = Env()
        val t = susulan(e)
        assertFalse(held(t, page = "situs-lain.example", env = e))
        assertFalse(held(t, env = e)) // catatan sudah dibuang
    }

    @Test fun loginDanPembayaranTepercayaLolosHopLanjutanDitahan() {
        val e = Env()
        val t = susulan(e)
        assertFalse(held(t, "https://accounts.google.com/o/oauth", env = e))
        assertFalse(held(t, "https://m.paypal.com/pay", env = e))
        assertFalse(held(t, "https://xyz.cloudfront.net/a", env = e)) // NEVER ikut tepercaya, sama decide()
        assertFalse(held(t, "https://video.situs.test/balik", env = e)) // balik login satu situs
        assertTrue(held(t, "https://iklan.example/landing", env = e)) // rantai lewat host tepercaya tetap ditahan
    }

    @Test fun shareDanTujuanDiizinkanLolosCatatanHidup() {
        val u = "https://share.example/s/abc"
        val e = Env(allowed = setOf("tujuan.example"), share = setOf(u))
        val t = susulan(e)
        assertFalse(held(t, u, env = e))
        assertFalse(held(t, "https://tujuan.example/x", env = e))
        assertTrue(held(t, env = e))
    }

    @Test fun asalDiizinkanTepercayaAtauSaklarMatiReset() {
        val t1 = susulan(Env())
        assertFalse(held(t1, env = Env(allowed = setOf("video.situs.test"))))
        assertFalse(held(t1, env = Env()))
        val t2 = TahanSusulan(); t2.noteTahan(1, "www.microsoft.com")
        assertFalse(held(t2, page = "www.microsoft.com", env = Env()))
        val t3 = susulan(Env())
        assertFalse(held(t3, enabled = false, env = Env()))
        assertFalse(held(t3, env = Env()))
    }

    @Test fun postTakTercatatDinilaiDiStartedHeld() {
        val e = Env()
        val t = susulan(e)
        fun started(url: String) = t.startedHeld(1, url, "video.situs.test", true,
            e::hostOf, e::sameSite, e::isAllowed, { h -> NavHold.trusted(h, e) }, e::isShare, NavHold::linkThrower)
        assertTrue(started("https://iklan.example/post"))
        t.markAssessed(1, "https://sah.example/") // sudah dinilai NavGuard dan diloloskan
        assertFalse(started("https://sah.example"))
        assertTrue(started("https://iklan.example/post2"))
    }

    @Test fun tandaSudahDinilaiTanpaCatatanPengawasan() {
        // v0.36.618: Buka/alamat diketik/pulihkan tab ditandai sebelum ada catatan susulan,
        // supaya penilaian pola POST tidak menahan alamat pilihan user sendiri
        val t = TahanSusulan()
        assertFalse(t.sudahDinilai(1, "https://pola.example/4/abc"))
        t.markAssessed(1, "https://pola.example/4/abc/")
        assertTrue(t.sudahDinilai(1, "https://pola.example/4/abc"))
        assertFalse(t.sudahDinilai(1, "https://pola.example/4/lain"))
        assertFalse(t.sudahDinilai(2, "https://pola.example/4/abc"))
        t.forget(1)
        assertFalse(t.sudahDinilai(1, "https://pola.example/4/abc"))
    }

    @Test fun forgetDanBatasCatatan() {
        val e = Env()
        val t = susulan(e)
        t.forget(1)
        assertFalse(held(t, env = e))
        val banyak = TahanSusulan()
        for (i in 1..13) banyak.noteTahan(i, "video.situs.test")
        assertFalse(held(banyak, key = 1, env = e)) // tertua dibuang di atas MAX_CATATAN
        assertTrue(held(banyak, key = 13, env = e))
    }

    @Test fun hostKosongLolos() {
        val e = Env()
        assertFalse(held(susulan(e), "about:blank", env = e))
        val t = TahanSusulan(); t.noteTahan(1, "")
        assertFalse(held(t, env = e))
    }

    @Test fun fallbackIntentSesudahTahanIkutDitahan() {
        // v0.36.599 karakterisasi: AppLink tetap mengekstrak fallback https apa pun (itu tugasnya),
        // vonis susulan atas alamat hasil ekstrak itulah yang dulu tidak pernah dijalankan NavGuard.
        val e = Env()
        val t = susulan(e)
        val ad = AppLink.webFor(
            "intent://x#Intent;scheme=fb;S.browser_fallback_url=https%3A%2F%2Fiklan.example%2Flanding;end")!!
        assertTrue(held(t, ad, env = e))
        // rotasi alamat tidak mengalahkan pengawasan
        val ad2 = AppLink.webFor(
            "intent://y#Intent;scheme=fb;S.browser_fallback_url=https%3A%2F%2Fiklan2.example%2F;end")!!
        assertTrue(held(t, ad2, env = e))
        // penyelamatan FB sungguhan (host tepercaya) dan link share tetap lolos, catatan tetap hidup
        assertFalse(held(t, "https://m.facebook.com/story.php?story_fbid=1&id=2", env = e))
        val share = "https://drive.example/file/1"
        assertFalse(held(t, share, env = Env(share = setOf(share))))
        assertFalse(held(t, "https://tujuan.example/", env = Env(allowed = setOf("tujuan.example"))))
        assertTrue(held(t, ad, env = e))
    }

    @Test fun hopPelemparLinkTidakMembuangCatatan() {
        // v0.36.621 (M6 sisa): TAHAN -> l.php mulai -> halaman facebook -> iklan. Dulu catatan
        // dibuang karena pageHost beda situs dari asal, iklannya lolos.
        val e = Env()
        val t = susulan(e)
        assertFalse(held(t, "https://l.facebook.com/l.php?u=https%3A%2F%2Fiklan.example", env = e))
        assertTrue(held(t, page = "l.facebook.com", env = e))
        // bentuk facebook.com/l.php, hop-nya membawa gestur ketukan video
        val t2 = susulan(e)
        assertFalse(held(t2, "https://www.facebook.com/l.php?u=x", gesture = true, env = e))
        assertTrue(held(t2, page = "www.facebook.com", env = e))
        // callback perantara sesudah pelempar ikut ditahan; balik satu situs asal tetap lolos
        assertTrue(held(t2, "https://xyz.firebaseapp.com/callback", page = "www.facebook.com", env = e))
        assertFalse(held(t2, "https://video.situs.test/balik", page = "www.facebook.com", env = e))
        // login facebook biasa tanpa hop pelempar: halaman pindah situs tetap membuang catatan
        val t3 = susulan(e)
        assertFalse(held(t3, "https://www.facebook.com/login", env = e))
        assertFalse(held(t3, page = "www.facebook.com", env = e))
        assertFalse(held(t3, env = e))
        // hop pelempar lewat POST yang sudah ditandai dinilai tetap dicatat
        val t4 = susulan(e)
        t4.markAssessed(1, "https://l.facebook.com/l.php?u=x")
        assertFalse(t4.startedHeld(1, "https://l.facebook.com/l.php?u=x", "video.situs.test", true,
            e::hostOf, e::sameSite, e::isAllowed, { h -> NavHold.trusted(h, e) }, e::isShare, NavHold::linkThrower))
        assertTrue(held(t4, page = "l.facebook.com", env = e))
        // r2: BLOK selagi di facebook sesudah pelempar memanggil noteTahan(l.facebook.com);
        // catatan asal + lewatPelempar tidak boleh tertimpa, iklan kedua tetap ditahan
        val t5 = susulan(e)
        assertFalse(held(t5, "https://l.facebook.com/l.php?u=x", env = e))
        t5.noteTahan(1, "l.facebook.com")
        assertTrue(held(t5, page = "l.facebook.com", env = e))
        t5.noteTahan(1, "www.facebook.com")
        assertTrue(held(t5, "https://iklan2.example/x", page = "www.facebook.com", env = e))
        // tanpa hop pelempar, noteTahan dari facebook tetap memasang catatan baru seperti biasa
        val t6 = TahanSusulan(); t6.noteTahan(1, "www.facebook.com")
        assertFalse(held(t6, page = "www.facebook.com", env = e)) // asal tepercaya membuangnya
    }

    @Test fun popupKosongSusulanSejakAwalDanBatalMengembalikanSebelumnya() {
        // v0.36.635: susulan sementara sejak create(); location lintas situs detik pertama ditahan
        // sebelum popup kosong terbukti 5 detik kemudian
        val e = Env()
        val t = TahanSusulan()
        t.beginPopup(1, "video.situs.test")
        assertTrue(held(t, env = e))
        t.confirmPopup(1) // popup kosong/iklan/skrip: jadi tetap
        t.cancelPopup(1)
        assertTrue(held(t, env = e))
        // popup sah jadi tab: sementara batal, catatan sebelumnya kembali
        val u = susulan(e)
        u.beginPopup(1, "video.situs.test")
        u.cancelPopup(1)
        assertTrue(held(u, env = e))
        val v = TahanSusulan()
        v.beginPopup(1, "video.situs.test")
        v.cancelPopup(1)
        assertFalse(held(v, env = e))
    }

    @Test fun popupGandaYangSahTidakMenghapusPengawasanPopupIklan() {
        // v0.36.635 r2: A (iklan) dan B (sah) dari satu ketukan; B selesai duluan dan membatalkan
        val e = Env()
        val t = TahanSusulan()
        t.beginPopup(1, "video.situs.test")
        t.beginPopup(1, "video.situs.test")
        t.cancelPopup(1)
        t.confirmPopup(1)
        t.pastikan(1, "video.situs.test")
        assertTrue(held(t, env = e))
    }

    @Test fun vonisPopupSesudahParkirDanUnparkSampaiKeTabnya() {
        // v0.36.635 r3: popup lahir, user pindah tab (WebView pembuka dibuang/diparkir), vonis
        // iklan datang selagi parkir: pengawasan dipasang ke parkir, hidup di WebView baru
        val e = Env()
        val t = TahanSusulan()
        t.beginPopup(1, "video.situs.test")
        t.park(1, 99L)
        t.confirmPopup(1)
        t.pastikan(1, "video.situs.test")
        assertFalse(held(t, env = e)) // kunci lama yatim tidak diawasi
        t.unpark(99L, 7)
        assertTrue(held(t, key = 7, env = e))
        // vonis sah yang datang sesudah unpark membatalkan catatan sementara di kunci baru
        val t2 = TahanSusulan()
        t2.noteTahan(1, "video.situs.test")
        t2.beginPopup(1, "video.situs.test")
        t2.park(1, 99L)
        t2.unpark(99L, 7)
        t2.cancelPopup(1)
        assertTrue(held(t2, key = 7, env = e)) // catatan sebelum popup kembali, bukan hilang
    }

    @Test fun vonisPopupSesudahTabDitutupTidakMenghidupkanPengawasan() {
        // v0.36.635 r3: tab pembuka ditutup selagi vonis ditunggu (langsung atau selagi parkir):
        // pastikan tidak membuat catatan yatim berkunci WebView mati
        val e = Env()
        val t = TahanSusulan()
        t.beginPopup(1, "video.situs.test")
        t.forget(1)
        t.confirmPopup(1)
        t.pastikan(1, "video.situs.test")
        assertFalse(held(t, env = e))
        val t2 = TahanSusulan()
        t2.beginPopup(1, "video.situs.test")
        t2.park(1, 99L)
        t2.forgetParked(99L)
        t2.pastikan(1, "video.situs.test")
        t2.unpark(99L, 7)
        assertFalse(held(t2, env = e))
        assertFalse(held(t2, key = 7, env = e))
    }

    @Test fun vonisPopupSesudahAmbilAlihTetapMemasang() {
        // v0.36.635 r2/r3: ambil alih bukan tutup — ketukan tautan sungguhan yang sama bisa
        // memicu popup iklan, vonisnya bukti lebih baru, pengawasan tetap dipasang
        val e = Env()
        val t = TahanSusulan()
        t.beginPopup(1, "video.situs.test")
        t.userTookOver(1)
        t.confirmPopup(1)
        t.pastikan(1, "video.situs.test")
        assertTrue(held(t, env = e))
    }

    @Test fun parkirPindahTabPengawasanHidupDiWebViewBaru() {
        // v0.36.635: WebView dibuang saat pindah tab biasa; catatan diparkir berkunci tab
        val e = Env()
        val t = susulan(e)
        t.markAssessed(1, "https://video.situs.test/balik")
        t.park(1, 99L)
        assertFalse(held(t, env = e)) // kunci WebView lama sudah tidak ada
        t.unpark(99L, 7)
        assertTrue(t.sudahDinilai(7, "https://video.situs.test/balik"))
        assertTrue(held(t, key = 7, env = e))
        // tab ditutup: parkir dibuang, Urungkan tidak menghidupkan
        t.park(7, 99L)
        t.forgetParked(99L)
        t.unpark(99L, 8)
        assertFalse(held(t, key = 8, env = e))
    }

    @Test fun popupDiFacebookSesudahPelemparTidakMenimpaAsal() {
        // v0.36.635 r4: confirm menjaga asal asli; cancel mengembalikan catatan sebelumnya beserta tanda pelempar
        fun iklan(t: TahanSusulan) = t.held(1, "https://iklan.example/x", false, "m.facebook.com", true,
            { it.substringAfter("://").substringBefore('/') }, { a, b -> a.removePrefix("m.").removePrefix("l.") == b.removePrefix("m.").removePrefix("l.") },
            { false }, { it.endsWith("facebook.com") }, { false }, { it.contains("l.facebook.com") })
        fun lewat(t: TahanSusulan) = t.held(1, "https://l.facebook.com/l.php?u=x", false, "video.test", true,
            { it.substringAfter("://").substringBefore('/') }, { a, b -> a == b }, { false }, { false }, { false }, { true })
        val t = TahanSusulan()
        t.noteTahan(1, "video.test"); lewat(t)
        t.beginPopup(1, "m.facebook.com"); t.confirmPopup(1); t.pastikan(1, "m.facebook.com")
        assertTrue(iklan(t))
        val u = TahanSusulan()
        u.noteTahan(1, "video.test")
        u.beginPopup(1, "video.test"); lewat(u); u.cancelPopup(1)
        assertTrue(iklan(u))
    }
}
