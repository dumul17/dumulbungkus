package app.dumulbungkus.ui

import app.dumulbungkus.R
import app.dumulbungkus.download.NameClash
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** v0.36.305: karakterisasi teks pilihan nama bentrok + pagar sumber pemisahan lembar Opsi. */
class OptionsSheetTest {
    @Test fun labelDanBantuanPerPilihan() {
        val all = listOf(NameClash.AUTO, NameClash.RENAME, NameClash.OVERWRITE, NameClash.SKIP, NameClash.ASK)
        assertEquals(listOf(R.string.clash_auto, R.string.clash_rename, R.string.clash_overwrite, R.string.clash_skip, R.string.clash_ask), all.map { clashLabel(it) })
        assertEquals(listOf(R.string.clash_help_auto, R.string.clash_help_rename, R.string.clash_help_overwrite, R.string.clash_help_skip, R.string.clash_help_ask), all.map { clashHelp(it) })
    }

    @Test fun unduhScreenTidakMemegangOpsiLagi() {
        val d = listOf("src/main/java/app/dumulbungkus/ui", "app/src/main/java/app/dumulbungkus/ui").map { File(it) }.firstOrNull { it.isDirectory }
        val src = File(checkNotNull(d), "UnduhScreen.kt").readText()
        for (k in listOf("fun OptionsSheet(", "fun OptionRow(", "fun clashLabel(", "NameClashSetting")) {
            assertTrue("UnduhScreen masih memuat $k", k !in src)
        }
    }
}
