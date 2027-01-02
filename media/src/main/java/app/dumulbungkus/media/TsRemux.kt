package app.dumulbungkus.media

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import android.os.Build
import android.os.ParcelFileDescriptor
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.util.Locale

/**
 * v0.36.9: ubah file `.ts` (hasil unduhan HLS) jadi `.mp4` tanpa menyandi ulang: isi video dan suara dipindah apa adanya
 * ke wadah MP4, jadi cepat dan tanpa library tambahan.
 *
 * Jalur utama ([TsMp4], untuk H.264 + AAC): pemisah TS dan penulis MP4 sendiri. Jalur ini dibuat karena MediaExtractor untuk TS
 * menyerahkan satu PES audio sebagai satu sampel (4-8 frame AAC) dan timestamp video kembar di awal, sehingga MP4 hasilnya
 * ditolak ExoPlayer (Next Player, Fossify Galeri).
 *
 * Jalur cadangan ([MediaExtractor] dan [MediaMuxer] bawaan Android) dipakai untuk isi yang tidak cocok dengan jalur utama
 * (mis. H.265). Batasnya ada di codec: MP4 bawaan Android hanya menerima H.264, H.265, MPEG-4, H.263 untuk video dan AAC, AMR
 * untuk suara. Codec lain (mis. AC-3, MP3) ditolak dengan alasannya ([Fail]) dan file `.ts` asli tidak disentuh.
 *
 * Penyambung: [remux] dipanggil dari tab Berkas (lembar aksi file `.ts`), dijalankan di thread IO.
 */
object TsRemux {
    /** Gagal dengan alasan yang boleh dibaca user. */
    class Fail(message: String) : Exception(message)

    /** Dibatalkan user lewat [remux]'s `cancelled`. */
    class Cancelled : Exception("dibatalkan")

    private val VIDEO_OK = setOf("video/avc", "video/hevc", "video/mp4v-es", "video/3gpp")
    private val AUDIO_OK = setOf("audio/mp4a-latm", "audio/3gpp", "audio/amr-wb")

    private const val DEFAULT_BUF = 8 * 1024 * 1024
    private const val MAX_BUF = 64 * 1024 * 1024
    private const val PRESCAN_SAMPLES = 400

    /** TS membawa sekitar 5-8% byte tambahan (header paket), jadi byte isi dibandingkan dengan ukuran file x ini. */
    private const val PAYLOAD_RATIO = 0.93

    private class Sink(val muxer: MediaMuxer, val pfd: ParcelFileDescriptor?, val tmp: File?, val map: IntArray)

    // v0.36.681 r2: tmp penyamaran yang sedang dipakai remux; sapuan wipe melewatinya (tab terakhir
    // ditutup selagi remux jalan tidak boleh menghapus tmp aktif), sisa proses mati tetap disapu.
    private val tmpPrivatAktif: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()

    /** Nama tmp penyamaran yang sedang dipakai; dibaca sapuan wipe. */
    fun tmpPrivatAktif(): Set<String> = tmpPrivatAktif.toSet()

    /**
     * Ubah [src] (`.ts`) jadi isi [dst] (dokumen MP4 kosong yang sudah dibuat pemanggil). [srcSize] = ukuran [src], hanya untuk
     * persen. [progress] dipanggil 0..100 (paling banyak 99 sebelum selesai). [cancelled] dicek tiap sampel.
     * Gagal = [Fail] atau [Cancelled]; pemanggil menghapus [dst] yang setengah jadi.
     */
    fun remux(
        ctx: Context,
        src: Uri,
        dst: Uri,
        srcSize: Long,
        private: Boolean,
        progress: (Int) -> Unit,
        cancelled: () -> Boolean,
    ) {
        // v0.36.681: penyamaran label generik, nama sumber/tujuan tidak masuk RemuxLog persisten
        RemuxLog.add(ctx, if (private) "remux mulai: sumber=(penyamaran) ($srcSize byte) tujuan=(penyamaran)" else "remux mulai: sumber=${src.lastPathSegment} ($srcSize byte) tujuan=${dst.lastPathSegment}")
        try {
            if (!viaOwnDemux(ctx, src, dst, srcSize, progress, cancelled, private)) {
                RemuxLog.add(ctx, "jalur sendiri tidak cocok, pakai MediaExtractor + MediaMuxer")
                remuxViaExtractor(ctx, src, dst, srcSize, progress, cancelled, private)
            }
            RemuxLog.add(ctx, "remux selesai")
        } catch (c: Cancelled) {
            RemuxLog.add(ctx, "remux dibatalkan")
            throw c
        } catch (f: Fail) {
            // v0.36.681 r2: pesan galat bisa memuat path/nama berkas; penyamaran label generik saja
            val pesan = if (private) "(penyamaran)" else f.message
            RemuxLog.add(ctx, "remux GAGAL: $pesan")
            throw f
        } catch (o: OutOfMemoryError) {
            // v0.36.828: HP RAM kecil, jadi galat biasa, bukan crash
            RemuxLog.add(ctx, "remux GAGAL: memori tidak cukup")
            throw Fail("memori HP tidak cukup untuk konversi; tutup app lain lalu coba lagi")
        } catch (e: Exception) {
            val pesan = if (private) "(penyamaran)" else e.message.orEmpty()
            RemuxLog.add(ctx, "remux GAGAL (${e.javaClass.simpleName}): $pesan")
            throw e
        }
    }

    /** Jalur utama ([TsMp4]). `true` = selesai; `false` = isinya tidak cocok (bukan H.264 + AAC), pemanggil memakai jalur cadangan. */
    private fun viaOwnDemux(
        ctx: Context,
        src: Uri,
        dst: Uri,
        srcSize: Long,
        progress: (Int) -> Unit,
        cancelled: () -> Boolean,
        private: Boolean,
    ): Boolean {
        val tmp = File(ctx.cacheDir, "${if (private) "remux-penyamaran-" else "remux-"}${System.nanoTime()}.bin") // v0.36.681: sisa proses mati disapu wipe
        if (private) tmpPrivatAktif.add(tmp.name) // v0.36.681 r2: daftarkan sebelum berkas dibuat
        try {
            RemuxCheck.spaceProblem(ctx.cacheDir.usableSpace, freeAt(ctx, dst), onPrimary(dst), srcSize)?.let { throw Fail(it) }
            val ins = try {
                ctx.contentResolver.openInputStream(src)
            } catch (e: Exception) {
                null
            } ?: throw Fail("file sumber tidak bisa dibuka")
            var expected = -1L
            ins.use { raw ->
                expected = TsMp4(BufferedInputStream(raw, 1 shl 20), srcSize, tmp, progress, cancelled).convert {
                    val o = ctx.contentResolver.openOutputStream(dst, "wt") ?: throw Fail("tujuan tidak bisa ditulis")
                    BufferedOutputStream(o, 1 shl 20)
                }
            }
            RemuxLog.add(ctx, "jalur sendiri selesai menulis: $expected byte direncanakan")
            checkOutput(ctx, dst, expected)
            checkStructure(ctx, dst) // v0.36.111: jalur utama juga: kerangka MP4 utuh sebelum pemanggil menghapus .ts
            return true
        } catch (u: TsMp4.Unsupported) {
            RemuxLog.add(ctx, "jalur sendiri menolak isi: ${u.message}")
            return false
        } catch (f: Fail) {
            throw f
        } catch (c: Cancelled) {
            throw c
        } catch (e: Exception) {
            throw Fail("${e.javaClass.simpleName}: ${e.message.orEmpty()}".trim())
        } finally {
            tmp.delete()
            if (private) tmpPrivatAktif.remove(tmp.name)
        }
    }

    private const val HEAD_BYTES = 1024 * 1024

    /**
     * v0.36.762: baca awal [src] lalu [RemuxCheck.sourceProblem]. Dipanggil SEBELUM tujuan dibuat. Null = boleh lanjut;
     * sumber yang tidak bisa dibaca juga null, galatnya dilaporkan [remux] seperti biasa.
     */
    fun sourceProblem(ctx: Context, src: Uri): String? = try {
        ctx.contentResolver.openInputStream(src)?.use { ins ->
            val buf = ByteArray(HEAD_BYTES)
            var got = 0
            while (got < buf.size) {
                val r = ins.read(buf, got, buf.size - got)
                if (r < 0) break
                got += r
            }
            RemuxCheck.sourceProblem(buf.copyOf(got))
        }
    } catch (_: Exception) {
        null
    }

    /**
     * v0.36.367: periksa ruang SEBELUM tujuan dibuat dan sebelum apa pun dibaca. [near] = dokumen di folder tujuan (mis. sumber
     * `.ts` itu sendiri: folder yang sama berarti volume yang sama). Null = cukup atau tidak bisa dicek.
     */
    fun spaceShortage(ctx: Context, near: Uri, srcSize: Long): RemuxCheck.Shortage? =
        RemuxCheck.shortage(ctx.cacheDir.usableSpace, freeAt(ctx, near), onPrimary(near), srcSize)

    /** Ruang kosong di volume [dst]; -1 kalau penyedianya tidak bisa ditanya. */
    private fun freeAt(ctx: Context, dst: Uri): Long = try {
        ctx.contentResolver.openFileDescriptor(dst, "r")?.use {
            val s = android.system.Os.fstatvfs(it.fileDescriptor)
            s.f_bavail * s.f_frsize
        } ?: -1L
    } catch (_: Exception) {
        -1L
    }

    /** Tujuan di penyimpanan internal berbagi ruang dengan cache app. */
    private fun onPrimary(dst: Uri): Boolean =
        dst.authority == "com.android.externalstorage.documents" && dst.lastPathSegment.orEmpty().startsWith("primary:")

    /**
     * v0.36.105: MP4 di tujuan harus sepanjang yang ditulis [TsMp4]. Tujuan yang terpotong (disk penuh, penyedia SAF yang menelan
     * galat) tidak boleh dianggap jadi, karena pemanggil menghapus `.ts` sumber begitu MP4-nya "ada". Penyedia yang tidak
     * melaporkan ukuran (-1) dilewati. v0.36.457: lewat [sizeProblem] (beberapa bacaan + ulang), bukan satu `statSize`.
     */
    private fun checkOutput(ctx: Context, dst: Uri, expected: Long) {
        sizeProblem(ctx, dst, expected)?.let { throw Fail(it) }
    }

    private const val SIZE_TRIES = 4
    private const val SIZE_WAIT_MS = 300L

    /**
     * v0.36.457: bacaan ukuran dokumen [uri] dari tiga sumber: `statSize` fd, `FileChannel.size()` fd yang sama, dan kolom SIZE
     * penyedia (yang dipakai `DocumentFile.length()`). -1 = sumber itu tidak menjawab. Tidak pernah melempar.
     */
    private fun readSizes(ctx: Context, uri: Uri): List<Pair<String, Long>> {
        var stat = -1L
        var chan = -1L
        try {
            ctx.contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
                stat = pfd.statSize
                // channel tidak ditutup di sini: menutupnya menutup fd, lalu `use` menutupnya lagi
                chan = try {
                    java.io.FileInputStream(pfd.fileDescriptor).channel.size()
                } catch (_: Exception) {
                    -1L
                }
            }
        } catch (_: Exception) {
        }
        var query = -1L
        try {
            ctx.contentResolver.query(uri, arrayOf(android.provider.DocumentsContract.Document.COLUMN_SIZE), null, null, null)?.use { c ->
                if (c.moveToFirst() && !c.isNull(0)) query = c.getLong(0)
            }
        } catch (_: Exception) {
        }
        return listOf("stat" to stat, "channel" to chan, "query" to query)
    }

    /** Byte yang benar-benar terbaca dari isi [uri] sampai EOF (-1 kalau tidak bisa dibaca): bukti terakhir kalau semua metadata berbeda. */
    private fun countBytes(ctx: Context, uri: Uri): Long = try {
        ctx.contentResolver.openInputStream(uri)?.use { ins ->
            val b = ByteArray(256 * 1024)
            var n = 0L
            while (true) {
                val r = ins.read(b)
                if (r < 0) break
                n += r
            }
            n
        } ?: -1L
    } catch (_: Exception) {
        -1L
    }

    /**
     * v0.36.457: null kalau ukuran [dst] cocok dengan [expected] menurut salah satu bacaan ([readSizes]), diulang beberapa kali
     * berjeda pendek karena metadata penyedia SAF bisa terlambat. Masih tidak cocok = isinya dihitung langsung ([countBytes]) sebagai
     * bacaan "isi". Tetap cocok-persis, tidak melonggarkan pagar: kalau semua bacaan, termasuk isi, tetap beda, hasilnya gagal.
     * Semua bacaan masuk [RemuxLog]. Dipakai juga oleh pemanggil di luar modul (pemeriksa hasil jalur folder).
     */
    fun sizeProblem(ctx: Context, dst: Uri, expected: Long): String? {
        var readings = readSizes(ctx, dst)
        var problem = RemuxCheck.outputProblem(readings, expected)
        var tries = 1
        while (problem != null && tries < SIZE_TRIES) {
            try {
                Thread.sleep(SIZE_WAIT_MS)
            } catch (_: InterruptedException) {
                break
            }
            readings = readSizes(ctx, dst)
            problem = RemuxCheck.outputProblem(readings, expected)
            tries++
        }
        if (problem != null) {
            readings = readings + ("isi" to countBytes(ctx, dst))
            problem = RemuxCheck.outputProblem(readings, expected)
        }
        RemuxLog.add(
            ctx,
            "ukuran tujuan: ${readings.joinToString(", ") { "${it.first}=${it.second}" }}; diharapkan=$expected; bacaan=$tries -> ${problem ?: "cocok"}",
        )
        return problem
    }

    /** Ukuran terbesar yang dilaporkan salah satu sumber ([readSizes]); -1 kalau tidak ada yang menjawab. Tidak pernah melempar. */
    fun bestSize(ctx: Context, uri: Uri): Long = readSizes(ctx, uri).maxOf { it.second }

    /**
     * v0.36.109: kerangka MP4 hasil ([MediaMuxer] maupun [TsMp4]) harus utuh ([RemuxCheck.mp4Problem]). Penyedia yang tidak
     * melaporkan ukuran atau tidak bisa dibaca acak dilewati, seperti [checkOutput].
     */
    private fun checkStructure(ctx: Context, dst: Uri) {
        structureProblem(ctx, dst)?.let { throw Fail(it) }
    }

    /**
     * v0.36.111: alasan [dst] bukan MP4 utuh, atau null kalau utuh atau tidak bisa diperiksa. Dipakai juga oleh [FolderSink] sebagai
     * gerbang terakhir sebelum `.ts`/`.dash` sumber dihapus (dulu cukup "> 0 byte"). Tidak pernah melempar.
     */
    fun structureProblem(ctx: Context, dst: Uri): String? = structureState(ctx, dst).first

    /**
     * v0.36.562 (M12): seperti [structureProblem], tapi "tidak bisa diperiksa" juga alasan penolakan. Dipakai gerbang
     * penghapusan sumber di jalur folder: dulu null dari penyedia yang tidak bisa diperiksa
     * diperlakukan terbukti utuh, jadi sumber bisa terhapus atas MP4 yang belum terbukti apa-apa.
     */
    fun structureGateProblem(ctx: Context, dst: Uri): String? {
        val (problem, verified) = structureState(ctx, dst)
        return problem ?: if (verified) null else "MP4 hasil tidak bisa diperiksa, sumber dibiarkan"
    }

    /** Alasan kerangka ditolak (null = tidak ada) + apakah pemeriksaannya benar-benar jalan. Tidak pernah melempar. */
    private fun structureState(ctx: Context, dst: Uri): Pair<String?, Boolean> {
        var verified = false
        val problem = try {
            var viaFd: String? = null
            var decided = false
            ctx.contentResolver.openFileDescriptor(dst, "r")?.use { pfd ->
                val ch = java.io.FileInputStream(pfd.fileDescriptor).channel
                // v0.36.457: statSize saja bisa basi (0); panjang diambil dari yang terbesar di antara tiga bacaan
                val len = maxOf(pfd.statSize, try { ch.size() } catch (_: Exception) { -1L }, readSizes(ctx, dst).last().second)
                // ukuran tidak dilaporkan (< 0) sama seperti 0: jatuh ke hitung isi di bawah, bukan langsung ditolak gerbang
                if (len > 0L) {
                    decided = true
                    verified = true
                    viaFd = RemuxCheck.mp4Problem(len) { pos, n ->
                        val b = ByteBuffer.allocate(n)
                        var at = pos
                        while (b.hasRemaining()) {
                            val r = ch.read(b, at)
                            if (r <= 0) return@mp4Problem null
                            at += r
                        }
                        b.array()
                    }
                }
            }
            if (decided) {
                viaFd
            } else {
                // semua metadata bilang 0 (atau fd tidak ada): hitung isinya langsung, dan baca kotaknya lewat aliran biasa
                val n = countBytes(ctx, dst)
                if (n < 0L) null else {
                    verified = true
                    RemuxCheck.mp4Problem(n, streamReader(ctx, dst))
                }
            }
        } catch (_: Exception) {
            verified = false
            null
        }
        if (problem != null) RemuxLog.add(ctx, "kerangka MP4 ditolak: $problem")
        return problem to verified
    }

    /** Pembaca acak lewat aliran biasa (buka, lompati ke [pos], baca [n] byte): cadangan kalau fd tidak jujur soal ukuran. */
    private fun streamReader(ctx: Context, uri: Uri): (Long, Int) -> ByteArray? = { pos, n ->
        try {
            ctx.contentResolver.openInputStream(uri)?.use { ins ->
                var left = pos
                var ok = true
                while (left > 0L && ok) {
                    val k = ins.skip(left)
                    if (k > 0L) {
                        left -= k
                    } else if (ins.read() < 0) {
                        ok = false
                    } else {
                        left -= 1L
                    }
                }
                if (!ok) {
                    null
                } else {
                    val b = ByteArray(n)
                    var o = 0
                    while (o < n && ok) {
                        val r = ins.read(b, o, n - o)
                        if (r < 0) ok = false else o += r
                    }
                    if (ok) b else null
                }
            }
        } catch (_: Exception) {
            null
        }
    }

    /** v0.36.457: byte yang benar-benar terbaca dari isi [uri] (-1 kalau tidak terbaca); untuk pemanggil di luar modul. */
    fun readableBytes(ctx: Context, uri: Uri): Long = countBytes(ctx, uri)

    /** Jalur cadangan: [MediaExtractor] ke [MediaMuxer]. Tulis langsung ke [dst] (Android 8+) atau lewat file sementara. */
    private fun remuxViaExtractor(
        ctx: Context,
        src: Uri,
        dst: Uri,
        srcSize: Long,
        progress: (Int) -> Unit,
        cancelled: () -> Boolean,
        private: Boolean,
    ) {
        val cr = ctx.contentResolver
        val spfd = try {
            cr.openFileDescriptor(src, "r")
        } catch (e: Exception) {
            null
        } ?: throw Fail("file sumber tidak bisa dibuka")
        spfd.use {
            val ex = MediaExtractor()
            var sink: Sink? = null
            try {
                try {
                    ex.setDataSource(spfd.fileDescriptor)
                } catch (e: Exception) {
                    throw Fail("isi file tidak terbaca sebagai video TS: ${e.message.orEmpty()}".trim())
                }

                // pilih trek yang bisa masuk MP4; trek lain (teks, data) dilewati, tapi video/suara yang tidak didukung = gagal
                val picks = ArrayList<Int>()
                val formats = ArrayList<MediaFormat>()
                val badAudio = ArrayList<String>()
                val badVideo = ArrayList<String>()
                var hasVideo = false
                for (i in 0 until ex.trackCount) {
                    val f = ex.getTrackFormat(i)
                    val mime = f.getString(MediaFormat.KEY_MIME)?.lowercase(Locale.ROOT) ?: continue
                    when {
                        mime.startsWith("video/") ->
                            if (mime in VIDEO_OK) {
                                picks.add(i)
                                formats.add(f)
                                hasVideo = true
                            } else {
                                badVideo.add(mime)
                            }
                        mime.startsWith("audio/") ->
                            if (mime in AUDIO_OK) {
                                picks.add(i)
                                formats.add(f)
                            } else {
                                badAudio.add(mime)
                            }
                    }
                }
                RemuxLog.add(
                    ctx,
                    "trek terbaca (MediaExtractor): ${(0 until ex.trackCount).joinToString { ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME).orEmpty() }}; " +
                        "ditolak video=$badVideo suara=$badAudio",
                )
                if (!hasVideo) {
                    throw Fail(
                        if (badVideo.isNotEmpty()) "codec video ${badVideo.joinToString()} tidak didukung MP4 bawaan Android"
                        else "tidak ada trek video di file ini",
                    )
                }
                if (badAudio.isNotEmpty()) {
                    // jangan diam-diam membuang suara: file asli tetap ada, user bisa memutarnya sebagai .ts
                    throw Fail("codec suara ${badAudio.joinToString()} tidak didukung MP4 bawaan Android")
                }

                val base = firstTime(spfd, picks)
                var bufSize = DEFAULT_BUF
                for (f in formats) {
                    if (f.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
                        bufSize = maxOf(bufSize, minOf(f.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE), MAX_BUF))
                    }
                }

                // langsung ke dokumen tujuan kalau bisa (Android 8+), kalau tidak lewat file sementara di cache lalu disalin
                val made: Sink = try {
                    prepare(ctx, dst, formats, direct = true, private = private)
                } catch (e: Exception) {
                    try {
                        prepare(ctx, dst, formats, direct = false, private = private)
                    } catch (e2: Exception) {
                        throw Fail("pembuat MP4 gagal dimulai: ${e2.message.orEmpty()}".trim())
                    }
                }
                sink = made
                val muxer = made.muxer
                val toDst = HashMap<Int, Int>()
                for ((n, i) in picks.withIndex()) {
                    toDst[i] = made.map[n]
                    ex.selectTrack(i)
                }

                var buf = ByteBuffer.allocate(bufSize)
                val info = MediaCodec.BufferInfo()
                var consumed = 0L
                var written = 0L
                var videoWritten = 0L // v0.36.562 (M12): sampel video yang benar-benar tertulis, bukan cuma treknya ada
                val videoPicks = picks.filterIndexed { n, _ ->
                    formats[n].getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true
                }.toHashSet()
                var lastPct = -1
                var lastAt = 0L
                val denom = if (srcSize > 0L) srcSize * PAYLOAD_RATIO else 0.0
                while (true) {
                    if (cancelled()) throw Cancelled()
                    val tr = ex.sampleTrackIndex
                    if (tr < 0) break
                    val t = ex.sampleTime
                    buf.clear()
                    var n = ex.readSampleData(buf, 0)
                    while (n < 0 && buf.capacity() < MAX_BUF && ex.sampleTrackIndex >= 0) {
                        // sampel lebih besar dari buffer: lebarkan dan baca lagi (membaca tidak memajukan posisi)
                        buf = ByteBuffer.allocate(minOf(buf.capacity() * 2, MAX_BUF))
                        n = ex.readSampleData(buf, 0)
                    }
                    if (n < 0) {
                        if (ex.sampleTrackIndex < 0) break // memang habis
                        // v0.36.105: dulu berhenti diam-diam dan sisa film terbuang, tapi dianggap sukses (dan .ts dihapus)
                        throw Fail("ada sampel yang terlalu besar untuk dibaca (lebih dari ${MAX_BUF / (1024 * 1024)} MB)")
                    }
                    val dstTrack = toDst[tr]
                    if (dstTrack != null) {
                        info.set(0, n, (t - base).coerceAtLeast(0L), if (ex.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0)
                        muxer.writeSampleData(dstTrack, buf, info)
                        written++
                        if (tr in videoPicks) videoWritten++
                    }
                    consumed += n
                    ex.advance()
                    val now = System.currentTimeMillis()
                    if (now - lastAt > 250 && denom > 0.0) {
                        lastAt = now
                        val pct = (consumed * 100 / denom).toInt().coerceIn(0, 99)
                        if (pct != lastPct) {
                            lastPct = pct
                            progress(pct)
                        }
                    }
                }
                // v0.36.562 (M12): sampel video wajib, bukan cuma sampel apa pun (lihat RemuxCheck.videoProblem)
                RemuxCheck.videoProblem(videoWritten, written)?.let { throw Fail(it) }
                muxer.stop()
                muxer.release()
                sink = null // sudah ditutup baik-baik
                finish(ctx, dst, made, progress, cancelled)
                checkStructure(ctx, dst) // v0.36.109: pemanggil menghapus sumber begitu MP4 ini dianggap jadi
            } catch (e: Fail) {
                throw e
            } catch (e: Cancelled) {
                throw e
            } catch (e: Exception) {
                throw Fail("${e.javaClass.simpleName}: ${e.message.orEmpty()}".trim())
            } finally {
                try {
                    ex.release()
                } catch (_: Exception) {
                }
                sink?.let { discard(it) }
            }
        }
    }

    /**
     * v0.36.25: gabungkan beberapa MP4 yang tertulis berurutan di satu file [src] ([parts] = [offset, panjang] tiap MP4; mis. video
     * lalu suara hasil DASH Facebook) jadi satu MP4 di [dst] (dokumen kosong yang sudah dibuat pemanggil). Isi dipindah tanpa disandi
     * ulang, jadi codec yang diterima sama dengan jalur cadangan ([VIDEO_OK], [AUDIO_OK]); sampel dari semua trek diselang-seling
     * menurut waktunya. [srcSize] hanya untuk persen. Gagal = [Fail] atau [Cancelled]; pemanggil menghapus [dst] yang setengah jadi.
     */
    fun muxDash(
        ctx: Context,
        src: Uri,
        parts: List<LongArray>,
        dst: Uri,
        srcSize: Long,
        progress: (Int) -> Unit,
        cancelled: () -> Boolean,
        private: Boolean = false,
    ) {
        val spfd = try {
            ctx.contentResolver.openFileDescriptor(src, "r")
        } catch (e: Exception) {
            null
        } ?: throw Fail("file sumber tidak bisa dibuka")
        spfd.use {
            val exs = ArrayList<MediaExtractor>()
            var sink: Sink? = null
            try {
                val srcOf = ArrayList<Int>() // extractor milik tiap trek terpilih
                val trackOf = ArrayList<Int>() // nomor trek di extractor itu
                val formats = ArrayList<MediaFormat>()
                var hasVideo = false
                for (p in parts) {
                    val ex = MediaExtractor()
                    exs.add(ex)
                    try {
                        ex.setDataSource(spfd.fileDescriptor, p[0], p[1])
                    } catch (e: Exception) {
                        throw Fail("isi file tidak terbaca sebagai MP4: ${e.message.orEmpty()}".trim())
                    }
                    for (i in 0 until ex.trackCount) {
                        val f = ex.getTrackFormat(i)
                        val mime = f.getString(MediaFormat.KEY_MIME)?.lowercase(Locale.ROOT) ?: continue
                        if (mime.startsWith("video/")) {
                            if (mime !in VIDEO_OK) throw Fail("codec video $mime tidak didukung MP4 bawaan Android")
                            hasVideo = true
                        } else if (mime.startsWith("audio/")) {
                            if (mime !in AUDIO_OK) throw Fail("codec suara $mime tidak didukung MP4 bawaan Android")
                        } else {
                            continue
                        }
                        srcOf.add(exs.size - 1)
                        trackOf.add(i)
                        formats.add(f)
                    }
                }
                if (!hasVideo) throw Fail("tidak ada trek video di file ini")

                var bufSize = DEFAULT_BUF
                for (f in formats) {
                    if (f.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
                        bufSize = maxOf(bufSize, minOf(f.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE), MAX_BUF))
                    }
                }

                val made: Sink = try {
                    prepare(ctx, dst, formats, direct = true, private = private)
                } catch (e: Exception) {
                    try {
                        prepare(ctx, dst, formats, direct = false, private = private)
                    } catch (e2: Exception) {
                        throw Fail("pembuat MP4 gagal dimulai: ${e2.message.orEmpty()}".trim())
                    }
                }
                sink = made
                val muxer = made.muxer
                val toDst = Array(exs.size) { HashMap<Int, Int>() }
                for (n in srcOf.indices) {
                    toDst[srcOf[n]][trackOf[n]] = made.map[n]
                    exs[srcOf[n]].selectTrack(trackOf[n])
                }

                var buf = ByteBuffer.allocate(bufSize)
                val info = MediaCodec.BufferInfo()
                var consumed = 0L
                var written = 0L
                var videoWritten = 0L // v0.36.562 (M12): sampel video yang benar-benar tertulis, bukan cuma treknya ada
                val videoTracks = HashSet<Pair<Int, Int>>()
                for (n in srcOf.indices) {
                    if (formats[n].getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true) {
                        videoTracks += srcOf[n] to trackOf[n]
                    }
                }
                var lastPct = -1
                var lastAt = 0L
                // v0.36.828: satu titik nol untuk semua trek, sinkron suara dan video tetap
                val base = exs.filter { it.sampleTrackIndex >= 0 }.minOfOrNull { it.sampleTime } ?: 0L
                while (true) {
                    if (cancelled()) throw Cancelled()
                    // sampel berikutnya = yang waktunya paling awal di antara semua extractor yang belum habis
                    var pick = -1
                    var pickT = Long.MAX_VALUE
                    for (k in exs.indices) {
                        if (exs[k].sampleTrackIndex < 0) continue
                        val t = exs[k].sampleTime
                        if (pick < 0 || t < pickT) {
                            pick = k
                            pickT = t
                        }
                    }
                    if (pick < 0) break
                    val ex = exs[pick]
                    val tr = ex.sampleTrackIndex
                    buf.clear()
                    var n = ex.readSampleData(buf, 0)
                    while (n < 0 && buf.capacity() < MAX_BUF && ex.sampleTrackIndex >= 0) {
                        // sampel lebih besar dari buffer: lebarkan dan baca lagi (membaca tidak memajukan posisi)
                        buf = ByteBuffer.allocate(minOf(buf.capacity() * 2, MAX_BUF))
                        n = ex.readSampleData(buf, 0)
                    }
                    if (n < 0) throw Fail("ada sampel yang terlalu besar untuk dibaca")
                    val dstTrack = toDst[pick][tr]
                    if (dstTrack != null) {
                        info.set(0, n, (pickT - base).coerceAtLeast(0L), if (ex.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0)
                        muxer.writeSampleData(dstTrack, buf, info)
                        written++
                        if ((pick to tr) in videoTracks) videoWritten++
                    }
                    consumed += n
                    ex.advance()
                    val now = System.currentTimeMillis()
                    if (now - lastAt > 250 && srcSize > 0L) {
                        lastAt = now
                        val pct = (consumed * 100 / srcSize).toInt().coerceIn(0, 99)
                        if (pct != lastPct) {
                            lastPct = pct
                            progress(pct)
                        }
                    }
                }
                // v0.36.562 (M12): sampel video wajib, bukan cuma sampel apa pun (lihat RemuxCheck.videoProblem)
                RemuxCheck.videoProblem(videoWritten, written)?.let { throw Fail(it) }
                muxer.stop()
                muxer.release()
                sink = null // sudah ditutup baik-baik
                finish(ctx, dst, made, progress, cancelled)
                checkStructure(ctx, dst) // v0.36.109: pemanggil menghapus sumber begitu MP4 ini dianggap jadi
            } catch (e: Fail) {
                throw e
            } catch (e: Cancelled) {
                throw e
            } catch (o: OutOfMemoryError) {
                throw Fail("memori HP tidak cukup untuk konversi; tutup app lain lalu coba lagi")
            } catch (e: Exception) {
                throw Fail("${e.javaClass.simpleName}: ${e.message.orEmpty()}".trim())
            } finally {
                for (x in exs) {
                    try {
                        x.release()
                    } catch (_: Exception) {
                    }
                }
                sink?.let { discard(it) }
            }
        }
    }

    /** Waktu sampel paling awal (mikrodetik) di 400 sampel pertama semua [picks]: TS jarang mulai dari 0, MP4 harus mulai dari 0. */
    private fun firstTime(spfd: ParcelFileDescriptor, picks: List<Int>): Long {
        val ex = MediaExtractor()
        return try {
            ex.setDataSource(spfd.fileDescriptor)
            for (i in picks) ex.selectTrack(i)
            var min = Long.MAX_VALUE
            var n = 0
            while (n < PRESCAN_SAMPLES) {
                val t = ex.sampleTime
                if (t < 0L) break
                if (t < min) min = t
                if (!ex.advance()) break
                n++
            }
            if (min == Long.MAX_VALUE) 0L else min
        } catch (_: Exception) {
            0L
        } finally {
            try {
                ex.release()
            } catch (_: Exception) {
            }
        }
    }

    private fun prepare(ctx: Context, dst: Uri, formats: List<MediaFormat>, direct: Boolean, private: Boolean): Sink {
        var pfd: ParcelFileDescriptor? = null
        var tmp: File? = null
        var muxer: MediaMuxer? = null
        try {
            val m: MediaMuxer
            if (direct) {
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) throw IOException("tulis langsung butuh Android 8")
                val d = ctx.contentResolver.openFileDescriptor(dst, "rw") ?: throw IOException("tujuan tidak bisa dibuka")
                pfd = d
                // "rw" tidak memotong: sisa byte file lama bisa tertinggal di ekor MP4 baru
                try {
                    android.system.Os.ftruncate(d.fileDescriptor, 0L)
                } catch (_: Exception) {
                }
                m = MediaMuxer(d.fileDescriptor, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            } else {
                val f = File(ctx.cacheDir, "${if (private) "remux-penyamaran-" else "remux-"}${System.nanoTime()}.mp4")
                tmp = f
                if (private) tmpPrivatAktif.add(f.name) // v0.36.681 r2: daftarkan sebelum muxer membuat berkasnya
                m = MediaMuxer(f.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            }
            muxer = m
            val map = IntArray(formats.size) { m.addTrack(formats[it]) }
            m.start()
            return Sink(m, pfd, tmp, map)
        } catch (t: Throwable) {
            try {
                muxer?.release()
            } catch (_: Exception) {
            }
            try {
                pfd?.close()
            } catch (_: Exception) {
            }
            tmp?.let { it.delete(); tmpPrivatAktif.remove(it.name) }
            if (t is Exception) throw t
            throw IOException(t.message)
        }
    }

    /** Muxer sudah di-stop dan di-release: tutup fd, atau salin file sementara ke [dst] lalu hapus. */
    private fun finish(ctx: Context, dst: Uri, s: Sink, progress: (Int) -> Unit, cancelled: () -> Boolean) {
        try {
            s.pfd?.close()
            val tmp = s.tmp ?: run {
                progress(100)
                return
            }
            val out = ctx.contentResolver.openOutputStream(dst, "wt") ?: throw Fail("tujuan tidak bisa ditulis")
            val planned = tmp.length()
            var copied = 0L
            out.use { o ->
                tmp.inputStream().use { i ->
                    val b = ByteArray(256 * 1024)
                    while (true) {
                        if (cancelled()) throw Cancelled()
                        val n = i.read(b)
                        if (n < 0) break
                        o.write(b, 0, n)
                        copied += n
                    }
                }
            }
            // v0.36.109: salinan dari berkas sementara harus utuh dan tiba di tujuan sepanjang itu
            RemuxCheck.copyProblem(copied, planned)?.let { throw Fail(it) }
            checkOutput(ctx, dst, planned)
            progress(100)
        } finally {
            s.tmp?.let { it.delete(); tmpPrivatAktif.remove(it.name) }
        }
    }

    /** Buang muxer yang gagal di tengah jalan beserta berkas sementaranya. */
    private fun discard(s: Sink) {
        try {
            s.muxer.release()
        } catch (_: Exception) {
        }
        try {
            s.pfd?.close()
        } catch (_: Exception) {
        }
        s.tmp?.let { it.delete(); tmpPrivatAktif.remove(it.name) }
    }
}

/**
 * v0.36.457: catatan tahap-tahap pengubahan ke MP4 (jalur mana, trek/codec yang terbaca, semua bacaan ukuran hasil, sebab gagal),
 * ditulis ke berkas di `filesDir` (tahan app dimatikan sistem) supaya bisa dikirim lewat dialog gagal. Berkasnya dipangkas
 * sendiri. Tidak pernah melempar dan tidak pernah menahan pengubahan.
 *
 * [fail] = kegagalan yang harus sampai ke user: dicatat, lalu diberikan ke [onFailure] kalau layar sudah mendengarkan, kalau
 * belum disimpan (maks 5) untuk diambil [takePending] begitu layarnya tampil. Jalur otomatis (unduhan folder) gagal diam-diam
 * di Service, jadi tanpa antrean ini user tidak pernah tahu.
 */
object RemuxLog {
    class Failure(val name: String, val reason: String)

    private const val FILE = "remux-log.txt"
    private const val MAX_CHARS = 96 * 1024
    private const val KEEP_CHARS = 48 * 1024
    private const val MAX_PENDING = 5
    private val lock = Any()
    private val pending = ArrayDeque<Failure>()

    /** Dipasang layar yang menampilkan dialog gagal; null = belum ada yang mendengarkan. */
    @Volatile
    var onFailure: ((Failure) -> Unit)? = null

    fun add(ctx: Context, msg: String) {
        android.util.Log.i("RemuxLog", msg)
        synchronized(lock) {
            try {
                val f = File(ctx.filesDir, FILE)
                if (f.length() > MAX_CHARS) {
                    val t = f.readText()
                    val tail = t.takeLast(KEEP_CHARS)
                    f.writeText(tail.substringAfter('\n', tail))
                }
                val stamp = java.text.SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.US).format(java.util.Date())
                f.appendText("$stamp $msg\n")
            } catch (_: Exception) {
            }
        }
    }

    /** Seluruh catatan, paling lama di atas; kosong kalau belum ada. */
    fun read(ctx: Context): String = synchronized(lock) {
        try {
            File(ctx.filesDir, FILE).takeIf { it.isFile }?.readText().orEmpty()
        } catch (_: Exception) {
            ""
        }
    }

    /** Catat kegagalan [name] dan teruskan ke user lewat [onFailure] atau antrean [takePending]. */
    fun fail(ctx: Context, name: String, reason: String) {
        add(ctx, "GAGAL untuk user: $name: $reason")
        val f = Failure(name, reason)
        val cb = onFailure
        if (cb != null) {
            cb(f)
            return
        }
        synchronized(lock) {
            pending.addLast(f)
            while (pending.size > MAX_PENDING) pending.removeFirst()
        }
    }

    /** Kegagalan tertua yang belum ditampilkan, atau null. */
    fun takePending(): Failure? = synchronized(lock) { pending.removeFirstOrNull() }
}
