package app.dumulbungkus

import app.dumulbungkus.download.Pump
import app.dumulbungkus.download.keHasil
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * v0.36.672 (batch refactor 9): pagar pemasangan FailureKind/SourcePlan per jalur.
 * Isi tabelnya dikunci FailureKindSourcePlanTest di core; pagar ini mengunci jalur mana
 * memakai konteks/pintu mana, supaya tertukar konteks (403 unduh vs Cek) atau pintu
 * refresh (unduh vs putar) merah, bukan senyap. Sambungan penerjemah Pump ke
 * SourcePlan.Hasil juga dikunci langsung: tabel dan pemasangannya saja tidak cukup
 * kalau BAD/INTERRUPTED tertukar di penerjemahnya.
 */
class SourcePlanBoundaryTest {
    private fun hitung(berkas: String, pola: String): Int =
        Regex(pola).findAll(AkarSumber.berkas(berkas).readText()).count()

    @Test fun tiapJalurMemakaiPintunya() {
        // unduh: kedaluwarsa hanya lewat LinkRefresh konteks UNDUH
        assertEquals(1, hitung("download/LinkRefresh.kt", """FailureKind\.Konteks\.UNDUH"""))
        // Cek: playlist + probe file, dua-duanya konteks CEK
        assertEquals(2, hitung("extract/DirectExtractor.kt", """FailureKind\.Konteks\.CEK"""))
        // API Pixeldrain: boleh-ulang satu pintu
        assertEquals(1, hitung("extract/PixeldrainExtractor.kt", """FailureKind\.bolehUlangApi"""))
        // tangga jeda satu pintu di empat jalur yang dulu menyalin 1500L * attempt
        assertEquals(4, hitung("download/ZipDownloader.kt", """FailureKind\.backoffMs"""))
        assertEquals(1, hitung("extract/PixeldrainExtractor.kt", """FailureKind\.backoffMs"""))
        assertEquals(1, hitung("extract/DriveExtractor.kt", """FailureKind\.backoffMs"""))
        assertEquals(1, hitung("extract/TeraBoxExtractor.kt", """FailureKind\.backoffMs"""))
        // kebijakan attempt unduh: tiap pintu tepat sekali di ZipDownloader
        for (pintu in listOf("probeBolehRefresh", "sesudahHls", "sesudahParalel", "lanjutSumberBerikutnya", "sesudahSekuensial")) {
            assertEquals(pintu, 1, hitung("download/ZipDownloader.kt", """SourcePlan\.$pintu"""))
        }
        assertEquals(2, hitung("download/ZipDownloader.kt", """SourcePlan\.langkah"""))
        // putar lebih longgar: refresh PlayProxy pintu sendiri, bukan pintu unduh
        assertEquals(1, hitung("media/PlayProxy.kt", """SourcePlan\.putarBolehRefresh"""))
        assertEquals(0, hitung("media/PlayProxy.kt", """sesudahSekuensial|probeBolehRefresh"""))
    }

    @Test fun sambunganPumpKeHasilTerkunci() {
        assertEquals(
            listOf("SELESAI", "BURUK", "PUTUS", "JEDA", "FATAL"),
            listOf(Pump.COMPLETE, Pump.BAD, Pump.INTERRUPTED, Pump.PAUSED, Pump.FATAL)
                .map { it.keHasil().name },
        )
    }
}
