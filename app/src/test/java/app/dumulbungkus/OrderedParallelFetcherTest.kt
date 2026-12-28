package app.dumulbungkus

import app.dumulbungkus.download.OrderedParallelFetcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Collections
import java.util.concurrent.atomic.AtomicInteger

/**
 * v0.36.676 (batch refactor 13): perilaku kerangka ambil-paralel-tulis-berurutan
 * yang dipakai potongan plain dan HLS. Pemasangan hook per jalur dikunci
 * [OrderedParallelBoundaryTest].
 */
class OrderedParallelFetcherTest {
    private fun fetcher(
        count: Int,
        workers: Int = 3,
        sebelumKlaim: (Int, Int) -> Int? = { next, _ -> next },
        ambil: (Int, Int) -> ByteArray = { k, _ -> byteArrayOf(k.toByte()) },
        simpan: (Int, Int, java.util.concurrent.atomic.AtomicBoolean, () -> Unit) -> Boolean =
            { _, _, _, publish -> publish(); true },
        permitGagal: (Int) -> Unit = {},
        onGagal: (Int, Throwable) -> Unit = { _, _ -> },
        cekTunggu: () -> String? = { null },
        tulis: (Int, ByteArray, Int) -> String? = { _, _, _ -> null },
        bersih: MutableList<String> = Collections.synchronizedList(mutableListOf()),
    ) = OrderedParallelFetcher<Int, String>(
        count = count,
        workers = workers,
        sebelumKlaim = sebelumKlaim,
        klaimBatal = { permitGagal(it) },
        ambil = { k, permit, stop, _ ->
            if (k == -999) stop.set(true)
            ambil(k, permit)
        },
        simpan = simpan,
        permitGagal = permitGagal,
        onGagal = { k, t, _ -> onGagal(k, t) },
        cekTunggu = cekTunggu,
        saatTunggu = {},
        tulis = tulis,
        sesudahTertulis = {},
        sebelumBersih = { bersih += "sebelum" },
        abort = { bersih += "abort" },
        bersihAkhir = { bersih += "akhir" },
    )

    @Test fun tulisBerurutanWalauSelesaiTerbalik() {
        val tertulis = Collections.synchronizedList(mutableListOf<Int>())
        val aheadMaks = AtomicInteger(0)
        val hasil = fetcher(
            count = 6,
            sebelumKlaim = { next, ahead ->
                aheadMaks.accumulateAndGet(ahead) { a, b -> maxOf(a, b) }
                next
            },
            ambil = { k, _ ->
                Thread.sleep((6 - k) * 10L)
                byteArrayOf(k.toByte())
            },
            tulis = { k, data, permit ->
                assertEquals(k, data[0].toInt())
                assertEquals(k, permit)
                tertulis += k
                null
            },
        ).run()
        assertEquals(OrderedParallelFetcher.Hasil.Semua, hasil)
        assertEquals(listOf(0, 1, 2, 3, 4, 5), tertulis.toList())
        // jendela workers+1: klaim tidak pernah lebih dari workers di depan penulis
        assertTrue("ahead=${aheadMaks.get()}", aheadMaks.get() <= 3)
    }

    @Test fun gagalDiTengahMenulisYangSebelumnyaSaja() {
        val tertulis = Collections.synchronizedList(mutableListOf<Int>())
        val gagal = Collections.synchronizedList(mutableListOf<Int>())
        val permitDibuang = Collections.synchronizedList(mutableListOf<Int>())
        val bersih = Collections.synchronizedList(mutableListOf<String>())
        // potongan 2 baru boleh gagal sesudah 0 dan 1 tertulis, biar tidak balapan
        val duaTertulis = java.util.concurrent.CountDownLatch(2)
        val hasil = fetcher(
            count = 5,
            ambil = { k, _ ->
                if (k == 2) {
                    duaTertulis.await(5, java.util.concurrent.TimeUnit.SECONDS)
                    throw IllegalStateException("putus")
                }
                byteArrayOf(k.toByte())
            },
            permitGagal = { permitDibuang += it },
            onGagal = { k, _ -> gagal += k },
            tulis = { k, _, _ -> tertulis += k; duaTertulis.countDown(); null },
            bersih = bersih,
        ).run()
        assertEquals(OrderedParallelFetcher.Hasil.Gagal(2), hasil)
        assertEquals(listOf(0, 1), tertulis.toList())
        // pekerja yang tidur menunggu giliran ikut terinterupsi shutdownNow dan
        // melapor k = -1; di app onGagal asli mengecek stop, jadi saring di sini
        assertEquals(listOf(2), gagal.toList().filter { it >= 0 })
        // permit dilepas di thread pekerja, tunggu dulu sebelum di-assert
        val batas = System.currentTimeMillis() + 2000
        while (2 !in permitDibuang && System.currentTimeMillis() < batas) Thread.sleep(5)
        assertTrue(2 in permitDibuang)
        assertEquals(listOf("sebelum", "abort", "akhir"), bersih.toList())
    }

    @Test fun simpanMenolakSesudahBerhentiMembuangPermit() {
        // bentuk HLS: unduhan berakhir selagi potongan ditarik, lease tidak boleh yatim
        val permitDibuang = Collections.synchronizedList(mutableListOf<Int>())
        val hasil = OrderedParallelFetcher<Int, String>(
            count = 1,
            workers = 1,
            sebelumKlaim = { next, _ -> next },
            klaimBatal = {},
            ambil = { _, _, stop, _ -> stop.set(true); byteArrayOf(0) },
            simpan = { _, _, stop, publish ->
                if (stop.get()) false else { publish(); true }
            },
            permitGagal = { permitDibuang += it },
            onGagal = { _, _, _ -> },
            cekTunggu = { null },
            saatTunggu = {},
            tulis = { _, _, _ -> null },
            sesudahTertulis = {},
            sebelumBersih = {},
            abort = {},
            bersihAkhir = {},
        ).run()
        assertEquals(OrderedParallelFetcher.Hasil.Gagal(0), hasil)
        // permit dilepas di thread pekerja, tunggu dulu sebelum di-assert
        val batas = System.currentTimeMillis() + 2000
        while (permitDibuang.isEmpty() && System.currentTimeMillis() < batas) Thread.sleep(5)
        assertEquals(listOf(0), permitDibuang.toList())
    }

    @Test fun berhentiAwalDariPenulisDanPemeriksa() {
        val dariTulis = fetcher(
            count = 4,
            tulis = { k, _, _ -> if (k == 1) "FATAL" else null },
        ).run()
        assertEquals(OrderedParallelFetcher.Hasil.Awal("FATAL"), dariTulis)

        val dariCek = fetcher(
            count = 1,
            workers = 1,
            ambil = { k, _ -> Thread.sleep(300); byteArrayOf(k.toByte()) },
            cekTunggu = { "PAUSED" },
        ).run()
        assertEquals(OrderedParallelFetcher.Hasil.Awal("PAUSED"), dariCek)
    }

    @Test fun sebelumKlaimNullDicobaLagi() {
        val percobaan = AtomicInteger(0)
        val hasil = fetcher(
            count = 2,
            workers = 1,
            sebelumKlaim = { next, _ ->
                if (next == 0 && percobaan.incrementAndGet() < 3) null else next
            },
        ).run()
        assertEquals(OrderedParallelFetcher.Hasil.Semua, hasil)
        assertTrue(percobaan.get() >= 3)
    }
}
