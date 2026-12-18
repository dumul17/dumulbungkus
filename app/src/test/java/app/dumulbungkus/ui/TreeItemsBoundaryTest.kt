package app.dumulbungkus.ui

import app.dumulbungkus.AkarSumber
import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/** v0.36.308: pagar sumber pemisahan baris dan grid daftar file Beranda. */
class TreeItemsBoundaryTest {
    @Test fun unduhScreenTidakMemegangBarisLagi() {
        val d = AkarSumber.folderOrNull("ui")
        val src = File(checkNotNull(d), "UnduhScreen.kt").readText()
        for (k in listOf("fun TreeRowItem(", "fun TreeCellItem(", "fun HomeUpRow(", "fun HomeUpCell(", "fun rowSubtitle(", "fun gridColumns(")) {
            assertTrue("UnduhScreen masih memuat $k", k !in src)
        }
    }
}
