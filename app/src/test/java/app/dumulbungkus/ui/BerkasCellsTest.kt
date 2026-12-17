package app.dumulbungkus.ui

import android.provider.DocumentsContract
import app.dumulbungkus.R
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.36.330: karakterisasi sel grid dan baris daftar Berkas (bedah BerkasScreen batch 9). Bagian murni (ikon, subjudul,
 * teks ukuran) diuji langsung; komposabelnya pagar sumber (gaya CheckProgressBoundaryTest).
 */
class BerkasCellsTest {
    private val dir = DocumentsContract.Document.MIME_TYPE_DIR

    private fun f(name: String, size: Long = 1L, mime: String = "application/octet-stream", parentPath: String = "") =
        Entry("id", name, mime, size, 0L, 0).also { it.parentPath = parentPath }

    private fun d(name: String, parentPath: String = "") =
        Entry("id", name, dir, -1L, 0L, 0).also { it.parentPath = parentPath }

    @Test fun ikonMengikutKategori() {
        assertEquals(R.drawable.ic_folder, iconFor(d("x")))
        assertEquals(R.drawable.ic_videocam, iconFor(f("a.mp4")))
        assertEquals(R.drawable.ic_audiotrack, iconFor(f("a.mp3")))
        assertEquals(R.drawable.ic_image, iconFor(f("a.png")))
        assertEquals(R.drawable.ic_description, iconFor(f("a.pdf")))
        assertEquals(R.drawable.ic_insert_drive_file, iconFor(f("a.bin")))
    }

    @Test fun teksUkuranTanpaDesimal() {
        assertEquals("", sizeText(-1L))
        assertEquals("0 B", sizeText(0L))
        assertEquals("1023 B", sizeText(1023L))
        assertEquals("2 KB", sizeText(2048L))
    }

    @Test fun teksUkuranBesarMemakaiSatuanYangPas() {
        assertTrue(sizeText(5L * 1024 * 1024).endsWith(" MB"))
        assertTrue(sizeText(3L * 1024 * 1024 * 1024).endsWith(" GB"))
    }

    @Test fun subjudulFileUkuranDanJalur() {
        assertEquals("2 KB \u00b7 A / B", subtitleOf(f("a.bin", size = 2048L, parentPath = "A / B")))
        assertEquals("2 KB", subtitleOf(f("a.bin", size = 2048L)))
    }

    @Test fun subjudulFolderTanpaUkuranDanUkuranTakDikenalDilewati() {
        assertEquals("A", subtitleOf(d("sub", parentPath = "A")))
        assertEquals("", subtitleOf(d("sub")))
        assertEquals("A", subtitleOf(f("a.bin", size = -1L, parentPath = "A")))
    }

    private fun cells(): String {
        val d = listOf("src/main/java/app/dumulbungkus/ui", "app/src/main/java/app/dumulbungkus/ui").map { File(it) }.firstOrNull { it.isDirectory }
        return File(checkNotNull(d) { "sumber tidak ketemu dari ${File(".").absolutePath}" }, "BerkasCells.kt").readText()
    }

    /** v0.35.107: ketuk gambar mini = tandai, ketuk teks nama = buka. Ukuran ikon grid 56/40 dan daftar 36/30. */
    @Test fun ketukGambarMiniMenandaiDanTeksMembuka() {
        val t = cells()
        assertEquals(2, Regex("""combinedClickable\(onClick = onMark, onLongClick = onLongClick\)""").findAll(t).count())
        assertEquals(2, Regex("""combinedClickable\(onClick = onClick, onLongClick = onLongClick\)""").findAll(t).count())
        assertTrue("iconSize = if (e.isDir) 56 else 40, badge = 30" in t)
        assertTrue("iconSize = if (e.isDir) 36 else 30, badge = 22" in t)
    }

    @Test fun layarTidakMemilikiLagiSel() {
        val d = listOf("src/main/java/app/dumulbungkus/ui", "app/src/main/java/app/dumulbungkus/ui").map { File(it) }.first { it.isDirectory }
        val screen = File(d, "BerkasScreen.kt").readText()
        for (n in listOf("fun GridCell(", "fun ListRow(", "fun UpRow(", "fun UpCell(", "fun TileContent(", "fun iconFor(", "fun subtitleOf(")) {
            assertFalse(n, n in screen)
        }
    }
}
