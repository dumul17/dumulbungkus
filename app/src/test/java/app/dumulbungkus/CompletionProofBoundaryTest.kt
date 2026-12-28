package app.dumulbungkus

import app.dumulbungkus.core.CompletionProof
import app.dumulbungkus.download.ResumeCheck
import app.dumulbungkus.download.keBukti
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * v0.36.677 (batch refactor 14): pagar pemasangan CompletionProof per jalur.
 * Isi tabelnya dikunci CompletionProofTest di core; pagar ini mengunci jalur mana
 * memakai pintu mana, supaya probe akhir tertukar 416, validator tertukar rentang,
 * atau gerbang HLS/VTT/zip lahir lagi sebagai salinan di pemanggil itu merah.
 * Sambungan penerjemah EndProof ke BuktiAkhir juga dikunci langsung.
 */
class CompletionProofBoundaryTest {
    private fun hitung(berkas: String, pola: String): Int =
        Regex(pola).findAll(AkarSumber.berkas(berkas).readText()).count()

    @Test fun tiapJalurMemakaiPintunya() {
        val s = "download/SequentialTransport.kt"
        assertEquals(1, hitung(s, """CompletionProof\.sesudah416\("""))
        assertEquals(1, hitung(s, """CompletionProof\.sesudahProbe\("""))
        assertEquals(1, hitung(s, """CompletionProof\.eofPlain\("""))
        // tiga jenis masalah masing-masing tepat sekali, tidak tertukar
        assertEquals(1, hitung(s, """JenisMasalah\.VALIDATOR"""))
        assertEquals(1, hitung(s, """JenisMasalah\.RENTANG"""))
        assertEquals(1, hitung(s, """JenisMasalah\.SEGAR"""))
        assertEquals(3, hitung(s, """CompletionProof\.masalahResume\("""))
        assertEquals(1, hitung("download/ChunkedTransport.kt", """CompletionProof\.paralelSelesai\("""))
        val h = "download/HlsTransport.kt"
        assertEquals(1, hitung(h, """CompletionProof\.akhirHls\("""))
        assertEquals(1, hitung(h, """CompletionProof\.akhirVtt\("""))
        assertEquals(1, hitung(h, """CompletionProof\.batasHls\("""))
        val z = "download/ZipDownloader.kt"
        for (pintu in listOf(
            "probeZipLayak", "salinZipTanpaBukti", "salinanZip", "sisaKepanjangan",
            "sisaPenuhDiresmikan", "gerbangSumber", "bolehSumber",
        )) {
            assertEquals(pintu, 1, hitung(z, """CompletionProof\.$pintu\("""))
        }
        // salinan kondisi lama tidak lahir lagi di pemanggil
        assertEquals(0, hitung(s, """fullPart|EndProof\.COMPLETE, ResumeCheck\.EndProof\.UNPROVEN"""))
        assertEquals(0, hitung("download/ChunkedTransport.kt", """e\.done >= size"""))
        assertEquals(0, hitung(h, """cum == 0L \|\| e\.done == 0L|dashPlanned > 0L && cum != dashPlanned"""))
        assertEquals(0, hitung(z, """chunkSourceOk = e\.done|state\.done > 0L && \(ff\.file\.size"""))
    }

    @Test fun sambunganEndProofKeBuktiTerkunci() {
        assertEquals(
            listOf("LENGKAP", "MASIH_ADA", "MENYUSUT", "BERUBAH", "TAK_TERBUKTI", "GALAT"),
            listOf(
                ResumeCheck.EndProof.COMPLETE, ResumeCheck.EndProof.MORE, ResumeCheck.EndProof.SHRUNK,
                ResumeCheck.EndProof.CHANGED, ResumeCheck.EndProof.UNPROVEN, ResumeCheck.EndProof.ERROR,
            ).map { it.keBukti().name },
        )
        // penerjemah + tabel: tak terbukti probe selesai tapi 416 fatal
        assertEquals(
            CompletionProof.AksiProbe.SELESAI,
            CompletionProof.sesudahProbe(ResumeCheck.EndProof.UNPROVEN.keBukti()),
        )
        assertEquals(
            CompletionProof.Aksi416.FATAL_TAK_TERBUKTI,
            CompletionProof.sesudah416(ResumeCheck.EndProof.UNPROVEN.keBukti(), false, 0, 5),
        )
    }
}
