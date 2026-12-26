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

    // v0.36.599 r2: blok http(s) saja; [fallbackHeld] sengaja mengulang urutan vonisnya.
    private fun utama(s: String): String = s.substringBefore("private fun fallbackHeld(")

    @Test fun debounceSesudahBlokDanTahanSebelumBuangPelacak() {
        val s = badan()
        val blok = s.indexOf("AdBlock.shouldBlock(u, host.pageHost)")
        val tahan = s.indexOf("val hold = AdBlock.shouldHoldNav(")
        val pola = s.indexOf("val shapeHold = ")
        val panggil = s.indexOf("if (!hold && !shapeHold && !hijackHold && !chainHold && !susulanHold && debounce(view, request, u, onLink)) return true")
        val strip = s.indexOf("val clean = Privacy.strip(u)")
        assertTrue("BLOK tidak ketemu", blok >= 0 && tahan >= 0 && pola >= 0 && panggil >= 0 && strip >= 0)
        // v0.36.445: BLOK < TAHAN < pola < debounce < strip
        assertTrue("BLOK harus lebih dulu dari TAHAN", blok < tahan)
        assertTrue("TAHAN harus dihitung sebelum pola", tahan < pola)
        assertTrue("pola harus dihitung sebelum debounce", pola < panggil)
        assertTrue("debounce harus sebelum buang-pelacak", panggil < strip)
        assertEquals("hold dihitung sekali saja", 1, Regex("val hold = ").findAll(utama(s)).count())
        assertEquals("shapeHold dihitung sekali saja", 1, Regex("val shapeHold = ").findAll(utama(s)).count())
    }

    @Test fun polaMenahanTanpaLompatanServerDenganSaklarAdblockDanNavGuard() {
        val s = badan()
        assertTrue(s.contains("val shapeHold = !hold && !request.isRedirect && shapeHeld(u, host.pageHost, AdBlock.enabled && AdBlock.navGuard)"))
        // label + jalur spanduk sama dengan TAHAN lama
        assertTrue(s.contains("if (hold) \"TAHAN\" else if (shapeHold) AdShape.NAV_LABEL else if (hijackHold) TabHijack.LABEL else if (chainHold) TabHijack.CHAIN_LABEL else if (susulanHold) TahanSusulan.LABEL else \"ok\""))
        assertTrue(s.contains("if (hold || shapeHold || hijackHold || chainHold || susulanHold) {"))
    }

    @Test fun bajakTabAsalSesudahPolaSebelumDebounceTanpaSyaratLompatan() {
        val s = badan()
        val pola = s.indexOf("val shapeHold = ")
        val bajak = s.indexOf("val hijackHold = ")
        val panggil = s.indexOf("if (!hold && !shapeHold && !hijackHold && !chainHold && !susulanHold && debounce(view, request, u, onLink)) return true")
        assertTrue("sumber tidak ketemu", pola >= 0 && bajak >= 0 && panggil >= 0)
        assertTrue("pola < bajak < debounce", pola < bajak && bajak < panggil)
        // celahnya lompatan server: hijackHold tidak boleh mensyaratkan !isRedirect, dan saklarnya adblock+navGuard
        val baris = s.substring(bajak, s.indexOf("val chainHold = ")) // v0.36.545: blok rantai sesudahnya, bukan bagian hijackHold
        assertFalse(baris.contains("isRedirect"))
        assertTrue(baris.contains("AdBlock.enabled && AdBlock.navGuard"))
        assertTrue(baris.contains("request.hasGesture()"))
        assertEquals("hijackHold dihitung sekali saja", 1, Regex("val hijackHold = ").findAll(utama(s)).count())
    }

    @Test fun bajakTabMemakaiPagarLoginSempitBukanNever() {
        val s = badan()
        val bajak = s.indexOf("val hijackHold = ")
        val panggil = s.indexOf("if (!hold && !shapeHold && !hijackHold && !chainHold && !susulanHold && debounce(view, request, u, onLink)) return true")
        assertTrue("sumber tidak ketemu", bajak >= 0 && panggil >= 0)
        // v0.36.524: google.com/search tujuan bajakan lolos lewat NEVER; pagarnya login sempit saja
        val baris = s.substring(bajak, s.indexOf("val chainHold = ")) // v0.36.545: blok rantai sesudahnya, bukan bagian hijackHold
        assertTrue(baris.contains("AdBlock::isTrustedLoginNav"))
        assertFalse(baris.contains("AdBlock::isNever"))
        assertFalse(baris.contains("AdBlock::isTrustedNav"))
    }

    // v0.36.545: rantai pendaratan tab tujuan dinilai sesudah bajak tab asal, sebelum debounce/strip;
    // label TAHAN-RANTAI, spanduk Buka yang sama, pagar login sempit yang sama.
    @Test fun rantaiTabTujuanSesudahBajakSebelumDebounce() {
        val s = badan()
        val bajak = s.indexOf("val hijackHold = ")
        val rantai = s.indexOf("val chainHold = ")
        val panggil = s.indexOf("if (!hold && !shapeHold && !hijackHold && !chainHold && !susulanHold && debounce(view, request, u, onLink)) return true")
        assertTrue("sumber tidak ketemu", bajak >= 0 && rantai >= 0 && panggil >= 0)
        assertTrue("bajak < rantai < debounce", bajak < rantai && rantai < panggil)
        val baris = s.substring(rantai, panggil)
        assertTrue(baris.contains("tabHijack.destChainHeld("))
        assertTrue(baris.contains("AdBlock.enabled && AdBlock.navGuard"))
        assertTrue(baris.contains("AdBlock::isTrustedLoginNav"))
        assertFalse(baris.contains("AdBlock::isNever"))
        assertEquals("chainHold dihitung sekali saja", 1, Regex("val chainHold = ").findAll(utama(s)).count())
        // jalur POST tak tercatat dinilai di PageEvents sesudah startedHeld tab pembuka
        val e = AkarSumber.berkas("browser/page/PageEvents.kt").readText()
        val asal = e.indexOf("tabHijack.startedHeld(")
        val tujuan = e.indexOf("tabHijack.destChainStartedHeld(")
        assertTrue("destChainStartedHeld sesudah startedHeld", asal >= 0 && tujuan > asal)
        assertTrue(e.contains("AdBlock.noteNav(url, false, false, false, TabHijack.CHAIN_LABEL, incognito = host.curTab().incognito)"))
        // pengawasan rantai dipasang saat tab tujuan lahir, hanya kalau catatan pembuka ada
        val a = AkarSumber.berkas("browser/BrowserActivity.kt").readText()
        assertTrue(a.contains("tabHijack.diawasi(openerKey)"))
        assertTrue(a.contains("tabHijack.attachDestChain("))
    }

    @Test fun gesturUserDiTabPembukaMembatalkanPengawasanBajak() {
        val s = badan()
        // v0.36.523: pembatalan sebelum hijackHold dihitung, hanya gestur bukan lompatan server yang tidak ditahan TAHAN/pola
        val batal = s.indexOf("tabHijack.userTookOver(System.identityHashCode(view))")
        val bajak = s.indexOf("val hijackHold = ")
        assertTrue("userTookOver tidak ketemu", batal >= 0 && bajak >= 0)
        assertTrue("pembatalan harus sebelum hijackHold", batal < bajak)
        assertTrue(s.contains("if (view != null && request.hasGesture() && !request.isRedirect && !hold && !shapeHold) {"))
        assertEquals("userTookOver dipanggil sekali saja di NavGuard", 1, Regex("tabHijack\\.userTookOver\\(").findAll(utama(s)).count())
        // tidak ada jam lagi di jalur bajak: pengawasan tidak kedaluwarsa oleh waktu
        val baris = s.substring(bajak, s.indexOf("val chainHold = ")) // v0.36.545: jam rantai tab tujuan bukan jam jalur bajak
        assertFalse(baris.contains("elapsedRealtime"))
    }

    @Test fun bajakDitahanMenutupTabAsalAtauJatuhKeSpanduk() {
        val s = badan()
        // v0.36.521: hijackHold mencoba pindah jejak + tutup tab asal dulu; gagal = spanduk Buka seperti 520
        val tutup = s.indexOf("if (!(hijackHold && host.hijackHeld(view, u))) {")
        val spanduk = s.indexOf("host.held(u)", tutup)
        assertTrue("hijackHeld tidak ketemu", tutup >= 0)
        assertTrue("spanduk sesudah hijackHeld", tutup < spanduk)
        assertEquals("hijackHeld dipanggil sekali saja", 1, Regex("host\\.hijackHeld\\(").findAll(utama(s)).count())
    }

    @Test fun bajakTakTercatatDinilaiDiPageStarted() {
        // v0.36.525: form POST popunder tidak sampai ke NavGuard; PageEvents.started menilai tab pembuka yang
        // diawasi sebelum keadaan tab aktif ditimpa, menghentikan muatan, mencatat TAHAN-BAJAK, lalu jalur 521/spanduk
        val s = AkarSumber.berkas("browser/page/PageEvents.kt").readText()
        val nilai = s.indexOf("tabHijack.startedHeld(")
        val stop = s.indexOf("view.stopLoading()", nilai)
        val catat = s.indexOf("AdBlock.noteNav(url, false, false, false, TabHijack.LABEL, incognito = host.curTab().incognito)", nilai)
        val tutup = s.indexOf("host.hijackHeld(view, url)", nilai)
        val timpa = s.indexOf("host.pageUrl = url.orEmpty()", nilai)
        assertTrue("startedHeld tidak ketemu", nilai >= 0 && stop > nilai && catat > stop && tutup > catat)
        assertTrue("penilaian harus sebelum alamat tab ditimpa", tutup < timpa)
        assertTrue(s.contains("AdBlock::isTrustedLoginNav"))
        // yang diloloskan NavGuard ditandai, yang ditahan tidak: POST ke alamat yang sama sesudahnya tetap ditahan
        val g = badan()
        assertTrue(g.contains("if (!hold && !shapeHold && !hijackHold && !chainHold && !susulanHold && view != null) {"))
        assertTrue(g.contains("tabHijack.markAssessed(System.identityHashCode(view), u)"))
        assertTrue(g.contains("tabHijack.markChainAssessed(System.identityHashCode(view), u)")) // v0.36.545: hop rantai lolos tidak dihitung ulang
        // v0.36.526: catatan pengawasan dipasang sementara di create() sinkron, bukan menunggu take() async yang
        // kalah balapan dari form POST popunder; take() mengonfirmasi atau membatalkannya
        val w = AkarSumber.berkas("browser/shell/PopupWindows.kt").readText()
        val mulai = w.indexOf("tabHijack.beginPopup(openerKey, openerHost)")
        val ambil = w.indexOf("fun take(u: String?)")
        val konfirmasi = w.indexOf("tabHijack.confirmPopup(openerKey)", ambil)
        assertTrue("beginPopup harus di create() sebelum take()", mulai >= 0 && ambil > mulai && konfirmasi > ambil)
        assertFalse("notePopupTab async di take() tidak boleh kembali", w.contains("tabHijack.notePopupTab("))
        assertTrue(w.contains("tabHijack.cancelPopup(openerKey)"))
    }

    @Test fun bajakTabDitahanDinilaiDiKlienPengaman() {
        // v0.36.527: tab pembuka popup ditahan hidup (HeldWebs) selagi tab tujuan dipakai; kliennya dulu diganti
        // polos, jadi bajakan latar getape->711gp sesudah 526 tidak pernah dinilai dan tidak tercatat. Klien
        // pengaman sekarang meneruskan navigasi halaman utama + onPageStarted ke penilai bajakan activity,
        // sisanya tetap polos; titipan parkir (activity hancur) tidak ikut menilai.
        val h = AkarSumber.berkas("browser/page/HeldWebs.kt").readText()
        assertTrue(h.contains("w.webViewClient = safeClient({ h.dead = true }, onNav, onStarted)"))
        assertTrue(h.contains("override fun shouldOverrideUrlLoading"))
        assertTrue(h.contains("override fun onPageStarted"))
        assertTrue(h.contains("request?.isForMainFrame != true"))
        assertTrue(h.contains("w.webViewClient = safeClient(onGone)")) // park tetap polos
        val a = AkarSumber.berkas("browser/BrowserActivity.kt").readText()
        assertTrue(a.contains("heldWebs.hold(t, web, onNav = ::heldNav, onStarted = ::heldStarted)"))
        val nav = a.indexOf("private fun heldNav(")
        val nilai = a.indexOf("tabHijack.heldBackground(", nav)
        val tandai = a.indexOf("tabHijack.markAssessed(key, url)", nav)
        val catat = a.indexOf("AdBlock.noteNav(url, gesture, redirect, false, TabHijack.LABEL, incognito = openerIncognito)", nav)
        assertTrue("heldNav menilai bajak, mencatat yang ditahan, menandai yang lolos", nav >= 0 && nilai > nav && catat > nilai && tandai > catat)
        val mulai = a.indexOf("private fun heldStarted(")
        val nilaiMulai = a.indexOf("tabHijack.startedHeld(", mulai)
        val stop = a.indexOf("v.stopLoading()", mulai)
        assertTrue("heldStarted menilai POST latar lalu menghentikan muatan", mulai >= 0 && nilaiMulai > mulai && stop > nilaiMulai)
        assertTrue(a.contains("AdBlock::isTrustedLoginNav"))
    }

    @Test fun gesturTabLatarBukanAmbilAlihHopLolosTercatatSekali() {
        // v0.36.528: heldNav dulu meniru NavGuard (gestur bukan lompatan server = userTookOver + hop lolos), padahal
        // tab ditahan lepas layar + onPause: gesturnya pasti terbawa ketukan play/sintetis. Sekarang dinilai
        // heldBackground (gestur diabaikan persis startedHeld) dan hop lolos selagi diawasi dicatat ok sekali.
        val a = AkarSumber.berkas("browser/BrowserActivity.kt").readText()
        val nav = a.indexOf("private fun heldNav(")
        val mulai = a.indexOf("private fun heldStarted(", nav)
        val tutup = a.indexOf("private fun hijackHeld(", mulai)
        assertTrue("heldNav/heldStarted tidak ketemu", nav >= 0 && mulai > nav && tutup > mulai)
        val badanNav = a.substring(nav, mulai)
        val badanMulai = a.substring(mulai, tutup)
        assertFalse("hop latar tidak boleh menghapus pengawasan", badanNav.contains("userTookOver"))
        assertFalse("hop POST latar tidak boleh menghapus pengawasan", badanMulai.contains("userTookOver"))
        assertTrue(badanNav.contains("tabHijack.heldBackground("))
        assertFalse("gestur tidak boleh diteruskan ke penilai latar", badanNav.contains("tabHijack.held("))
        // hop lolos tercatat ok dengan gesture/redirect apa adanya, hanya selagi diawasi
        assertTrue(badanNav.contains("if (diawasi) AdBlock.noteNav(url, gesture, redirect, false, \"ok\", incognito = openerIncognito)"))
        // heldStarted: yang sudah dinilai heldNav/NavGuard tidak dicatat ulang, sisanya ok sekali
        assertTrue(badanMulai.contains("val sudahDinilai = tabHijack.sudahDinilai(key, url)"))
        assertTrue(badanMulai.contains("if (diawasi && !sudahDinilai) AdBlock.noteNav(url, false, false, false, \"ok\", incognito = openerIncognito)"))
        // pagar konteks latar tetap login sempit, bukan NEVER utuh
        assertTrue(badanNav.contains("AdBlock::isTrustedLoginNav"))
        assertFalse(badanNav.contains("AdBlock::isNever"))
        // tab AKTIF tidak berubah: gestur NavGuard tetap ambil alih, hanya kalau tidak ditahan TAHAN/pola
        val g = badan()
        assertTrue(g.contains("if (view != null && request.hasGesture() && !request.isRedirect && !hold && !shapeHold) {"))
        assertEquals("userTookOver dipanggil sekali saja di NavGuard", 1, Regex("tabHijack\\.userTookOver\\(").findAll(utama(g)).count())
    }

    // v0.36.619 (M8): spanduk Buka POST ditahan tidak boleh terhapus reset halaman pemulihan goBack.
    @Test fun spandukBukaPostBertahanMelewatiResetPemulihan() {
        val bar = AkarSumber.berkas("browser/shell/PopupBar.kt").readText()
        assertTrue(bar.contains("fun keepOnNextReset()"))
        assertTrue(bar.contains("if (SystemClock.elapsedRealtime() < keepUntil)"))
        // host yang didiamkan tidak ikut ditahan: spanduk lama tetap dibersihkan reset
        assertTrue(bar.contains("if (muteUntil != null && SystemClock.elapsedRealtime() < muteUntil) return"))
        // v0.36.627: diam per mode tab, bukan host, supaya rotasi host spam tidak memunculkan spanduk lagi;
        // reset halaman tidak menghapus diam yang belum habis, penyamaran tetap terpisah.
        assertTrue(bar.contains("private val muted = HashMap<Boolean, Long>()"))
        assertTrue(bar.contains("val muteUntil = muted[incognito]"))
        assertTrue(bar.contains("muted.remove(true)"))
        assertFalse(bar.contains("muted.clear()"))
        // semua jalur goBack pemulihan POST memasang penahan sebelum kembali:
        // 5 di PageEvents (bajak/rantai/susulan/BLOK/pola, BLOK sejak v0.36.621); heldStarted tab latar tidak memasang penahan
        // karena resetPopup hanya dipanggil halaman tab aktif — penahan di sana bisa dimakan navigasi tab aktif
        val pe = AkarSumber.berkas("browser/page/PageEvents.kt").readText()
        assertEquals(5, Regex("host\\.keepPopupOnReset\\(\\); view\\.goBack\\(\\)").findAll(pe).count())
        val a = AkarSumber.berkas("browser/BrowserActivity.kt").readText()
        assertEquals(0, Regex("popup\\?\\.keepOnNextReset\\(\\); v\\.goBack\\(\\)").findAll(a).count())
    }

    @Test fun buangPelacakHanyaJalanKalauTidakDitahan() {
        val s = badan()
        assertTrue(s.contains("if (!hold && !shapeHold && !hijackHold && !chainHold && !susulanHold && request.method == \"GET\" && !AdBlock.isAllowed(AdBlock.hostOf(u))) {"))
        // pembawa strip lama (tanpa gerbang tahan) tidak boleh kembali
        assertFalse(s.contains("            if (request.method == \"GET\" && !AdBlock.isAllowed(AdBlock.hostOf(u))) {"))
    }

    @Test fun tujuanDebounceBerbentukPolaDitahanBukanDimuat() {
        val s = badan()
        val fn = s.substring(s.indexOf("private fun debounce("), s.indexOf("companion object"))
        val blok = fn.indexOf("AdBlock.shouldBlock(dest, host.pageHost)")
        val pola = fn.indexOf("shapeHeld(dest, host.pageHost, AdBlock.enabled && AdBlock.navGuard)")
        val tahan = fn.indexOf("host.held(dest)")
        val muat = fn.indexOf("view.loadUrl(")
        assertTrue("sumber tidak ketemu", blok >= 0 && pola >= 0 && tahan >= 0 && muat >= 0)
        assertTrue("BLOK < pola < tahan < muat", blok < pola && pola < tahan && tahan < muat)
        assertTrue(fn.contains("AdShape.NAV_LABEL"))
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

    // v0.36.598: TAHAN memasang pengawasan susulan; susulan tanpa gestur dinilai sesudah rantai sebelum
    // debounce, pagar tepercaya sama decide() (isTrustedNav), reset hanya ketukan tautan sungguhan.
    @Test fun susulanSesudahTahanDinilaiSesudahRantaiSebelumDebounce() {
        val s = badan()
        val pasang = s.indexOf("susulan.noteTahan(System.identityHashCode(view), host.pageHost)")
        val rantai = s.indexOf("val chainHold = ")
        val susulan = s.indexOf("val susulanHold = ")
        val panggil = s.indexOf("if (!hold && !shapeHold && !hijackHold && !chainHold && !susulanHold && debounce(view, request, u, onLink)) return true")
        assertTrue("sumber tidak ketemu", pasang >= 0 && rantai >= 0 && susulan >= 0 && panggil >= 0)
        assertTrue("pasang < rantai < susulan < debounce", pasang < rantai && rantai < susulan && susulan < panggil)
        val baris = s.substring(susulan, panggil)
        assertTrue(baris.contains("susulan.held("))
        assertTrue(baris.contains("AdBlock.enabled && AdBlock.navGuard"))
        assertTrue(baris.contains("AdBlock::isTrustedNav"))
        assertFalse(baris.contains("AdBlock::isTrustedLoginNav"))
        assertEquals("susulanHold dihitung sekali saja", 1, Regex("val susulanHold = ").findAll(utama(s)).count())
        // reset hanya tautan sungguhan tidak ditahan; spam klik bukan tautan tidak membatalkan
        assertTrue(s.contains("if (view != null && request.hasGesture() && onLink && !request.isRedirect && !hold && !shapeHold && !hijackHold && !chainHold && !susulanHold) {"))
        // jalur POST tak tercatat dinilai di PageEvents sesudah rantai tab tujuan
        val e = AkarSumber.berkas("browser/page/PageEvents.kt").readText()
        val tujuan = e.indexOf("tabHijack.destChainStartedHeld(")
        val post = e.indexOf("susulan.startedHeld(")
        assertTrue("startedHeld susulan sesudah rantai", tujuan >= 0 && post > tujuan)
        assertTrue(e.contains("AdBlock.noteNav(url, false, false, false, TahanSusulan.LABEL, incognito = host.curTab().incognito)"))
    }

    // r2: sesudah newTab, `web` sudah milik tab baru; Buka harus mematikan pengawasan tab ASAL.
    @Test fun bukaSpandukMematikanPengawasanTabAsal() {
        val f = AkarSumber.berkas("browser/BrowserActivity.kt").readText()
            .substringAfter("private fun openBlockedPopup()").substringBefore("private fun updateNav()")
        val kunci = f.indexOf("val asal = System.identityHashCode(web)")
        val buka = f.indexOf("tabOps.newTab(u")
        assertTrue("kunci asal dibaca sebelum newTab", kunci >= 0 && kunci < buka)
        assertTrue(f.indexOf("tahanSusulan.userTookOver(asal)") > buka)
    }

    // v0.36.599: fallback intent:// (Telegram tanpa app + penyelamatan FB) dinilai vonis navigasi yang sama
    // sebelum loadUrl; dulu cukup lolos daftar host lalu ditandai sudah dinilai, jalan tikus sesudah TAHAN.
    @Test fun fallbackIntentDinilaiSebelumDimuat() {
        val s = badan()
        // dua pintu muat fallback sama-sama lewat fallbackHeld lebih dulu
        val gerbangTg = s.indexOf("!fallbackHeld(view, back, gesture, request?.isRedirect == true, raw)")
        val muatTg = s.indexOf("view.loadUrl(back)")
        val gerbangFb = s.indexOf("!fallbackHeld(view, web, gesture, request.isRedirect, raw)")
        val muatFb = s.indexOf("view.loadUrl(web)")
        assertTrue("sumber tidak ketemu", gerbangTg >= 0 && muatTg > gerbangTg && gerbangFb >= 0 && muatFb > gerbangFb)
        // helper-nya menjalankan kelima vonis dengan urutan blok http(s): TAHAN, pola, bajak, rantai, susulan
        val fn = s.substringAfter("private fun fallbackHeld(").substringBefore("private fun debounce(")
        val tahan = fn.indexOf("AdBlock.shouldHoldNav(url, host.pageHost, onLink, gesture, redirect)")
        val pola = fn.indexOf("val shapeHold = ")
        val bajak = fn.indexOf("val hijackHold = ")
        val rantai = fn.indexOf("val chainHold = ")
        val susulan = fn.indexOf("val susulanHold = ")
        assertTrue("vonis tidak ketemu", tahan >= 0 && pola > tahan && bajak > pola && rantai > bajak && susulan > rantai)
        // TAHAN dari fallback memasang pengawasan susulan; ketukan tautan app dihitung tautan sungguhan
        assertTrue(fn.contains("if (hold || shapeHold) susulan.noteTahan(System.identityHashCode(view), host.pageHost)"))
        assertTrue(fn.contains("TapTarget.onAppLink(hit.type, href)"))
        // yang ditahan jadi spanduk Buka (atau penutupan bajak), tidak ditandai sudah dinilai di helper
        assertTrue(fn.contains("if (!(hijackHold && host.hijackHeld(view, url))) host.held(url)"))
        assertFalse(fn.contains("markAssessed"))
        // jalur kembar popup target=_blank: fallback dinilai vonis popup, bukan langsung jadi tab
        val pop = AkarSumber.berkas("browser/shell/PopupWindows.kt").readText()
        val vonis = pop.indexOf("val backVerdict = ")
        val tab = pop.indexOf("page.openTab(back, openerKey, openerIncognito, openerGen)")
        assertTrue("vonis popup sebelum tab", vonis >= 0 && tab > vonis)
        // v0.36.614: fallback popup tidak lagi dinilai onLink/onAppLink generik; anchor aplikasi harus
        // yang sama, vonis TAB lewat burst, dan tab fallback mengonfirmasi pengawasan pembuka
        assertFalse(pop.contains("onLink || onAppLink"))
        assertTrue(pop.contains("AppLink.sameAnchor(hit.type, hitExtra, app)"))
        assertTrue(pop.contains("val burstHeld = back != null"))
        assertTrue(pop.contains("tabHijack.confirmPopup(openerKey)"))
        assertTrue(pop.contains("page.showBlocked(back, openerIncognito, openerGen)"))
    }

    // v0.36.602: pelempar torrent. Magnet hanya dilempar kalau anchor yang diketuk magnet yang sama;
    // popup skrip dan unduhan .torrent tidak boleh melempar user ke app torrent sendiri.
    @Test fun pelemparTorrentWajibKetukanSungguhan() {
        val s = badan()
        assertTrue(s.contains("AppLink.sameAnchor(hit.type, anchorHref, it)"))
        assertTrue(s.contains("else R.string.br_browser_telegram_missing"))
        val pop = AkarSumber.berkas("browser/shell/PopupWindows.kt").readText()
        assertTrue(pop.contains("AppLink.sameAnchor(hit.type, hitExtra, app)"))
        assertTrue(pop.contains("\"POPUP-SKRIP\""))
        // r2: ketiga pintu memakai href tautan, bukan extra mentah (gambar bertautan)
        assertTrue(pop.contains("AppLink.anchorHref(it, hit)"))
        assertTrue(AkarSumber.berkas("browser/shell/LinkPanel.kt").readText().contains("AppLink.anchorHref(web(), r)"))
        val dl = AkarSumber.berkas("browser/sniff/HitDownloads.kt").readText()
        val cek = dl.indexOf("MediaSniffer.isTorrentDownload(url, mime, disposition)")
        val langsung = dl.indexOf("if (direct && page.takeAutoStart())")
        assertTrue("cek torrent sebelum unduh langsung", cek >= 0 && langsung > cek)
        assertTrue(dl.contains("AppLink.openTorrentFile(activity, url)"))
    }

    // v0.36.621 (M7 sisa): pintu samping memasang pengawasan susulan sekelas TAHAN/BLOK/pola:
    // popup app-link skrip + fallback ditahan/BLOK, SKEMA-TOLAK bukan ketukan anchor sah,
    // POST host iklan dikenal, dan BLOK/pola tab latar.
    @Test fun pintuSampingMemasangPengawasanSusulan() {
        val s = badan()
        assertTrue(s.contains("label == \"SKEMA-TOLAK\""))
        assertTrue(s.contains("TapTarget.isAnchor(hit.type) && anchorHref == raw"))
        // r2: teks mailto/tel EMAIL/PHONE_TYPE extra tanpa skema juga ketukan sah
        assertTrue(s.contains("TapTarget.schemeTap(hit.type, hit.extra, raw)"))
        val pop = AkarSumber.berkas("browser/shell/PopupWindows.kt").readText()
        // v0.36.635: susulan sementara sejak create(); vonis mengonfirmasi/membatalkan, noteTahan
        // langsung hanya gagal attach profil penyamaran
        assertEquals("noteTahan popup langsung: gagal attach penyamaran",
            1, Regex("susulan\\.noteTahan\\(openerKey, openerHost\\)").findAll(pop).count())
        assertTrue(pop.contains("susulan.beginPopup(openerKey, openerHost)"))
        assertTrue(pop.contains("susulan.confirmPopup(openerKey)"))
        assertTrue(pop.contains("susulan.cancelPopup(openerKey)"))
        // v0.36.631: popup tanpa ketukan + popup kosong memasang pengawasan susulan
        assertTrue(pop.contains("susulan.noteTahan(System.identityHashCode(view), openerHost0)"))
        assertTrue(pop.contains("\"POPUP-KOSONG\""))
        val e = AkarSumber.berkas("browser/page/PageEvents.kt").readText()
        val blokPost = e.indexOf("AdBlock.shouldBlock(url, AdBlock.hostOf(host.pageUrl))")
        val polaPost = e.indexOf("NavGuard.shapeHeld(url, AdBlock.hostOf(host.pageUrl)")
        assertTrue("POST BLOK sebelum pola", blokPost >= 0 && polaPost > blokPost)
        val a = AkarSumber.berkas("browser/BrowserActivity.kt").readText()
        assertEquals("noteTahan tab latar: heldNav + heldStarted",
            2, Regex("tahanSusulan\\.noteTahan\\(key, pageHostLatar\\)").findAll(a).count())
        assertTrue(a.contains("NavGuard.shapeHeld(url, pageHostLatar"))
        // r2: heldNav bajak sebelum BLOK/pola, sama POST heldStarted, supaya hijackHeld tetap
        // menutup tab asal dan memindah jejak walau tujuan host iklan terdaftar
        val nav = a.indexOf("private fun heldNav(")
        val mulai = a.indexOf("private fun heldStarted(", nav)
        val badanNav = a.substring(nav, mulai)
        val bajak = badanNav.indexOf("tabHijack.heldBackground(")
        val blok = badanNav.indexOf("AdBlock.shouldBlock(url, pageHostLatar)")
        assertTrue("bajak < BLOK di heldNav", bajak >= 0 && blok > bajak)
        assertTrue(badanNav.contains("hijackHeld(v, url)"))
        // v0.36.631: rantai tab tujuan dinilai di latar juga, GET dan POST, sesudah bajak
        assertTrue(badanNav.contains("tabHijack.destChainHeld("))
        assertTrue(badanNav.contains("tabHijack.markChainAssessed(key, url)"))
        val badanMulai631 = a.substring(mulai, a.indexOf("private fun hijackHeld(", mulai))
        assertTrue(badanMulai631.contains("tabHijack.destChainStartedHeld("))
        assertTrue(badanMulai631.indexOf("tabHijack.destChainStartedHeld(") < badanMulai631.indexOf("tahanSusulan.startedHeld("))
        // r2: restoreState (ganti tab + awal) ditandai sudah dinilai, tab host terdaftar
        // pilihan user tidak kena BLOK/pola POST
        assertEquals(2, Regex("markRestoredAssessed\\(").findAll(a).count() - 1) // definisi + 2 pemanggil dikurangi definisi
        assertTrue(a.contains("markRestoredAssessed(w, t.url)"))
        assertTrue(a.contains("markRestoredAssessed(this@BrowserActivity.web, curTab().url)"))
    }
}
