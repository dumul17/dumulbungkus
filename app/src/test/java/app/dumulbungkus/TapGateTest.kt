package app.dumulbungkus

import app.dumulbungkus.browser.page.TapGate
import app.dumulbungkus.browser.page.TapPermit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TapGateTest {
    @Test fun allowsThreeThenBlocksInsideWindow() {
        val g = TapGate(3, 10_000L)
        assertTrue(g.allow(1_000L))
        assertTrue(g.allow(1_100L))
        assertTrue(g.allow(1_200L))
        assertFalse(g.allow(1_300L))
        assertFalse(g.allow(10_999L))
    }

    @Test fun quotaComesBackAsOldTapsExpire() {
        val g = TapGate(3, 10_000L)
        assertTrue(g.allow(1_000L))
        assertTrue(g.allow(2_000L))
        assertTrue(g.allow(3_000L))
        assertFalse(g.allow(10_999L))
        assertTrue(g.allow(11_000L)) // ketukan pertama tepat kedaluwarsa
        assertFalse(g.allow(11_001L))
    }

    @Test fun blockedAttemptsDoNotExtendTheBlock() {
        val g = TapGate(1, 1_000L)
        assertTrue(g.allow(0L))
        for (t in 1L..999L step 100L) assertFalse(g.allow(t))
        assertTrue(g.allow(1_000L))
    }

    @Test fun clockGoingBackwardsDoesNotLockForever() {
        val g = TapGate(3, 10_000L)
        assertTrue(g.allow(50_000L))
        assertTrue(g.allow(40_000L)) // waktu mundur: catatan lama dibuang, bukan dihitung
        assertTrue(g.allow(40_001L))
        assertTrue(g.allow(40_002L))
        assertFalse(g.allow(40_003L))
    }

    @Test fun boundsRejectOutsideNegativeAndNonFinite() {
        assertTrue(TapGate.inBounds(0f, 0f, 1080, 2000))
        assertTrue(TapGate.inBounds(1079.9f, 1999.9f, 1080, 2000))
        assertFalse(TapGate.inBounds(1080f, 10f, 1080, 2000)) // tepi kanan eksklusif
        assertFalse(TapGate.inBounds(10f, 2000f, 1080, 2000))
        assertFalse(TapGate.inBounds(-1f, 10f, 1080, 2000))
        assertFalse(TapGate.inBounds(10f, -0.5f, 1080, 2000))
        assertFalse(TapGate.inBounds(Float.NaN, 10f, 1080, 2000))
        assertFalse(TapGate.inBounds(10f, Float.POSITIVE_INFINITY, 1080, 2000))
        assertFalse(TapGate.inBounds(5f, 5f, 0, 2000)) // view belum punya ukuran
        assertFalse(TapGate.inBounds(5f, 5f, 1080, 0))
    }

    @Test fun pixelRatioMustBeSane() {
        assertEquals(2.75f, TapGate.sanePixelRatio(2.75)!!, 0.0001f)
        assertEquals(1f, TapGate.sanePixelRatio(1.0)!!, 0.0001f)
        assertNull(TapGate.sanePixelRatio(0.0))
        assertNull(TapGate.sanePixelRatio(-2.0))
        assertNull(TapGate.sanePixelRatio(1e9)) // skrip nakal memperbesar koordinat lewat dpr
        assertNull(TapGate.sanePixelRatio(Double.NaN))
        assertNull(TapGate.sanePixelRatio(Double.POSITIVE_INFINITY))
    }
}

class TapPermitTest {
    @Test fun noPermitMeansNoTap() {
        assertFalse(TapPermit().allowed())
    }

    @Test fun followsTheInstalledPermit() {
        val p = TapPermit()
        var shown = true
        p.set { shown }
        assertTrue(p.allowed())
        shown = false
        assertFalse(p.allowed())
    }

    @Test fun newerActivityPermitSurvivesOldActivityDestroy() {
        // activity lama (A) hancur belakangan setelah activity baru (B) memasang izinnya: izin B tidak boleh terhapus
        val p = TapPermit()
        val a: () -> Boolean = { false }
        val b: () -> Boolean = { true }
        p.set(a)
        p.set(b)
        p.clear(a)
        assertTrue(p.allowed())
        p.clear(b)
        assertFalse(p.allowed())
    }

    @Test fun throwingPermitIsTreatedAsDenied() {
        val p = TapPermit()
        p.set { error("activity sudah hancur") }
        assertFalse(p.allowed())
    }
}
