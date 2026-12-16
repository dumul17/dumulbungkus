package app.dumulbungkus

import app.dumulbungkus.download.leastBusyLane
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** v0.36.120: pemilihan jalur link langsung ([leastBusyLane]). */
class LeastBusyLaneTest {
    private val lanes = listOf("direct", "direct2", "direct3")

    @Test
    fun semuaLengangMemilihYangPalingDepan() {
        assertEquals("direct", leastBusyLane(lanes, emptySet(), emptyList()))
    }

    @Test
    fun duaItemBerurutanMendapatJalurBerbeda() {
        // item pertama sudah di antrean saat item kedua dipilih: harus pindah ke jalur berikutnya
        assertEquals("direct2", leastBusyLane(lanes, emptySet(), listOf("direct")))
        assertEquals("direct3", leastBusyLane(lanes, emptySet(), listOf("direct", "direct2")))
    }

    @Test
    fun aktifDanMenungguDihitung() {
        assertEquals("direct3", leastBusyLane(lanes, setOf("direct"), listOf("direct2", "direct")))
        assertEquals("direct2", leastBusyLane(lanes, setOf("direct", "direct3"), listOf("direct")))
    }

    @Test
    fun seriMemilihYangLebihDepan() {
        assertEquals("direct", leastBusyLane(lanes, setOf("direct", "direct2", "direct3"), emptyList()))
    }

    @Test
    fun jalurLuarDaftarDiabaikan() {
        // sumber lain (terabox) di antrean tidak membuat jalur link langsung terlihat sibuk
        assertEquals("direct", leastBusyLane(lanes, setOf("terabox"), listOf("terabox", "drive")))
    }

    @Test
    fun daftarKosongNull() {
        assertNull(leastBusyLane(emptyList(), emptySet(), emptyList()))
    }
}
