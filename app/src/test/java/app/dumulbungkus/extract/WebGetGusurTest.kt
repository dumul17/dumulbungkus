package app.dumulbungkus.extract

import org.junit.Assert.assertEquals
import org.junit.Test

/** v0.36.811 (M11): halaman WebGet yang masih bekerja tidak pernah digusur. */
class WebGetGusurTest {
    @Test fun yangSibukDilewatiWalauPalingTua() {
        val h = listOf(Triple("a", 1, 10L), Triple("b", 0, 30L), Triple("c", 0, 20L))
        assertEquals(listOf("c"), pilihGusur(h, 2))
    }

    @Test fun semuaSibukTidakAdaYangDigusur() {
        val h = listOf(Triple("a", 1, 10L), Triple("b", 2, 20L), Triple("c", 1, 30L))
        assertEquals(emptyList<String>(), pilihGusur(h, 2))
    }

    @Test fun kelebihanDipangkasSesudahMenganggur() {
        val h = listOf(Triple("a", 0, 40L), Triple("b", 1, 20L), Triple("c", 0, 30L), Triple("d", 1, 10L))
        assertEquals(listOf("c"), pilihGusur(h, 3))
        assertEquals(emptyList<String>(), pilihGusur(h, 4))
    }
}
