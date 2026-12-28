package app.dumulbungkus.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.36.672 (batch refactor 9): karakterisasi taksonomi gagal + kebijakan attempt.
 * Sel yang dikunci adalah perilaku lama persis, termasuk beda arti 403 per konteks dan
 * putar yang lebih longgar dari unduh; salah pasang konteks/pintu harus merah di sini.
 */
class FailureKindSourcePlanTest {

    @Test fun kedaluwarsaHanya403410DiUnduh() {
        assertEquals(FailureKind.Jenis.KEDALUWARSA, FailureKind.ofHttp(403, FailureKind.Konteks.UNDUH))
        assertEquals(FailureKind.Jenis.KEDALUWARSA, FailureKind.ofHttp(410, FailureKind.Konteks.UNDUH))
        for (code in listOf(200, 401, 404, 416, 429, 500, 503)) {
            assertTrue(code.toString(), FailureKind.ofHttp(code, FailureKind.Konteks.UNDUH) != FailureKind.Jenis.KEDALUWARSA)
        }
        assertEquals(FailureKind.Jenis.TERLALU_SERING, FailureKind.ofHttp(429, FailureKind.Konteks.UNDUH))
        assertEquals(FailureKind.Jenis.SEMENTARA, FailureKind.ofHttp(503, FailureKind.Konteks.UNDUH))
    }

    @Test fun cek403Ditolak410TidakAda() {
        // 403 yang sama: di unduh kedaluwarsa, di Cek ditolak. Jangan diseragamkan.
        assertEquals(FailureKind.Jenis.DITOLAK, FailureKind.ofHttp(401, FailureKind.Konteks.CEK))
        assertEquals(FailureKind.Jenis.DITOLAK, FailureKind.ofHttp(403, FailureKind.Konteks.CEK))
        assertEquals(FailureKind.Jenis.TIDAK_ADA, FailureKind.ofHttp(404, FailureKind.Konteks.CEK))
        assertEquals(FailureKind.Jenis.TIDAK_ADA, FailureKind.ofHttp(410, FailureKind.Konteks.CEK))
        assertEquals(FailureKind.Jenis.TERLALU_SERING, FailureKind.ofHttp(429, FailureKind.Konteks.CEK))
        assertEquals(FailureKind.Jenis.LAIN, FailureKind.ofHttp(200, FailureKind.Konteks.CEK))
        assertEquals(FailureKind.Jenis.LAIN, FailureKind.ofHttp(500, FailureKind.Konteks.CEK))
    }

    @Test fun apiHanya429Dan5xxBolehUlang() {
        assertTrue(FailureKind.bolehUlangApi(429))
        assertTrue(FailureKind.bolehUlangApi(500))
        assertTrue(FailureKind.bolehUlangApi(503))
        for (code in listOf(200, 401, 403, 404, 410, 416, 499)) assertFalse(code.toString(), FailureKind.bolehUlangApi(code))
    }

    @Test fun tanggaJedaDanRetryAfterSamaSepertiLama() {
        assertEquals(1500L, FailureKind.backoffMs(1))
        assertEquals(3000L, FailureKind.backoffMs(2))
        assertEquals(5000L, FailureKind.retryAfterMs("5"))
        assertEquals(5000L, FailureKind.retryAfterMs(" 5 "))
        assertEquals(30_000L, FailureKind.retryAfterMs("3600"))
        assertEquals(0L, FailureKind.retryAfterMs("0"))
        assertEquals(0L, FailureKind.retryAfterMs("-3"))
        assertEquals(0L, FailureKind.retryAfterMs("Wed, 21 Oct 2026 07:28:00 GMT"))
        assertEquals(0L, FailureKind.retryAfterMs(null))
        // delegasi lama tetap hidup untuk test/pemanggil Pixeldrain
        assertEquals(FailureKind.retryAfterMs("7"), PixeldrainLinks.retryAfterMs("7"))
    }

    @Test fun langkahHlsMenangMutlakParalelHanyaKoneksiBanyak() {
        assertEquals(SourcePlan.Langkah.HLS, SourcePlan.langkah(adaHls = true, koneksiParalel = null))
        assertEquals(SourcePlan.Langkah.HLS, SourcePlan.langkah(adaHls = true, koneksiParalel = 6))
        assertEquals(SourcePlan.Langkah.PARALEL_LALU_SEKUENSIAL, SourcePlan.langkah(adaHls = false, koneksiParalel = 2))
        assertEquals(SourcePlan.Langkah.SEKUENSIAL, SourcePlan.langkah(adaHls = false, koneksiParalel = 1))
        assertEquals(SourcePlan.Langkah.SEKUENSIAL, SourcePlan.langkah(adaHls = false, koneksiParalel = null))
    }

    @Test fun sesudahHlsDanParalel() {
        assertEquals(SourcePlan.Aksi.SELESAI, SourcePlan.sesudahHls(SourcePlan.Hasil.SELESAI))
        assertEquals(SourcePlan.Aksi.ULANG_GRATIS, SourcePlan.sesudahHls(SourcePlan.Hasil.JEDA))
        assertEquals(SourcePlan.Aksi.BERHENTI, SourcePlan.sesudahHls(SourcePlan.Hasil.FATAL))
        assertEquals(SourcePlan.Aksi.COBA_LAGI, SourcePlan.sesudahHls(SourcePlan.Hasil.BURUK))
        assertEquals(SourcePlan.Aksi.COBA_LAGI, SourcePlan.sesudahHls(SourcePlan.Hasil.PUTUS))
        assertEquals(SourcePlan.Aksi.SELESAI, SourcePlan.sesudahParalel(SourcePlan.Hasil.SELESAI))
        assertEquals(SourcePlan.Aksi.ULANG_GRATIS, SourcePlan.sesudahParalel(SourcePlan.Hasil.JEDA))
        // gagal paralel jatuh sekuensial attempt yang sama, bukan makan attempt
        assertEquals(SourcePlan.Aksi.JATUH_SEKUENSIAL, SourcePlan.sesudahParalel(SourcePlan.Hasil.PUTUS))
        assertEquals(SourcePlan.Aksi.JATUH_SEKUENSIAL, SourcePlan.sesudahParalel(SourcePlan.Hasil.BURUK))
        assertEquals(SourcePlan.Aksi.JATUH_SEKUENSIAL, SourcePlan.sesudahParalel(SourcePlan.Hasil.FATAL))
    }

    @Test fun pindahSumberHanyaBurukAtauFatalTanpaByte() {
        assertTrue(SourcePlan.lanjutSumberBerikutnya(SourcePlan.Hasil.BURUK, byteTertulis = false))
        assertTrue(SourcePlan.lanjutSumberBerikutnya(SourcePlan.Hasil.BURUK, byteTertulis = true))
        assertTrue(SourcePlan.lanjutSumberBerikutnya(SourcePlan.Hasil.FATAL, byteTertulis = false))
        assertFalse(SourcePlan.lanjutSumberBerikutnya(SourcePlan.Hasil.FATAL, byteTertulis = true))
        for (h in listOf(SourcePlan.Hasil.SELESAI, SourcePlan.Hasil.JEDA, SourcePlan.Hasil.PUTUS)) {
            assertFalse(h.name, SourcePlan.lanjutSumberBerikutnya(h, byteTertulis = false))
            assertFalse(h.name, SourcePlan.lanjutSumberBerikutnya(h, byteTertulis = true))
        }
    }

    @Test fun refreshUnduhHanyaBurukKedaluwarsaProbeSekaliCobaMematikan() {
        assertEquals(SourcePlan.Aksi.REFRESH, SourcePlan.sesudahSekuensial(SourcePlan.Hasil.BURUK, sawExpiry = true, bolehRefresh = true))
        assertEquals(SourcePlan.Aksi.COBA_LAGI, SourcePlan.sesudahSekuensial(SourcePlan.Hasil.BURUK, sawExpiry = true, bolehRefresh = false))
        assertEquals(SourcePlan.Aksi.COBA_LAGI, SourcePlan.sesudahSekuensial(SourcePlan.Hasil.BURUK, sawExpiry = false, bolehRefresh = true))
        assertEquals(SourcePlan.Aksi.COBA_LAGI, SourcePlan.sesudahSekuensial(SourcePlan.Hasil.PUTUS, sawExpiry = true, bolehRefresh = true))
        assertEquals(SourcePlan.Aksi.BERHENTI, SourcePlan.sesudahSekuensial(SourcePlan.Hasil.FATAL, sawExpiry = true, bolehRefresh = true))
        assertEquals(SourcePlan.Aksi.SELESAI, SourcePlan.sesudahSekuensial(SourcePlan.Hasil.SELESAI, sawExpiry = false, bolehRefresh = false))
        assertEquals(SourcePlan.Aksi.ULANG_GRATIS, SourcePlan.sesudahSekuensial(SourcePlan.Hasil.JEDA, sawExpiry = false, bolehRefresh = false))
        assertTrue(SourcePlan.probeBolehRefresh(sekaliCoba = false, code = 403, bolehRefresh = true))
        assertTrue(SourcePlan.probeBolehRefresh(sekaliCoba = false, code = 410, bolehRefresh = true))
        assertFalse(SourcePlan.probeBolehRefresh(sekaliCoba = true, code = 403, bolehRefresh = true))
        assertFalse(SourcePlan.probeBolehRefresh(sekaliCoba = false, code = 404, bolehRefresh = true))
        assertFalse(SourcePlan.probeBolehRefresh(sekaliCoba = false, code = 403, bolehRefresh = false))
    }

    @Test fun putarRefreshSekaliTanpaCekKode() {
        assertTrue(SourcePlan.putarBolehRefresh(0))
        assertFalse(SourcePlan.putarBolehRefresh(1))
        assertFalse(SourcePlan.putarBolehRefresh(2))
    }
}
