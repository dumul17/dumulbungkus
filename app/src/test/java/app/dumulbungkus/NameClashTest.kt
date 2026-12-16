package app.dumulbungkus

import app.dumulbungkus.download.NameClash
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

    // ---- v0.36.126: mode Tanya

    @Test fun tanyaBukanPerilakuJadiDiselesaikanKeOtomatis() {
        assertEquals(NameClash.AUTO, NameClash.ASK.resolved())
        assertEquals(NameClash.RENAME, NameClash.RENAME.resolved())
        assertEquals(NameClash.OVERWRITE, NameClash.OVERWRITE.resolved())
        assertEquals(NameClash.SKIP, NameClash.SKIP.resolved())
        assertEquals(NameClash.AUTO, NameClash.AUTO.resolved())
        assertEquals(NameClash.ASK, NameClash.of("ask"))
    }

    @Test fun bentrokHanyaKalauUkuranJelasBeda() {
        assertTrue(NameClash.isConflict(existingIsFile = true, existingSize = 100L, newSize = 200L))
        assertFalse(NameClash.isConflict(true, 100L, 100L)) // sama = sudah utuh, bukan bentrok
        assertFalse(NameClash.isConflict(false, 100L, 200L)) // folder bernama sama: bukan urusan di sini
        assertFalse(NameClash.isConflict(true, 0L, 200L)) // file kosong ditimpa diam-diam, seperti perilaku lama
        assertFalse(NameClash.isConflict(true, 100L, 0L)) // ukuran baru belum diketahui
        assertFalse(NameClash.isConflict(true, -1L, 200L)) // ukuran lama tidak terbaca
        assertFalse(NameClash.isConflict(true, 100L, 200L, estimated = true)) // HLS/DASH: ukuran hanya perkiraan
    }

    @Test fun bentrokBelakanganTidakMenyentuhFileLamaUntukGantiNamaDanLewati() {
        // v0.36.151 (audit #4)
        assertTrue(NameClash.RENAME.keepsExisting())
        assertTrue(NameClash.SKIP.keepsExisting())
        assertFalse(NameClash.AUTO.keepsExisting())
        assertFalse(NameClash.OVERWRITE.keepsExisting())
        assertFalse(NameClash.ASK.resolved().keepsExisting()) // ASK yang belum dijawab jatuh ke AUTO
    }
}
