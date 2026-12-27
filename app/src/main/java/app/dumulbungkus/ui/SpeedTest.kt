package app.dumulbungkus.ui

import android.content.Context
import android.util.Log
import app.dumulbungkus.R
import app.dumulbungkus.core.BodyVerdict
import app.dumulbungkus.core.DownloadSource
import app.dumulbungkus.extract.Extractor
import app.dumulbungkus.core.HeadProbe
import app.dumulbungkus.core.ProbeReading
import app.dumulbungkus.core.RedirectGuard
import app.dumulbungkus.core.textCapped
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.ConnectionPool
import okhttp3.OkHttpClient
import okhttp3.Protocol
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
 * v0.35.96: putaran paralel dijalankan dua kali. Pertama lewat HTTP/2 seperti unduhan sungguhan (OkHttp bisa membuat
 * N permintaan itu jadi N stream di SATU koneksi TCP), kedua lewat HTTP/1.1 dengan kolam koneksi sendiri (N koneksi TCP
 * terpisah, seperti tes curl di plan). Selisih keduanya menjawab apakah HTTP/2 yang membuat paralel tidak menolong.
 *
 * Urutannya: 1 koneksi, N lewat HTTP/2, N lewat HTTP/1.1, lalu 1 koneksi lagi kalau filenya cukup besar. Tiap putaran
 * memakai rentang byte yang beda supaya tidak membaca byte yang sama dari cache Google, dan satu koneksi diukur dua kali
 * (mengapit paralel) supaya naik-turunnya jaringan kelihatan. Byte hanya dihitung lalu dibuang.
 * Log: `logcat -s BungkusTesLaju`.
 */
object SpeedTest {
    const val LOG = "BungkusTesLaju"
    private const val MB = 1024L * 1024
    private const val TARGET_MB = 20L // sampel yang dituju (rencana: sekitar 20 MB)
    private const val MAX_MB = 64L // batas atas sampel kalau potongan besar
    private const val READ_BUF = 64 * 1024
    private val UA = ProbeReading.UA_WINDOWS // satu sumber dengan jalur unduhan
    private const val NOISY_RATIO = 1.25 // dua tes satu koneksi berbeda lebih dari ini = hasilnya tidak bisa dipercaya
    private const val FASTER_RATIO = 1.25
    private const val SLOWER_RATIO = 0.85

    enum class Phase { LIST, SINGLE, PARALLEL_H2, PARALLEL_H1, SINGLE_AGAIN }

    enum class Verdict { FASTER, H1_ONLY, SAME, SLOWER, FAILED }

    class Result(
        val fileName: String,
        val sampleBytes: Long,
        val conns: Int,
        val chunkMb: Int,
        /** Laju tiap tes satu koneksi (byte/detik): satu atau dua angka. */
        val singleBps: List<Long>,
        /** Laju N koneksi lewat HTTP/2 (byte/detik); 0 kalau gagal. */
        val h2Bps: Long,
        val h2Failure: String,
        /** Laju N koneksi lewat HTTP/1.1 terpisah (byte/detik); 0 kalau gagal. */
        val h1Bps: Long,
        val h1Failure: String,
        val verdict: Verdict,
        /** Protokol yang benar-benar dinegosiasikan di putaran HTTP/2 (biasanya h2). */
        val protocol: String,
    ) {
        val singleAvg: Long get() = singleBps.sum() / singleBps.size
        val h2Ratio: Double get() = if (singleAvg > 0 && h2Bps > 0) h2Bps.toDouble() / singleAvg else 0.0
        val h1Ratio: Double get() = if (singleAvg > 0 && h1Bps > 0) h1Bps.toDouble() / singleAvg else 0.0
        val noisy: Boolean
            get() = singleBps.size == 2 && singleBps.min() > 0 && singleBps.max().toDouble() / singleBps.min() > NOISY_RATIO
    }

    private val client: OkHttpClient by lazy {
        // v0.36.647: cookie Drive browser mini tidak boleh ikut redirect beda situs/HTTP.
        RedirectGuard.install(OkHttpClient.Builder())
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    /** Hanya HTTP/1.1 dan kolam koneksi sendiri, supaya tiap pekerja benar-benar punya koneksi TCP sendiri. */
    private val clientH1: OkHttpClient by lazy {
        client.newBuilder()
            .protocols(listOf(Protocol.HTTP_1_1))
            .connectionPool(ConnectionPool(8, 30, TimeUnit.SECONDS))
            .build()
    }

    /** Pemantau satu kali jalan: bendera batal bersama dan daftar panggilan yang berjalan (dibatalkan saat tes dibatalkan). */
    private class Ctl {
        val cancelled = AtomicBoolean(false)
        val calls: MutableSet<Call> = Collections.newSetFromMap(ConcurrentHashMap<Call, Boolean>())
        fun cancelAll() {
            cancelled.set(true)
            for (c in calls) c.cancel()
        }
    }

    /**
     * Jalankan tes. [extractor] harus sumber yang mengizinkan paralel (Drive). Melempar [IOException] kalau tes tidak
     * bisa jalan (link salah, file terlalu kecil, satu koneksi pun gagal); kegagalan paralel saja tidak melempar,
     * melainkan tercatat di hasil beserta alasannya.
     */
    suspend fun run(
        ctx: Context,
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
            val file = files.firstOrNull { it.size >= 4 * sample }
                ?: files.firstOrNull { it.size >= 3 * sample }
                ?: throw IOException(ctx.getString(R.string.br_speedtest_file_too_small, 3 * sample / MB))
            val src = extractor.resolveDownload(file, HeadProbe { _, _ -> null }).firstOrNull()
                ?: throw IOException(ctx.getString(R.string.br_speedtest_no_url))
            Log.i(LOG, "mulai conns=$conns potongan=${nChunks}x${chunkMb}MB sampel=$sample file=${file.size} tag=${src.tag} n=${file.name}")

            val singles = ArrayList<Long>(2)
            val protoSingle = AtomicReference("")
            progress(Phase.SINGLE)
            singles += pass(ctx, client, src, 0L, 1, sample, 1, ctl, protoSingle)
            ensureActive()

            val protoH2 = AtomicReference("")
            progress(Phase.PARALLEL_H2)
            var h2 = 0L
            var h2Fail = ""
            try {
                h2 = pass(ctx, client, src, sample, nChunks, chunkBytes, conns, ctl, protoH2)
            } catch (e: IOException) {
                ensureActive() // pembatalan bukan kegagalan paralel
                h2Fail = e.message.orEmpty().ifBlank { e.javaClass.simpleName }
            }
            ensureActive()

            val protoH1 = AtomicReference("")
            progress(Phase.PARALLEL_H1)
            var h1 = 0L
            var h1Fail = ""
            try {
                h1 = pass(ctx, clientH1, src, 2 * sample, nChunks, chunkBytes, conns, ctl, protoH1)
            } catch (e: IOException) {
                ensureActive()
                h1Fail = e.message.orEmpty().ifBlank { e.javaClass.simpleName }
            }

            if (file.size >= 4 * sample) {
                progress(Phase.SINGLE_AGAIN)
                try {
                    singles += pass(ctx, client, src, 3 * sample, 1, sample, 1, ctl, protoSingle)
                } catch (e: IOException) {
                    ensureActive()
                    Log.i(LOG, "satu koneksi kedua gagal: ${e.message}")
                }
            }

            val avg = singles.sum() / singles.size
            val r2 = if (avg > 0 && h2 > 0) h2.toDouble() / avg else 0.0
            val r1 = if (avg > 0 && h1 > 0) h1.toDouble() / avg else 0.0
            val best = maxOf(r1, r2)
            val verdict = when {
                h2 <= 0L && h1 <= 0L -> Verdict.FAILED
                r1 >= FASTER_RATIO && r2 < FASTER_RATIO -> Verdict.H1_ONLY
                best >= FASTER_RATIO -> Verdict.FASTER
                best <= SLOWER_RATIO -> Verdict.SLOWER
                else -> Verdict.SAME
            }
            Log.i(
                LOG,
                "akhir satu=$singles h2=$h2(${"%.2f".format(r2)}x,${protoH2.get()}) h1=$h1(${"%.2f".format(r1)}x,${protoH1.get()}) " +
                    "hasil=$verdict gagalH2=${h2Fail.ifEmpty { "-" }} gagalH1=${h1Fail.ifEmpty { "-" }}",
            )
            Result(file.name, sample, conns, chunkMb, singles, h2, h2Fail, h1, h1Fail, verdict, protoH2.get())
        } finally {
            handle?.dispose()
            ctl.cancelAll()
        }
    }

    /**
     * Tarik [chunks] potongan sebesar [chunkBytes] mulai byte [from] dengan [workers] pekerja lewat [http], hasilnya
     * byte/detik (waktu dinding, sudah termasuk jabat tangan koneksi, seperti unduhan sungguhan). Gagal = [IOException].
     * [proto] diisi protokol yang dinegosiasikan permintaan pertama yang selesai.
     */
    private fun pass(
        ctx: Context,
        http: OkHttpClient,
        src: DownloadSource,
        from: Long,
        chunks: Int,
        chunkBytes: Long,
        workers: Int,
        ctl: Ctl,
        proto: AtomicReference<String>,
    ): Long {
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
                    fetch(ctx, http, src, a, a + chunkBytes - 1, buf, total, ctl, halt, proto)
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
        if (ctl.cancelled.get()) throw IOException(ctx.getString(R.string.br_speedtest_cancelled))
        val want = chunks * chunkBytes
        if (total.get() != want) throw IOException(ctx.getString(R.string.br_speedtest_bytes_short, total.get(), want))
        val secs = (System.nanoTime() - t0) / 1e9
        return (total.get() / secs.coerceAtLeast(0.001)).toLong()
    }

    /** Satu permintaan Range [a]..[b]: balasan harus 206 dengan Content-Range yang cocok; isinya dihitung lalu dibuang. */
    private fun fetch(
        ctx: Context,
        http: OkHttpClient,
        src: DownloadSource,
        a: Long,
        b: Long,
        buf: ByteArray,
        total: AtomicLong,
        ctl: Ctl,
        halt: AtomicBoolean,
        proto: AtomicReference<String>,
    ) {
        val req = Request.Builder().url(src.url)
            .header("User-Agent", UA)
            .apply { for ((name, value) in src.headers) header(name, value) }
            .header("Range", "bytes=$a-$b")
            .build()
        val call = http.newCall(req)
        ctl.calls.add(call)
        try {
            call.execute().use { r ->
                proto.compareAndSet("", r.protocol.toString())
                val body = r.body
                val html = BodyVerdict.classify(r.code, r.header("Content-Type"), konteks = BodyVerdict.Konteks.PLAIN, explainAda = src.explainHtml != null) == BodyVerdict.Halaman
                val explain = src.explainHtml
                if (r.code != 206 || body == null) {
                    var why = "HTTP ${r.code}"
                    if (html && explain != null && body != null) why += ": " + explain(body.textCapped())
                    throw IOException(why)
                }
                if (html && explain != null) throw IOException(explain(body.textCapped()))
                val cr = r.header("Content-Range") ?: ""
                if (!cr.startsWith("bytes $a-")) throw IOException(ctx.getString(R.string.br_speedtest_range_mismatch, cr))
                val want = b - a + 1
                var got = 0L
                val input = body.byteStream()
                while (got < want) {
                    if (halt.get() || ctl.cancelled.get()) throw IOException(ctx.getString(R.string.br_speedtest_stopped))
                    val n = input.read(buf, 0, minOf(buf.size.toLong(), want - got).toInt())
                    if (n == -1) break
                    got += n
                    total.addAndGet(n.toLong())
                }
                if (got != want) throw IOException(ctx.getString(R.string.br_speedtest_chunk_short, got, want))
            }
        } finally {
            ctl.calls.remove(call)
        }
    }
}
