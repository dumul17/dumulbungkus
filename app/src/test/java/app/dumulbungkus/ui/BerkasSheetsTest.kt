package app.dumulbungkus.ui

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.36.333: karakterisasi lembar aksi dan dialog kecil Berkas (bedah BerkasScreen batch 10). Semuanya Compose, jadi
 * pagar sumber (gaya BerkasCellsTest): urutan dan syarat baris lembar, aturan tombol Simpan dialog, dan rumah barunya.
 */
class BerkasSheetsTest {
    private fun dir(): File = listOf("src/main/java/app/dumulbungkus/ui", "app/src/main/java/app/dumulbungkus/ui")
        .map { File(it) }.firstOrNull { it.isDirectory } ?: error("sumber tidak ketemu dari ${File(".").absolutePath}")

    private fun code(name: String): List<String> = File(dir(), name).readLines().filterNot {
        val t = it.trim()
        t.startsWith("*") || t.startsWith("//") || t.startsWith("/*")
    }

    private fun sheets(): String = code("BerkasSheets.kt").joinToString("\n")

    @Test fun layarTidakMemilikiLagiLembarDanDialogKecil() {
        val screen = code("BerkasScreen.kt")
        for (n in listOf(
            "class SheetReq(", "class PartPick(", "fun SheetRow(", "fun FileSheet(",
            "fun RenameDialog(", "fun InfoLine(", "fun InfoDialog(", "fun CreateDialog(",
        )) {
            assertFalse(n, screen.any { n in it })
        }
        // pemakainya tetap di layar
        assertEquals(1, screen.count { "FileSheet(" in it })
        assertEquals(1, screen.count { "RenameDialog(" in it })
        assertEquals(1, screen.count { "InfoDialog(" in it })
        assertEquals(1, screen.count { "CreateDialog(" in it })
    }

    @Test fun visibilitasHanyaYangDipakaiLayarYangInternal() {
        val t = code("BerkasSheets.kt")
        for (n in listOf(
            "internal class SheetReq(", "internal class PartPick(", "internal fun FileSheet(",
            "internal fun RenameDialog(", "internal fun InfoDialog(", "internal fun CreateDialog(",
        )) {
            assertTrue(n, t.any { n in it })
        }
        assertTrue(t.any { "private fun SheetRow(" in it })
        assertTrue(t.any { "private fun InfoLine(" in it })
    }

    /** Urutan baris lembar penuh: Lanjutkan, Buka, Buka dengan, (Remux, Audio), Informasi, Verifikasi, Bagikan, Salin, Potong, Ganti nama, Hapus. */
    @Test fun urutanBarisLembarTetap() {
        val t = sheets()
        val urut = listOf(
            "R.string.berkas_resume", "R.string.berkas_sheet_open", "R.string.berkas_menu_open", "R.string.berkas_remux",
            "R.string.berkas_audio_extract", "R.string.berkas_menu_info", "R.string.berkas_verify", "R.string.berkas_menu_share",
            "R.string.berkas_copy", "R.string.berkas_cut", "R.string.berkas_rename", "R.string.berkas_delete",
        )
        var last = -1
        for (s in urut) {
            val i = t.indexOf(s, last + 1)
            assertTrue(s, i > last)
            last = i
        }
    }

    @Test fun syaratBarisLembarTetap() {
        val t = sheets()
        // zip belum utuh di lembar singkat: Lanjutkan + Buka dengan, tanpa Buka langsung
        assertTrue("if (req.resume == null || req.full) {" in t)
        // sisa .part belum utuh: hash tidak ada pembandingnya (v0.36.123)
        assertTrue("if (!req.e.isPart) {" in t)
        assertTrue("if (req.resume != null && req.e.isPart) {" in t)
        assertTrue("if (!req.e.isDir && !req.e.isPart) {" in t)
        assertEquals(2, Regex("""if \(req\.e\.canDelete\) \{""").findAll(t).count())
        assertEquals(1, Regex("""if \(req\.e\.canRename\) \{""").findAll(t).count())
        assertEquals(1, Regex("""if \(req\.e\.isTs\) \{""").findAll(t).count())
        assertEquals(1, Regex("""if \(req\.e\.canExtractAudio\) \{""").findAll(t).count())
    }

    @Test fun setiapBarisMenutupLembarDuluSebelumAksi() {
        val t = sheets()
        // 12 baris di FileSheet: tiap-tiapnya onDismiss() lalu aksinya
        assertEquals(12, Regex("""SheetRow\(R\.drawable\.\w+, R\.string\.\w+\) \{\s+onDismiss\(\)""").findAll(t).count())
    }

    @Test fun aturanTombolSimpanDialogTetap() {
        val t = sheets()
        assertTrue("val ok = name.isNotBlank() && name.trim() != e.name && '/' !in name" in t)
        assertTrue("val ok = name.isNotBlank() && '/' !in name" in t)
        assertTrue("onConfirm(name.trim())" in t)
        assertTrue("onConfirm(name.trim(), folder)" in t)
        assertTrue("var name by remember(e.docId) { mutableStateOf(e.name) }" in t)
        assertTrue("var folder by remember { mutableStateOf(true) }" in t)
    }

    @Test fun informasiMenampilkanUkuranDanTanggalHanyaBilaAda() {
        val t = sheets()
        assertTrue("if (e.size >= 0L) InfoLine(R.string.berkas_info_size, sizeText(e.size) + \" (\" + e.size + \" B)\")" in t)
        assertTrue("if (e.modified > 0L) {" in t)
        assertTrue("""e.mime.ifEmpty { "?" }""" in t)
    }
}
