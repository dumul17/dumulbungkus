package app.dumulbungkus.download

import app.dumulbungkus.AkarSumber
import app.dumulbungkus.core.RemoteFile
import app.dumulbungkus.core.ShareInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.36.344: coba ulang folder memakai link asal, kartu Unduh penuh ulang hilang sendiri.
 * Bagian murninya diuji langsung; sisanya pagar sumber (butuh Uri/Compose/state antrean).
 */
class RetryOriginTest {
    private fun src(name: String): String {
        return AkarSumber.kt().first { it.name == name }.readText()
    }

    @Test
    fun linkRencanaMenangAtasCatatanSesi() {
        assertEquals("https://asal", DownloadHub.originLink("https://asal", "https://catatan"))
    }

    @Test
    fun linkKosongJatuhKeCatatanBukanKeCekTerakhir() {
        assertEquals("https://catatan", DownloadHub.originLink("", "https://catatan"))
        assertEquals("", DownloadHub.originLink("", null))
    }

    @Test
    fun cobaUlangFolderMembawaKonteksAsal() {
        val start = src("StartFlow.kt")
        assertTrue("originLink(plan.link" in start)
        assertTrue("ctx = ResumeCtx(link, info, title, plan.incognito, lanjutan = true)" in start)
        // service mengisi asal rencana dari pesanan yang barusan jalan
        assertTrue("link = p.link, title = p.label" in src("DownloadService.kt"))
    }

    @Test
    fun kartuUnduhPenuhUlangDibuangSaatMasukAntrean() {
        // identitas kartu gagal dibawa redoFull -> startZip -> gerbang/dialog -> submit
        assertTrue("retryState.redoPlan = plan" in src("StartFlow.kt"))
        assertTrue("retryDone = redoPlan" in src("StartFlow.kt"))
        assertTrue("retryDone = d.retryDone" in src("BeginGate.kt"))
        assertTrue("retryDone = retry ?: retryDone" in src("SubmitFlow.kt"))
        // pembuangnya mengenali kartu gagal, bukan hanya kartu selesai
        assertTrue("(it.state as? DownloadUi.Failed)?.redo !== plan" in src("DownloadHub.kt"))
    }

    @Test
    fun tandaPenyamaranRencanaDanSubmit() {
        // asal penyamaran (ledger=false) atau bahan gabungan penyamaran: rencana tetap penyamaran
        assertTrue(DownloadHub.planIncognito(ledger = false, mergeIncognito = null))
        assertTrue(DownloadHub.planIncognito(ledger = true, mergeIncognito = true))
        assertFalse(DownloadHub.planIncognito(ledger = true, mergeIncognito = false))
        assertFalse(DownloadHub.planIncognito(ledger = true, mergeIncognito = null))
        // pesanan coba ulang: rencana gabungan maupun kartu redo penyamaran sama-sama menular
        assertTrue(DownloadHub.submitIncognito(retryIncognito = true, retryDoneIncognito = null))
        assertTrue(DownloadHub.submitIncognito(retryIncognito = null, retryDoneIncognito = true))
        assertFalse(DownloadHub.submitIncognito(retryIncognito = false, retryDoneIncognito = false))
        assertFalse(DownloadHub.submitIncognito(retryIncognito = null, retryDoneIncognito = null))
        // unduhan segar dari Cek Grab penyamaran juga penyamaran
        assertTrue(DownloadHub.submitIncognito(retryIncognito = null, retryDoneIncognito = null, checkIncognito = true))
    }

    @Test
    fun cobaUlangPenyamaranTidakDicatatPermanen() {
        val service = src("DownloadService.kt")
        // rencana hasil gagal/offline/sumber hilang + finish() membawa tanda penyamaran
        assertEquals(5, Regex("incognito = DownloadHub\\.planIncognito").findAll(service).count())
        // penanda aktif persisten hanya untuk profil biasa; header dari memori penyamaran
        assertTrue("if (!DownloadHub.planIncognito(p.ledger, p.merge?.incognito)) {" in service)
        assertTrue("lane.privateItem.set(DownloadHub.planIncognito(p.ledger, p.merge?.incognito))" in service)
        // folder retry: tanpa baca sesi persisten, tanda ikut lewat gerbang/dialog ke SubmitFlow
        val start = src("StartFlow.kt")
        assertTrue("val session = if (plan.incognito) null else Sessions.find" in start)
        assertTrue("gate.begin(plan.source, info, retry = plan" in start)
        // submit: tanpa sesi/folder terakhir, pesanan ledger=false
        val submit = src("SubmitFlow.kt")
        assertTrue("DownloadHub.submitIncognito(retry?.incognito, retryDone?.incognito, checkIncognito)" in submit)
        assertTrue("ledger = !incognito" in submit)
        // coba ulang folder tidak boleh menjadi pesanan gabungan
        assertTrue("val merge = retry?.takeIf { !toFolder }" in submit)
        assertTrue("Prefs.keepFolders(this.ctx), merge, toFolder, pendItems" in submit)
        // pintu antrean terakhir juga menolak menulis sesi penyamaran
        assertTrue("pending.ledger && pending.merge?.incognito != true && session != null" in src("DownloadLauncher.kt"))
    }

    @Test
    fun grabPenyamaranTerusSampaiBerandaDanAntrean() {
        // banner + panel tahan-link sama-sama lewat GrabBanner.open: mode tab dan header memori ikut
        val banner = src("SniffViews.kt")
        assertTrue("val privateGrab = (frozen ?: context()).incognito" in banner)
        assertTrue("memoryOnly = privateGrab" in banner)
        assertTrue("!kini.incognito" in banner)
        assertTrue("EXTRA_INCOGNITO_GRAB, privateGrab" in banner)
        // Beranda menerima sekali pakai lalu meneruskan ke Cek
        val host = src("ComposeHostActivity.kt")
        assertTrue("getBooleanExtra(ActivityTargets.EXTRA_INCOGNITO_GRAB, false)" in host)
        assertTrue("vm.useLink(link, incognitoGrab)" in host)
        // Cek penyamaran: ekstraktor privat dan riwayat tidak ditulis
        val vm = src("MainViewModel.kt")
        assertTrue("privateHeaders = true" in vm)
        assertTrue("if (!incognito && url.isNotEmpty())" in vm)
        assertTrue("VerifyException && !incognito" in vm)
        // Cek ulang link yang sama tetap penyamaran; Lanjutkan lewat CheckState eksplisit tidak mewarisi
        assertTrue("val incognito = fromGrab ||" in vm)
        assertTrue("Sources.keyOf(url) == Sources.keyOf(lastUrl)" in vm)
        assertTrue("check(url, inheritIncognito = false)" in vm)
        // zip otomatis yang menggabung zip lama membawa flag yang ditangkap sebelum coroutine
        val autoZip = src("AutoZipFlow.kt")
        assertTrue("val privateGrab = frozen?.incognito ?: checkState.incognito" in autoZip)
        assertTrue("incognito = privateGrab" in autoZip)
        // flag beku yang sampai SubmitFlow yang menentukan; SubmitFlow tidak membaca Cek Beranda lagi
        val submit = src("SubmitFlow.kt")
        assertTrue("checkState" !in submit)
        // flag dari identitas beku StartFlow dan dibawa dialog, bukan dibaca ulang sesudah Cek berganti
        assertTrue("val checkIncognito = frozen?.incognito ?: checkState.incognito" in src("StartFlow.kt"))
        assertTrue("incognito = d.incognito" in src("BeginGate.kt"))
    }

    @Test
    fun penyamaranTidakMeminjamCookieTeraBoxDanIdentitasPartPersisten() {
        // M1: ekstraktor privat memberi cookie kosong ke TeraBox, sama seperti Drive.
        val extractor = src("Extractor.kt")
        assertTrue("cookieProvider = { if (privateHeaders) \"\" else CookieStore.load(ctx) }" in extractor)
        // M2: batal-hapus membawa ledger rencana, jadi sink penyamaran tidak menghapus catatan persisten.
        val s = src("DownloadService.kt")
        assertTrue("val sink = FolderSink(this@DownloadService, p.uri, FolderSink.keyFor(p.link), ledger = p.ledger)" in s)
        assertTrue("sink.tag(i.name, i.file.path, i.file.size" in s)
        assertTrue("sink.deletePartials(names)" in s)
    }

    @Test
    fun identitasUnduhanBekuSampaiAntrean() {
        fun f(path: String, size: Long = 1, unknown: Boolean = false) =
            RemoteFile(path = path, name = path, size = size, dlink = "x-$path", sizeUnknown = unknown)
        // gabungan Lanjutkan dari info beku: centangan a + catatan b, c tidak ikut, urutan share dipertahankan
        val frozen = ShareInfo("Album", listOf(f("a")), all = listOf(f("a"), f("b"), f("c")))
        assertEquals(listOf("a", "b"), DownloadHub.unionInfo(frozen, listOf("b", "hilang")).files.map { it.path })
        // segar ukuran hanya ukuran: file/dlink beku tidak diganti info Cek lain
        val sized = DownloadHub.refreshSizes(
            ShareInfo("Album", listOf(f("a", 0, unknown = true), f("b", 5))),
            ShareInfo("Lain", listOf(f("a", 99), f("b", 0, unknown = true))),
        )
        assertEquals(listOf(99L, 5L), sized.files.map { it.size })
        assertEquals("Album", sized.title)
        // M3: Lanjutkan zip lama dari centangan penyamaran membawa flag+link beku ke rencana dan ctx
        val resumeFolder = src("ResumeFolder.kt")
        assertTrue("val frozen = ctx ?: ResumeCtx(checkState.currentLink, info, info.title, checkState.incognito)" in resumeFolder)
        assertTrue("link = ctx?.link.orEmpty(), title = ctx?.title.orEmpty(), incognito = ctx?.incognito == true" in resumeFolder)
        // M4: dialog pilihan Lanjutkan membekukan centangan saat dialog dibuat, gabungan dari info beku itu
        val resumeFlow = src("ResumeFlow.kt")
        assertTrue("ResumeCtx(checkState.currentLink, it, it.title, checkState.incognito, lanjutan = true)" in resumeFlow)
        assertTrue("DownloadHub.unionInfo(it.info, d.session.paths)" in resumeFlow)
        assertTrue("!checkState.incognito && Sessions.sameLink(session.link, checkState.currentLink)" in resumeFlow)
        // M4: tombol Download membekukan identitas; AutoZip mengutamakan bekunya atas Cek sekarang
        assertTrue("vm.freezeDownloadIdentity(selected, info.title)" in src("ComposeHostActivity.kt"))
        assertTrue("resumeCtx = ResumeCtx(currentLink, selected, title, checkIncognito)" in src("MainViewModel.kt"))
        val autoZip = src("AutoZipFlow.kt")
        assertTrue("val info = frozen?.info ?: checkState.selectedInfo()" in autoZip)
        assertTrue("link = link, title = sized.title, incognito = privateGrab" in autoZip)
        // r2 lubang 1: Buka di Beranda yang menunggu verifikasi tidak memakai hasil Grab penyamaran
        assertTrue("c.info.takeIf { !checkState.incognito }" in resumeFlow)
        // r2 lubang 2: persiapan AutoZip/folder menangkap identitas sebelum coroutine, termasuk yang kosong;
        // Download B yang menimpa slot selagi A disiapkan tidak mengganti ctx/retry A
        assertEquals(2, Regex("val mine = CapturedStart\\(resumeState\\.resumeCtx, retryState\\.retryInfo").findAll(autoZip).count())
        assertTrue("startZip(fresh, mine)" in autoZip)
        assertTrue("if (mergePlan === mine.retry) mine else CapturedStart(mine.ctx, mergePlan, null, null, null)" in autoZip)
        val start = src("StartFlow.kt")
        assertTrue("fun startZip(uri: Uri, mine: CapturedStart? = null)" in start)
        assertTrue("val retry = if (mine != null) mine.retry else retryState.retryInfo" in start)
        assertTrue("val ctx = if (mine != null) mine.ctx else resumeState.resumeCtx" in start)
        assertTrue("if (retryState.retryInfo === retry) retryState.retryInfo = null" in start)
        assertTrue("if (resumeState.resumeCtx === ctx) resumeState.resumeCtx = null" in start)
        assertTrue("startFolder(saved, mine)" in start)
        assertTrue("fun startFolder(tree: Uri, mine: CapturedStart? = null)" in start)
        assertTrue("::startZipCaptured" in src("DownloadFlow.kt"))
        // slot autoMerge hanya dibersihkan pemilik Uri-nya, bukan unduhan lain yang sedang menunggu dialog
        assertTrue("if (retryState.autoMerge?.first == d.uri) retryState.autoMerge = null" in src("BeginGate.kt"))
        assertTrue("if (retryState.autoMerge?.first == uri) retryState.autoMerge = null" in src("SubmitFlow.kt"))
        // sesi dari link beku, bukan Cek saat dialog dijawab
        val submit = src("SubmitFlow.kt")
        assertTrue("val link = if (full) frozenLink" in submit)
        assertTrue("link = frozenLink," in submit)
    }

    @Test
    fun buktiZipHasilGagalTidakMembuangZip() {
        val probe = src("TargetProbe.kt")
        val verify = probe.substringAfter("internal fun verifyFreshZip").substringBefore("internal fun sameDocument")
        // metadata SIZE penyedia yang basi tidak boleh menggagalkan zip yang byte-nya utuh
        assertFalse("exactSizeOf" in verify)
        assertTrue("ZipFreshProof.reason" in verify)
        val service = src("DownloadService.kt")
        assertTrue("throw ZipHasilException(" in service)
        assertTrue("if (e is ZipHasilException && !e.redo.incognito)" in service)
        assertTrue("DownloadUi.Failed(f.message, f.detail, e.redo)" in service)
    }

}
