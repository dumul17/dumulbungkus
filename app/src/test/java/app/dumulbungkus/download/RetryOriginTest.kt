package app.dumulbungkus.download

import app.dumulbungkus.AkarSumber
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
        assertTrue("ctx = ResumeCtx(link, info, title)" in start)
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
        assertEquals(4, Regex("incognito = DownloadHub\\.planIncognito").findAll(service).count())
        // penanda aktif persisten hanya untuk profil biasa; header dari memori penyamaran
        assertTrue("if (!DownloadHub.planIncognito(p.ledger, p.merge?.incognito)) {" in service)
        assertTrue("lane.privateItem.set(DownloadHub.planIncognito(p.ledger, p.merge?.incognito))" in service)
        // folder retry: tanpa baca sesi persisten, tanda ikut lewat gerbang/dialog ke SubmitFlow
        val start = src("StartFlow.kt")
        assertTrue("val session = if (plan.incognito) null else Sessions.find" in start)
        assertTrue("gate.begin(plan.source, info, retry = plan" in start)
        // submit: tanpa sesi/folder terakhir, pesanan ledger=false
        val submit = src("SubmitFlow.kt")
        assertTrue("DownloadHub.submitIncognito(retry?.incognito, retryDone?.incognito, freshCheckIncognito)" in submit)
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
        assertTrue("val privateGrab = incognito()" in banner)
        assertTrue("memoryOnly = true" in banner)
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
        assertTrue("val privateGrab = checkState.incognito" in autoZip)
        assertTrue("incognito = privateGrab" in autoZip)
        // hanya unduhan segar yang mewarisi Cek; Lanjutkan/catatan lama tidak
        val submit = src("SubmitFlow.kt")
        assertTrue("retry == null && retryDone == null && ctx == null && checkIncognito" in submit)
        // flag ditangkap StartFlow dan dibawa dialog, bukan dibaca ulang sesudah Cek berganti
        assertTrue("val checkIncognito = retry == null && ctx == null && checkState.incognito" in src("StartFlow.kt"))
        assertTrue("incognito = d.incognito" in src("BeginGate.kt"))
    }

    @Test
    fun penyamaranTidakMeminjamCookieTeraBoxDanIdentitasPartPersisten() {
        // M1: ekstraktor privat memberi cookie kosong ke TeraBox, sama seperti Drive.
        val extractor = src("Extractor.kt")
        assertTrue("cookieProvider = { if (privateHeaders) \"\" else CookieStore.load(ctx) }" in extractor)
        // M2: batal-hapus membawa ledger rencana, jadi sink penyamaran tidak menghapus catatan persisten.
        assertTrue("FolderSink(this@DownloadService, p.uri, FolderSink.keyFor(p.link), ledger = p.ledger).deletePartials(names)" in src("DownloadService.kt"))
    }
}
