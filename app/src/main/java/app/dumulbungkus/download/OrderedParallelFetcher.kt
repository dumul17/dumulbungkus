package app.dumulbungkus.download

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * v0.36.676 (batch refactor 13): kerangka ambil-paralel-tulis-berurutan satu pintu untuk
 * potongan plain ([ChunkedTransport.pumpChunked]) dan potongan HLS ([HlsTransport.hlsParallel]).
 * Dulu klaim berjendela, peta siap, dan loop penulis disalin dua kali; yang beda rasa tetap
 * milik pemanggil lewat hook, urutannya persis lama:
 *
 * - Jendela klaim [workers] + 1: pekerja tidak menarik lebih jauh dari itu di depan penulis.
 * - [sebelumKlaim] dipanggil sesudah cek jendela, sebelum klaim atomik (HLS memesan lease
 *   anggaran di sini; null = anggaran penuh, tidur lalu coba lagi). Kalah klaim atomik =
 *   [klaimBatal] (HLS menutup lease-nya).
 * - [ambil] menarik satu potongan utuh ke memori. [simpan] menerbitkan hasilnya lewat
 *   `publish` dan mengembalikan true kalau kepemilikan izin [P] berpindah ke penulis
 *   (HLS: di bawah kunci lease, dan menolak menerbitkan sesudah berhenti); false atau
 *   gagal ambil = [permitGagal] di pekerja (HLS menutup lease yang belum berpindah).
 * - Gagal ambil = [onGagal] mengklasifikasikan (plain: penyebab pertama; HLS: kebesaran /
 *   fatal / umum), lalu kerangka menyalakan berhenti. Penulis tetap menulis potongan
 *   sebelum yang gagal yang sudah siap, lalu hasil [Hasil.Gagal] di indeks itu.
 * - Penulis menunggu potongan berikutnya: [cekTunggu] tiap putaran (batal/jeda, nilai
 *   bukan null = berhenti awal dengan nilai itu), lalu cek berhenti, lalu [saatTunggu]
 *   (plain memancarkan progres), tidur 40 ms. [tulis] menulis satu potongan; nilai bukan
 *   null = berhenti awal (HLS: FATAL), null = lanjut, hitungan tertulis naik, lalu
 *   [sesudahTertulis] (HLS: taksiran total + emit sesudah hitungan naik; plain kosong
 *   karena progresnya dipancarkan sebelum hitungan naik, di dalam [tulis]).
 * - Bersih-bersih selalu: [sebelumBersih], berhenti dinyalakan, [abort], pool dimatikan
 *   paksa, [bersihAkhir]. Pengecualian penulis/pemeriksa diteruskan apa adanya.
 */
internal class OrderedParallelFetcher<P, T>(
    private val count: Int,
    private val workers: Int,
    private val sebelumKlaim: (next: Int, ahead: Int) -> P?,
    private val klaimBatal: (P) -> Unit,
    private val ambil: (k: Int, permit: P, stop: AtomicBoolean, written: () -> Int) -> ByteArray,
    private val simpan: (k: Int, permit: P, stop: AtomicBoolean, publish: () -> Unit) -> Boolean,
    private val permitGagal: (P) -> Unit,
    private val onGagal: (k: Int, t: Throwable, stop: AtomicBoolean) -> Unit,
    private val cekTunggu: () -> T?,
    private val saatTunggu: () -> Unit,
    private val tulis: (k: Int, data: ByteArray, permit: P) -> T?,
    private val sesudahTertulis: (k: Int) -> Unit,
    private val sebelumBersih: () -> Unit,
    private val abort: () -> Unit,
    private val bersihAkhir: () -> Unit,
) {
    sealed interface Hasil<out T> {
        data object Semua : Hasil<Nothing>
        data class Awal<T>(val nilai: T) : Hasil<T>
        data class Gagal(val k: Int) : Hasil<Nothing>
    }

    fun run(): Hasil<T> {
        val window = workers + 1
        val ready = ConcurrentHashMap<Int, Pair<ByteArray, P>>()
        val nextClaim = AtomicInteger(0)
        val written = AtomicInteger(0)
        val stop = AtomicBoolean(false)

        val worker = Runnable {
            while (!stop.get()) {
                var k = -1
                var permit: P? = null
                var berpindah = false
                try {
                    val next = nextClaim.get()
                    if (next >= count) break
                    val ahead = next - written.get()
                    if (ahead >= window) {
                        Thread.sleep(30) // jangan menarik terlalu jauh di depan penulis
                        continue
                    }
                    val p = sebelumKlaim(next, ahead)
                    if (p == null) {
                        Thread.sleep(30)
                        continue
                    }
                    permit = p
                    if (!nextClaim.compareAndSet(next, next + 1)) {
                        klaimBatal(p)
                        permit = null
                        continue
                    }
                    k = next
                    val data = ambil(k, p, stop) { written.get() }
                    berpindah = simpan(k, p, stop) { ready[k] = data to p }
                } catch (t: Throwable) {
                    onGagal(k, t, stop)
                    stop.set(true)
                } finally {
                    val p = permit
                    if (p != null && !berpindah) permitGagal(p)
                }
            }
        }
        val pool = Executors.newFixedThreadPool(workers)
        try {
            repeat(workers) { pool.execute(worker) }
            var k = 0
            while (k < count) {
                var item = ready.remove(k)
                while (item == null) {
                    cekTunggu()?.let { return Hasil.Awal(it) }
                    if (stop.get()) {
                        item = ready.remove(k)
                        break
                    }
                    saatTunggu()
                    Thread.sleep(40)
                    item = ready.remove(k)
                }
                val (data, permit) = item ?: break // potongan k gagal: yang sudah tertulis tetap dipakai
                tulis(k, data, permit)?.let { return Hasil.Awal(it) }
                written.incrementAndGet()
                sesudahTertulis(k)
                k++
            }
            return if (k >= count) Hasil.Semua else Hasil.Gagal(k)
        } finally {
            sebelumBersih()
            stop.set(true)
            abort()
            pool.shutdownNow()
            bersihAkhir()
            ready.clear() // potongan sisa jangan ditahan di memori, seperti HLS lama
        }
    }
}
