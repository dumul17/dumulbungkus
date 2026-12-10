package app.dumulbungkus

import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

/**
 * v0.35.94 (Paralel Drive, P5): tes laju satu koneksi lawan N koneksi untuk satu file Drive yang ditempel user.
 *
 * Urutannya: 1 koneksi pada rentang pertama, N koneksi (potongan sesuai pengaturan) pada rentang kedua, lalu 1 koneksi
 * lagi pada rentang ketiga kalau filenya cukup besar. Rentangnya sengaja beda-beda supaya tidak membaca byte yang sama
 * dari cache Google, dan satu koneksi diukur dua kali (mengapit paralel) supaya naik-turunnya jaringan kelihatan.
 * Byte hanya dihitung lalu dibuang: tidak ada yang ditulis ke penyimpanan dan memori tetap kecil.
 * Log: `logcat -s BungkusTesLaju`.
 */
object SpeedTest {
    const val LOG = "BungkusTesLaju"
    private const val MB = 1024L * 1024
    private const val TARGET_MB = 20L // sampel yang dituju (rencana: sekitar 20 MB)
    private const val MAX_MB = 64L // batas atas sampel kalau potongan besar
    private const val READ_BUF = 64 * 1024
    private const val UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36" // sama dengan ZipDownloader (di sana private)
    private const val NOISY_RATIO = 1.25 // dua tes satu koneksi berbeda lebih dari ini = hasilnya tidak bisa dipercaya
    private const val FASTER_RATIO = 1.25
    private const val SLOWER_RATIO = 0.85

    enum class Phase { LIST, SINGLE, PARALLEL, SINGLE_AGAIN }

    enum class Verdict { FASTER, SAME, SLOWER, FAILED }

    class Result(
        val fileName: String,
        val sampleBytes: Long,
        val conns: Int,
        val chunkMb: Int,
        /** Laju tiap tes satu koneksi (byte/detik): satu atau dua angka. */
        val singleBps: List<Long>,
        /** Laju N koneksi (byte/detik); 0 kalau gagal. */
        val parallelBps: Long,
        val verdict: Verdict,
        /** Alasan paralel gagal; kosong kalau tidak ada. */
        val failure: String,
        /** Protokol yang dinegosiasikan server (mis. h2 atau http/1.1). */
        val protocol: String,
    ) {
        val singleAvg: Long get() = singleBps.sum() / singleBps.size
        val ratio: Double get() = if (singleAvg > 0 && parallelBps > 0) parallelBps.toDouble() / singleAvg else 0.0
        val noisy: Boolean
            get() = singleBps.size == 2 && singleBps.min() > 0 && singleBps.max().toDouble() / singleBps.min() > NOISY_RATIO
    }

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    /** Pemantau satu kali jalan: bendera batal bersama dan daftar panggilan yang berjalan (dibatalkan saat tes dibatalkan). */
    private class Ctl {
        val cancelled = AtomicBoolean(false)
        val calls: MutableSet<Call> = Collections.newSetFromMap(ConcurrentHashMap<Call, Boolean>())
        val protocol = AtomicReference("")
        fun cancelAll() {
            cancelled.set(true)
            for (c in calls) c.cancel()
        }
    }

    /**
     * Jalankan tes. [extractor] harus sumber yang mengizinkan paralel (Drive). Melempar [IOException] kalau tes tidak
     * bisa jalan (link salah, file terlalu kecil, satu koneksi pun gagal); kegagalan paralel saja tidak melempar,
     * melainkan menjadi [Verdict.FAILED] beserta alasannya.
     */
    suspend fun run(
        extractor: Extractor,
        link: String,
        conns: Int,
        chunkMb: Int,
        progress: (Phase) -> Unit,
    ): Result = withContext(Dispatchers.IO) {
        val ctl = Ctl()
        val handle = coroutineContext[Job]?.invokeOnCompletion { ctl.cancelAll() }
        try {
            progress(Phase.LIST)
            val info = extractor.fetch(link)

            val chunkBytes = chunkMb * MB
            val nChunks = minOf(
                maxOf(2L * conns, (TARGET_MB + chunkMb - 1) / chunkMb),
                maxOf(conns.toLong(), MAX_MB / chunkMb),
            ).toInt()
            val sample = nChunks * chunkBytes
            val files = info.files.filter { !it.sizeUnknown && it.size > 0 }
            val file = files.firstOrNull { it.size >= 3 * sample }
                ?: files.firstOrNull { it.size >= 2 * sample }
                ?: throw IOException("File di link ini terlalu kecil untuk tes. Pakai file Drive minimal ${2 * sample / MB} MB.")
            val src = extractor.resolveDownload(file, HeadProbe { _, _ -> null }).firstOrNull()
                ?: throw IOException("Alamat unduh file tidak ditemukan.")
            Log.i(LOG, "mulai conns=$conns potongan=${nChunks}x${chunkMb}MB sampel=$sample file=${file.size} tag=${src.tag} n=${file.name}")

            val singles = ArrayList<Long>(2)
            progress(Phase.SINGLE)
            singles += pass(src, 0L, 1, sample, 1, ctl)
            ensureActive()

            progress(Phase.PARALLEL)
            var par = 0L
            var failure = ""
            try {
                par = pass(src, sample, nChunks, chunkBytes, conns, ctl)
            } catch (e: IOException) {
                ensureActive() // pembatalan bukan kegagalan paralel
                failure = e.message.orEmpty().ifBlank { e.javaClass.simpleName }
            }

            if (file.size >= 3 * sample) {
                progress(Phase.SINGLE_AGAIN)
                try {
                    singles += pass(src, 2 * sample, 1, sample, 1, ctl)
                } catch (e: IOException) {
                    ensureActive()
                    Log.i(LOG, "satu koneksi kedua gagal: ${e.message}")
                }
            }

            val r = Result(file.name, sample, conns, chunkMb, singles, par, Verdict.SAME, failure, ctl.protocol.get())
            val verdict = when {
                par <= 0L -> Verdict.FAILED
                r.ratio >= FASTER_RATIO -> Verdict.FASTER
                r.ratio <= SLOWER_RATIO -> Verdict.SLOWER
                else -> Verdict.SAME
            }
            Log.i(LOG, "akhir satu=$singles paralel=$par rasio=${"%.2f".format(r.ratio)} hasil=$verdict protokol=${r.protocol} gagal=${failure.ifEmpty { "-" }}")
            Result(file.name, sample, conns, chunkMb, singles, par, verdict, failure, ctl.protocol.get())
        } finally {
            handle?.dispose()
            ctl.cancelAll()
        }
    }

    /**
     * Tarik [chunks] potongan sebesar [chunkBytes] mulai byte [from] dengan [workers] pekerja, hasilnya byte/detik
     * (waktu dinding, sudah termasuk jabat tangan koneksi, seperti unduhan sungguhan). Gagal = [IOException].
     */
    private fun pass(src: DownloadSource, from: Long, chunks: Int, chunkBytes: Long, workers: Int, ctl: Ctl): Long {
        val total = AtomicLong(0)
        val next = AtomicInteger(0)
        val failure = AtomicReference<IOException?>(null)
        val halt = AtomicBoolean(false)
        val t0 = System.nanoTime()
        val worker = Runnable {
            val buf = ByteArray(READ_BUF)
            try {
                while (!halt.get() && !ctl.cancelled.get()) {
                    val k = next.getAndIncrement()
                    if (k >= chunks) break
                    val a = from + k * chunkBytes
                    fetch(src, a, a + chunkBytes - 1, buf, total, ctl, halt)
                }
            } catch (e: IOException) {
                failure.compareAndSet(null, e)
                halt.set(true)
            } catch (t: Throwable) {
                failure.compareAndSet(null, IOException("${t.javaClass.simpleName} ${t.message.orEmpty()}".trim()))
                halt.set(true)
            }
        }
        val threads = List(workers) { Thread(worker, "tes-laju-$it").also { t -> t.start() } }
        threads.forEach { it.join() }
        failure.get()?.let { throw it }
        if (ctl.cancelled.get()) throw IOException("dibatalkan")
        val want = chunks * chunkBytes
        if (total.get() != want) throw IOException("byte kurang: ${total.get()} dari $want")
        val secs = (System.nanoTime() - t0) / 1e9
        return (total.get() / secs.coerceAtLeast(0.001)).toLong()
    }

    /** Satu permintaan Range [a]..[b]: balasan harus 206 dengan Content-Range yang cocok; isinya dihitung lalu dibuang. */
    private fun fetch(src: DownloadSource, a: Long, b: Long, buf: ByteArray, total: AtomicLong, ctl: Ctl, halt: AtomicBoolean) {
        val req = Request.Builder().url(src.url)
            .header("User-Agent", UA)
            .apply { for ((name, value) in src.headers) header(name, value) }
            .header("Range", "bytes=$a-$b")
            .build()
        val call = client.newCall(req)
        ctl.calls.add(call)
        try {
            call.execute().use { r ->
                ctl.protocol.compareAndSet("", r.protocol.toString())
                val body = r.body
                val html = (r.header("Content-Type") ?: "").startsWith("text/html", ignoreCase = true)
                val explain = src.explainHtml
                if (r.code != 206 || body == null) {
                    var why = "HTTP ${r.code}"
                    if (html && explain != null && body != null) why += ": " + explain(body.string().take(20_000))
                    throw IOException(why)
                }
                if (html && explain != null) throw IOException(explain(body.string().take(20_000)))
                val cr = r.header("Content-Range") ?: ""
                if (!cr.startsWith("bytes $a-")) throw IOException("Content-Range tidak cocok: $cr")
                val want = b - a + 1
                var got = 0L
                val input = body.byteStream()
                while (got < want) {
                    if (halt.get() || ctl.cancelled.get()) throw IOException("dihentikan")
                    val n = input.read(buf, 0, minOf(buf.size.toLong(), want - got).toInt())
                    if (n == -1) break
                    got += n
                    total.addAndGet(n.toLong())
                }
                if (got != want) throw IOException("potongan pendek: $got dari $want byte")
            }
        } finally {
            ctl.calls.remove(call)
        }
    }
}
