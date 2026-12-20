package app.dumulbungkus.media

import android.content.Context
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import java.io.File
import java.nio.ByteBuffer
import java.util.Locale

/**
 * v0.36.132: ambil trek suara dari sebuah video (`.mp4`, `.ts`, ...) jadi file `.m4a`, tanpa disandi ulang
 * (MediaExtractor + MediaMuxer bawaan Android). File sumber tidak disentuh.
 *
 * Hanya AAC yang diterima: itu satu-satunya codec suara yang pasti bisa dimasukkan MediaMuxer ke kontainer MP4 di semua
 * versi Android yang didukung app. Codec lain (AC-3, MP3, Opus) ditolak dengan alasannya, bukan diam-diam dilewati.
 *
 * Hasil ditulis dulu ke file sementara di cache, baru disalin ke [dst]: MediaMuxer butuh file yang bisa di-seek, dan dokumen
 * SAF tidak selalu bisa (sebelum Android 8 tidak ada jalur langsungnya sama sekali). Suara kecil, jadi salinannya murah.
 */
object AudioExtract {
    /** Gagal dengan alasan yang boleh dibaca user. */
    class Fail(message: String) : Exception(message)

    /** Dibatalkan user lewat `cancelled`. */
    class Cancelled : Exception("dibatalkan")

    private const val MIN_BUF = 256 * 1024
    private const val MAX_BUF = 4 * 1024 * 1024

    /** Ekstensi file video yang kami coba (yang lain tidak ditawarkan di menu Berkas). */
    val SOURCE_EXTS = setOf("mp4", "m4v", "mov", "ts", "3gp")

    /**
     * v0.36.165 (audit #9): tujuan dinilai terpotong kalau ukuran yang dilaporkan penyedia ([dstLen], dari statSize) lebih kecil dari
     * [copied] byte yang ditulis. Dulu 0 ikut dilewati bersama -1, jadi penyedia yang memotong sampai 0 byte lolos sebagai sukses.
     * Null (tidak terbaca) dan negatif (-1 = tidak dilaporkan) tetap dilewati: tidak ada pembanding.
     */
    internal fun destinationTruncated(dstLen: Long?, copied: Long): Boolean = dstLen != null && dstLen >= 0L && dstLen < copied // v0.36.386: internal lagi (test sudah di :media)

    fun canExtract(name: String): Boolean = name.substringAfterLast('.', "").lowercase(Locale.ROOT) in SOURCE_EXTS

    /**
     * v0.36.153 (audit #7): salin [input] ke [output] per potongan [chunk] byte. [cancelled] diperiksa sebelum tiap potongan
     * ([Cancelled] kalau ya, pemanggil menghapus tujuan setengah jadi), dan jumlah byte yang tertulis harus sama dengan [expected]
     * (selain itu [Fail]): dulu salinan jalan terus sampai selesai walau user sudah batal, dan hasil yang pendek dilaporkan sukses.
     * Mengembalikan jumlah byte yang tertulis.
     */
    internal fun copyChecked( // v0.36.386: internal lagi (test sudah di :media)
        input: java.io.InputStream,
        output: java.io.OutputStream,
        expected: Long,
        cancelled: () -> Boolean,
        chunk: Int = 256 * 1024,
    ): Long {
        val b = ByteArray(chunk)
        var total = 0L
        while (true) {
            if (cancelled()) throw Cancelled()
            val r = input.read(b)
            if (r < 0) break
            output.write(b, 0, r)
            total += r
        }
        output.flush()
        if (total != expected) throw Fail("salinan tidak lengkap ($total dari $expected byte)")
        return total
    }

    /**
     * Tulis trek suara AAC pertama dari [src] ke [dst] (dokumen kosong yang sudah dibuat pemanggil). [progress] 0..100.
     * Gagal = [Fail] atau [Cancelled]; pemanggil menghapus [dst] yang setengah jadi.
     */
    fun extract(ctx: Context, src: Uri, dst: Uri, progress: (Int) -> Unit, cancelled: () -> Boolean) {
        val cr = ctx.contentResolver
        val spfd = try {
            cr.openFileDescriptor(src, "r")
        } catch (e: Exception) {
            null
        } ?: throw Fail("file sumber tidak bisa dibuka")
        val tmp = File(ctx.cacheDir, "audio-${System.nanoTime()}.m4a")
        spfd.use {
            val ex = MediaExtractor()
            var muxer: MediaMuxer? = null
            var started = false
            try {
                try {
                    ex.setDataSource(spfd.fileDescriptor)
                } catch (e: Exception) {
                    throw Fail("isi file tidak terbaca: ${e.message.orEmpty()}".trim())
                }

                var track = -1
                var format: MediaFormat? = null
                val others = ArrayList<String>()
                for (i in 0 until ex.trackCount) {
                    val f = ex.getTrackFormat(i)
                    val mime = f.getString(MediaFormat.KEY_MIME)?.lowercase(Locale.ROOT) ?: continue
                    if (!mime.startsWith("audio/")) continue
                    if (mime == "audio/mp4a-latm") {
                        if (track < 0) {
                            track = i
                            format = f
                        }
                    } else {
                        others.add(mime)
                    }
                }
                val fmt = format ?: throw Fail(
                    if (others.isNotEmpty()) "codec suara ${others.joinToString()} belum didukung (hanya AAC)"
                    else "tidak ada trek suara di file ini",
                )

                val durationUs = if (fmt.containsKey(MediaFormat.KEY_DURATION)) fmt.getLong(MediaFormat.KEY_DURATION) else 0L
                var bufSize = MIN_BUF
                if (fmt.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
                    bufSize = maxOf(bufSize, minOf(fmt.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE), MAX_BUF))
                }

                val m = try {
                    MediaMuxer(tmp.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
                } catch (e: Exception) {
                    throw Fail("pembuat M4A gagal dimulai: ${e.message.orEmpty()}".trim())
                }
                muxer = m
                val outTrack = m.addTrack(fmt)
                m.start()
                started = true
                ex.selectTrack(track)

                val buf = ByteBuffer.allocate(bufSize)
                val info = android.media.MediaCodec.BufferInfo()
                var base = -1L
                var written = 0L
                var lastPct = -1
                var lastAt = 0L
                while (true) {
                    if (cancelled()) throw Cancelled()
                    val t = ex.sampleTime
                    if (t < 0L) break // habis
                    buf.clear()
                    val n = ex.readSampleData(buf, 0)
                    // v0.36.389 (audit): sampleTime >= 0 berarti masih ada sampel; bacaan negatif di sini bukan EOF normal. Dulu di-break dan hasil
                    // terpotong tetap sukses selama written > 0.
                    if (n < 0) throw Fail("data suara terpotong di tengah sumber")
                    if (base < 0L) base = t
                    info.set(0, n, (t - base).coerceAtLeast(0L), android.media.MediaCodec.BUFFER_FLAG_KEY_FRAME)
                    m.writeSampleData(outTrack, buf, info)
                    written++
                    ex.advance()
                    val now = System.currentTimeMillis()
                    if (now - lastAt > 250L && durationUs > 0L) {
                        lastAt = now
                        val pct = ((t - base) * 100L / durationUs).toInt().coerceIn(0, 99)
                        if (pct != lastPct) {
                            lastPct = pct
                            progress(pct)
                        }
                    }
                }
                if (written == 0L) throw Fail("tidak ada data suara yang terbaca")
                m.stop()
                started = false
                m.release()
                muxer = null

                if (tmp.length() <= 0L) throw Fail("hasil kosong")
                // v0.36.153 (audit #7): salinan tmp -> tujuan bisa dibatalkan per potongan dan panjangnya diperiksa
                val expected = tmp.length()
                val out = cr.openOutputStream(dst, "wt") ?: throw Fail("tujuan tidak bisa ditulis")
                val copied = out.use { o ->
                    tmp.inputStream().use { copyChecked(it, o, expected, cancelled) }
                }
                // penyedia SAF yang memotong diam-diam: ukuran tujuan lebih kecil dari yang ditulis, termasuk 0 byte (v0.36.165);
                // hanya -1 / tidak terbaca = tidak dilaporkan, dilewati
                val dstLen = try {
                    cr.openFileDescriptor(dst, "r")?.use { it.statSize }
                } catch (_: Exception) {
                    null
                }
                // v0.36.457: satu bacaan statSize bisa basi (0 padahal sudah tertulis utuh); curiga = periksa ulang lewat beberapa bacaan
                // ([TsRemux.sizeProblem]) sebelum menyatakan salinan tidak lengkap
                if (destinationTruncated(dstLen, copied)) {
                    TsRemux.sizeProblem(ctx, dst, copied)?.let { throw Fail("salinan ke tujuan tidak lengkap: $it") }
                }
                if (cancelled()) throw Cancelled()
                progress(100)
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
                try {
                    if (started) muxer?.stop()
                } catch (_: Exception) {
                }
                try {
                    muxer?.release()
                } catch (_: Exception) {
                }
                tmp.delete()
            }
        }
    }
}
