package app.dumulbungkus.ui

import app.dumulbungkus.AkarSumber
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Test

/** v0.36.309: penutup bedah UnduhScreen. Berkasnya tinggal layar utama dan dua pembantu daftar. */
class DownloadBarBoundaryTest {
    @Test fun unduhScreenTinggalLayarUtama() {
        val d = AkarSumber.folderOrNull("ui")
        val names = File(checkNotNull(d), "UnduhScreen.kt").readLines()
            .mapNotNull { Regex("^(?:private |internal )?fun (?:[\\w.]+\\.)?(\\w+)\\(").find(it)?.groupValues?.get(1) }
        assertEquals(listOf("UnduhScreen", "headerItem"), names)
    }
}
