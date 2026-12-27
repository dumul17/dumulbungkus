package app.dumulbungkus.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Batch refactor 1 (karakterisasi saja): perilaku lama [DirectLinks]/[DirectSource]
 * dikunci apa adanya sebelum batch berikutnya menyentuh jalur Direct.
 * Nol perubahan perilaku produksi di patch ini.
 */
class DirectLinksCharacterizationTest {
    @Test fun looksLikeFileHanyaEkstensiDikenalDiSegmenTerakhir() {
        assertTrue(DirectLinks.looksLikeFile("https://x.test/y/berkas.ZIP?token=1"))
        assertTrue(DirectLinks.looksLikeFile("https://x.test/live.m3u8"))
        assertFalse(DirectLinks.looksLikeFile("https://x.test/halaman.html"))
        assertFalse(DirectLinks.looksLikeFile("https://x.test/berkas.zip/halaman"))
        assertFalse(DirectLinks.looksLikeFile("bukan alamat"))
        assertFalse(DirectLinks.looksLikeFile("ftp://x.test/berkas.zip"))
    }

    @Test fun extForMengabaikanParameterDanHurufBesar() {
        assertEquals("mp4", DirectLinks.extFor("Video/MP4; charset=binary"))
        assertEquals("csv", DirectLinks.extFor(" text/csv "))
        assertEquals("", DirectLinks.extFor("application/octet-stream"))
        assertEquals("", DirectLinks.extFor(""))
    }

    @Test fun filenameFromMengutamakanFilenameBintang() {
        assertEquals(
            "laporan akhir.pdf",
            DirectLinks.filenameFrom("attachment; filename=\"lama.pdf\"; filename*=UTF-8''laporan%20akhir.pdf"),
        )
        assertEquals("a+b.zip", DirectLinks.filenameFrom("attachment; filename*=UTF-8''a+b.zip"))
        assertEquals("biasa.zip", DirectLinks.filenameFrom("attachment; filename=biasa.zip; size=3"))
        assertNull(DirectLinks.filenameFrom("attachment"))
        assertNull(DirectLinks.filenameFrom(null))
    }

    @Test fun cleanNameMembuangPemisahDanTitikAwal() {
        assertEquals("_a_b_c_.mp4", DirectLinks.cleanName("../a/b:c?.mp4"))
        assertEquals("nama", DirectLinks.cleanName("  .nama  "))
        val panjang = DirectLinks.cleanName("x".repeat(200) + ".mp4")
        assertEquals(150, panjang.length)
        assertTrue(panjang.endsWith(".mp4"))
    }

    @Test fun keyOfMembuangFragmentSaja() {
        assertEquals(
            "direct:https://x.test/a.zip?token=1",
            DirectSource.keyOf(" https://x.test/a.zip?token=1#bab2 "),
        )
        assertEquals("direct:bukan alamat", DirectSource.keyOf(" BUKAN ALAMAT "))
        assertTrue(DirectSource.canHandle("https://x.test/halaman"))
        assertFalse(DirectLaneSource("direct2", "Link langsung 2").canHandle("https://x.test/a.zip"))
        assertEquals(
            listOf("direct", "direct2", "direct3", "direct4", "direct5", "direct6"),
            DirectLaneSet.ids,
        )
    }
}
