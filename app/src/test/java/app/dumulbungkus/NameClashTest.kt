package app.dumulbungkus

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** v0.36.124: bagian murni dari setelan "kalau nama file sudah ada" ([NameClash]). */
class NameClashTest {
    @Test fun kunciTersimpanKembaliKePilihan() {
        NameClash.values().forEach { assertEquals(it, NameClash.of(it.key)) }
    }

    @Test fun kunciKosongAtauAsingJatuhKeOtomatis() {
        assertEquals(NameClash.AUTO, NameClash.of(null))
        assertEquals(NameClash.AUTO, NameClash.of(""))
        assertEquals(NameClash.AUTO, NameClash.of("hapus-semua"))
    }

    @Test fun namaBernomor() {
        assertEquals("05 (2).mp4", NameClash.numbered("05.mp4", 2))
        assertEquals("laporan.final (3).pdf", NameClash.numbered("laporan.final.pdf", 3))
        assertEquals("README (2)", NameClash.numbered("README", 2))
        assertEquals(".bashrc (2)", NameClash.numbered(".bashrc", 2)) // titik di awal bukan ekstensi
    }

    @Test fun varianHanyaYangBerangka() {
        assertTrue(NameClash.isVariantOf("05 (2).mp4", "05.mp4"))
        assertTrue(NameClash.isVariantOf("05 (12).mp4", "05.mp4"))
        assertFalse(NameClash.isVariantOf("05 (lama).mp4", "05.mp4")) // salinan Otomatis bukan varian
        assertFalse(NameClash.isVariantOf("05.mp4", "05.mp4"))
        assertFalse(NameClash.isVariantOf("05 (2).mkv", "05.mp4"))
        assertFalse(NameClash.isVariantOf("x05 (2).mp4", "05.mp4"))
        assertTrue(NameClash.isVariantOf("a+b (2).mp4", "a+b.mp4")) // karakter regex di nama tidak merusak pencocokan
        assertFalse(NameClash.isVariantOf("aab (2).mp4", "a+b.mp4"))
    }
}
