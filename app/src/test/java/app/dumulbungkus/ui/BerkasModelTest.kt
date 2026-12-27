package app.dumulbungkus.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** v0.36.321: karakterisasi model tab Berkas (bedah BerkasScreen batch 1). */
class BerkasModelTest {
    private fun entry(name: String, mime: String = "application/octet-stream") = Entry("id", name, mime, 1L, 0L, 0)

    /** Disimpan sebagai ordinal di `berkas_prefs`: urutan tidak boleh berubah. */
    @Test fun urutanSortTetap() {
        assertEquals(listOf("Nama", "Ukuran", "Tanggal"), Sort.values().map { it.name })
    }

    @Test fun kategoriDariEkstensiDanMime() {
        assertEquals(Cat.Video, entry("a.MKV").cat)
        assertEquals(Cat.Audio, entry("a.opus").cat)
        assertEquals(Cat.Foto, entry("tanpaekstensi", "image/png").cat)
        assertEquals(Cat.Dokumen, entry("a.pdf").cat)
        assertEquals(Cat.Semua, entry("a.bin").cat)
    }

    @Test fun partBukanZipDanBukanMedia() {
        assertTrue(entry("a.zip").isZip)
        val part = entry("a.mp4.part")
        assertTrue(part.isPart)
        assertEquals(false, part.isZip)
        assertEquals(false, part.isMedia)
        assertTrue(entry("a.mp4.ppart").isPart)
        assertEquals(false, entry("a.mp4.ppart").isMedia)
    }
}
