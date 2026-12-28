package app.dumulbungkus

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * v0.36.675 (batch refactor 12): pagar pemasangan UnitValidator + vonis
 * playlist per jalur. Isi vonis dikunci UnitValidatorTest (core) dan
 * HlsVonisTest (media); pagar ini mengunci jalur mana memakai konteks/pintu
 * mana, supaya sekuensial/paralel tertukar atau gerbang subtitle lahir lagi
 * sebagai salinan di pemanggil itu merah, bukan senyap.
 */
class UnitValidatorBoundaryTest {
    private fun hitung(berkas: String, pola: String): Int =
        Regex(pola).findAll(AkarSumber.berkas(berkas).readText()).count()

    @Test fun tiapJalurMemakaiKonteksnya() {
        val h = "download/HlsTransport.kt"
        // dua penulis, dua konteks akhir: sekuensial sekali, paralel sekali
        assertEquals(1, hitung(h, """UnitValidator\.Konteks\.SEKUENSIAL"""))
        assertEquals(1, hitung(h, """UnitValidator\.Konteks\.PARALEL"""))
        // pintu khas sekuensial: deklarasi sebelum tulis + cek aliran
        assertEquals(1, hitung(h, """UnitValidator\.deklarasi\("""))
        assertEquals(1, hitung(h, """UnitValidator\.aliran\("""))
        // pemilihan titik cek + provisional: dua jalur masing-masing
        assertEquals(2, hitung(h, """UnitValidator\.cekTerpilih\("""))
        assertEquals(2, hitung(h, """UnitValidator\.provisionalDari\("""))
        // CRC: sekuensial sekali, paralel dua kali (batas lalu isi)
        assertEquals(3, hitung(h, """UnitValidator\.crc\("""))
        // salinan keputusan lama tidak lahir lagi di penulis
        assertEquals(0, hitung(h, """knownSize < -1L|raw < -1L"""))
        assertEquals(0, hitung(h, """it\.len in 1\.\.already"""))
    }

    @Test fun vonisPlaylistSatuPintu() {
        // unduh: pumpHls sekali; Cek: requirePlayable + rendition + pilihan kualitas
        assertEquals(1, hitung("download/HlsTransport.kt", """\.vonisUnduh\(\)"""))
        assertEquals(3, hitung("extract/DirectExtractor.kt", """\.vonisUnduh\(\)"""))
        // gerbang subtitle: pumpVtt + Cek rendition, bukan salinan any{} lagi
        assertEquals(1, hitung("download/HlsTransport.kt", """\.vttProblem\(\)"""))
        assertEquals(1, hitung("extract/DirectExtractor.kt", """\.vttProblem\(\)"""))
        assertEquals(0, hitung("download/HlsTransport.kt", """subtitle terenkripsi|subtitle dengan BYTERANGE"""))
        assertEquals(0, hitung("extract/DirectExtractor.kt", """media\.problem|media\.live"""))
        // thumbnail sengaja di luar pintu: live tetap diambil gambarnya
        assertEquals(0, hitung("browser/sniff/HitThumbs.kt", """vonisUnduh"""))
        assertEquals(1, hitung("browser/sniff/HitThumbs.kt", """media\.problem"""))
    }
}
