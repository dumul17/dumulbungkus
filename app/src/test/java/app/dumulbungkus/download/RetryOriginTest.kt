package app.dumulbungkus.download

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * v0.36.344: coba ulang folder memakai link asal, kartu Unduh penuh ulang hilang sendiri.
 * Bagian murninya diuji langsung; sisanya pagar sumber (butuh Uri/Compose/state antrean).
 */
class RetryOriginTest {
    private fun src(name: String): String {
        val roots = listOf(
            File("src/main/java/app/dumulbungkus"),
            File("app/src/main/java/app/dumulbungkus"),
        )
        val root = roots.firstOrNull { it.isDirectory } ?: error("akar sumber tidak ketemu")
        return root.walkTopDown().first { it.name == name }.readText()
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
}
