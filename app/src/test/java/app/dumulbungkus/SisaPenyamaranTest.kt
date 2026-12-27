package app.dumulbungkus

import android.net.Uri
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
        assertTrue(sheet.contains("previewReport(report, host, incognito)"))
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
        assertTrue(dialog.contains("val incognito = context().incognito"))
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

    // v0.36.661: nama lama assertEquals2 menipu (isinya cek minimal dua kali, bukan sama dengan dua)
    private fun assertMunculMinimalDuaKali(text: String, needle: String) {
        assertTrue(needle, text.split(needle).size - 1 >= 2)
    }
}
