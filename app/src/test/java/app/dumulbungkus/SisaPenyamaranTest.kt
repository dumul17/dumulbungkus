package app.dumulbungkus

import android.database.Cursor
import android.net.Uri
import app.dumulbungkus.download.FolderSink
import app.dumulbungkus.download.SafFinal
import java.io.ByteArrayInputStream
import java.lang.reflect.Proxy
import app.dumulbungkus.core.ShareInfo
import app.dumulbungkus.download.CapturedStart
import app.dumulbungkus.download.PendingDialog
import app.dumulbungkus.download.ResumeCtx
import app.dumulbungkus.download.ResumeState
import app.dumulbungkus.download.ResumeUi
import app.dumulbungkus.download.RetryPlan
import app.dumulbungkus.download.RetryState
import app.dumulbungkus.download.tulisBalikSlot
import app.dumulbungkus.storage.ResumeRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.36.567: sisa penyamaran sesudah 566 — catatan Diagnosa menyensor alamat penyamaran (dikunci perilaku
 * di NavHoldTest), popup ditahan dari tab penyamaran dilupakan saat sesi berakhir, dan tab penuh beda
 * mode tidak membuang popup yang ditahan. Jalur Android-nya dikunci dari teks sumber.
 */
class SisaPenyamaranTest {
    private val asing = mutableListOf<String>()

    private fun kursor(adaBaris: Boolean, isi: Long?) = Proxy.newProxyInstance(
        Cursor::class.java.classLoader, arrayOf(Cursor::class.java)
    ) { _, m, _ ->
        when (m.name) {
            "moveToFirst" -> adaBaris
            "isNull" -> isi == null
            "getLong" -> isi ?: 0L
            "close" -> null
            else -> { asing += m.name; error(m.name) }
        }
    } as Cursor

    private fun kosong(adaBaris: Boolean, isi: Long?): Boolean {
        val hasil = SafFinal.terbuktiKosong { kursor(adaBaris, isi) }
        assertTrue("baris=$adaBaris isi=$isi: Cursor.$asing belum dipalsukan", asing.isEmpty())
        return hasil
    }

    @Test fun ukuranSinkPagarTeks() {
        val s = AkarSumber.berkas("download/FolderSink.kt").readText()
        assertEquals(1, Regex("""OpenableColumns\.SIZE""").findAll(s).count())
        assertFalse(Regex("""length\(\)\s*(<=|==)\s*0L""").containsMatchIn(s))
        assertTrue(s.contains("if (ukuran(baru) != 0L) throw failure()"))
    }

    @Test fun prefixDanIsiSamaTerbukti() {
        fun s(x: String) = { ByteArrayInputStream(x.toByteArray()) }
        val abc = "abc".toByteArray()
        assertTrue(FolderSink.prefixSama(s("ab"), 2, abc))
        assertFalse(FolderSink.prefixSama(s("a"), 2, abc))
        assertFalse(FolderSink.prefixSama(s("xx"), 2, abc))
        assertFalse(FolderSink.prefixSama({ null }, 0, abc))
        assertFalse(FolderSink.isiSama(null, null, s(""), s("")))
        assertFalse(FolderSink.isiSama(2, 2, s("ab"), s("ax")))
        assertTrue(FolderSink.isiSama(2, 2, s("ab"), s("ab")))
    }

    @Test fun prefixDibacaPerPotongan() {
        val whole = ByteArray(200_000) { (it % 251).toByte() }
        var maks = 0
        fun s(b: ByteArray) = { object : ByteArrayInputStream(b) {
            override fun read(a: ByteArray, o: Int, n: Int): Int {
                maks = maxOf(maks, n)
                return super.read(a, o, n)
            }
        } }
        assertTrue(FolderSink.prefixSama(s(whole), 200_000, whole))
        val beda = whole.copyOf().also { it[150_000] = -1 }
        assertFalse(FolderSink.prefixSama(s(beda), 200_000, whole))
        assertTrue(maks <= 64 * 1024)
    }

    @Test fun berhentiDiPotonganPertama() {
        val a = ByteArray(200_000)
        val b = a.copyOf().also { it[0] = 1 }
        var terbaca = 0
        fun s(x: ByteArray) = { object : ByteArrayInputStream(x) {
            override fun read(d: ByteArray, o: Int, n: Int) =
                super.read(d, o, n).also { if (it > 0) terbaca += it }
        } }
        assertFalse(FolderSink.prefixSama(s(b), 200_000, a))
        assertTrue(terbaca <= 64 * 1024)
        terbaca = 0
        assertFalse(FolderSink.isiSama(200_000, 200_000, s(a), s(b)))
        assertTrue(terbaca <= 128 * 1024)
    }

    @Test fun pintu745TerbuktiKosong() {
        fun bersih(s: String) = s
            .replace(Regex("""(?ms)^\s*/\*.*?\*/"""), "")
            .replace(Regex("""(?m)^\s*//.*$"""), "")
        val clip = bersih(AkarSumber.berkas("ui/BerkasClip.kt").readText())
        assertTrue(clip.contains("if (!SafFinal.terbuktiKosongUri(ctx, dst)) return null"))
        assertTrue(clip.contains("if (isi == null || isi.isNotEmpty()) return null"))
        val convert = bersih(AkarSumber.berkas("ui/BerkasConvert.kt").readText())
        assertEquals(2, Regex("""terbuktiKosongUri""").findAll(convert).count())
        val zip = bersih(AkarSumber.berkas("download/AutoZipFlow.kt").readText())
        assertEquals(4, Regex("""terbuktiKosongUri""").findAll(zip).count())
        fun jaga(src: String, dari: String, cek: String, vararg bahaya: String) {
            val a = src.indexOf(dari)
            assertTrue("pintu hilang: $dari", a >= 0)
            val c = src.indexOf(cek, a)
            for (b in bahaya) {
                assertTrue("cek harus sebelum $b", c >= 0 && src.indexOf(b, a) > c)
            }
        }
        val kosong = "if (!SafFinal.terbuktiKosongUri(ctx, dst)) return"
        jaga(clip, "createDocument(r, destParent, mime, dirName)",
            "if (isi == null || isi.isNotEmpty()) return null",
            "try {", "copyManual(ctx, tree, k.docId")
        jaga(clip, "createDocument(r, destParent, \"application/octet-stream\"",
            kosong, "try {", "openOutputStream(")
        jaga(convert, "fun remuxEntry(", kosong, "deleteDocument(", "TsRemux.remux(")
        jaga(convert, "fun audioEntry(", kosong, "deleteDocument(", "AudioExtract.extract(")
        assertEquals(2, Regex("""createDocument\(""").findAll(clip).count())
        assertEquals(2, Regex("""createDocument\(""").findAll(convert).count())
    }

    @Test fun hanyaNolTerbuktiYangBolehDitulis() {
        assertTrue("isi 0 harus boleh", kosong(true, 0L))
        assertFalse("query melempar", SafFinal.terbuktiKosong { throw SecurityException() })
        assertFalse("query null", SafFinal.terbuktiKosong { null })
        assertFalse("tanpa baris", kosong(false, 0L))
        assertFalse("SIZE null", kosong(true, null))
        assertFalse("sudah berisi", kosong(true, 5L))
    }


    @Test fun wipePenyamaranMelupakanPopupDitahan() {
        val ops = AkarSumber.berkas("browser/tab/TabOps.kt").readText()
        assertTrue(ops.contains("if (tabs.none { it.incognito }) { Incognito.wipe(a); host.incognitoWiped() }"))
        val tabs = AkarSumber.berkas("browser/tab/IncognitoTabs.kt").readText()
        val wipe = tabs.indexOf("Incognito.wipe(activity)")
        assertTrue("exit penyamaran memberi tahu activity", wipe >= 0 && tabs.indexOf("host.incognitoWiped(tokens)", wipe) > wipe)
        val act = AkarSumber.berkas("browser/BrowserActivity.kt").readText()
        assertTrue(act.contains("override fun incognitoWiped() = forgetIncognitoPopup()"))
        val lupa = act.substring(act.indexOf("private fun forgetIncognitoPopup()"), act.indexOf("private fun openBlockedPopup()"))
        assertTrue(lupa.contains("if (lastBlockedPopupIncognito)"))
        assertTrue(lupa.contains("lastBlockedPopup = null"))
        assertTrue(lupa.contains("popup?.forgetIncognito()"))
        // popup tab biasa tidak ikut dibuang saat sesi penyamaran berakhir
        assertFalse(lupa.contains("else"))
    }

    @Test fun tabPenuhBedaModeTidakMembuangPopupDitahan() {
        val ops = AkarSumber.berkas("browser/tab/TabOps.kt").readText()
        assertTrue(ops.contains("fun newTab(url: String? = null, fromLink: Boolean = false, incognito: Boolean = host.curTab().incognito, popup: Boolean = false, forceNew: Boolean = false): Boolean"))
        assertTrue(ops.contains("if (url != null && incognito == host.curTab().incognito) { host.go(url); return true }"))
        assertTrue(ops.contains("return false"))
        val act = AkarSumber.berkas("browser/BrowserActivity.kt").readText()
        val buka = act.substring(act.indexOf("private fun openBlockedPopup()"), act.indexOf("private fun updateNav()"))
        // alamat hanya dibuang sesudah terbukti terbuka
        val coba = buka.indexOf("if (tabOps.newTab(u, fromLink = true, incognito = lastBlockedPopupIncognito))")
        assertTrue(coba >= 0 && buka.indexOf("lastBlockedPopup = null", coba) > coba)
        val sheet = AkarSumber.berkas("browser/ads/AdblockSheet.kt").readText()
        assertTrue(sheet.contains("if (page.openBlocked(u, uIncognito) && lastBlockedPopup == u && page.lastBlockedPopupIncognito == uIncognito) lastBlockedPopup = null"))
    }

    // v0.36.574 (BV1): generasi sesi naik tiap wipe dan dicek di jalur async popup/bajakan;
    // tab asal held tidak ditemukan = fail-closed, bukan tebak mode tab aktif
    @Test fun popupAsyncSesiBerakhirDibuang() {
        val act = AkarSumber.berkas("browser/BrowserActivity.kt").readText()
        val lupa = act.substring(act.indexOf("private fun forgetIncognitoPopup()"), act.indexOf("private fun openBlockedPopup()"))
        assertTrue("wipe menaikkan generasi", lupa.contains("incognitoGen++"))
        assertTrue(act.contains("if (!KonteksBasi.sesiSegar(incognito, gen, incognitoGen)) return"))
        assertTrue("fallback held tidak menebak tab aktif", !act.contains("?: curTab().incognito"))
        assertTrue(act.contains("val openerIncognito = openerTab?.incognito ?: true"))
        val win = AkarSumber.berkas("browser/shell/PopupWindows.kt").readText()
        assertTrue(win.contains("val openerGen = page.incognitoGen"))
        assertTrue(win.contains("KonteksBasi.sesiSegar(openerIncognito, openerGen, page.incognitoGen)"))
    }

    // v0.36.574 (BV2): sheet membawa pasangan alamat+mode yang ditangkap bersama, bukan global saat diklik
    @Test fun sheetMembawaPasanganAlamatMode() {
        val sheet = AkarSumber.berkas("browser/ads/AdblockSheet.kt").readText()
        assertTrue(sheet.contains("val uIncognito = page.lastBlockedPopupIncognito"))
        assertTrue(sheet.contains("fun openBlocked(url: String, incognito: Boolean): Boolean"))
        val act = AkarSumber.berkas("browser/BrowserActivity.kt").readText()
        assertTrue(act.contains("override fun openBlocked(url: String, incognito: Boolean) = tabOps.newTab(url, fromLink = true, incognito = incognito)"))
    }

    @Test fun semuaCatatanNavigasiMembawaModeAsal() {
        // tiap noteNav beralamat wajib menyebut mode tab asalnya; satu-satunya pengecualian placeholder Privacy
        for (rel in listOf(
            "browser/page/NavGuard.kt", "browser/page/PageEvents.kt", "browser/shell/PopupWindows.kt",
            "browser/shell/PopupBar.kt", "browser/BrowserActivity.kt",
        )) {
            val s = AkarSumber.berkas(rel).readText()
            for (line in s.lines().filter { "AdBlock.noteNav(" in it }) {
                assertTrue("$rel: $line", "incognito" in line)
            }
        }
    }

    // v0.36.656 (M5+M6): memori adblock per situs dari penyamaran wajib persetujuan permanen eksplisit,
    // diagnosa dipratinjau sebelum berkas ditulis dan sisa cache penyamarannya dibuang saat wipe
    @Test fun memoriAdblockDanDiagnosaPenyamaranDigebang() {
        val sheet = AkarSumber.berkas("browser/ads/AdblockSheet.kt").readText()
        assertTrue(sheet.contains("val incognito = page.incognito"))
        assertTrue(sheet.contains("confirmPermanent(incognito, R.string.br_ad_permanent_allow_msg, host, apply)"))
        assertTrue(sheet.contains("confirmPermanent(incognito, R.string.br_ad_permanent_keep_msg, host)"))
        assertTrue(sheet.contains("previewReport(report, host, incognito, watch, AdBlock.listTest)"))
        // v0.36.776: tombol ekspor HostWatch hanya tab biasa + ada data, snapshot penyamaran kosong
        assertTrue(sheet.contains("if (!incognito && watch.isNotEmpty())"))
        assertTrue(sheet.contains("val watch = if (incognito) emptyList() else HostWatch.snapshot()"))
        // memori global tab biasa tidak ikut laporan penyamaran; halaman berubah = batal dengan toast
        assertTrue(sheet.contains("navReport = if (incognito) \"(disembunyikan di penyamaran)\" else AdBlock.navReport()"))
        assertTrue(sheet.contains("fbReport = if (incognito) \"(disembunyikan di penyamaran)\" else FbSkeleton.report()"))
        assertTrue(sheet.contains("R.string.br_ad_diag_stale"))
        assertTrue(sheet.contains("DiagReport.fileName(host, stamp, incognito)"))
        // berkas hanya ditulis dari tombol Bagikan di pratinjau, bukan langsung sesudah laporan jadi
        val preview = sheet.substring(sheet.indexOf("private fun previewReport"), sheet.indexOf("private fun shareReport"))
        assertTrue(preview.contains("shareReport(report, host, incognito)"))
        assertFalse(sheet.contains("shareReport(report)"))
        val picker = AkarSumber.berkas("browser/ads/AdPicker.kt").readText()
        assertTrue(picker.contains("if (incognito && checked.any { it })"))
        assertTrue(picker.contains("R.string.br_ad_permanent_pick_msg"))
        val act = AkarSumber.berkas("browser/BrowserActivity.kt").readText()
        assertTrue(act.contains("AdPicker(this, { web }, { pageUrl }, { onStart }, { tabContext() })"))
        val inc = AkarSumber.berkas("browser/tab/Incognito.kt").readText()
        assertTrue(inc.contains("fun wipe(ctx: Context? = null): Boolean"))
        assertTrue(inc.contains("it.name.startsWith(\"diagnosa-penyamaran-\")"))
    }

    // v0.36.657 (M7): tanpa MULTI_PROFILE tab penyamaran ditolak di semua pintu, tidak diturunkan jadi tab
    // biasa dan alamat privatnya tidak dimuat/dicatat
    @Test fun tabPenyamaranTanpaProfilDitolak() {
        val tabs = AkarSumber.berkas("browser/tab/IncognitoTabs.kt").readText()
        assertTrue(tabs.contains("if (Incognito.supported())"))
        assertTrue(tabs.contains("R.string.br_incognito_cookie_msg"))
        assertFalse("dialog tanpa profil tidak boleh menawarkan lanjut", tabs.contains("br_incognito_continue"))
        assertFalse(tabs.contains("cookie-nya tercampur"))
        // gerbang tengah: popup/link warisan mode/popup ditahan ikut tertolak, alamat tidak jatuh ke tab biasa
        val ops = AkarSumber.berkas("browser/tab/TabOps.kt").readText()
        val guard = ops.indexOf("if (incognito && !Incognito.supported())")
        assertTrue(guard >= 0 && guard < ops.indexOf("BrowserStore.tabs.add", guard))
        assertTrue(ops.contains("R.string.br_browser_incognito_unavailable"))
        // r2: profil ditolak saat WebView dibuat = balik ke tab pembuka dan newTab lapor gagal,
        // supaya alamat "Buka popup yang diblokir" tidak ikut terbuang
        val asal = ops.indexOf("val asal = host.curTab()")
        assertTrue(asal >= 0 && asal < ops.indexOf("host.freezeCurrent", asal))
        assertTrue(ops.contains("val jadi = baru in BrowserStore.tabs"))
        assertTrue(ops.contains("if (!jadi) switchTab(BrowserStore.tabs.indexOf(asal))"))
        assertTrue(ops.contains("return jadi"))
        // tab hidup yang profilnya gagal ditutup tanpa memuat alamat/keadaan beku, bukan dibalik jadi biasa
        val act = AkarSumber.berkas("browser/BrowserActivity.kt").readText()
        assertFalse(act.contains("downgradeIncognito"))
        assertFalse(act.contains("t.incognito = false"))
        assertTrue(act.contains("if (t.incognito && !Incognito.supported())"))
        assertTrue(act.contains("rejectIncognitoTab(t, null)"))
        assertTrue(act.contains("onNoProfile = { profileRejected = true }"))
        assertTrue(act.contains("rejectIncognitoTab(t, w)"))
        assertTrue(act.contains("onNoProfile = { rejectStartupIncognito(curTab()) }"))
        // startup membuang tab penyamaran sisa versi lama dan alamat luar tidak melahirkan tab penyamaran baru
        val startup = AkarSumber.berkas("browser/BrowserStartup.kt").readText()
        assertTrue(startup.contains("if (!Incognito.supported() && BrowserStore.tabs.any { it.incognito })"))
        assertTrue(startup.contains("BrowserStore.tabs.removeAll { it.incognito }"))
        assertTrue(startup.contains("val inc = if (forceNormal || !Incognito.supported()) false else host.curTab().incognito"))
        // popup sementara tetap preseden yang sama: profil gagal = ditolak
        val win = AkarSumber.berkas("browser/shell/PopupWindows.kt").readText()
        assertTrue(win.contains("if (openerIncognito && !Incognito.attachTmp(tmp))"))
    }

    // v0.36.658: thumbnail temuan penyamaran tidak fallback ke WebGet profil biasa, cache memorinya
    // terpisah dan dibuang saat wipe; thumbnail Grab penyamaran tidak masuk cache Coil
    @Test fun thumbnailPenyamaranTidakMemakaiProfilBiasaAtauCachePermanen() {
        val dialog = AkarSumber.berkas("browser/sniff/HitListDialog.kt").readText()
        assertTrue(dialog.contains("val ctx = context()"))
        assertTrue(dialog.contains("val incognito = ctx.incognito"))
        assertTrue(dialog.contains("if (!incognito) WebGet.attach"))
        assertTrue(dialog.contains("HitThumbs.load(probeClient, h.key, h.url, headers, h.kind == SniffKind.HLS, incognito)"))
        val thumbs = AkarSumber.berkas("browser/sniff/HitThumbs.kt").readText()
        assertTrue(thumbs.contains("if (r.code == 403 && !incognito) return webBytes"))
        assertTrue(thumbs.contains("if (r.code == 403 && !incognito) return webSlice"))
        assertTrue(thumbs.contains("private fun cacheKey(key: String, incognito: Boolean)"))
        assertTrue(thumbs.contains("if (!incognito || gen == incognitoGen) cache.put(ck, out)"))
        val inc = AkarSumber.berkas("browser/tab/Incognito.kt").readText()
        assertTrue(inc.contains("HitThumbs.clearIncognito()"))
        val tree = AkarSumber.berkas("ui/TreeItems.kt").readText()
        assertTrue(tree.contains(".diskCachePolicy(if (incognito) CachePolicy.DISABLED else CachePolicy.ENABLED)"))
        assertTrue(tree.contains(".memoryCachePolicy(if (incognito) CachePolicy.DISABLED else CachePolicy.ENABLED)"))
        val screen = AkarSumber.berkas("ui/UnduhScreen.kt").readText()
        assertTrue(screen.contains("incognito = chk.incognito"))
        val win = AkarSumber.berkas("browser/shell/PopupWindows.kt").readText()
        assertTrue(win.contains("{ AdBlock.spamSite(openerHost) }"))
    }

    // v0.36.660: artefak biasa tidak dipakai penyamaran — AutoZip tidak memakai zip lama catatan
    // biasa, chip Beranda tidak menilainya, folder tidak melewati/memindah file lama, catatan
    // HLS penyamaran namespace memori saja dan tidak mewarisi catatan lama
    @Test fun artefakBiasaTidakDipakaiPenyamaran() {
        val auto = AkarSumber.berkas("download/AutoZipFlow.kt").readText()
        assertTrue(auto.contains("prepareAutoZip(dir, name, link, sized, keep, privateGrab)"))
        assertTrue(auto.contains("if (incognito) emptyList() else Sessions.load(ctx)"))
        val scan = AkarSumber.berkas("download/ShareScan.kt").readText()
        assertTrue(scan.contains("if (incognito) ScanRaw.Empty"))
        val vm = AkarSumber.berkas("ui/MainViewModel.kt").readText()
        assertTrue(vm.contains("busyZips, incognito)"))
        val sink = AkarSumber.berkas("download/FolderSink.kt").readText()
        assertTrue(sink.contains("override fun resumePrivate(): Boolean = !ledger"))
        assertMunculMinimalDuaKali(sink, "if (!ledger) return false")
        assertTrue(sink.contains("target = freeNumbered(dir, finalName)"))
        val gate = AkarSumber.berkas("download/BeginGate.kt").readText()
        assertTrue(gate.contains("toFolder && !incognito && !clashAsked"))
        val hls = AkarSumber.berkas("download/HlsTransport.kt").readText()
        assertTrue(hls.contains("if (privateResume) HlsIndex.privateKey(it) else it"))
        assertTrue(hls.contains("if (!privateResume && e.done > 0L"))
        val svc = AkarSumber.berkas("download/DownloadService.kt").readText()
        assertMunculMinimalDuaKali(svc, "privateResume = DownloadHub.planIncognito")
    }

    // v0.36.661: batch slot+dialog+wipe — tulis-balik slot gagal persiapan wajib cek kepemilikan,
    // dialog keputusan baru semuanya lewat antrean offer, wipe profil yang ditolak ganti nama generasi
    @Test fun slotDialogWipeTidakSalingTimpa() {
        // tiga situs tulis-balik memakai satu helper bercek kepemilikan, tidak ada tulis slot mentah lagi
        val start = AkarSumber.berkas("download/StartFlow.kt").readText()
        assertTrue(start.contains("fun CapturedStart.tulisBalikSlot(resumeState: ResumeState, retryState: RetryState): Boolean"))
        assertTrue(start.contains("if (!mine.tulisBalikSlot(resumeState, retryState))"))
        assertFalse(start.contains("resumeState.resumeCtx = mine.ctx"))
        val auto = AkarSumber.berkas("download/AutoZipFlow.kt").readText()
        assertMunculMinimalDuaKali(auto, "if (!mine.tulisBalikSlot(resumeState, retryState))")
        assertFalse(auto.contains("resumeState.resumeCtx = mine.ctx"))
        assertFalse(auto.contains("retryState.retryInfo = mine.retry"))
        // dialog keputusan baru tidak ada yang menimpa current, di semua berkas alur
        for (rel in listOf(
            "download/BeginGate.kt", "download/ResumeFlow.kt", "download/ResumeFolder.kt",
            "download/StartFlow.kt", "download/OldZipCleanup.kt", "download/QueueControl.kt",
        )) {
            val code = AkarSumber.berkas(rel).readText()
            assertFalse(rel, code.contains("dialogs.current = PendingDialog"))
        }
        val gate = AkarSumber.berkas("download/BeginGate.kt").readText()
        assertTrue(gate.contains("dialogs.offer(PendingDialog.Mp4("))
        assertTrue(gate.contains("dialogs.offer(PendingDialog.Wifi("))
        val host = AkarSumber.berkas("ui/ComposeHostActivity.kt").readText()
        assertTrue(host.contains("vm.offerDialog(back)"))
        // wipe ditolak tidak menolak tab berikutnya: generasi nama naik, sesi baru profil bersih
        val inc = AkarSumber.berkas("browser/tab/Incognito.kt").readText()
        assertTrue(inc.contains("gen++"))
        assertFalse(inc.contains("wipeDebt"))
        assertTrue(inc.contains("getOrCreateProfile(nama())"))
        assertTrue(inc.contains("setProfile(w, nama())"))
        assertTrue(inc.contains("fun attachTmp(w: WebView): Boolean"))
        assertTrue(inc.contains("for (kill in tmpViews.values.toList())"))
        val win = AkarSumber.berkas("browser/shell/PopupWindows.kt").readText()
        assertTrue(win.contains("Incognito.onWipeTmp(tmp) { done = true; killTmp() }"))
        assertTrue(win.contains("Incognito.forgetTmp(tmp)"))
    }

    // perilaku tulis-balik slot: milik sendiri/kosong boleh, milik unduhan lain tidak ditimpa
    @Test fun tulisBalikSlotHanyaMilikSendiriAtauKosong() {
        val info = ShareInfo("judul", emptyList())
        val ctxA = ResumeCtx("link-a", info, "judul", incognito = true)
        val ctxB = ResumeCtx("link-b", info, "judul", incognito = false)
        val mine = CapturedStart(ctxA, null, "a.zip", null, null)

        val masihMilik = SlotPalsu().apply { resumeCtx = ctxA; redoName = "a.zip" }
        assertTrue(mine.tulisBalikSlot(masihMilik, masihMilik))
        assertSame(ctxA, masihMilik.resumeCtx)

        val sudahKosong = SlotPalsu()
        assertTrue(mine.tulisBalikSlot(sudahKosong, sudahKosong))
        assertSame(ctxA, sudahKosong.resumeCtx)
        assertTrue(sudahKosong.redoName == "a.zip")

        val diambilB = SlotPalsu().apply { resumeCtx = ctxB }
        assertFalse(mine.tulisBalikSlot(diambilB, diambilB))
        assertSame("identitas B tidak ditimpa", ctxB, diambilB.resumeCtx)

        val redoB = SlotPalsu().apply { resumeCtx = ctxA; redoName = "b.zip" }
        assertFalse(mine.tulisBalikSlot(redoB, redoB))
        assertTrue(redoB.redoName == "b.zip")
    }

    /** Slot bersama palsu: satu objek memegang ResumeState+RetryState seperti ViewModel produksi. */
    private class SlotPalsu : ResumeState, RetryState {
        override var resumeCtx: ResumeCtx? = null
        override var resumeUi: ResumeUi? = null
        override var pendingResume: ResumeRequest? = null
        override var pendingReselect: ResumeRequest? = null
        override var resumeBack: PendingDialog.ResumeFolder? = null
        override var reselect: ResumeRequest? = null
        override var resumeFolder: Uri? = null
        override var reselectFolder: String = ""
        override var forcePickFolder: Boolean = false
        override fun startResumeJob(req: ResumeRequest, known: ShareInfo?) = Unit
        override fun cancelResumeJob() = Unit
        override var retryInfo: RetryPlan? = null
        override var pendingName: String = ""
        override var redoName: String? = null
        override var redoSource: Uri? = null
        override var redoPlan: RetryPlan? = null
        override var autoMerge: Pair<Uri, String>? = null
    }

    // v0.36.662: karantina warisan .p.part di semua pintu normal + saring nama final
    @Test fun warisanAmbiguDikarantinaSemuaPintuNormal() {
        val sink = AkarSumber.berkas("download/FolderSink.kt").readText()
        assertTrue(sink.contains("private fun legacyQuarantined(name: String): Boolean"))
        assertTrue(sink.contains("identityGet(name)?.trusted != true"))
        // partialSize, validResume, beginFresh, begin, deletePartials semua lewat predikat yang sama
        assertMunculMinimalDuaKali(sink, "legacyQuarantined(name)")
        assertTrue(sink.contains("if (legacyQuarantined(name)) continue"))
        val id = AkarSumber.berkas("download/PartIdentity.kt").readText()
        assertTrue(id.contains(".put(\"v\", 2)"))
        assertTrue(id.contains("o.optInt(\"v\", 0) >= 2"))
        val scan = AkarSumber.berkas("download/ShareScan.kt").readText()
        assertTrue(scan.contains("PartNames.planLegacyAmbiguous(last)"))
        val sisa = AkarSumber.berkas("ui/BerkasSisa.kt").readText()
        assertTrue(sisa.contains("if (PartNames.isLegacyAmbiguous(e.name) && !rec.trusted) continue"))
        assertTrue(sisa.contains("if (PartNames.isLegacyAmbiguous(e.name)) return emptyList()"))
        assertTrue(sisa.contains("if (PartNames.isLegacyAmbiguous(e.name)) continue"))
        val zip = AkarSumber.berkas("download/ZipNames.kt").readText()
        assertTrue(zip.contains("PartNames.safeFinalLeaf"))
        assertTrue(zip.contains("PartNames.reservedNames(n)"))
    }

    // v0.36.681: FolderRemux + SaveFolder (blob/data/Simpan halaman) membawa mode beku:
    // part penyamaran .ppart, nama tidak masuk RemuxLog persisten, tmp .mhtml disapu wipe
    @Test fun remuxDanSimpanBrowserPenyamaranPartPrivatLogGenerik() {
        fun posisi(s: String, penanda: String): Int {
            val i = s.indexOf(penanda)
            assertTrue("hilang: $penanda", i >= 0)
            return i
        }
        val svc = AkarSumber.berkas("download/DownloadService.kt").readText()
        assertTrue(svc.contains("FolderRemux(this@DownloadService, p.convertMp4 && Prefs.autoMp4(this@DownloadService), DownloadHub.planIncognito(p.ledger, p.merge?.incognito), sink::retargetLedger)"))
        val remux = AkarSumber.berkas("download/FolderRemux.kt").readText()
        assertTrue(remux.contains("Boolean = SafFinal.terbuktiKosong {"))
        // Pagar teks saja: menjaga pagar tidak hilang tanpa sengaja, bukan bukti pagar benar.
        // Kata "return" di string/komentar dan kurung bersarang bisa menipu regex ini.
        assertEquals(3, Regex(
            """if \(!terbuktiKosong\(d\)\)\s*(\{[^}]*\breturn\b(?!@)[^}]*\}|throw failure\(\))"""
        ).findAll(remux).count())
        assertTrue(remux.contains("private val private: Boolean"))
        assertTrue(remux.contains("private fun label(name: String): String = if (private) \"(penyamaran)\" else name"))
        // tiga pintu part remux (.ts, .dash gabung, .dash pecah) semuanya privat-beku
        assertTrue(remux.split("SafFinal.partName(").size - 1 == 3)
        assertTrue(remux.split(", private)").size - 1 >= 3)
        assertFalse(remux.contains("SafFinal.partName(outName)"))
        assertFalse(remux.contains("SafFinal.partName(mp4)"))
        assertFalse(remux.contains("SafFinal.partName(final)"))
        // tidak ada baris log yang menginterpolasi nama mentah
        for (line in remux.lines().filter { "RemuxLog." in it || "Log.w(TAG" in it || "Log.i(TAG" in it }) {
            assertFalse(line, "\$name" in line || "\$base" in line || "\$outName" in line || "\$mp4" in line)
        }
        assertTrue(remux.contains("TsRemux.remux(ctx, src.uri, d.uri, src.length(), private, onPct, cancelled)"))
        val ts = AkarSumber.berkas("media/TsRemux.kt").readText()
        assertTrue(ts.contains("private: Boolean,"))
        assertTrue(ts.contains("sumber=(penyamaran)"))
        // SaveFolder: mode wajib disebut pemanggil, sisa .ppart gagal hapus tidak diumumkan
        val save = AkarSumber.berkas("browser/sniff/SaveFolder.kt").readText()
        assertFalse("root.listFiles()" in save) // v0.36.742: gagal baca daftar harus terlihat
        assertTrue(save.contains("if (!SafFinal.terbuktiKosong(ukuran)) return null"))
        assertTrue(save.contains("expectedSize: Long, private: Boolean, write:"))
        assertTrue(save.contains("SafFinal.partName(finalName, private)"))
        assertTrue(save.contains("else if (!private) SafFinal.publish"))
        assertTrue(save.contains("fun writeArchive(app: Context, folder: Uri, tmp: File, base: String, private: Boolean)"))
        // blob: mode beku di antrean dan diteruskan ke data; data langsung dari mode yang ditangkap HitDownloads
        val inline = AkarSumber.berkas("browser/sniff/InlineSaver.kt").readText()
        assertTrue(inline.contains("class BlobJob(val web: WebView, val url: String, val name: String, val incognito: Boolean)"))
        assertTrue(inline.contains("saveBlob(it.web, it.url, it.name, it.incognito)"))
        assertTrue(inline.contains("SaveFolder.writeFinal(app, folder, name, bytes.size.toLong(), incognito)"))
        val hit = AkarSumber.berkas("browser/sniff/HitDownloads.kt").readText()
        assertTrue(hit.contains("inlineSaver.saveDataUrl(url, name, incog)"))
        assertTrue(hit.contains("inlineSaver.saveBlob(origin, url, name, incog)"))
        // Simpan halaman: mode dibekukan sebelum async/pemilih folder, tmp berawalan khusus + disapu wipe
        val page = AkarSumber.berkas("browser/sniff/PageSaver.kt").readText()
        assertTrue(posisi(page, "val incog = frozenIncognito ?: incognito()") < posisi(page, "pickFolder { save(frozenIncognito = incog, frozenWeb = origin) }"))
        assertTrue(page.contains("save(skipRaw = true, frozenIncognito = incog, frozenWeb = origin)"))
        assertTrue(page.contains("\"page-penyamaran-\""))
        assertTrue(page.contains("SaveFolder.writeArchive(app, folder, tmp, base, incog)"))
        assertTrue(page.contains("if (web() !== origin)"))
        assertTrue(page.contains("pickFolder { save(frozenIncognito = incog, frozenWeb = origin) }"))
        assertTrue(ts.contains("\"remux-penyamaran-\""))
        assertTrue(remux.contains("TsRemux.muxDash(ctx, src.uri, parts, d.uri, size, onPct, cancelled, private)"))
        val inc = AkarSumber.berkas("browser/tab/Incognito.kt").readText()
        assertTrue(inc.contains("it.name.startsWith(\"page-penyamaran-\")"))
        assertTrue(inc.contains("it.name.startsWith(\"remux-penyamaran-\")"))
        val act = AkarSumber.berkas("browser/BrowserActivity.kt").readText()
        assertTrue(act.contains("incognito = { curTab().incognito }"))
        // v0.36.681 r2: kurung lambda tidak boleh ketelan komentar di ujung baris yang sama
        assertTrue(svc.contains("sink::retargetLedger) {"))
        for (line in svc.lines()) assertFalse(line, line.contains("//") && line.trimEnd().endsWith("{") && "retargetLedger" in line)
        // v0.36.681 r2: pesan galat remux penyamaran generik, e.message/f.message tidak masuk log
        assertTrue(ts.contains("val pesan = if (private) \"(penyamaran)\" else f.message"))
        assertTrue(ts.contains("val pesan = if (private) \"(penyamaran)\" else e.message.orEmpty()"))
        assertFalse(ts.contains("remux GAGAL: \${f.message}"))
        assertFalse(ts.contains("): \${e.message.orEmpty()}"))
        // v0.36.681 r2: tmp aktif terdaftar sebelum dibuat dan dilewati sapuan wipe
        assertTrue(ts.contains("fun tmpPrivatAktif(): Set<String>"))
        assertTrue(ts.split("tmpPrivatAktif.add(").size - 1 == 2)
        assertTrue(ts.split("tmpPrivatAktif.remove(").size - 1 == 4)
        assertTrue(inc.contains("val aktif = tmpHalamanAktif + TsRemux.tmpPrivatAktif()"))
        assertTrue(inc.contains("&& it.name !in aktif"))
        assertTrue(page.contains("Incognito.tandaiTmpHalaman(tmp.name)"))
        assertTrue(page.split("Incognito.lepasTmpHalaman(tmp.name)").size - 1 == 2)
    }


    // v0.36.682: FrameRef per mode + LinkPanel/Hapus data konteks beku (Medium 4+5+6 sweep v678)
    @Test fun konteksPenyamaranDibekukan682() {
        fun posisi(teks: String, penanda: String): Int {
            val i = teks.indexOf(penanda)
            assertTrue("hilang: $penanda", i >= 0)
            return i
        }
        val frame = AkarSumber.berkas("browser/page/FrameRef.kt").readText()
        assertTrue(frame.contains("private val mapPenyamaran = petaBaru()"))
        assertTrue(frame.contains("fun clearIncognito()"))
        assertTrue(frame.contains("fun headersFor(url: String, pageUrl: String, incognito: Boolean = false)"))
        assertFalse("URL tidak masuk logcat", frame.contains("Log.d"))
        val inc = AkarSumber.berkas("browser/tab/Incognito.kt").readText()
        assertTrue(inc.contains("FrameRef.clearIncognito()"))
        val factory = AkarSumber.berkas("browser/page/WebFactory.kt").readText()
        assertTrue(factory.contains("FrameRef.install(this, incognito)"))
        val panel = AkarSumber.berkas("browser/shell/LinkPanel.kt").readText()
        // konteks ditangkap sebelum hitTest/async teks link, aksi memakai ctx beku
        assertTrue(posisi(panel, "val ctx = context()") < posisi(panel, "requestFocusNodeHref"))
        assertTrue(panel.contains("{ grab(share, ctx, asalUrl) }"))
        assertTrue(AkarSumber.berkas("browser/sniff/SniffViews.kt").readText().contains("frozenPageUrl ?: pageUrl()"))
        assertTrue(panel.contains("{ openTab(url, ctx.incognito) }"))
        assertTrue(panel.contains("{ download(url, ctx, asalUrl) }"))
        assertTrue(posisi(panel, "val asalUrl = pageUrl()") < posisi(panel, "requestFocusNodeHref"))
        val hit = AkarSumber.berkas("browser/sniff/HitDownloads.kt").readText()
        // r2: konteks utuh (mode+gen) + alamat asal dibekukan di pintu link, sebelum cek torrent
        assertTrue(posisi(hit, "val ctx = frozen ?: page.context") < posisi(hit, "MediaSniffer.isTorrentDownload"))
        assertTrue(hit.contains("showTorrentChoice(url, disposition, mime, length, ctx, asalUrl)"))
        assertTrue(hit.contains("val site = Site.of(hostOf(asalUrl))"))
        // r2: put hanya bila sesi sama (gen ikut); beda sesi tidak memanggil put sama sekali,
        // karena put map kosong menghapus titipan lama + aliasnya
        assertTrue(hit.contains("val sesiSama = if (incog) kini.incognito && kini.gen == ctx.gen else !kini.incognito"))
        assertTrue(hit.contains("if (sesiSama) SniffHeaders.put"))
        assertFalse("put kosong menghapus titipan", hit.contains("else emptyMap()"))
        val prompt = AkarSumber.berkas("browser/sniff/DownloadPrompt.kt").readText()
        assertTrue(prompt.contains("val pageHost = PageHost.of(asalUrl)"))
        assertTrue(prompt.contains("download(url, disposition, mime, length, ctx, asalUrl)"))
        val daftar = AkarSumber.berkas("browser/sniff/HitListDialog.kt").readText()
        assertTrue(daftar.contains("enqueue(direct, ctx)"))
        val dialog = AkarSumber.berkas("browser/shell/BrowserDialogs.kt").readText()
        assertTrue(dialog.contains("booleanArrayOf(true, true, !incognito, !incognito, false, false)"))
        assertTrue(dialog.contains("R.string.br_clear_history_normal"))
        val modes = AkarSumber.berkas("browser/page/PageModes.kt").readText()
        assertTrue(posisi(modes, "val inc = context().incognito") < posisi(modes, "BrowserDialogs.clearData(activity, inc)"))
        assertFalse(modes.contains("context().incognito // v0.36.668"))
    }

    // v0.36.685: rantai cookie unduhan penyamaran utuh — tangkapan tujuan+asal sesama situs dari
    // profil penyamaran, titipan memori saja, mesin memakai extractor privat. Nilai cookie
    // tidak pernah masuk log di jalur ini.
    @Test fun rantaiCookiePenyamaran685() {
        fun posisi(teks: String, penanda: String): Int {
            val i = teks.indexOf(penanda)
            assertTrue("hilang: $penanda", i >= 0)
            return i
        }
        val act = AkarSumber.berkas("browser/BrowserActivity.kt").readText()
        val headers = act.substring(posisi(act, "private fun headersFor(url: String, referer: String"))
        assertTrue(headers.contains("val cm = Incognito.cookies(incognito)"))
        assertTrue(headers.contains("RequestHeaders.cookieAsalBoleh(url, it, AdBlock::sameSite)"))
        assertTrue(headers.contains("RequestHeaders.cookieGabungan(listOf(cm.getCookie(url)) + asal.map { cm.getCookie(it) })"))
        assertFalse("tangkapan tujuan saja adalah bug 685", headers.contains("Incognito.cookies(curTab().incognito).getCookie(url),"))
        val inc = AkarSumber.berkas("browser/tab/Incognito.kt").readText()
        // attach + cookies + webStorage: profil penyamaran dibuat/dipakai, bukan jatuh ke biasa
        assertTrue(inc.split("getOrCreateProfile(nama())").size - 1 == 3)
        assertFalse(inc.contains("getProfile(nama())?.cookieManager"))
        assertFalse(inc.contains("getProfile(nama())?.webStorage"))
        val hit = AkarSumber.berkas("browser/sniff/HitDownloads.kt").readText()
        assertTrue(hit.contains("if (sesiSama) SniffHeaders.put(app, h.url, page.headersFor(h.url, h.referer.ifEmpty { halaman }, halaman), memoryOnly = incog)"))
        assertTrue(hit.contains("snapshotFor = { SniffHeaders.snapshot(app, it, memoryOnly = incog) }"))
        val svc = AkarSumber.berkas("download/DownloadService.kt").readText()
        assertTrue(svc.contains("private val privateExtractors = Extractors(this, privateHeaders = true)"))
        assertTrue(svc.contains("if (incogItem.get()) privateExtractors else extractors"))
        val ext = AkarSumber.berkas("extract/Extractor.kt").readText()
        assertTrue(ext.contains("snapshotFor = { SniffHeaders.snapshot(ctx, it, memoryOnly = privateHeaders) }"))
    }

    // v0.36.661: nama lama assertEquals2 menipu (isinya cek minimal dua kali, bukan sama dengan dua)
    private fun assertMunculMinimalDuaKali(text: String, needle: String) {
        assertTrue(needle, text.split(needle).size - 1 >= 2)
    }
}
