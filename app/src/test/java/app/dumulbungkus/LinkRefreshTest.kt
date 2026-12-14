package app.dumulbungkus

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** v0.36.125: aturan murni "perbarui alamat unduh yang kedaluwarsa" ([LinkRefresh]). */
class LinkRefreshTest {
    private fun file(path: String, dlink: String, fsid: String = "") =
        RemoteFile(path = path, name = path.substringAfterLast('/'), size = 10L, dlink = dlink, fsid = fsid)

    @Test fun hanya403Dan410YangDianggapKedaluwarsa() {
        assertTrue(LinkRefresh.isExpiry(403))
        assertTrue(LinkRefresh.isExpiry(410))
        assertFalse(LinkRefresh.isExpiry(401))
        assertFalse(LinkRefresh.isExpiry(404))
        assertFalse(LinkRefresh.isExpiry(429))
        assertFalse(LinkRefresh.isExpiry(503))
        assertFalse(LinkRefresh.isExpiry(200))
    }

    @Test fun jatahPerFileDuaKali() {
        assertTrue(LinkRefresh.mayRefresh(0))
        assertTrue(LinkRefresh.mayRefresh(LinkRefresh.MAX_PER_FILE - 1))
        assertFalse(LinkRefresh.mayRefresh(LinkRefresh.MAX_PER_FILE))
    }

    @Test fun pembacaanUlangDiberiJarak() {
        assertTrue(LinkRefresh.mayRefetch(1_000L, 0L)) // belum pernah
        assertFalse(LinkRefresh.mayRefetch(10_000L, 1_000L))
        assertTrue(LinkRefresh.mayRefetch(1_000L + LinkRefresh.MIN_GAP_MS, 1_000L))
    }

    @Test fun fileDicocokkanLewatFsidDulu() {
        val old = file("/A/satu.mp4", "lama", fsid = "77")
        val dipindah = file("/B/satu.mp4", "baru", fsid = "77") // folder berganti nama, fsid tetap
        val lain = file("/A/satu.mp4", "salah", fsid = "99")
        assertEquals(dipindah, LinkRefresh.find(listOf(lain, dipindah), old))
    }

    @Test fun tanpaFsidDicocokkanLewatPath() {
        val old = file("/A/satu.mp4", "lama")
        val baru = file("/A/satu.mp4", "baru")
        assertEquals(baru, LinkRefresh.find(listOf(file("/A/dua.mp4", "x"), baru), old))
        assertNull(LinkRefresh.find(listOf(file("/A/dua.mp4", "x")), old))
    }

    @Test fun alamatSamaBukanKedaluwarsa() {
        val old = file("/A/satu.mp4", "sama")
        assertNull(LinkRefresh.usable(old, file("/A/satu.mp4", "sama"))) // server menolak, bukan basi
        assertNull(LinkRefresh.usable(old, file("/A/satu.mp4", "")))     // alamat kosong tidak berguna
        assertNull(LinkRefresh.usable(old, null))
        assertEquals("baru", LinkRefresh.usable(old, file("/A/satu.mp4", "baru"))?.dlink)
    }
}
