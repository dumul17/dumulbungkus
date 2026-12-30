package app.dumulbungkus.download

import app.dumulbungkus.AkarSumber
import app.dumulbungkus.core.leastBusyLane
import app.dumulbungkus.extract.DirectLanes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** v0.36.750: slider 1 jalur sibuk; unduhan baru antre, lanjutan ambil jalur bebas berikutnya. */
class DirectLanePickTest {
    @Test fun lanjutanBolehJalurDiLuarSlider() {
        val active = listOf("direct")
        assertEquals(active, DirectLanePick.lanesFor(active, lanjutan = false))
        assertEquals(DirectLanes.ids, DirectLanePick.lanesFor(active, lanjutan = true))
        assertEquals("direct", leastBusyLane(DirectLanePick.lanesFor(active, false), setOf("direct"), emptyList()))
        assertEquals("direct2", leastBusyLane(DirectLanePick.lanesFor(active, true), setOf("direct"), emptyList()))
    }

    @Test fun titikLanjutkanMengirimFlag() {
        fun src(n: String) = AkarSumber.kt().first { it.name == n }.readText()
        assertTrue("it.title, it.incognito, lanjutan = true)" in src("ResumeFlow.kt"))
        assertTrue("ResumeCtx(session.link, sel, info.title, lanjutan = true)" in src("ResumeJob.kt"))
        assertTrue("it.failed.map { f -> f.file }), it.title, it.incognito, lanjutan = true)" in src("StartFlow.kt"))
        assertTrue("lanjutan = ctx?.lanjutan == true || retry != null" in src("SubmitFlow.kt"))
        assertTrue("vm.tandaiLanjutan()" in src("ComposeHostActivity.kt"))
        assertTrue("DirectLanePick.pick(ctx)" in src("DownloadLauncher.kt"))
    }
}
