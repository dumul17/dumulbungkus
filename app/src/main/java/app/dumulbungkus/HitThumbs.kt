package app.dumulbungkus

import android.graphics.Bitmap
import android.media.MediaDataSource
import android.media.MediaMetadataRetriever
import android.util.LruCache
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.io.InputStream
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * v0.36.26: gambar mini dan durasi untuk daftar Temuan di browser mini ([BrowserActivity]).
 *
 * Satu frame diambil lewat [MediaMetadataRetriever] dari alamat temuan, lengkap dengan header (Referer, Cookie, User-Agent) yang
 * sama dengan pengukuran ukuran. Sumbernya [RangeSource]: [MediaDataSource] yang membaca potongan file lewat OkHttp (permintaan
 * `Range`), bukan alamat langsung ke MediaMetadataRetriever, karena dua hal: batas waktu dan batas data benar-benar bisa
 * dipaksakan, dan header pasti ikut. Hasilnya (termasuk "gagal") disimpan per temuan, jadi tidak diambil dua kali.
 * Dipanggil hanya saat dialog Temuan dibuka, di utas latar (pool pengukuran), bukan setiap request yang kena pengintai.
 *
 * Yang bisa: file langsung (mp4/webm/dll.) dan trek video Facebook (fMP4). HLS, DASH, dan audio tidak dicoba (ikon biasa).
 */
object HitThumbs {
    /** [bitmap] null = tidak ada gambar (gagal atau memang tidak ada); [durationMs] 0 = tidak diketahui. */
    class Thumb(val bitmap: Bitmap?, val durationMs: Long)

    private const val MAX_PX = 160
    private const val TOTAL_MS = 10_000L // batas waktu seluruh pengambilan satu gambar
    private const val BUDGET = 12L * 1024 * 1024 // paling banyak data yang dibaca untuk satu gambar
    private const val CHUNK = 128 * 1024

    private val cache = object : LruCache<String, Thumb>(3 * 1024) { // satuan KB; yang gagal dihitung 1 KB
        override fun sizeOf(key: String, value: Thumb): Int = ((value.bitmap?.byteCount ?: 0) / 1024).coerceAtLeast(1)
    }
    private val inflight = HashSet<String>()

    /** Hasil yang sudah ada untuk temuan [key], atau null kalau belum pernah diambil. */
    fun peek(key: String): Thumb? = cache.get(key)

    /** Ambil (memblokir; jangan di utas utama). Sudah ada hasilnya atau sedang diambil utas lain = langsung kembali. */
    fun load(client: OkHttpClient, key: String, url: String, headers: Map<String, String>) {
        synchronized(inflight) {
            if (cache.get(key) != null || !inflight.add(key)) return
        }
        var out = Thumb(null, 0L)
        try {
            out = grab(client, url, headers)
        } catch (_: Exception) {
            // gagal: dicatat sebagai "tanpa gambar" supaya tidak dicoba lagi
        } catch (_: OutOfMemoryError) {
            // RAM sempit: sama
        } finally {
            cache.put(key, out)
            synchronized(inflight) { inflight.remove(key) }
        }
    }

    /** "0:32", "12:05", atau "1:02:03". */
    fun durText(ms: Long): String {
        val s = (ms + 500L) / 1000L
        val h = s / 3600L
        val m = s % 3600L / 60L
        val sec = s % 60L
        return if (h > 0) String.format(Locale.ROOT, "%d:%02d:%02d", h, m, sec)
        else String.format(Locale.ROOT, "%d:%02d", m, sec)
    }

    private fun grab(client: OkHttpClient, url: String, headers: Map<String, String>): Thumb {
        val src = RangeSource(client, url, headers)
        val mmr = MediaMetadataRetriever()
        var ms = 0L
        return try {
            mmr.setDataSource(src)
            ms = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            // frame sekitar 10% durasi, paling jauh detik ke-2 (menghindari frame hitam di awal tanpa membaca terlalu jauh)
            val atUs = if (ms > 0L) minOf(ms * 100L, 2_000_000L) else 0L
            val f = mmr.getFrameAtTime(atUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC) ?: mmr.getFrameAtTime()
            Thumb(f?.let { shrink(it) }, ms.coerceAtLeast(0L))
        } catch (_: Exception) {
            Thumb(null, ms.coerceAtLeast(0L)) // durasi sempat terbaca walau frame gagal
        } finally {
            runCatching { mmr.release() }
            runCatching { src.close() }
        }
    }

    private fun shrink(b: Bitmap): Bitmap {
        val m = maxOf(b.width, b.height)
        if (m <= MAX_PX) return b
        val k = MAX_PX.toFloat() / m
        val out = Bitmap.createScaledBitmap(b, (b.width * k).toInt().coerceAtLeast(1), (b.height * k).toInt().coerceAtLeast(1), true)
        if (out !== b) b.recycle()
        return out
    }

    /**
     * Sumber data untuk MediaMetadataRetriever yang membaca lewat permintaan `Range` (potongan [CHUNK] byte, satu potongan
     * disimpan). Server yang tidak mendukung Range, balasan halaman web, melewati [TOTAL_MS], atau membaca lebih dari [BUDGET]
     * byte = IOException, dan pengambilan gambar dianggap gagal. File mp4 yang atom `moov`-nya di akhir bisa kena batas itu.
     */
    private class RangeSource(
        private val client: OkHttpClient,
        private val url: String,
        private val headers: Map<String, String>,
    ) : MediaDataSource() {
        private val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(TOTAL_MS)
        private var total = -1L
        private var bufStart = 0L
        private var buf = ByteArray(0)
        private var spent = 0L
        private var noRange = false // server membalas 200 (tanpa Range): hanya awal file yang bisa dibaca

        @Volatile
        private var closed = false

        @Volatile
        private var call: okhttp3.Call? = null

        @Synchronized
        override fun getSize(): Long {
            if (total < 0L) fill(0L)
            return total
        }

        @Synchronized
        override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
            if (position < 0L) return -1
            val end = getSize()
            var pos = position
            var done = 0
            while (done < size && pos < end) {
                if (pos < bufStart || pos >= bufStart + buf.size) fill(pos)
                val from = (pos - bufStart).toInt()
                val n = minOf(size - done, buf.size - from)
                if (n <= 0) break
                System.arraycopy(buf, from, buffer, offset + done, n)
                pos += n
                done += n
            }
            return if (done == 0 && size > 0) -1 else done
        }

        override fun close() {
            closed = true
            call?.cancel()
        }

        private fun fill(pos: Long) {
            if (closed) throw IOException("ditutup")
            val left = TimeUnit.NANOSECONDS.toMillis(deadline - System.nanoTime())
            if (left <= 0L) throw IOException("waktu habis")
            if (spent >= BUDGET) throw IOException("melebihi batas data")
            if (noRange && pos != 0L) throw IOException("server tanpa Range")
            val last = if (total > 0L) minOf(pos + CHUNK - 1, total - 1) else pos + CHUNK - 1
            val req = Request.Builder().url(url)
                .apply { for ((n, v) in headers) header(n, v) }
                .header("Accept-Encoding", "identity")
                .header("Range", "bytes=$pos-$last")
                .build()
            val c = client.newBuilder().callTimeout(left, TimeUnit.MILLISECONDS).build().newCall(req)
            call = c
            c.execute().use { r ->
                if (r.header("Content-Type").orEmpty().lowercase(Locale.ROOT).startsWith("text/html")) throw IOException("bukan media")
                val body = r.body ?: throw IOException("balasan kosong")
                when (r.code) {
                    206 -> total = r.header("Content-Range")?.substringAfterLast('/')?.trim()?.toLongOrNull() ?: -1L
                    200 -> {
                        if (pos != 0L) throw IOException("server tanpa Range")
                        noRange = true
                        total = body.contentLength()
                    }
                    else -> throw IOException("HTTP ${r.code}")
                }
                if (total <= 0L) throw IOException("ukuran tidak diketahui")
                val data = readUpTo(body.byteStream(), CHUNK)
                if (data.isEmpty()) throw IOException("data kosong")
                buf = data
                bufStart = pos
                spent += data.size
            }
        }

        private fun readUpTo(s: InputStream, max: Int): ByteArray {
            val out = ByteArray(max)
            var n = 0
            while (n < max) {
                val r = s.read(out, n, max - n)
                if (r < 0) break
                n += r
            }
            return if (n == max) out else out.copyOf(n)
        }
    }
}
