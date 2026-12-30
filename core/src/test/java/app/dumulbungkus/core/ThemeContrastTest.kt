package app.dumulbungkus.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.36.476 (tema ekspor-impor, patch 3): kontras tema dan pembacaan berkas tema yang dibatasi. Peringatan kontras tidak memblokir impor,
 * tapi palet bawaan harus bersih dari peringatan.
 */
class ThemeContrastTest {
    @Test fun hitamDiPutihDuaPuluhSatu() {
        assertEquals(21.0, ThemeContrast.rasio(0xFF000000L, 0xFFFFFFFFL), 0.001)
        assertEquals(1.0, ThemeContrast.rasio(0xFF336699L, 0xFF336699L), 0.001)
    }

    @Test fun tumpukTembusPandang() {
        assertEquals(0xFF808080L, ThemeContrast.tumpuk(0x80FFFFFFL, 0xFF000000L))
        assertEquals(0xFFFFFFFFL, ThemeContrast.tumpuk(0xFFFFFFFFL, 0xFF000000L))
        assertEquals(0xFF123456L, ThemeContrast.tumpuk(0x00FFFFFFL, 0xFF123456L))
    }

    @Test fun bawaanBersihDariPeringatan() {
        assertEquals(emptyList<String>(), ThemeContrast.peringatan(ThemePalette.Bawaan))
        // v0.36.478: palet terang netral dan kedua stok hijau daun juga wajib bersih peringatan
        assertEquals(emptyList<String>(), ThemeContrast.peringatan(ThemePalette.Terang))
        assertEquals(emptyList<String>(), ThemeContrast.peringatan(ThemePalette.HijauDaun))
        assertEquals(emptyList<String>(), ThemeContrast.peringatan(ThemePalette.HijauDaunTerang))
        assertEquals(emptyList<String>(), ThemeContrast.peringatan(ThemePalette.Og447))
    }

    @Test fun teksTerangDiLatarTerangDiperingatkan() {
        val p = ThemePalette.HijauDaun.copy(backgroundTop = 0xFFEEEEEE, background = 0xFFEEEEEE, backgroundBottom = 0xFFEEEEEE)
        val w = ThemeContrast.peringatan(p)
        assertEquals(1, w.size)
        assertTrue(w[0], w[0].startsWith("Teks di latar cuma 1,1:1 (butuh 4,5:1)"))
    }

    @Test fun ujungGradienTerburukYangDipakai() {
        // dua ujung aman, satu ujung putih: tetap diperingatkan
        val p = ThemePalette.HijauDaun.copy(backgroundBottom = 0xFFFFFFFF)
        assertTrue(ThemeContrast.peringatan(p).any { it.startsWith("Teks di latar") })
    }

    @Test fun aksenDiKartuButuhTiga() {
        val p = ThemePalette.HijauDaun.copy(primary = 0xFF1A4A2C)
        val w = ThemeContrast.peringatan(p)
        assertTrue(w.toString(), w.any { it.startsWith("Warna utama di kartu") && "(butuh 3:1)" in it && it.endsWith("susah terlihat") })
    }

    @Test fun koma() {
        assertEquals("2,1", ThemeContrast.teks(2.14))
        assertEquals("4,5", ThemeContrast.teks(4.5))
    }

    // ---- berkas dari luar

    @Test fun bacaBatasMenolakBerkasRaksasaTanpaMembacaHabis() {
        val besar = object : java.io.InputStream() {
            var dibaca = 0L
            override fun read(): Int { dibaca++; return 'a'.code }
            override fun read(b: ByteArray, off: Int, len: Int): Int { dibaca += len; java.util.Arrays.fill(b, off, off + len, 'a'.code.toByte()); return len }
        }
        assertEquals(null, ThemeJson.bacaBatas(besar))
        assertTrue("berhenti tak lama setelah batas: ${besar.dibaca}", besar.dibaca < ThemeJson.MAKS_BYTES + 16 * 1024)
    }

    @Test fun bacaBatasMenerimaBerkasKecil() {
        val b = "{\"a\":1}".toByteArray()
        assertEquals(b.toList(), ThemeJson.bacaBatas(java.io.ByteArrayInputStream(b))!!.toList())
    }

    @Test fun parseBytesSamaDenganParse() {
        val teks = ThemeJson.serialize("Uji", ThemePalette.Bawaan)
        val a = ThemeJson.parseBytes(teks.toByteArray(Charsets.UTF_8)) as ThemeJson.Hasil.Ok
        assertEquals("Uji", a.nama)
        assertEquals(ThemePalette.Bawaan, a.palet)
        assertTrue(ThemeJson.parseBytes(ByteArray(ThemeJson.MAKS_BYTES + 1)) is ThemeJson.Hasil.Gagal)
    }

    @Test fun namaBerkas() {
        assertEquals("bungkus-tema-hijau-daun.json", ThemeJson.namaBerkas("Hijau Daun"))
        assertEquals("bungkus-tema-tema.json", ThemeJson.namaBerkas(""))
        assertEquals("bungkus-tema-tema.json", ThemeJson.namaBerkas("../../!!"))
        assertEquals("bungkus-tema-a-b.json", ThemeJson.namaBerkas("  A / B  "))
    }

    @Test fun eksporLaluImporRoundTripTanpaPeringatan() {
        val teks = ThemeJson.serialize(ThemeJson.NAMA_BAWAAN, ThemePalette.Bawaan)
        val h = ThemeJson.parse(teks) as ThemeJson.Hasil.Ok
        assertEquals(ThemePalette.Bawaan, h.palet)
        assertEquals(emptyList<String>(), h.kunciTakDikenal)
    }
}
