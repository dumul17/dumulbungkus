package app.dumulbungkus

import app.dumulbungkus.browser.tools.TabHijack
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** v0.36.526: catatan sementara sejak create() menutup balapan POST popunder yang mulai sebelum take() async. v0.36.520: bajak tab asal sesudah popup TAB (popunder) ditahan sempit; ketukan user dan pagar konteks tetap lolos. v0.36.523: tanpa kedaluwarsa waktu, mati hanya kalau user mengambil alih tab pembuka lagi. v0.36.524: tujuan NEVER utuh (google.com) tidak lagi dikecualikan, hanya login tepercaya sempit. v0.36.528: gestur tab latar bukan ambil alih, hop latar lolos tercatat sekali. */
class TabHijackTest {
    private fun hostOf(url: String): String =
        url.substringAfter("://").substringBefore('/').substringBefore('?').lowercase().removePrefix("www.")

    private fun sameSite(a: String, b: String): Boolean =
        a.split('.').takeLast(2) == b.split('.').takeLast(2)

    private fun held(
        t: TabHijack,
        url: String = "https://go.gasipedibexide.com/smarpup/abc",
        key: Int = 1,
        gesture: Boolean = false,
        enabled: Boolean = true,
        allowed: Set<String> = emptySet(),
        trusted: Set<String> = emptySet(),
        share: Boolean = false,
    ): Boolean = t.held(
        key, url, gesture, enabled, ::hostOf, ::sameSite,
        { it in allowed }, { it in trusted }, { share },
    )

    private fun sesudahPopup(): TabHijack = TabHijack().also { it.notePopupTab(1, "eporner.com") }

    private fun heldBackground(
        t: TabHijack,
        url: String = "https://711gp.net/index?up=exopopunder",
        key: Int = 1,
        enabled: Boolean = true,
        allowed: Set<String> = emptySet(),
        trusted: Set<String> = emptySet(),
        share: Boolean = false,
    ): Boolean = t.heldBackground(
        key, url, enabled, ::hostOf, ::sameSite,
        { it in allowed }, { it in trusted }, { share },
    )

    private fun startedHeld(
        t: TabHijack,
        url: String = "https://gply711.com/index?up=exopopunder",
        key: Int = 1,
        enabled: Boolean = true,
        allowed: Set<String> = emptySet(),
        trusted: Set<String> = emptySet(),
        share: Boolean = false,
    ): Boolean = t.startedHeld(
        key, url, enabled, ::hostOf, ::sameSite,
        { it in allowed }, { it in trusted }, { share },
    )

    @Test fun bajakanLapanganDitahan() {
        // popup TAB ke video satu situs, 3 detik kemudian tab asal lompat ke redirector lintas situs tanpa gestur
        assertTrue(held(sesudahPopup()))
    }

    @Test fun ketukanUserBerikutnyaLolos() {
        assertFalse(held(sesudahPopup(), gesture = true))
    }

    @Test fun satuSitusLolos() {
        assertFalse(held(sesudahPopup(), url = "https://www.eporner.com/video-lain/"))
        assertFalse(held(sesudahPopup(), url = "https://cdn.eporner.com/x"))
    }

    @Test fun bajakanSeratusTujuhDetikSesudahPopupTetapDitahan() {
        // v0.36.523 lapangan: POPUP-TAB sah, 107 detik kemudian tab asal dinavigasi skrip tanpa gestur ke halaman satu
        // situs (hop pertama, lolos tapi pengawasan TIDAK mati) lalu redirector lintas situs: hop kedua ditahan
        val t = sesudahPopup()
        assertFalse(held(t, url = "https://www.eporner.com/getape/?mobile=1"))
        assertTrue(held(t, url = "https://clladss.com/get/?spot_id=1420796"))
        // ditahan tidak mengonsumsi catatan: percobaan berikutnya tetap ditahan (penutupan 521 bisa batal dulu)
        assertTrue(held(t, url = "https://clladss.com/get/?spot_id=1420796"))
    }

    @Test fun bajakanKeGoogleSearchDitahanLoginGoogleLolos() {
        // v0.36.524 lapangan: POPUP-TAB sah, 2 detik kemudian tab asal ke google.com/search tanpa gestur; dulu lolos
        // lewat pengecualian NEVER utuh. Sekarang yang dikecualikan hanya host login sempit dari pemanggil.
        val login = setOf("accounts.google.com")
        assertTrue(held(sesudahPopup(), url = "https://www.google.com/search?q=demona.blog+-dewagacor&hl=id&gl=ID", trusted = login))
        assertTrue(held(sesudahPopup(), url = "https://www.youtube.com/watch?v=x", trusted = login))
        // accounts.google.com tetap lolos, dan catatan basi dibuang seperti pagar konteks lain
        val t = sesudahPopup()
        assertFalse(held(t, url = "https://accounts.google.com/o/oauth2/auth", trusted = login))
        assertFalse(held(t, trusted = login))
        // pembuka google.com ikut diawasi (bukan login), pembuka accounts.google.com tidak
        val g = TabHijack().also { it.notePopupTab(1, "google.com") }
        assertTrue(held(g, trusted = login))
        val a = TabHijack().also { it.notePopupTab(1, "accounts.google.com") }
        assertFalse(held(a, trusted = login))
        // 521 tetap jalan untuk bajakan yang kini ditahan: warisan bisa diintip sesudahnya
        val w = sesudahPopup()
        assertTrue(w.attachDestination(1, 2, listOf("https://eporner.com/")))
        assertTrue(held(w, url = "https://www.google.com/search?q=x", trusted = login))
        assertEquals(2, w.peekWarisan(1)?.destKey)
    }

    @Test fun userAmbilAlihTabPembukaPengawasanMati() {
        // v0.36.523: navigasi bergestur/alamat diketik/Kembali di tab pembuka membatalkan pengawasan selamanya
        val t = sesudahPopup()
        assertTrue(t.attachDestination(1, 2, listOf("https://eporner.com/")))
        t.userTookOver(1)
        assertEquals(null, t.peekWarisan(1))
        assertFalse(held(t))
        // tab lain tidak ikut mati
        val t2 = sesudahPopup()
        t2.notePopupTab(2, "eporner.com")
        t2.userTookOver(2)
        assertTrue(held(t2))
        assertFalse(held(t2, key = 2))
    }

    @Test fun lintasSitusLolosPagarMembuangCatatanBasi() {
        // halaman pembuka berganti situs dengan sah (diizinkan/login tepercaya/share): catatan popup lama basi, dibuang
        for (kasus in listOf<(TabHijack) -> Boolean>(
            { held(it, allowed = setOf("go.gasipedibexide.com")) },
            { held(it, trusted = setOf("go.gasipedibexide.com")) },
            { held(it, share = true) },
        )) {
            val t = sesudahPopup()
            assertFalse(kasus(t))
            assertFalse(held(t)) // sesudahnya redirector pun tidak ditahan lagi
        }
        // saklar mati dan situs pembuka kini diizinkan/tepercaya juga membuang catatan, bukan menidurkannya
        val mati = sesudahPopup()
        assertFalse(held(mati, enabled = false))
        assertFalse(held(mati))
        val izin = sesudahPopup()
        assertFalse(held(izin, allowed = setOf("eporner.com")))
        assertFalse(held(izin))
    }

    @Test fun tabTujuanDitutupWarisanCabutPengawasanTetap() {
        // v0.36.523: tab tujuan ditutup user, jejak tidak bisa dipindah, tapi bajakan tetap ditahan (spanduk Buka)
        val t = sesudahPopup()
        assertTrue(t.attachDestination(1, 2, listOf("https://eporner.com/")))
        t.destinationClosed(2)
        assertEquals(null, t.peekWarisan(1))
        assertTrue(held(t))
        // tab lain yang ditutup tidak menyentuh warisan
        val t2 = sesudahPopup()
        assertTrue(t2.attachDestination(1, 2, listOf("https://eporner.com/")))
        t2.destinationClosed(3)
        assertEquals(2, t2.peekWarisan(1)?.destKey)
    }

    @Test fun catatanDibatasiEntriTertuaDibuang() {
        // tanpa kedaluwarsa waktu, kunci WebView lama tidak boleh menumpuk: lewat batas, yang tertua dibuang
        val t = TabHijack()
        for (k in 1..TabHijack.MAX_CATATAN + 1) t.notePopupTab(k, "eporner.com")
        assertFalse(held(t, key = 1))
        assertTrue(held(t, key = TabHijack.MAX_CATATAN + 1))
        // mencatat ulang kunci lama menjadikannya termuda, bukan korban berikutnya
        t.notePopupTab(2, "eporner.com")
        t.notePopupTab(99, "eporner.com")
        assertTrue(held(t, key = 2))
    }

    @Test fun tabLainDanTanpaPopupLolos() {
        assertFalse(held(sesudahPopup(), key = 2))
        assertFalse(held(TabHijack()))
    }

    @Test fun saklarMatiLolos() {
        assertFalse(held(sesudahPopup(), enabled = false))
    }

    @Test fun pagarKonteksLolos() {
        assertFalse(held(sesudahPopup(), allowed = setOf("eporner.com")))
        assertFalse(held(sesudahPopup(), allowed = setOf("go.gasipedibexide.com")))
        assertFalse(held(sesudahPopup(), trusted = setOf("go.gasipedibexide.com")))
        assertFalse(held(sesudahPopup(), trusted = setOf("eporner.com")))
        assertFalse(held(sesudahPopup(), share = true))
    }

    @Test fun popupBerikutnyaMencatatUlang() {
        val t = sesudahPopup()
        t.notePopupTab(1, "eporner.com")
        assertTrue(held(t))
    }

    @Test fun attachTanpaCatatanNoOp() {
        // gerbang 520 tertutup (tidak ada catatan): jejak tidak ditempel, popup normal tidak berubah
        val t = TabHijack()
        assertFalse(t.attachDestination(1, 2, listOf("https://eporner.com/")))
        assertEquals(null, t.peekWarisan(1))
        // catatan ada tapi tab tujuan belum lahir (tab penuh): belum ada warisan
        val t2 = sesudahPopup()
        assertEquals(null, t2.peekWarisan(1))
    }

    @Test fun peekWarisanTidakMengonsumsiForgetMenghapus() {
        val t = sesudahPopup()
        val jejak = listOf("https://eporner.com/", "https://www.eporner.com/video-a/")
        assertTrue(t.attachDestination(1, 2, jejak))
        assertEquals(2, t.peekWarisan(1)?.destKey)
        assertEquals(jejak, t.peekWarisan(1)?.trail)
        // peek tidak mengonsumsi: pengawasan tetap menahan kalau penutupan batal
        assertTrue(held(t))
        t.forget(1)
        assertEquals(null, t.peekWarisan(1))
        assertFalse(held(t))
    }

    @Test fun popupBerikutnyaMenghapusWarisanLama() {
        val t = sesudahPopup()
        assertTrue(t.attachDestination(1, 2, listOf("https://eporner.com/")))
        t.notePopupTab(1, "eporner.com")
        assertEquals(null, t.peekWarisan(1))
    }

    @Test fun bolehTutupPagarSempit() {
        assertTrue(TabHijack.bolehTutup(2, true, true, samaTab = false, samaPenyamaran = true))
        assertFalse(TabHijack.bolehTutup(1, true, true, samaTab = false, samaPenyamaran = true)) // tab terakhir
        assertFalse(TabHijack.bolehTutup(2, false, true, samaTab = false, samaPenyamaran = true))
        assertFalse(TabHijack.bolehTutup(2, true, false, samaTab = false, samaPenyamaran = true))
        assertFalse(TabHijack.bolehTutup(2, true, true, samaTab = true, samaPenyamaran = true)) // tab penuh: tujuan = asal
        assertFalse(TabHijack.bolehTutup(2, true, true, samaTab = false, samaPenyamaran = false)) // jejak tidak menyeberang mode
    }

    @Test fun gabungJejakUrutanSaringDanPotong() {
        val jejak = listOf("https://a.example/", "https://a.example/", "data:text/html,x", "https://b.example/")
        val tujuan = listOf("https://b.example/", "https://c.example/")
        // jejak pembuka dulu, kembaran berurutan dan non-http dibuang
        assertEquals(
            listOf("https://a.example/", "https://b.example/", "https://c.example/"),
            TabHijack.gabungJejak(jejak, tujuan, 30),
        )
        // potong dari depan: halaman pembuka (ujung jejak) dan daftar tujuan terbaru yang bertahan
        assertEquals(
            listOf("https://b.example/", "https://c.example/"),
            TabHijack.gabungJejak(jejak, tujuan, 2),
        )
    }

    @Test fun gabungJejakKosongDanMaxNol() {
        assertEquals(listOf("https://c.example/"), TabHijack.gabungJejak(emptyList(), listOf("https://c.example/"), 30))
        assertEquals(emptyList<String>(), TabHijack.gabungJejak(listOf("https://a.example/"), emptyList(), 0))
        assertEquals("BAJAK-TUTUP", TabHijack.CLOSE_LABEL)
    }

    @Test fun bajakanPostTombolPlayDitahanDiStarted() {
        // v0.36.525 lapangan: ketukan play membuka popup TAB, tab asal mendarat di popunder ExoClick tanpa satu pun
        // catatan navigasi (form POST tidak sampai ke NavGuard). Penilaian kedua di onPageStarted menahannya.
        val t = sesudahPopup()
        assertTrue(t.attachDestination(1, 2, listOf("https://eporner.com/")))
        assertTrue(startedHeld(t))
        // ditahan tidak mengonsumsi: warisan 521 tetap bisa diintip, percobaan berikutnya tetap ditahan
        assertEquals(2, t.peekWarisan(1)?.destKey)
        assertTrue(startedHeld(t))
    }

    @Test fun startedYangSudahDinilaiTidakDinilaiUlang() {
        // navigasi GET yang diloloskan NavGuard / muat internal ditandai: onPageStarted-nya bukan bajakan
        val t = sesudahPopup()
        t.markAssessed(1, "https://gply711.com/index?up=exopopunder")
        assertFalse(startedHeld(t))
        // normalisasi garis miring ujung oleh WebView tidak membatalkan tanda
        val tSlash = sesudahPopup()
        tSlash.markAssessed(1, "https://gply711.com")
        assertFalse(startedHeld(tSlash, url = "https://gply711.com/"))
        // alamat lain yang belum dinilai tetap dinilai (tanda hanya untuk alamat terakhir itu)
        assertTrue(startedHeld(t, url = "https://clladss.com/get/?spot_id=1"))
        // tanda di tab lain / tanpa catatan no-op
        val t2 = TabHijack()
        t2.markAssessed(1, "https://gply711.com/index?up=exopopunder")
        assertFalse(startedHeld(t2))
        // popup berikutnya mencatat ulang: tanda lama ikut hilang
        val t3 = sesudahPopup()
        t3.markAssessed(1, "https://gply711.com/index?up=exopopunder")
        t3.notePopupTab(1, "eporner.com")
        assertTrue(startedHeld(t3))
    }

    @Test fun startedPagarKonteksTetapLolos() {
        // satu situs (hop pertama) lolos dan pengawasan tetap hidup
        val t = sesudahPopup()
        assertFalse(startedHeld(t, url = "https://www.eporner.com/getape/?mobile=1"))
        assertTrue(startedHeld(t))
        // login tepercaya / diizinkan / share lolos dan catatan basi dibuang, sekelas jalur NavGuard
        for (kasus in listOf<(TabHijack) -> Boolean>(
            { startedHeld(it, url = "https://accounts.google.com/o/oauth2/auth", trusted = setOf("accounts.google.com")) },
            { startedHeld(it, allowed = setOf("gply711.com")) },
            { startedHeld(it, share = true) },
        )) {
            val s = sesudahPopup()
            assertFalse(kasus(s))
            assertFalse(startedHeld(s))
        }
        // saklar mati, tab lain, tanpa popup: lolos
        assertFalse(startedHeld(sesudahPopup(), enabled = false))
        assertFalse(startedHeld(sesudahPopup(), key = 2))
        assertFalse(startedHeld(TabHijack()))
        // user mengambil alih tab pembuka: POST berikutnya bukan urusan popup lama
        val u = sesudahPopup()
        u.userTookOver(1)
        assertFalse(startedHeld(u))
    }

    @Test fun postPopunderMulaiSebelumTakeDitahanCatatanSementara() {
        // v0.36.526 lapangan sesudah 525: POPUP-TAB sah, tab asal mendarat lagi di gply711 tanpa catatan apa pun.
        // Sebabnya urutan: catatan dulu baru dibuat di take() async, form POST popunder bisa mulai duluan dan
        // onPageStarted-nya dinilai tanpa catatan. Catatan sementara dari create() menahannya sejak awal.
        val t = TabHijack()
        t.beginPopup(1, "eporner.com")
        assertTrue(startedHeld(t)) // POST gply711 mulai sebelum take() mengonfirmasi popup
        assertEquals("https://gply711.com/index?up=exopopunder", t.peekHeldUrl(1))
        // take() mengonfirmasi, tab tujuan lahir, jejak ditempel: warisan + alamat tertahan siap buat tutup 521
        t.confirmPopup(1)
        assertTrue(t.attachDestination(1, 2, listOf("https://eporner.com/")))
        assertEquals(2, t.peekWarisan(1)?.destKey)
        assertEquals("https://gply711.com/index?up=exopopunder", t.peekHeldUrl(1))
        // pagar konteks tetap berlaku selagi sementara: login tepercaya lolos, satu situs lolos pengawasan hidup
        val login = TabHijack()
        login.beginPopup(1, "eporner.com")
        assertFalse(startedHeld(login, url = "https://accounts.google.com/o/oauth2/auth", trusted = setOf("accounts.google.com")))
        val satu = TabHijack()
        satu.beginPopup(1, "eporner.com")
        assertFalse(startedHeld(satu, url = "https://www.eporner.com/getape/?mobile=1"))
        assertTrue(startedHeld(satu))
    }

    @Test fun popupSementaraBatalPengawasanSebelumnyaKembali() {
        // popup berikutnya vonis iklan/skrip/kosong: catatan sementara batal, pengawasan popup sebelumnya utuh
        val t = sesudahPopup()
        assertTrue(t.attachDestination(1, 2, listOf("https://eporner.com/")))
        t.beginPopup(1, "eporner.com")
        t.cancelPopup(1)
        assertEquals(2, t.peekWarisan(1)?.destKey)
        assertTrue(held(t))
        // tanpa pengawasan sebelumnya, batal = tidak ada catatan sama sekali
        val kosong = TabHijack()
        kosong.beginPopup(1, "eporner.com")
        kosong.cancelPopup(1)
        assertFalse(startedHeld(kosong))
        assertEquals(null, kosong.peekHeldUrl(1))
        // catatan yang sudah dikonfirmasi tidak bisa dibatalkan jalur sementara
        val tetap = TabHijack()
        tetap.beginPopup(1, "eporner.com")
        tetap.confirmPopup(1)
        tetap.cancelPopup(1)
        assertTrue(startedHeld(tetap))
        // begin beruntun sebelum take: yang dikembalikan tetap pengawasan asli, bukan sementara sebelumnya
        val beruntun = sesudahPopup()
        assertTrue(beruntun.attachDestination(1, 2, listOf("https://eporner.com/")))
        beruntun.beginPopup(1, "eporner.com")
        beruntun.beginPopup(1, "eporner.com")
        beruntun.cancelPopup(1)
        assertEquals(2, beruntun.peekWarisan(1)?.destKey)
    }

    @Test fun getapeSatuSitusLaluBajakanDiTabLatarDitahan() {
        // v0.36.527 lapangan sesudah 526: POPUP-TAB video sah, hop satu situs getape tercatat ok, lalu tab asal yang
        // sudah ditahan hidup di latar mendarat di 711gp.net/index?up=exopopunder tanpa catatan. Urutan penilaiannya:
        // getape lolos (satu situs, ditandai sudah dinilai, pengawasan tetap hidup), hop lintas situs berikutnya
        // ditahan baik lewat shouldOverride (GET/redirect) maupun onPageStarted (POST).
        val post = TabHijack()
        post.beginPopup(1, "eporner.com")
        post.confirmPopup(1)
        assertTrue(post.attachDestination(1, 2, listOf("https://www.eporner.com/video-x/")))
        val getape = "https://www.eporner.com/getape/?mobile=1&keywords=teens"
        assertFalse(held(post, url = getape))
        post.markAssessed(1, getape) // diloloskan jalur navigasi tab ditahan, onPageStarted-nya tidak dinilai ulang
        assertFalse(startedHeld(post, url = getape))
        assertTrue(startedHeld(post, url = "https://711gp.net/index?up=exopopunder"))
        assertEquals(2, post.peekWarisan(1)?.destKey) // warisan 521 siap: jejak pindah, tab asal ditutup
        // jalur GET/redirect di tab latar: vonis yang sama tanpa onPageStarted
        val get = TabHijack()
        get.beginPopup(1, "eporner.com")
        get.confirmPopup(1)
        assertFalse(held(get, url = getape))
        get.markAssessed(1, getape)
        assertTrue(held(get, url = "https://711gp.net/index?up=exopopunder"))
        // pagar konteks di tab latar tetap: login tepercaya dan situs diizinkan lolos
        val login = sesudahPopup()
        assertFalse(held(login, url = getape))
        login.markAssessed(1, getape)
        assertFalse(startedHeld(login, url = "https://accounts.google.com/o/oauth2/auth", trusted = setOf("accounts.google.com")))
    }

    @Test fun hopLatarBergesturDitahanBukanAmbilAlih() {
        // v0.36.528: tab pembuka ditahan hidup di latar (lepas layar + onPause) — user mustahil mengetuknya, jadi
        // gestur yang terbawa ketukan play/sintetis bukan ambil alih. heldBackground sengaja tanpa parameter
        // gestur: hop lintas situs di latar ditahan persis startedHeld, warisan 521 utuh.
        val t = TabHijack()
        t.beginPopup(1, "eporner.com")
        t.confirmPopup(1)
        assertTrue(t.attachDestination(1, 2, listOf("https://www.eporner.com/video-x/")))
        assertTrue(heldBackground(t))
        assertEquals(2, t.peekWarisan(1)?.destKey)
        assertTrue(t.diawasi(1)) // ditahan tidak mengonsumsi pengawasan
        // hop satu situs bergestur di latar lolos dan pengawasan tetap hidup, hop lintas situs berikutnya ditahan
        val satu = sesudahPopup()
        val getape = "https://www.eporner.com/getape/?mobile=1"
        assertFalse(heldBackground(satu, url = getape))
        assertTrue(satu.diawasi(1))
        satu.markAssessed(1, getape)
        assertTrue(heldBackground(satu))
        // pagar konteks latar utuh: login tepercaya sempit, tujuan diizinkan, share, saklar mati tetap lolos
        assertFalse(heldBackground(sesudahPopup(), url = "https://accounts.google.com/o/oauth2/auth", trusted = setOf("accounts.google.com")))
        assertFalse(heldBackground(sesudahPopup(), allowed = setOf("711gp.net")))
        assertFalse(heldBackground(sesudahPopup(), share = true))
        assertFalse(heldBackground(sesudahPopup(), enabled = false))
        // google.com/search di latar tetap ditahan (524 tidak mundur), tab lain/tanpa popup lolos
        assertTrue(heldBackground(sesudahPopup(), url = "https://www.google.com/search?q=x", trusted = setOf("accounts.google.com")))
        assertFalse(heldBackground(sesudahPopup(), key = 2))
        assertFalse(heldBackground(TabHijack()))
    }

    @Test fun diawasiDanSudahDinilaiBuatCatatanOkSekali() {
        // v0.36.528: hop latar yang lolos dicatat ok hanya selagi diawasi dan hanya sekali — alamat yang sudah
        // dinilai jalur navigasi (markAssessed) tidak dicatat ulang saat onPageStarted-nya jalan.
        val t = sesudahPopup()
        assertTrue(t.diawasi(1))
        assertFalse(t.diawasi(2))
        assertFalse(TabHijack().diawasi(1))
        val getape = "https://www.eporner.com/getape/?mobile=1"
        assertFalse(t.sudahDinilai(1, getape))
        t.markAssessed(1, getape)
        assertTrue(t.sudahDinilai(1, getape))
        assertFalse(t.sudahDinilai(1, "https://711gp.net/index?up=exopopunder")) // alamat lain tetap dinilai/dicatat
        // normalisasi garis miring ujung WebView tidak membatalkan tanda
        val slash = sesudahPopup()
        slash.markAssessed(1, "https://www.eporner.com")
        assertTrue(slash.sudahDinilai(1, "https://www.eporner.com/"))
        // hop penghapus catatan (login tepercaya) lolos selagi diawasi, sesudahnya tidak diawasi lagi:
        // baris ok-nya tercatat di hop itu, onPageStarted berikutnya tidak menambah baris kedua
        val login = sesudahPopup()
        assertTrue(login.diawasi(1))
        assertFalse(heldBackground(login, url = "https://accounts.google.com/o/oauth2/auth", trusted = setOf("accounts.google.com")))
        assertFalse(login.diawasi(1))
        // ambil alih sungguhan di tab aktif tetap mematikan pengawasan dan tandanya
        val ambil = sesudahPopup()
        ambil.markAssessed(1, getape)
        ambil.userTookOver(1)
        assertFalse(ambil.diawasi(1))
        assertFalse(ambil.sudahDinilai(1, getape))
    }

    @Test fun hostPembukaKosongTidakDicatatDanLabelTetap() {
        val t = TabHijack()
        t.notePopupTab(1, "")
        assertFalse(held(t))
        assertEquals("TAHAN-BAJAK", TabHijack.LABEL)
        assertEquals(12, TabHijack.MAX_CATATAN)
    }
}
