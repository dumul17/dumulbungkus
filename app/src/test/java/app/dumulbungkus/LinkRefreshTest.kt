package app.dumulbungkus

import app.dumulbungkus.download.LinkRefresh
import app.dumulbungkus.extract.RemoteFile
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

    @Test fun fsidSamaTapiUkuranBerbedaBukanFileYangSama() {
        // v0.36.145 (audit #4): isi file diganti di share tapi fsid bertahan; `.part` lama tidak boleh disambung ke file baru
        val old = file("/A/satu.mp4", "lama", fsid = "77")
        val diganti = RemoteFile(path = "/A/satu.mp4", name = "satu.mp4", size = 20L, dlink = "baru", fsid = "77")
        assertNull(LinkRefresh.find(listOf(diganti), old))
        val sama = file("/A/satu.mp4", "baru", fsid = "77")
        assertEquals(sama, LinkRefresh.find(listOf(diganti, sama), old))
    }

    @Test fun fsidSamaUkuranTakPastiTetapDicocokkan() {
        val old = file("/A/satu.mp4", "lama", fsid = "77")
        val baru = RemoteFile(path = "/A/satu.mp4", name = "satu.mp4", size = 0L, dlink = "baru", fsid = "77", sizeUnknown = true)
        assertEquals(baru, LinkRefresh.find(listOf(baru), old))
    }

    @Test fun tanpaFsidDicocokkanLewatPath() {
        val old = file("/A/satu.mp4", "lama")
        val baru = file("/A/satu.mp4", "baru")
        assertEquals(baru, LinkRefresh.find(listOf(file("/A/dua.mp4", "x"), baru), old))
        assertNull(LinkRefresh.find(listOf(file("/A/dua.mp4", "x")), old))
    }

    @Test fun sisaJedaBacaUlangDihitungDariPembacaanTerakhir() {
        // v0.36.150 (audit #3)
        assertEquals(0L, LinkRefresh.gapLeft(5_000L, 0L)) // belum pernah dibaca
        assertEquals(LinkRefresh.MIN_GAP_MS - 1_500L, LinkRefresh.gapLeft(2_500L, 1_000L))
        assertEquals(0L, LinkRefresh.gapLeft(1_000L + LinkRefresh.MIN_GAP_MS, 1_000L))
        assertEquals(0L, LinkRefresh.gapLeft(1_000L + LinkRefresh.MIN_GAP_MS * 3, 1_000L))
        assertEquals(LinkRefresh.MIN_GAP_MS, LinkRefresh.gapLeft(500L, 1_000L)) // jam mundur: tidak melebihi jeda penuh
    }

    @Test fun menungguJedaDibatasi() {
        assertTrue(LinkRefresh.mayWait(0))
        assertTrue(LinkRefresh.mayWait(LinkRefresh.MAX_WAITS - 1))
        assertFalse(LinkRefresh.mayWait(LinkRefresh.MAX_WAITS))
    }

    @Test fun alamatSamaBukanKedaluwarsa() {
        val old = file("/A/satu.mp4", "sama")
        assertNull(LinkRefresh.usable(old, file("/A/satu.mp4", "sama"))) // server menolak, bukan basi
        assertNull(LinkRefresh.usable(old, file("/A/satu.mp4", "")))     // alamat kosong tidak berguna
        assertNull(LinkRefresh.usable(old, null))
        assertEquals("baru", LinkRefresh.usable(old, file("/A/satu.mp4", "baru"))?.dlink)
    }

    @Test fun alamatBaruDariCacheHanyaDipakaiKalauIsinyaSama() {
        // v0.36.148 (audit #13): jalur cache tidak lewat find(), jadi usable() sendiri yang menjaga identitas
        val old = file("/A/satu.mp4", "lama", fsid = "77")
        val ukuranBeda = RemoteFile(path = "/A/satu.mp4", name = "satu.mp4", size = 20L, dlink = "baru", fsid = "77")
        val fsidBeda = file("/A/satu.mp4", "baru", fsid = "99")
        val sama = file("/A/satu.mp4", "baru", fsid = "77")
        assertNull(LinkRefresh.usable(old, ukuranBeda))
        assertNull(LinkRefresh.usable(old, fsidBeda))
        assertEquals(sama, LinkRefresh.usable(old, sama))
    }

    @Test fun alamatBaruDariCacheTanpaFsidDenganUkuranBedaDitolak() {
        val old = RemoteFile(path = "/A/satu.mp4", name = "satu.mp4", size = 100L, dlink = "lama")
        val lain = RemoteFile(path = "/A/satu.mp4", name = "satu.mp4", size = 200L, dlink = "baru")
        assertNull(LinkRefresh.usable(old, lain))
    }

    // v0.36.135: pencocokan path tidak boleh menyambung dua file berbeda

    @Test fun pathSamaTapiFsidBerbedaBukanFileYangSama() {
        val old = file("/A/satu.mp4", "lama", fsid = "77")
        val diganti = file("/A/satu.mp4", "baru", fsid = "99") // pemilik mengganti file di path yang sama
        assertNull(LinkRefresh.find(listOf(diganti), old))
    }

    @Test fun pathSamaTapiUkuranBerbedaBukanFileYangSama() {
        val old = RemoteFile(path = "/A/satu.mp4", name = "satu.mp4", size = 100L, dlink = "lama")
        val lain = RemoteFile(path = "/A/satu.mp4", name = "satu.mp4", size = 200L, dlink = "baru")
        val sama = RemoteFile(path = "/A/satu.mp4", name = "satu.mp4", size = 100L, dlink = "baru")
        assertNull(LinkRefresh.find(listOf(lain), old))
        assertEquals(sama, LinkRefresh.find(listOf(lain, sama), old))
    }

    @Test fun ukuranPerkiraanTidakDipakaiMembedakan() {
        val old = RemoteFile(path = "/A/satu.mp4", name = "satu.mp4", size = 0L, dlink = "lama", sizeUnknown = true)
        val baru = RemoteFile(path = "/A/satu.mp4", name = "satu.mp4", size = 12345L, dlink = "baru")
        assertEquals(baru, LinkRefresh.find(listOf(baru), old))
    }

    @Test fun kunciCachePakaiFsidSupayaPathKembarTidakSalingMenimpa() {
        val a = file("/A/satu.mp4", "x", fsid = "1")
        val b = file("/A/satu.mp4", "y", fsid = "2")
        assertFalse(LinkRefresh.cacheKey(a) == LinkRefresh.cacheKey(b))
        assertEquals(LinkRefresh.cacheKey(file("/A/satu.mp4", "z")), LinkRefresh.cacheKey(file("/A/satu.mp4", "w")))
    }
}
