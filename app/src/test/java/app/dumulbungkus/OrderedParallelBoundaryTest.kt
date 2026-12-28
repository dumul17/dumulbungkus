package app.dumulbungkus

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.36.676 (batch refactor 13): pagar pemasangan OrderedParallelFetcher per
 * jalur. Perilaku kerangka dikunci [OrderedParallelFetcherTest]; pagar ini
 * mengunci jalur mana memasang rasa apa, supaya plain/HLS tertukar (lease,
 * klasifikasi gagal, urutan emit terhadap hitungan tertulis) itu merah.
 */
class OrderedParallelBoundaryTest {
    private fun teks(berkas: String) = AkarSumber.berkas(berkas).readText()
    private fun hitung(berkas: String, pola: String): Int =
        Regex(pola).findAll(teks(berkas)).count()

    @Test fun duaPemakaiSajaDanKerangkaTidakDisalin() {
        assertEquals(1, hitung("download/ChunkedTransport.kt", """OrderedParallelFetcher<"""))
        assertEquals(1, hitung("download/HlsTransport.kt", """OrderedParallelFetcher<"""))
        // DASH/VTT/SpeedTest bukan saudara: tidak ikut pintu ini
        assertEquals(0, hitung("ui/SpeedTest.kt", """OrderedParallelFetcher"""))
        // kerangka klaim/pool hanya di fetcher, nol salinan di kedua transport
        for (f in listOf("download/ChunkedTransport.kt", "download/HlsTransport.kt")) {
            assertEquals(f, 0, hitung(f, """nextClaim|newFixedThreadPool|ready\.remove"""))
        }
        assertEquals(1, hitung("download/OrderedParallelFetcher.kt", """val window = workers \+ 1"""))
    }

    @Test fun rasaPlainTerpasang() {
        val f = "download/ChunkedTransport.kt"
        assertEquals(1, hitung(f, """workers = conns,"""))
        assertEquals(1, hitung(f, """sebelumKlaim = \{ _, _ -> Unit \}"""))
        // publikasi plain tanpa syarat: potongan tiba sesudah berhenti tetap boleh ditulis
        assertEquals(1, hitung(f, """simpan = \{ _, _, _, publish -> publish\(\); true \}"""))
        // progres plain sebelum hitungan tertulis naik: sesudahTertulis kosong
        assertEquals(1, hitung(f, """sesudahTertulis = \{\},"""))
        assertEquals(1, hitung(f, """sebelumBersih = \{ e\.ahead = 0L \}"""))
    }

    @Test fun rasaHlsTerpasang() {
        val f = "download/HlsTransport.kt"
        val t = teks(f)
        assertEquals(1, hitung(f, """workers = workers,"""))
        // lease dipesan di sebelumKlaim, sebelum ambil; bukan di dalam ambil
        val sebelum = t.indexOf("sebelumKlaim =")
        val lease = t.indexOf("HLS_BUDGET.open")
        val ambil = t.indexOf("ambil = { k, l, stop, written ->")
        assertTrue(sebelum in 0 until lease && lease < ambil)
        // simpan HLS menolak menerbitkan sesudah berhenti, di bawah kunci lease
        assertEquals(1, hitung(f, """if \(stop\.get\(\)\) \{\s+false"""))
        // klasifikasi tiga saluran tetap di onGagal HLS
        assertEquals(1, hitung(f, """is HlsTooBig -> tooBig\.set\(true\)"""))
        assertEquals(1, hitung(f, """is HlsFatal -> \{"""))
        // taksiran total + emit HLS sesudah hitungan tertulis naik
        val sesudah = t.substringAfter("sesudahTertulis = {")
        assertTrue(sesudah.indexOf("e.expected") in 0 until sesudah.indexOf("emit(c, e)"))
        assertEquals(1, hitung(f, """UnitValidator\.Konteks\.PARALEL"""))
    }
}
