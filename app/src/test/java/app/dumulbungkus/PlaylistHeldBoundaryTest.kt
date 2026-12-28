package app.dumulbungkus

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * v0.36.678 (batch refactor 15, terakhir): pagar pemasangan PlaylistSession + mode held/parked.
 * Isi kebijakan sesi dikunci PlaylistSessionTest (media); pagar ini mengunci jalur mana memakai
 * kebijakan/mode mana, supaya Best/LowestThumb/RewriteAll tertukar atau intercept lahir diam-diam
 * di klien pengaman itu merah, bukan senyap. Sapu batch terakhir: parse playlist produksi hanya
 * di dalam PlaylistSession, salinan pemilih lama tidak lahir lagi di pemanggil.
 */
class PlaylistHeldBoundaryTest {
    private fun hitung(berkas: String, pola: String): Int =
        Regex(pola).findAll(AkarSumber.berkas(berkas).readText()).count()

    @Test fun tiapJalurPlaylistMemakaiKebijakannya() {
        // Cek: sesi dibuka di fetchHls + hlsChoices + dua playlist anak (rendition/pilihan)
        assertEquals(4, hitung("extract/DirectExtractor.kt", """PlaylistSession\.open\("""))
        assertEquals(1, hitung("extract/DirectExtractor.kt", """sesi\.choices\(MAX_VARIANTS\)"""))
        assertEquals(1, hitung("extract/DirectExtractor.kt", """sesi\.renditions\(\)"""))
        // thumbnail: terendah, bukan terbaik; salinan saringan lama habis
        assertEquals(1, hitung("browser/sniff/HitThumbs.kt", """sesi\.lowestThumb\(\)"""))
        assertEquals(0, hitung("browser/sniff/HitThumbs.kt", """minByOrNull|filter \{ it\.height"""))
        // pengunduh: terbaik lewat sesi; PlayProxy: tulis ulang semua, tidak memilih varian
        assertEquals(1, hitung("media/HlsParser.kt", """sesi\.best\(\)"""))
        assertEquals(2, hitung("media/PlayProxy.kt", """\.rewriteAll\(::route\)"""))
        assertEquals(0, hitung("media/PlayProxy.kt", """parseMaster|lowestThumb|\.best\(\)"""))
        // parse playlist produksi hanya di dalam sesi (definisi parser sendiri di HlsParser)
        for (f in listOf(
            "extract/DirectExtractor.kt", "browser/sniff/HitThumbs.kt",
            "media/PlayProxy.kt", "download/HlsTransport.kt",
        )) {
            assertEquals(f, 0, hitung(f, """HlsParser\.parseMaster\(|HlsParser\.parseMedia\(|HlsParser\.parseRenditions\("""))
        }
    }

    @Test fun modeHeldParkedEksplisitTanpaInterceptDiamDiam() {
        val h = "browser/page/HeldWebs.kt"
        // dua pintu, dua mode: ditahan diawasi navigasinya, parkir polos
        assertEquals(1, hitung(h, """safeClient\(HeldMode\.DITAHAN,"""))
        assertEquals(1, hitung(h, """safeClient\(HeldMode\.PARKIR,"""))
        assertEquals(2, hitung(h, """mode == HeldMode\.DITAHAN|mode != HeldMode\.DITAHAN"""))
        // harga sadar yang dicatat: klien pengaman tidak memasang intercept subresource;
        // menambahkannya adalah ubah perilaku berkeputusan, pagar ini wajib ikut berubah terang-terangan
        assertEquals(0, hitung(h, """override fun shouldInterceptRequest"""))
        // SW: Referer bukan pageHost vonis (keputusan 531), tidak digeser batch ini
        assertEquals(1, hitung("browser/ads/AdServiceWorker.kt", """shouldBlock\(url, "", media, sub, method\)"""))
    }
}
