package app.dumulbungkus

import app.dumulbungkus.browser.sniff.SniffKind
import app.dumulbungkus.browser.tab.SniffHit
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** v0.36.737: label "di antrean" di Temuan mengikuti antrean, bukan tanda sekali pasang. */
class LabelAntreanTemuanTest {
    private fun temuan() = SniffHit("https://a/v.mp4", SniffKind.VIDEO, "https://a/", "k", 1)

    @Test fun labelMengikutiIsiAntrean() {
        val h = temuan()
        assertFalse(h.inQueue(emptySet()))
        h.preparing = true
        assertTrue(h.inQueue(emptySet()))
        h.preparing = false
        h.queuedLink = "L"
        assertTrue(h.inQueue(setOf("L")))
        assertFalse(h.inQueue(emptySet())) // dihapus dari antrean
        assertTrue(h.inQueue(setOf("L"))) // Lanjutkan memasukkannya lagi
        assertFalse(temuan().inQueue(setOf("L")))
    }

    @Test fun daftarTemuanBertanyaKeAntrean() {
        val dialog = AkarSumber.berkas("browser/sniff/HitListDialog.kt").readText()
        assertTrue("inQueue(h) -> " in dialog)
        assertTrue("!inQueue(list[it])" in dialog)
        assertTrue("DownloadHub.inFlight()" in AkarSumber.berkas("browser/sniff/HitDownloads.kt").readText())
    }
}
