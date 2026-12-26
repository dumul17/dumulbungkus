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
        assertTrue("val incognito = DownloadHub.submitIncognito(retry?.incognito, retryDone?.incognito)" in submit)
        assertTrue("ledger = !incognito" in submit)
        // coba ulang folder tidak boleh menjadi pesanan gabungan
        assertTrue("val merge = retry?.takeIf { !toFolder }" in submit)
        assertTrue("Prefs.keepFolders(this.ctx), merge, toFolder, pendItems" in submit)
        // pintu antrean terakhir juga menolak menulis sesi penyamaran
        assertTrue("pending.ledger && pending.merge?.incognito != true && session != null" in src("DownloadLauncher.kt"))
    }
}
