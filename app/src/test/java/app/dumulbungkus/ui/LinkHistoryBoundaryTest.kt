package app.dumulbungkus.ui

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/** v0.36.306: pagar sumber pemisahan Riwayat link dan tawaran clipboard. */
class LinkHistoryBoundaryTest {
    @Test fun unduhScreenTidakMemegangRiwayatLagi() {
        val d = listOf("src/main/java/app/dumulbungkus/ui", "app/src/main/java/app/dumulbungkus/ui").map { File(it) }.firstOrNull { it.isDirectory }
        val src = File(checkNotNull(d), "UnduhScreen.kt").readText()
        for (k in listOf("fun HistoryDialog(", "fun ClipOfferCard(", "History.load", "History.clear", "DateUtils")) {
            assertTrue("UnduhScreen masih memuat $k", k !in src)
        }
    }
}
