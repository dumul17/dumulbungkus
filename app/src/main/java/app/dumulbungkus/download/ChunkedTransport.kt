package app.dumulbungkus.download

import android.util.Log
import app.dumulbungkus.core.RequestSpec
import app.dumulbungkus.core.BodyVerdict
import app.dumulbungkus.core.CompletionProof
import app.dumulbungkus.core.DownloadSource
import app.dumulbungkus.core.ProbeReading
import app.dumulbungkus.core.RemoteFile
import app.dumulbungkus.core.textCapped
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

// v0.36.200 (Fase 3b-5): transport chunk paralel (satu file, banyak koneksi Range, ditulis berurutan oleh satu thread) dipindah
// verbatim dari ZipDownloader: `pumpChunked`, `fetchChunk`, `chunkBytesFor`, `rateLimiter`. Hanya tanda tangan dan awalan `wire.`
// yang berubah (`client`/`activeCalls`/`pulled` jadi `wire.`; `abortActive` jadi lambda konstruktor); isi fungsi sama, komentar ikut.
// `connectionsFor` (keputusan berapa koneksi) tetap di ZipDownloader karena memegang `ParallelCooldown` dan `Extractor`.
// `RateLimiter` tetap di ZipDownloader.kt (hanya `private` -> `internal`, isinya tidak disentuh); `HlsLimit`/HLS tidak disentuh.
// Tiga konstanta yang juga dipakai jalur HLS (PARALEL, WRITE_STEP, UA) dan dua yang dipakai batas memori (CHUNK_BYTES,
// BUFFER_CAP_BYTES) naik jadi top-level internal, nilai dan komentar sama; sisanya (LIMIT_READ_STEP, CHUNK_TRIES) private di sini.
internal const val PARALEL = "BungkusParalel" // logcat -s BungkusParalel: mulai/akhir tiap file yang diunduh paralel
internal const val CHUNK_BYTES = 4L * 1024 * 1024 // ukuran potongan bawaan; pilihan user (4/8/16 MB) lewat chunkMb
internal const val CHUNK_FLOOR_BYTES = 1L * 1024 * 1024 // v0.36.833: lantai potongan saat koneksi banyak, buffer total tetap dibatasi BUFFER_CAP_BYTES
// v0.35.93: batas atas potongan yang menumpuk di memori. Mengikuti batas heap app (seperempatnya), antara 16 dan 64 MB:
// HP RAM kecil punya heap sempit, jadi tidak dibiarkan menimbun 64 MB potongan (OutOfMemory)
internal val BUFFER_CAP_BYTES: Long = (Runtime.getRuntime().maxMemory() / 4).coerceIn(16L * 1024 * 1024, 64L * 1024 * 1024)
internal const val WRITE_STEP = 64 * 1024
internal val UA = ProbeReading.UA_WINDOWS // satu sumber konstanta UA request (batch refactor 2)
private const val LIMIT_READ_STEP = 32 * 1024 // baca per sekian byte kalau ada batas laju, supaya jedanya halus
private const val CHUNK_TRIES = 2
// v0.36.624: tenggat menunggu bukti terikat potongan lain sebelum vonis lemah berubah.
private const val WEAK_PROOF_WAIT_MS = 3_000L

/**
 * Transport chunk paralel. [wire] = koneksi + penghitung bersama, [isPaused] = kebijakan jeda dari service, [chunkMb]/[rateMbPerSec] =
 * pilihan user yang dibaca tiap file (lambda, bukan nilai, supaya tidak basi), [abortActive] = putuskan semua koneksi ZipDownloader.
 */
internal class ChunkedTransport(
    private val wire: EngineWire,
    private val isPaused: () -> Boolean,
    private val chunkMb: () -> Int,
    private val rateMbPerSec: () -> Int,
    private val abortActive: () -> Unit,
    private val labels: ProgressLabels = ProgressLabels(),
) {
    /**
     * v0.35.93 (P4): ukuran potongan untuk [conns] koneksi. Pilihan user (4, 8, 16 MB) dikecilkan setengah-setengah
     * sampai ([conns] + 1) potongan tidak melewati [BUFFER_CAP_BYTES], karena sebanyak itu yang bisa menumpuk di memori.
     */
    private fun chunkBytesFor(conns: Int): Long {
        val mb = try {
            chunkMb()
        } catch (_: Exception) {
            4
        }
        return chunkBytesFor(conns, mb, BUFFER_CAP_BYTES)
    }

    /** v0.35.93 (P4): pembatas laju total semua koneksi satu file, atau null kalau user tidak memasang batas. */
    fun rateLimiter(): RateLimiter? {
        val mb = try {
            rateMbPerSec()
        } catch (_: Exception) {
            0
        }
        return if (mb > 0) RateLimiter(mb * 1024L * 1024) else null
    }

    /**
     * v0.35.92 (Paralel Drive, P3): satu file ditarik per potongan ([CHUNK_BYTES]) oleh [conns] koneksi sekaligus, tapi
     * ditulis ke [EntrySink] satu per satu menurut urutan byte oleh thread ini saja. [Entry.done] hanya naik untuk byte
     * yang sudah tertulis berurutan, jadi Lanjutkan, `.part`, dan identitasnya sama seperti satu koneksi. Potongan yang
     * sudah tertarik tapi belum tertulis paling banyak [conns] + 1 (batas memori).
     * Hasil: COMPLETE, PAUSED, atau yang lain = turun ke satu koneksi ([pump]) untuk sisanya mulai dari [Entry.done].
     */
    fun pumpChunked(c: Ctx, f: RemoteFile, e: Entry, src: DownloadSource, conns: Int, onFail: (Throwable?) -> Unit = {}): Pump {
        val start = e.done
        val size = f.size
        val chunkBytes = chunkBytesFor(conns)
        val limiter = rateLimiter()
        val count = ((size - start + chunkBytes - 1) / chunkBytes).toInt()
        val failure = AtomicReference<String?>(null)
        val failureEx = AtomicReference<Throwable?>(null) // penyebab pertama, untuk membedakan sumber menolak dan jaringan putus
        // v0.36.587 (M11): semua potongan wajib satu versi; ETag dan tanggal dilacak terpisah
        // supaya balasan yang hanya membawa salah satunya tetap bisa dibandingkan sejenis.
        // Mulai dari nol jangan isi dari e.validator: itu bisa sisa percobaan gagal (halaman HTML
        // yang tertangkap sebelum ditolak) dan memicu 200 palsu + cooldown sumber. Validator sesi
        // ini ditangkap dari balasan potongan sendiri; hanya lanjutan (start > 0) yang mewarisi.
        if (start == 0L && e.validator != null) {
            e.validator = null
            e.validatorSource = null
            c.sink.saveValidator(e.name, null, null) // memori saja; catatan disk .part lama utuh sampai begin
        }
        // v0.36.594: validator lemah hanya diwarisi dari sumber pemiliknya; dari sumber lain
        // nilainya tidak sebanding dan tidak boleh memblokir/memalsukan vonis paralel.
        val inherit = start > 0L && ResumeCheck.sameValidatorSource(e.validatorSource, src.tag)
        val chunkEtag = AtomicReference<String?>(if (inherit) e.validator?.takeIf { it.startsWith("\"") } else null)
        val chunkDate = AtomicReference<String?>(if (inherit) e.validator?.takeIf { !it.startsWith("\"") && !ResumeCheck.isWeak(it) } else null)
        // ETag lemah dilacak sendiri dan hanya dipakai kalau balasan tidak punya ETag kuat maupun tanggal (urutan yang
        // sama dengan [ResumeCheck.validator]): node berbeda bisa memberi ETag lemah berbeda untuk file yang sama.
        val chunkWeak = AtomicReference<String?>(if (inherit) e.validator?.takeIf { ResumeCheck.isWeak(it) } else null)
        // v0.36.617 (M-A): bukti pemaaf ETag lemah berubah hanya yang terikat sebalasan
        // dengan ETag lemah yang dikenal; tanggal/kuat tertangkap belakangan tidak cukup.
        val tiedEtag = AtomicReference<String?>(null)
        val tiedDate = AtomicReference<String?>(null)
        // v0.36.24: byte yang sudah sampai dari jaringan (potongan yang belum tertulis ikut), supaya bilah bergerak mulus
        // dan tidak melompat per potongan; hanya untuk tampilan
        val fetched = AtomicLong(0)
        val syncAhead = { e.ahead = (minOf(size, start + fetched.get()) - e.done).coerceAtLeast(0L) }
        val t0 = System.currentTimeMillis()
        val b0 = e.done
        Log.i(PARALEL, "mulai conns=$conns potongan=$count mb=${chunkBytes shr 20} batas=${limiter?.mbPerSec ?: 0} mulai=$start ukuran=$size tag=${src.tag} n=${e.name}")

        var lastWait = 0L
        // v0.36.676: klaim berjendela + penulis berurutan satu pintu OrderedParallelFetcher;
        // rasa plain (tanpa izin sebelum klaim, progres saat menunggu, onFail penyebab
        // pertama) tetap di hook sini, urutan persis lama.
        val hasil = OrderedParallelFetcher<Unit, Pump>(
            count = count,
            workers = conns,
            sebelumKlaim = { _, _ -> Unit },
            klaimBatal = {},
            ambil = { k, _, stop, _ ->
                val a = start + k.toLong() * chunkBytes
                val b = minOf(a + chunkBytes, size) - 1
                fetchChunk(c, e, src, start, size, a, b, stop, limiter, chunkEtag, chunkDate, chunkWeak, tiedEtag, tiedDate) { n -> fetched.addAndGet(n.toLong()) }
            },
            simpan = { _, _, _, publish -> publish(); true },
            permitGagal = {},
            onGagal = { _, t, stop ->
                if (!stop.get() && failure.compareAndSet(null, "${t.javaClass.simpleName} ${t.message.orEmpty()}".trim())) failureEx.set(t)
            },
            cekTunggu = {
                c.check()
                if (isPaused()) Pump.PAUSED else null
            },
            saatTunggu = {
                val nowW = System.currentTimeMillis()
                if (nowW - lastWait > 200) {
                    lastWait = nowW
                    syncAhead()
                    emit(c, e)
                }
            },
            tulis = { _, chunk, _ ->
                waitUntilAllowed(c, e, wire, isPaused, labels)
                if (!e.open) {
                    // validator potongan pertama sudah tertangkap sebelum ready; catat ke memori
                    // sink sebelum begin menulis identitas ke disk, jangan sampai catatan tanpa validator
                    if (start == 0L && e.validator == null) {
                        val v = chunkEtag.get() ?: chunkDate.get() ?: chunkWeak.get()
                        if (v != null) {
                            e.validator = v
                            e.validatorSource = src.tag
                            c.sink.saveValidator(e.name, v, src.tag)
                        }
                    }
                    c.sink.begin(e.name, e.done)
                    e.open = true
                }
                var off = 0
                var lastEmit = 0L
                while (off < chunk.size) {
                    c.check()
                    val n = minOf(WRITE_STEP, chunk.size - off)
                    c.sink.write(chunk, off, n)
                    e.done += n
                    off += n
                    val now = System.currentTimeMillis()
                    if (now - lastEmit > 200) {
                        lastEmit = now
                        syncAhead()
                        emit(c, e)
                    }
                }
                syncAhead()
                emit(c, e)
                null
            },
            sesudahTertulis = {},
            sebelumBersih = { e.ahead = 0L },
            abort = abortActive,
            bersihAkhir = {
                Log.i(PARALEL, "akhir tag=${src.tag} conns=$conns b=${e.done - b0} ms=${System.currentTimeMillis() - t0} gagal=${failure.get() ?: "-"} n=${e.name}")
            },
        ).run()
        return when (hasil) {
            is OrderedParallelFetcher.Hasil.Awal -> hasil.nilai
            OrderedParallelFetcher.Hasil.Semua ->
                if (CompletionProof.paralelSelesai(e.done, size)) Pump.COMPLETE else gagalParalel(e, size, failure, failureEx, onFail)
            is OrderedParallelFetcher.Hasil.Gagal -> gagalParalel(e, size, failure, failureEx, onFail)
        }
    }

    private fun gagalParalel(
        e: Entry,
        size: Long,
        failure: AtomicReference<String?>,
        failureEx: AtomicReference<Throwable?>,
        onFail: (Throwable?) -> Unit,
    ): Pump {
        note(e, "paralel", failure.get() ?: "berhenti di ${e.done} dari $size byte")
        onFail(failureEx.get())
        return Pump.INTERRUPTED
    }

    /** Tarik byte [a]..[b] (termasuk) lewat header Range. Diulang [CHUNK_TRIES] kali untuk putus di tengah; balasan yang salah langsung menyerah. */
    private fun fetchChunk(c: Ctx, e: Entry, src: DownloadSource, start: Long, size: Long, a: Long, b: Long, stop: AtomicBoolean, limiter: RateLimiter?, chunkEtag: AtomicReference<String?>, chunkDate: AtomicReference<String?>, chunkWeak: AtomicReference<String?>, tiedEtag: AtomicReference<String?>, tiedDate: AtomicReference<String?>, onBytes: (Int) -> Unit = {}): ByteArray {
        val len = (b - a + 1).toInt()
        var last: IOException? = null
        var url = src.url
        var dikonfirmasi = false // v0.36.825: halaman peringatan Drive diikuti sekali per potongan
        for (attempt in 0 until CHUNK_TRIES) {
            if (stop.get() || isPaused()) throw IOException("dihentikan")
            if (attempt > 0) Thread.sleep(800L * attempt)
            // validator hanya dikirim ke sumber pemiliknya
            val req = RequestSpec(
                url, UA, src.headers, range = "bytes=$a-$b",
                ifRange = if (ResumeCheck.sameValidatorSource(e.validatorSource, src.tag)) chunkEtag.get() ?: chunkDate.get() else null,
                browserDownload = src.browserDownload,
            ).build()
            val call = wire.client.newCall(req)
            wire.activeCalls.add(call)
            var counted = 0 // byte percobaan ini yang sudah dilaporkan; ditarik lagi kalau percobaannya putus
            try {
                call.execute().use { r ->
                    val body = r.body
                    val html = BodyVerdict.classify(r.code, r.header("Content-Type"), konteks = BodyVerdict.Konteks.PLAIN, explainAda = src.explainHtml != null) == BodyVerdict.Halaman
                    val explain = src.explainHtml
                    val follow = src.followHtml
                    if (follow != null && !dikonfirmasi && html && r.isSuccessful && body != null) {
                        val page = body.textCapped(256 * 1024)
                        url = follow(page, url) ?: throw ChunkFatal(explain?.invoke(page) ?: "halaman web HTTP ${r.code}")
                        dikonfirmasi = true
                        throw IOException("halaman konfirmasi, diulang")
                    }
                    if (r.code != 206 || body == null) {
                        var why = "HTTP ${r.code}"
                        if (html && explain != null && body != null) {
                            why += ": " + explain(body.textCapped())
                        }
                        throw ChunkFatal(why)
                    }
                    if (html && explain != null) throw ChunkFatal(explain(body.textCapped()))
                    // v0.36.679: Content-Range dinilai sebelum validator balasan ini ditangkap.
                    // Respons 206 menyimpang (node versi lain) tidak boleh menyumbang
                    // validatornya untuk byte versi lama yang sudah tertulis.
                    val cr = r.header("Content-Range") ?: ""
                    ResumeCheck.rangeProblem(cr, body.contentLength(), a, len.toLong(), size)?.let { throw ChunkFatal("Content-Range tidak cocok: $cr ($it)") }
                    // CAS kalah bukan berarti cocok: putar lagi dan bandingkan dengan pemenang,
                    // kalau tidak validator beda lolos diam-diam dan potongan tercampur.
                    fun checkValidator(ref: AtomicReference<String?>, now: String?): Boolean {
                        if (now == null) return false
                        while (true) {
                            val known = ref.get()
                            if (known == null) {
                                if (ref.compareAndSet(null, now)) return true
                                continue // kalah CAS: bandingkan ulang di putaran berikut
                            }
                            if (known != now) throw ChunkFatal("validator file berubah di tengah unduhan paralel")
                            return false
                        }
                    }
                    val etagAny = ResumeCheck.validator(r.header("ETag"), null)
                    val etagNow = etagAny?.takeUnless { ResumeCheck.isWeak(it) }
                    val dateNow = ResumeCheck.validator(null, r.header("Last-Modified"))
                    // v0.36.600: lemah berubah dinilai sebelum tanggal/kuat balasan ini dicatat;
                    // tanggal yang baru muncul tidak membuktikan byte warisan lemah satu versi.
                    // v0.36.617 (M-A): yang memaafkan hanya bukti terikat sebalasan dengan
                    // ETag lemah yang dikenal, bukan tanggal/kuat tertangkap potongan lain.
                    val weakNow = etagAny?.takeIf { ResumeCheck.isWeak(it) }
                    ResumeCheck.tiedWeakProof(chunkWeak.get(), weakNow, etagNow, dateNow)?.let { proof ->
                        proof.strong?.let { tiedEtag.compareAndSet(null, it) }
                        proof.date?.let { tiedDate.compareAndSet(null, it) }
                    }
                    // v0.36.624: race urutan 617 — potongan W/"v2" bisa tiba sebelum potongan
                    // W/"v1"+tanggal mencatat bukti terikatnya. Vonis ditunda sebentar menunggu
                    // bukti itu (badan belum dibaca); tetap tidak ada bukti = FATAL seperti dulu,
                    // file berubah sungguhan tidak dimaafkan hanya karena menunggu.
                    var weakProblem = ResumeCheck.weakChunkProblem(
                        chunkWeak.get(), weakNow,
                        tiedEtag.get(), etagNow, tiedDate.get(), dateNow,
                    )
                    if (weakProblem != null) {
                        val until = System.currentTimeMillis() + WEAK_PROOF_WAIT_MS
                        while (weakProblem != null && System.currentTimeMillis() < until) {
                            if (stop.get() || isPaused()) throw IOException("dihentikan")
                            Thread.sleep(50)
                            weakProblem = ResumeCheck.weakChunkProblem(
                                chunkWeak.get(), weakNow,
                                tiedEtag.get(), etagNow, tiedDate.get(), dateNow,
                            )
                        }
                    }
                    weakProblem?.let { throw ChunkFatal(it) }
                    val capturedEtag = checkValidator(chunkEtag, etagNow)
                    val capturedDate = checkValidator(chunkDate, dateNow)
                    val capturedWeak = checkValidator(chunkWeak, etagAny?.takeIf { etagNow == null && dateNow == null })
                    // mulai dari nol: semua byte sesi ini satu versi, walau penulis sudah menulis
                    // potongan pertama sebelum validator tertangkap. Mulai dari sisa lama tanpa
                    // validator: jangan klaim byte lama satu versi dengan balasan baru.
                    if ((capturedEtag || capturedDate || capturedWeak) && start == 0L) {
                        synchronized(e) {
                            if (e.validator == null) {
                                val v = chunkEtag.get() ?: chunkDate.get() ?: chunkWeak.get()
                                if (v != null) {
                                    e.validator = v
                                    e.validatorSource = src.tag
                                    c.sink.saveValidator(e.name, v, src.tag)
                                }
                            }
                        }
                    }
                    val buf = ByteArray(len)
                    var off = 0
                    val input = body.byteStream()
                    while (off < len) {
                        if (stop.get()) throw IOException("dihentikan")
                        val want = if (limiter != null) minOf(len - off, LIMIT_READ_STEP) else len - off
                        val n = input.read(buf, off, want)
                        wire.pulled(n)
                        if (n == -1) break
                        off += n
                        counted += n
                        onBytes(n)
                        limiter?.acquire(n, stop)
                    }
                    if (off != len) throw IOException("potongan pendek: $off dari $len byte")
                    return buf
                }
            } catch (fatal: ChunkFatal) {
                throw fatal
            } catch (io: IOException) {
                last = io
                if (counted > 0) onBytes(-counted)
                if (stop.get()) throw io
            } finally {
                wire.activeCalls.remove(call)
            }
        }
        throw last ?: IOException("potongan gagal")
    }
}

/** v0.36.833: potongan mengecil setengah-setengah sampai lantai 1 MB supaya 32 koneksi tetap muat di batas buffer. */
internal fun chunkBytesFor(conns: Int, mb: Int, capBytes: Long): Long {
    var bytes = mb.coerceIn(4, 16) * 1024L * 1024
    while (bytes > CHUNK_FLOOR_BYTES && (conns + 1) * bytes > capBytes) bytes /= 2
    return maxOf(bytes, CHUNK_FLOOR_BYTES)
}

/** v0.36.833 r2: plafon koneksi dari batas buffer, potongan lantai 1 MB, tidak melewati pilihan 32. */
internal fun maxConnsByMemory(capBytes: Long): Int =
    (capBytes / CHUNK_FLOOR_BYTES - 1).toInt().coerceIn(1, 32)
