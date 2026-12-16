package app.dumulbungkus

import app.dumulbungkus.browser.BarCustomize
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.36.268: id item menu dan bar browser disimpan di preferensi user (Sesuaikan menu / bar bawah), jadi tidak boleh berubah
 * atau kembar. Pagar sumber (gaya [BrowserStoreBoundaryTest]): kalau merah karena id diganti, susunan simpanan user ikut rusak.
 */
class MenuIdsTest {
    private fun source(): String {
        val d = listOf("src/main/java/app/dumulbungkus/browser", "app/src/main/java/app/dumulbungkus/browser").map { File(it) }.firstOrNull { it.isDirectory }
        return File(checkNotNull(d) { "sumber tidak ketemu dari ${File(".").absolutePath}" }, "BrowserActivity.kt").readText()
    }

    private val idRe = Regex("""MenuDef\(\s*"([^"]+)"""")

    private fun between(s: String, from: String, to: String): String {
        val a = s.indexOf(from)
        val b = s.indexOf(to)
        assertTrue("penanda tidak ketemu: $from / $to", a >= 0 && b > a)
        return s.substring(a, b)
    }

    @Test fun idMenuTetapDuaPuluhLimaDanTidakKembar() {
        val ids = idRe.findAll(between(source(), "private fun menuDefs(", "private fun barDefs(")).map { it.groupValues[1] }.toList()
        assertEquals(
            listOf(
                "tab_baru", "terjemah", "riwayat", "bookmark", "tambah_bookmark", "mesin_cari", "malam", "hapus_data", "simpan",
                "muat_ulang", "cari", "zoom", "sumber", "log", "desktop", "agen", "pengintai", "adblock", "pintasan", "folder",
                "setelan", "antrean", "layar_utama", "bagikan", "salin_link",
            ),
            ids,
        )
        assertEquals(ids.size, ids.toSet().size)
    }

    @Test fun barMenambahKembaliDanMajuDiDepan() {
        val ids = idRe.findAll(between(source(), "private fun barDefs(", "private fun barDefaultHidden(")).map { it.groupValues[1] }.toList()
        assertEquals(listOf("kembali", "maju"), ids)
    }

    @Test fun bawaanTersembunyiAdaDiDaftarMenu() {
        val ids = idRe.findAll(between(source(), "private fun menuDefs(", "private fun barDefs(")).map { it.groupValues[1] }.toSet()
        assertEquals(listOf("bagikan", "salin_link"), BarCustomize.MENU_DEFAULT_HIDDEN)
        assertTrue(ids.containsAll(BarCustomize.MENU_DEFAULT_HIDDEN))
    }

    @Test fun batasTombolBarEmpat() {
        assertEquals(4, BarCustomize.MAX_BAR_SLOTS)
    }
}
