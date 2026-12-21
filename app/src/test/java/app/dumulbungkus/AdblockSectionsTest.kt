package app.dumulbungkus

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Test

/** v0.36.463: urutan bagian panel Adblock dikunci (pagar sumber, gaya [MenuIdsTest]).
 * v0.36.485: judul bagian pindah ke string resource, yang dikunci urutan kuncinya. */
class AdblockSectionsTest {
    @Test fun urutanBagianPanelAdblock() {
        val isi = File(checkNotNull(AkarSumber.folderOrNull("browser")), "ads/AdblockSheet.kt").readText()
        val judul = Regex("""AdblockPanel\.Section\(activity\.getString\(R\.string\.(br_ad_section_\w+)\)""")
            .findAll(isi).map { it.groupValues[1] }.toList()
        assertEquals(
            listOf("br_ad_section_main", "br_ad_section_strict", "br_ad_section_here", "br_ad_section_rules"),
            judul,
        )
    }
}
