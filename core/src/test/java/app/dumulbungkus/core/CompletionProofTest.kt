package app.dumulbungkus.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.36.677 (batch refactor 14): peta bukti kelengkapan + akibat validator/resume
 * dikunci apa adanya, termasuk beda longgar probe akhir vs ketat 416 dan beda
 * reset validator vs rentang yang disengaja.
 */
class CompletionProofTest {
    @Test fun eofPlainTigaJalur() {
        assertEquals(CompletionProof.AksiEof.SELESAI, CompletionProof.eofPlain(1000, 1000))
        assertEquals(CompletionProof.AksiEof.PUTUS, CompletionProof.eofPlain(1000, 999))
        assertEquals(CompletionProof.AksiEof.PUTUS, CompletionProof.eofPlain(1000, 1001))
        assertEquals(CompletionProof.AksiEof.PROBE_AKHIR, CompletionProof.eofPlain(0, 1000))
        assertEquals(CompletionProof.AksiEof.PROBE_AKHIR, CompletionProof.eofPlain(0, 0))
        assertEquals(CompletionProof.AksiEof.PROBE_AKHIR, CompletionProof.eofPlain(-1, 5))
    }

    @Test fun probeAkhirLonggar416Ketat() {
        // tak terbukti: probe akhir selesai, 416 fatal kecuali sisa persis rencana
        assertEquals(CompletionProof.AksiProbe.SELESAI, CompletionProof.sesudahProbe(CompletionProof.BuktiAkhir.TAK_TERBUKTI))
        assertEquals(CompletionProof.Aksi416.FATAL_TAK_TERBUKTI, CompletionProof.sesudah416(CompletionProof.BuktiAkhir.TAK_TERBUKTI, false, 0, 1000))
        assertEquals(CompletionProof.Aksi416.SELESAI, CompletionProof.sesudah416(CompletionProof.BuktiAkhir.TAK_TERBUKTI, false, 1000, 1000))
        assertEquals(CompletionProof.Aksi416.FATAL_TAK_TERBUKTI, CompletionProof.sesudah416(CompletionProof.BuktiAkhir.TAK_TERBUKTI, false, 1000, 999))
        // galat: probe putus boleh coba lagi, 416 fatal tak terbukti
        assertEquals(CompletionProof.AksiProbe.PUTUS_GALAT, CompletionProof.sesudahProbe(CompletionProof.BuktiAkhir.GALAT))
        assertEquals(CompletionProof.Aksi416.FATAL_TAK_TERBUKTI, CompletionProof.sesudah416(CompletionProof.BuktiAkhir.GALAT, false, 1000, 1000))
        assertEquals(CompletionProof.AksiProbe.SELESAI, CompletionProof.sesudahProbe(CompletionProof.BuktiAkhir.LENGKAP))
        assertEquals(CompletionProof.AksiProbe.PUTUS_ADOPSI_TOTAL, CompletionProof.sesudahProbe(CompletionProof.BuktiAkhir.MASIH_ADA))
        assertEquals(CompletionProof.Aksi416.PUTUS, CompletionProof.sesudah416(CompletionProof.BuktiAkhir.MASIH_ADA, true, 0, 5))
        assertEquals(CompletionProof.Aksi416.SELESAI, CompletionProof.sesudah416(CompletionProof.BuktiAkhir.LENGKAP, true, 0, 5))
    }

    @Test fun menyusutBerubahSinkTerbukaFatal() {
        for (bukti in listOf(CompletionProof.BuktiAkhir.MENYUSUT, CompletionProof.BuktiAkhir.BERUBAH)) {
            assertEquals(CompletionProof.Aksi416.ULANG_NOL_BUANG_VALIDATOR, CompletionProof.sesudah416(bukti, false, 1000, 500))
            assertEquals(CompletionProof.Aksi416.FATAL, CompletionProof.sesudah416(bukti, true, 1000, 500))
        }
        assertEquals(CompletionProof.AksiProbe.FATAL_MENYUSUT, CompletionProof.sesudahProbe(CompletionProof.BuktiAkhir.MENYUSUT))
        assertEquals(CompletionProof.AksiProbe.FATAL_BERUBAH, CompletionProof.sesudahProbe(CompletionProof.BuktiAkhir.BERUBAH))
    }

    @Test fun masalahResumeBedaReset() {
        assertEquals(CompletionProof.AksiMasalah.ULANG_NOL_BUANG_VALIDATOR, CompletionProof.masalahResume(CompletionProof.JenisMasalah.VALIDATOR, false))
        assertEquals(CompletionProof.AksiMasalah.FATAL, CompletionProof.masalahResume(CompletionProof.JenisMasalah.VALIDATOR, true))
        // rentang: validator dipertahankan, sink terbuka tetap buruk bukan fatal
        assertEquals(CompletionProof.AksiMasalah.ULANG_NOL_SAJA, CompletionProof.masalahResume(CompletionProof.JenisMasalah.RENTANG, false))
        assertEquals(CompletionProof.AksiMasalah.BURUK_TANPA_RESET, CompletionProof.masalahResume(CompletionProof.JenisMasalah.RENTANG, true))
        assertEquals(CompletionProof.AksiMasalah.BURUK_TANPA_RESET, CompletionProof.masalahResume(CompletionProof.JenisMasalah.SEGAR, false))
        assertEquals(CompletionProof.AksiMasalah.BURUK_TANPA_RESET, CompletionProof.masalahResume(CompletionProof.JenisMasalah.SEGAR, true))
    }

    @Test fun paralelDanAkhirHls() {
        assertTrue(CompletionProof.paralelSelesai(1000, 1000))
        assertTrue(CompletionProof.paralelSelesai(1001, 1000))
        assertFalse(CompletionProof.paralelSelesai(999, 1000))
        assertEquals(CompletionProof.AkhirHls.KOSONG, CompletionProof.akhirHls(0, 0, 0))
        assertEquals(CompletionProof.AkhirHls.KOSONG, CompletionProof.akhirHls(100, 0, 100))
        assertEquals(CompletionProof.AkhirHls.KOSONG, CompletionProof.akhirHls(0, 100, 0))
        assertEquals(CompletionProof.AkhirHls.KELEBIHAN, CompletionProof.akhirHls(100, 101, 0))
        // kelebihan dinilai sebelum total DASH, urutan lama
        assertEquals(CompletionProof.AkhirHls.KELEBIHAN, CompletionProof.akhirHls(100, 101, 200))
        assertEquals(CompletionProof.AkhirHls.DASH_TAK_COCOK, CompletionProof.akhirHls(100, 100, 200))
        assertEquals(CompletionProof.AkhirHls.DASH_TAK_COCOK, CompletionProof.akhirHls(100, 50, 200))
        // done < cum sah (bukan ==), dashPlanned 0 = tidak ada bukti total
        assertEquals(CompletionProof.AkhirHls.SAH, CompletionProof.akhirHls(100, 50, 0))
        assertEquals(CompletionProof.AkhirHls.SAH, CompletionProof.akhirHls(100, 100, 100))
    }

    @Test fun akhirVttDanBatasHls() {
        assertEquals(CompletionProof.AkhirVtt.KOSONG, CompletionProof.akhirVtt(true, true, 5, true))
        assertEquals(CompletionProof.AkhirVtt.FATAL_PREFILLED, CompletionProof.akhirVtt(false, true, 5, false))
        assertEquals(CompletionProof.AkhirVtt.SAH, CompletionProof.akhirVtt(false, true, 0, false))
        assertEquals(CompletionProof.AkhirVtt.FATAL_TERBUKA, CompletionProof.akhirVtt(false, false, 5, true))
        assertEquals(CompletionProof.AkhirVtt.SAH, CompletionProof.akhirVtt(false, false, 5, false))
        assertEquals(CompletionProof.BatasHls.VERIFIKASI, CompletionProof.batasHls(true, true, true, true))
        assertEquals(CompletionProof.BatasHls.JATUH_LOOP, CompletionProof.batasHls(false, false, false, true))
        assertEquals(CompletionProof.BatasHls.ULANG_NOL, CompletionProof.batasHls(false, false, false, false))
        assertEquals(CompletionProof.BatasHls.FATAL_BUANG_CATATAN, CompletionProof.batasHls(false, true, false, true))
        assertEquals(CompletionProof.BatasHls.FATAL_BUANG_CATATAN, CompletionProof.batasHls(false, false, true, true))
    }

    @Test fun zipLamaDanSisa() {
        assertEquals(CompletionProof.SalinanZip.SAH, CompletionProof.salinanZip(false, false, true, 100, 100))
        assertEquals(CompletionProof.SalinanZip.RUSAK, CompletionProof.salinanZip(true, false, true, 100, 100))
        assertEquals(CompletionProof.SalinanZip.RUSAK, CompletionProof.salinanZip(false, true, true, 100, 100))
        assertEquals(CompletionProof.SalinanZip.LANJUT, CompletionProof.salinanZip(false, true, true, 50, 100))
        assertEquals(CompletionProof.SalinanZip.LANJUT, CompletionProof.salinanZip(false, false, false, 100, 100))
        assertTrue(CompletionProof.sisaKepanjangan(false, 100, 101, false))
        assertFalse(CompletionProof.sisaKepanjangan(true, 100, 101, false))
        assertFalse(CompletionProof.sisaKepanjangan(false, 100, 101, true))
        assertFalse(CompletionProof.sisaKepanjangan(false, 0, 101, false))
        // sisa penuh: tanpa validator diresmikan, ber-validator wajib probe
        assertTrue(CompletionProof.sisaPenuhDiresmikan(false, 100, 100, false, false))
        assertFalse(CompletionProof.sisaPenuhDiresmikan(false, 100, 100, false, true))
        assertFalse(CompletionProof.sisaPenuhDiresmikan(false, 100, 100, true, false))
        assertTrue(CompletionProof.probeZipLayak(false, false, 50, 100, false))
        assertFalse(CompletionProof.probeZipLayak(true, false, 50, 100, false))
        assertFalse(CompletionProof.probeZipLayak(false, true, 50, 100, false))
        assertFalse(CompletionProof.probeZipLayak(false, false, 0, 100, false))
        assertFalse(CompletionProof.probeZipLayak(false, false, 101, 100, false))
        assertFalse(CompletionProof.probeZipLayak(false, false, 100, 100, true))
        assertTrue(CompletionProof.probeZipLayak(false, false, 100, 100, false))
        assertTrue(CompletionProof.salinZipTanpaBukti(50, 100, false))
        assertFalse(CompletionProof.salinZipTanpaBukti(50, 100, true))
        assertTrue(CompletionProof.salinZipTanpaBukti(50, 0, true))
        assertTrue(CompletionProof.salinZipTanpaBukti(101, 100, true))
        assertFalse(CompletionProof.salinZipTanpaBukti(0, 100, false))
    }

    @Test fun gerbangSumberValidator() {
        // pemilik kuat hilang + sink tertutup: reset, sesudahnya paralel boleh
        var g = CompletionProof.gerbangSumber(50, true, false, true, false, true, false, false)
        assertTrue(g.resetPemilikHilang); assertTrue(g.paralelBoleh)
        // sink terbuka: tidak reset, paralel sumber pertama bukan pemilik = tidak boleh
        g = CompletionProof.gerbangSumber(50, true, false, true, true, true, false, false)
        assertFalse(g.resetPemilikHilang); assertFalse(g.paralelBoleh)
        // lemah tidak pernah memblokir/reset
        g = CompletionProof.gerbangSumber(50, true, true, true, false, true, false, false)
        assertFalse(g.resetPemilikHilang); assertTrue(g.paralelBoleh)
        // tanpa pemilik tercatat / tanpa sumber: tidak reset
        g = CompletionProof.gerbangSumber(50, true, false, false, false, true, false, false)
        assertFalse(g.resetPemilikHilang)
        g = CompletionProof.gerbangSumber(50, true, false, true, false, false, false, false)
        assertFalse(g.resetPemilikHilang); assertFalse(g.paralelBoleh)
        // pemilik di daftar tapi bukan sumber pertama: tidak reset, paralel tidak boleh
        g = CompletionProof.gerbangSumber(50, true, false, true, false, true, true, false)
        assertFalse(g.resetPemilikHilang); assertFalse(g.paralelBoleh)
        // segar/tanpa validator/sumber pertama cocok: paralel boleh
        assertTrue(CompletionProof.gerbangSumber(0, true, false, true, false, true, false, false).paralelBoleh)
        assertTrue(CompletionProof.gerbangSumber(50, false, false, false, false, true, false, false).paralelBoleh)
        assertTrue(CompletionProof.gerbangSumber(50, true, false, true, false, true, true, true).paralelBoleh)
        // per sumber: kuat milik orang lain dilewati, lemah/tanpa byte boleh
        assertFalse(CompletionProof.bolehSumber(50, true, false, false))
        assertTrue(CompletionProof.bolehSumber(50, true, true, false))
        assertTrue(CompletionProof.bolehSumber(0, true, false, false))
        assertTrue(CompletionProof.bolehSumber(50, false, false, false))
        assertTrue(CompletionProof.bolehSumber(50, true, false, true))
    }
}
