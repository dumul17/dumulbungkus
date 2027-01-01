package app.dumulbungkus.download

import app.dumulbungkus.AkarSumber
import org.junit.Assert.assertTrue
import org.junit.Test

/** v0.36.807 (M3): kembaran di folder utama ditanyakan, dan Lewati tidak mengubah penamaan file sisanya. */
class RootClashWiringTest {
    private fun src(name: String) = AkarSumber.berkas("download/$name").readText()

    @Test fun lewatiDanTanyaSamaSamaDiperiksa() {
        val g = src("BeginGate.kt")
        assertTrue("NameClash.SKIP -> SubfolderLane.dari(" in g)
        assertTrue("probe.rootClashes(uri, info, items)" in g)
        assertTrue("PendingDialog.RootClash(" in g)
    }

    @Test fun lewatiMempertahankanDaftarShareUtuh() {
        assertTrue("all = d.info.all ?: d.info.files" in src("BeginGate.kt"))
    }
}
