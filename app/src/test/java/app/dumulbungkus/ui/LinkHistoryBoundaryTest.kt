package app.dumulbungkus.ui

import app.dumulbungkus.AkarSumber
import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/** v0.36.306: pagar sumber pemisahan Riwayat link dan tawaran clipboard. */
class LinkHistoryBoundaryTest {
    @Test fun unduhScreenTidakMemegangRiwayatLagi() {
        val d = AkarSumber.folderOrNull("ui")
        val src = File(checkNotNull(d), "UnduhScreen.kt").readText()
        for (k in listOf("fun HistoryDialog(", "fun ClipOfferCard(", "History.load", "History.clear", "DateUtils")) {
            assertTrue("UnduhScreen masih memuat $k", k !in src)
        }
    }
}
