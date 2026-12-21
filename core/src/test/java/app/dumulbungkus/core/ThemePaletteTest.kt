package app.dumulbungkus.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.36.474 (tema ekspor-impor, patch 1): karakterisasi hex LAMA hijau daun, plus baca/tulis [ThemeJson].
 * v0.36.478: hex lama itu sekarang stok bonus [ThemePalette.HijauDaun]; bawaan pindah netral gelap/terang.
 */
class ThemePaletteTest {
    private val hexLama = linkedMapOf(
        // Cyber + skema Material
        "backgroundTop" to 0xFF2A7A35L, "background" to 0xFF28733AL, "backgroundBottom" to 0xFF1F5E2CL,
        "surface" to 0xF01A4A2CL, "surfaceVariant" to 0xB8123F24L, "surfaceHigh" to 0xF2205232L,
        "surfaceHighest" to 0xF22A6140L, "surfaceLowest" to 0xFF0F2E1BL,
        "primary" to 0xFFF2CC60L, "onPrimary" to 0xFF2B1D00L, "primaryContainer" to 0xFFF0883EL, "onPrimaryContainer" to 0xFF2B1000L,
        "secondary" to 0xFFD6EFA6L, "onSecondary" to 0xFF12300FL, "secondaryContainer" to 0xFF1F5E2CL, "onSecondaryContainer" to 0xFFE6F7BFL,
        "tertiary" to 0xFFF0883EL, "onTertiary" to 0xFF2B1000L, "tertiaryContainer" to 0xFF7A3F10L, "onTertiaryContainer" to 0xFFFFD9BFL,
        "error" to 0xFFFF8F8AL, "onError" to 0xFF3A0010L, "errorContainer" to 0xFF7A2430L, "onErrorContainer" to 0xFFFFE1E3L,
        "onBackground" to 0xFFF4FBEAL, "onSurface" to 0xFFFBEFF8L, "onSurfaceVariant" to 0xFFE3F0D2L,
        "outline" to 0xFFCFE6B0L, "outlineVariant" to 0xFF5E9A5FL,
        "accentA" to 0xFFF2CC60L, "accentB" to 0xFFF0883EL, "brandSoft" to 0xFFE6F7BFL, "brandEnd" to 0xFFFFA352L,
        // GlassSurface, BrowserGlass, toast
        "glassBase" to 0x590B2E16L, "glassSheen" to 0x8CA23FA8L, "toastTop" to 0xF2255E39L, "toastBottom" to 0xF26B3470L,
        "barBase" to 0xFF143D24L,
        // Cyber.Green / Amber / Rose
        "ok" to 0xFF7DDB8AL, "warn" to 0xFFE3B341L, "fail" to 0xFFFF8F8AL,
    )

    @Test fun stokHijauDaunSamaPersisDenganHexLama() {
        assertEquals(hexLama, ThemePalette.HijauDaun.toMap())
    }

    @Test fun bawaanNetralDanTerangTerdeteksi() {
        // v0.36.478: bawaan gelap/terang netral, stok hijau daun tetap ada; terang hanya palet siang.
        assertTrue(ThemePalette.Terang.terang)
        assertTrue(ThemePalette.HijauDaunTerang.terang)
        assertTrue(!ThemePalette.Bawaan.terang)
        assertTrue(!ThemePalette.HijauDaun.terang)
        assertTrue(ThemePalette.Bawaan != ThemePalette.HijauDaun)
        assertTrue(ThemePalette.Terang != ThemePalette.HijauDaunTerang)
    }

    /** Menangkap properti baru yang lupa dimasukkan ke toMap/fromMap (ekspor atau impor diam-diam menjatuhkannya). */
    @Test fun semuaPropertiMasukToMap() {
        val medan = ThemePalette::class.java.declaredFields.count { !java.lang.reflect.Modifier.isStatic(it.modifiers) }
        assertEquals(medan, ThemePalette.Bawaan.toMap().size)
    }

    @Test fun fromMapMemakaiSetiapKunci() {
        val ubah = hexLama.mapValues { (_, v) -> v xor 0x00010101L }
        assertEquals(ubah, ThemePalette.fromMap(ubah).toMap())
    }

    @Test fun turunanViewSamaDenganParseColorLama() {
        val p = ThemePalette.HijauDaun
        assertEquals(listOf(0xF2255E39L.toInt(), 0xF21A4A2CL.toInt(), 0xF26B3470L.toInt()), p.toastGradient.toList())
        assertEquals(0x66F2CC60, p.rimBottomInt)
        assertEquals(0x990B2E16.toInt(), p.pillBaseInt)
    }

    @Test fun paletAktifAwalnyaBawaan() {
        assertEquals(ThemePalette.Bawaan, ActivePalette.current)
    }

    @Test fun warnaTujuhDanSembilanDigit() {
        assertEquals(0xFF112233L, ThemeJson.parseWarna("#112233"))
        assertEquals(0x80112233L, ThemeJson.parseWarna("#80112233"))
        assertEquals(0xFFAABBCCL, ThemeJson.parseWarna(" #aabbcc "))
        assertNull(ThemeJson.parseWarna("112233"))
        assertNull(ThemeJson.parseWarna("#12345"))
        assertNull(ThemeJson.parseWarna("#GG1122"))
        assertNull(ThemeJson.parseWarna(""))
        assertEquals("#112233", ThemeJson.formatWarna(0xFF112233L))
        assertEquals("#80112233", ThemeJson.formatWarna(0x80112233L))
        assertEquals("#000000", ThemeJson.formatWarna(0xFF000000L))
    }

    @Test fun eksporLengkapLaluImporKembaliSama() {
        val teks = ThemeJson.serialize("Hijau Daun", ThemePalette.HijauDaun)
        val h = ThemeJson.parse(teks) as ThemeJson.Hasil.Ok
        assertEquals("Hijau Daun", h.nama)
        assertEquals(ThemePalette.HijauDaun, h.palet)
        assertEquals(emptyList<String>(), h.kunciTakDikenal)
        assertEquals(ThemePalette.Bawaan.toMap().size, Regex("\"#[0-9A-F]{6,8}\"").findAll(teks).count())
    }

    @Test fun roundTripPaletBukanBawaan() {
        val p = ThemePalette.fromMap(mapOf("background" to 0xFF102030L, "glassBase" to 0x40112233L, "ok" to 0xFF00FF00L))
        val h = ThemeJson.parse(ThemeJson.serialize("Uji \"kutip\" \\ garis", p)) as ThemeJson.Hasil.Ok
        assertEquals(p, h.palet)
        assertEquals("Uji \"kutip\" \\ garis", h.nama)
    }

    @Test fun kunciHilangJatuhKeBawaanPerKunci() {
        val h = ThemeJson.parse("""{"bungkusTema":1,"warna":{"primary":"#112233"}}""") as ThemeJson.Hasil.Ok
        assertEquals(0xFF112233L, h.palet.primary)
        assertEquals(ThemePalette.Bawaan.copy(primary = 0xFF112233L), h.palet)
        assertEquals("", h.nama)
    }

    @Test fun warnaTidakAdaBerartiBawaanSemua() {
        val h = ThemeJson.parse("""{"bungkusTema":1}""") as ThemeJson.Hasil.Ok
        assertEquals(ThemePalette.Bawaan, h.palet)
    }

    @Test fun kunciTakDikenalDiabaikanDanDilaporkan() {
        val h = ThemeJson.parse("""{"bungkusTema":1,"warna":{"warnaBaruDariMasaDepan":"#112233","ok":"#00FF00"},"lain":[1,{"a":null}]}""") as ThemeJson.Hasil.Ok
        assertEquals(listOf("warnaBaruDariMasaDepan"), h.kunciTakDikenal)
        assertEquals(0xFF00FF00L, h.palet.ok)
    }

    @Test fun warnaRusakMenolakSeluruhImporDanMenyebutKunci() {
        val h = ThemeJson.parse("""{"bungkusTema":1,"warna":{"ok":"#00FF00","surface":"merah"}}""") as ThemeJson.Hasil.Gagal
        assertTrue(h.pesan, "surface" in h.pesan)
        val angka = ThemeJson.parse("""{"bungkusTema":1,"warna":{"outline":123}}""") as ThemeJson.Hasil.Gagal
        assertTrue(angka.pesan, "outline" in angka.pesan)
    }

    @Test fun versiBerkasDijaga() {
        assertTrue(ThemeJson.parse("""{"warna":{}}""") is ThemeJson.Hasil.Gagal)
        assertTrue(ThemeJson.parse("""{"bungkusTema":"1"}""") is ThemeJson.Hasil.Gagal)
        assertTrue(ThemeJson.parse("""{"bungkusTema":0}""") is ThemeJson.Hasil.Gagal)
        val baru = ThemeJson.parse("""{"bungkusTema":2}""") as ThemeJson.Hasil.Gagal
        assertTrue(baru.pesan, "versi 2" in baru.pesan)
    }

    @Test fun bentukBukanObjekDitolak() {
        assertTrue(ThemeJson.parse("[1,2]") is ThemeJson.Hasil.Gagal)
        assertTrue(ThemeJson.parse("\"teks\"") is ThemeJson.Hasil.Gagal)
        assertTrue(ThemeJson.parse("""{"bungkusTema":1,"warna":[]}""") is ThemeJson.Hasil.Gagal)
        assertTrue(ThemeJson.parse("""{"bungkusTema":1,"nama":5}""") is ThemeJson.Hasil.Gagal)
    }

    @Test fun jsonRusakTidakMelempar() {
        val rusak = listOf("", "{", "{\"a\"", "{\"a\":}", "{\"a\":1,}", "{\"bungkusTema\":1} sisa", "{\"a\":\"\\u12\"}", "{\"a\":\"x", "nul", "{\"a\":-}", "{\"a\":tru}")
        for (r in rusak) assertTrue("harus Gagal: $r", ThemeJson.parse(r) is ThemeJson.Hasil.Gagal)
    }

    @Test fun terlaluBesarDanTerlaluBersarangDitolak() {
        val besar = "{\"bungkusTema\":1,\"nama\":\"" + "a".repeat(ThemeJson.MAKS_KARAKTER) + "\"}"
        assertTrue(ThemeJson.parse(besar) is ThemeJson.Hasil.Gagal)
        val dalam = "{\"bungkusTema\":1,\"x\":" + "[".repeat(20) + "]".repeat(20) + "}"
        assertTrue(ThemeJson.parse(dalam) is ThemeJson.Hasil.Gagal)
    }

    @Test fun namaDibersihkanDanDipotong() {
        val h = ThemeJson.parse("{\"bungkusTema\":1,\"nama\":\"  Hijau\\u0007\\n Daun " + "x".repeat(60) + "\"}") as ThemeJson.Hasil.Ok
        assertEquals(ThemeJson.MAKS_NAMA, h.nama.length)
        assertTrue(h.nama, h.nama.startsWith("Hijau Daun"))
    }

    @Test fun bomDiawalBerkasDiterima() {
        assertTrue(ThemeJson.parse("\uFEFF{\"bungkusTema\":1}") is ThemeJson.Hasil.Ok)
    }

    @Test fun paletBawaanMengikutiMode() {
        // v0.36.477: SISTEM mengikuti sistem, TERANG/GELAP memaksa
        assertEquals(ThemePalette.Terang, paletBawaan(TemaMode.SISTEM, sistemGelap = false))
        assertEquals(ThemePalette.Bawaan, paletBawaan(TemaMode.SISTEM, sistemGelap = true))
        assertEquals(ThemePalette.Terang, paletBawaan(TemaMode.TERANG, sistemGelap = true))
        assertEquals(ThemePalette.Bawaan, paletBawaan(TemaMode.GELAP, sistemGelap = false))
    }
}
