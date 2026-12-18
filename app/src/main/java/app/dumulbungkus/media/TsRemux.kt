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
        progress: (Int) -> Unit,
        cancelled: () -> Boolean,
    ) {
        if (!viaOwnDemux(ctx, src, dst, srcSize, progress, cancelled)) {
            remuxViaExtractor(ctx, src, dst, srcSize, progress, cancelled)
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
    ): Boolean {
        val tmp = File(ctx.cacheDir, "remux-${System.nanoTime()}.bin")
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
            checkOutput(ctx, dst, expected)
            checkStructure(ctx, dst) // v0.36.111: jalur utama juga: kerangka MP4 utuh sebelum pemanggil menghapus .ts
            return true
        } catch (u: TsMp4.Unsupported) {
            return false
        } catch (f: Fail) {
            throw f
        } catch (c: Cancelled) {
            throw c
        } catch (e: Exception) {
            throw Fail("${e.javaClass.simpleName}: ${e.message.orEmpty()}".trim())
        } finally {
            tmp.delete()
        }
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
     * melaporkan ukuran (-1) dilewati.
     */
    private fun checkOutput(ctx: Context, dst: Uri, expected: Long) {
        val actual = try {
            ctx.contentResolver.openFileDescriptor(dst, "r")?.use { it.statSize } ?: -1L
        } catch (_: Exception) {
            -1L
        }
        RemuxCheck.outputProblem(actual, expected)?.let { throw Fail(it) }
    }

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
    fun structureProblem(ctx: Context, dst: Uri): String? = try {
        ctx.contentResolver.openFileDescriptor(dst, "r")?.use { pfd ->
            val len = pfd.statSize
            if (len < 0L) {
                null
            } else {
                val ch = java.io.FileInputStream(pfd.fileDescriptor).channel
                RemuxCheck.mp4Problem(len) { pos, n ->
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
    } catch (_: Exception) {
        null
    }

    /** Jalur cadangan: [MediaExtractor] ke [MediaMuxer]. Tulis langsung ke [dst] (Android 8+) atau lewat file sementara. */
    private fun remuxViaExtractor(
        ctx: Context,
        src: Uri,
        dst: Uri,
        srcSize: Long,
        progress: (Int) -> Unit,
        cancelled: () -> Boolean,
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
                    prepare(ctx, dst, formats, direct = true)
                } catch (e: Exception) {
                    try {
                        prepare(ctx, dst, formats, direct = false)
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
                if (written == 0L) throw Fail("tidak ada data video yang terbaca")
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
                    prepare(ctx, dst, formats, direct = true)
                } catch (e: Exception) {
                    try {
                        prepare(ctx, dst, formats, direct = false)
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
                var lastPct = -1
                var lastAt = 0L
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
                        info.set(0, n, pickT.coerceAtLeast(0L), if (ex.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0)
                        muxer.writeSampleData(dstTrack, buf, info)
                        written++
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
                if (written == 0L) throw Fail("tidak ada data video yang terbaca")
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

    private fun prepare(ctx: Context, dst: Uri, formats: List<MediaFormat>, direct: Boolean): Sink {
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
                val f = File(ctx.cacheDir, "remux-${System.nanoTime()}.mp4")
                tmp = f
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
            tmp?.delete()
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
            s.tmp?.delete()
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
        s.tmp?.delete()
    }
}
