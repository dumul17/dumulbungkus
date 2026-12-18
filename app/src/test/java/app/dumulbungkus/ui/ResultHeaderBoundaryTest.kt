package app.dumulbungkus.ui

import app.dumulbungkus.AkarSumber
import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/** v0.36.307: pagar sumber pemisahan kepala hasil dan kolom ringkas. */
class ResultHeaderBoundaryTest {
    @Test fun unduhScreenTidakMemegangKepalaHasilLagi() {
        val d = AkarSumber.folderOrNull("ui")
        val src = File(checkNotNull(d), "UnduhScreen.kt").readText()
        for (k in listOf("fun ResultHeader(", "fun HomeViewPanel(", "fun QuickCell(", "fun LimitLine(", "fun ScanLine(", "fun CompactField(")) {
            assertTrue("UnduhScreen masih memuat $k", k !in src)
        }
    }
}
