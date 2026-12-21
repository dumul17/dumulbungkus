package app.dumulbungkus

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Test

/** v0.36.463: urutan bagian panel Adblock dikunci (pagar sumber, gaya [MenuIdsTest]). */
class AdblockSectionsTest {
    @Test fun urutanBagianPanelAdblock() {
        val isi = File(checkNotNull(AkarSumber.folderOrNull("browser")), "ads/AdblockSheet.kt").readText()
        val judul = Regex("""AdblockPanel\.Section\("([^"]+)"""").findAll(isi).map { it.groupValues[1] }.toList()
        assertEquals(listOf("Utama", "Lebih ketat", "Di halaman ini", "Aturan dan daftar"), judul)
    }
}
