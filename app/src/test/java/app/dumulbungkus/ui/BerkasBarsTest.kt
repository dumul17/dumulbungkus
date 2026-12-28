package app.dumulbungkus.ui

import app.dumulbungkus.AkarSumber
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.36.334: karakterisasi bilah atas dan bilah kecil Berkas (bedah BerkasScreen batch 11). Satu-satunya bagian murni
 * adalah [shortPath], diuji langsung; sisanya Compose callback, jadi pagar sumber (gaya BerkasSheetsTest) untuk rumah
 * barunya dan aturan yang pernah diputuskan. Tidak ada test perilaku UI karangan.
 */
class BerkasBarsTest {
    private fun dir(): File = AkarSumber.folder("ui")

    private fun code(name: String): List<String> = File(dir(), name).readLines().filterNot {
        val t = it.trim()
        t.startsWith("*") || t.startsWith("//") || t.startsWith("/*")
    }

    private fun bars(): String = code("BerkasBars.kt").joinToString("\n")

    @Test fun jalurPendekApaAdanya() {
        assertEquals("", shortPath(""))
        assertEquals("Download / Video", shortPath("Download / Video"))
        val tepat = "a".repeat(34)
        assertEquals(tepat, shortPath(tepat))
    }

    @Test fun jalurPanjangDipotongDariDepanDenganElipsis() {
        val p = "x" + "b".repeat(34) // 35 huruf
        val s = shortPath(p)
        assertEquals("\u2026" + "b".repeat(33), s)
        assertEquals(34, s.length)
        assertEquals("\u2026def", shortPath("abcdef", 4))
        assertEquals("\u2026" + "Video / Lama", shortPath("Download / Film / Video / Lama", 13))
    }

    @Test fun layarTidakMemilikiLagiBilah() {
        val screen = code("BerkasScreen.kt")
        for (n in listOf(
            "fun BerkasBar(", "fun ViewPanel(", "fun PanelTitle(", "fun OptCell(",
            "fun SelectBar(", "fun PasteBar(", "fun SearchBar(", "fun shortPath(",
        )) {
            assertFalse(n, screen.any { n in it })
        }
        // pemanggilnya tetap di layar utama
        assertEquals(1, screen.count { "SelectBar(" in it })
        assertEquals(1, screen.count { "SearchBar(" in it })
        assertEquals(1, screen.count { "BerkasBar(" in it })
        assertEquals(1, screen.count { "PasteBar(" in it })
        assertEquals(0, screen.count { "shortPath(" in it })
    }

    @Test fun visibilitasHanyaYangDipanggilLayarYangInternal() {
        val t = code("BerkasBars.kt")
        for (n in listOf(
            "internal fun shortPath(", "internal fun BerkasBar(", "internal fun ViewPanel(",
            "internal fun SelectBar(", "internal fun PasteBar(", "internal fun SearchBar(",
        )) {
            assertTrue(n, t.any { n in it })
        }
        assertTrue(t.any { "private fun PanelTitle(" in it })
        assertTrue(t.any { "private fun OptCell(" in it })
    }

    @Test fun bilahPilihBanyakTetap() {
        val t = bars()
        // salin, potong, hapus baru aktif kalau ada yang dipilih
        assertEquals(3, Regex("""IconButton\(onClick = on(Copy|Cut|Delete), enabled = count > 0\)""").findAll(t).count())
        // v0.36.637: Bagikan hanya aktif kalau ada file yang bisa dibagikan (folder saja tidak cukup)
        assertEquals(1, Regex("""IconButton\(onClick = onShare, enabled = canShare\)""").findAll(t).count())
        assertTrue("if (allPicked) R.string.berkas_select_none else R.string.berkas_select_all" in t)
        // v0.36.637 r2: dua baris dan Pilih semua/Kosongkan ikon, bukan teks yang menggencet judul/aksi
        assertTrue("Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp))" in t)
        assertEquals(1, Regex("""IconButton\(onClick = onAll\)""").findAll(t).count())
        assertFalse("TextButton(onClick = onAll)" in t)
        assertTrue("if (allPicked) R.drawable.ic_deselect else R.drawable.ic_select_all" in t)
        assertTrue("horizontalArrangement = Arrangement.End" in t)
    }

    @Test fun bilahTempelDanPanelTampilanTetap() {
        val t = bars()
        assertTrue("if (cut) R.string.berkas_clip_cut else R.string.berkas_clip_copy" in t)
        // v0.36.688: Tempel ikon ic_paste seragam tombol X, contentDescription tetap teks Tempel
        assertTrue("IconButton(onClick = onPaste, enabled = canPaste) { Icon(painterResource(R.drawable.ic_paste), stringResource(R.string.berkas_paste)) }" in t)
        assertFalse("TextButton(onClick = onPaste" in t)
        // panel tampilan: Daftar, Grid, saklar Subfolder, lalu urutan dari semua Sort + Menurun
        assertTrue("Sort.values().forEach { o -> OptCell(null, o.label, sort == o) { onSort(o) } }" in t)
        assertTrue("OptCell(null, R.string.berkas_sort_desc, desc, onDesc)" in t)
    }

    @Test fun jalurIndukDipotongLewatShortPath() {
        assertTrue("""text = shortPath(parents.joinToString(" / "))""" in bars())
    }
}
