package app.dumulbungkus.browser.sniff

import android.graphics.Bitmap
import android.media.MediaDataSource
import android.media.MediaMetadataRetriever
import android.util.Log
import android.util.LruCache
import app.dumulbungkus.core.BodyVerdict
import app.dumulbungkus.core.PrivateNet
import app.dumulbungkus.core.ProbeReading
import app.dumulbungkus.extract.WebGet
import app.dumulbungkus.media.HlsIo
import app.dumulbungkus.media.HlsParser
import app.dumulbungkus.media.HlsUnit
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.io.InputStream
import java.util.Locale
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * v0.36.26: gambar mini dan durasi untuk daftar Temuan di browser mini ([BrowserActivity]).
 *
 * Satu frame diambil lewat [MediaMetadataRetriever] dari alamat temuan, lengkap dengan header (Referer, Cookie, User-Agent) yang
 * sama dengan pengukuran ukuran. Sumbernya [RangeSource]: [MediaDataSource] yang membaca potongan file lewat OkHttp (permintaan
 * `Range`), bukan alamat langsung ke MediaMetadataRetriever, karena dua hal: batas waktu dan batas data benar-benar bisa
 * dipaksakan, dan header pasti ikut. Hasilnya (termasuk "gagal") disimpan per temuan, jadi tidak diambil dua kali.
 * Dipanggil hanya saat dialog Temuan dibuka, di utas latar (pool pengukuran), bukan setiap request yang kena pengintai.
 *
 * Yang bisa: file langsung (mp4/webm/dll.), trek video Facebook (fMP4), dan (v0.36.27) HLS ([grabHls]). DASH dan audio tidak
 * dicoba (ikon biasa).
 *
 * v0.36.27: batas data file langsung turun dari 12 MB ke 4 MB, frame diambil paling jauh di detik ke-1, byte yang terpakai
 * per gambar dicatat ([Thumb.bytes], Log.d "HitThumbs"), dan HLS dapat gambar dari segmen pertama kualitas terendah.
 */
object HitThumbs {
    /**
     * [bitmap] null = tidak ada gambar (gagal atau memang tidak ada); [durationMs] 0 = tidak diketahui;
     * [bytes] = jumlah byte yang dibaca untuk temuan ini (playlist, bagian inisialisasi, dan data video);
     * [why] = alasan singkat kalau tidak ada gambar (ditampilkan di daftar selama [SHOW_COST]).
     */
    class Thumb(val bitmap: Bitmap?, val durationMs: Long, val bytes: Long = 0L, val why: String = "")

    /** true = daftar Temuan menampilkan byte yang terpakai per gambar (untuk mengukur); false = disembunyikan. */
    const val SHOW_COST = true

    private const val TAG = "HitThumbs"
    private const val MAX_PX = 160
    private const val TOTAL_MS = 10_000L // batas waktu seluruh pengambilan satu gambar
    private const val BUDGET = 4L * 1024 * 1024 // paling banyak data yang dibaca untuk satu gambar (file langsung)
    private const val CHUNK = 128 * 1024
    private const val FRAME_US = 1_000_000L // frame sekitar 10% durasi, paling jauh detik ke-1
    private const val HLS_CAP = 2 * 1024 * 1024 // HLS: bagian inisialisasi + awal segmen pertama
    private const val INIT_CAP = 256 * 1024
    private const val PLAYLIST_MAX = 4L * 1024 * 1024 // video panjang: playlist ribuan baris
    private const val HLS_MS = 15_000L // HLS: 3-4 permintaan berurutan
    private const val WEB_EXTRA_MS = 30_000L // v0.36.54: tambahan waktu begitu jalan cadangan WebView dipakai (lebih lambat dari OkHttp)
    private const val WEB_CAP = 768L * 1024 // v0.36.54: lewat WebView (base64 di jembatan JS) cukup awal segmen ini untuk satu frame

    private class Spend {
        var bytes = 0L

        /** v0.36.54: tambahan batas waktu (nanodetik), diisi saat jalan cadangan WebView mulai dipakai. */
        var extraNs = 0L
    }

    private val cache = object : LruCache<String, Thumb>(3 * 1024) { // satuan KB; yang gagal dihitung 1 KB
        override fun sizeOf(key: String, value: Thumb): Int = ((value.bitmap?.byteCount ?: 0) / 1024).coerceAtLeast(1)
    }
    private val inflight = HashSet<String>()
    @Volatile private var incognitoGen = 0 // v0.36.658: wipe membatalkan hasil thumbnail penyamaran yang masih berjalan

    private fun cacheKey(key: String, incognito: Boolean): String = if (incognito) "penyamaran:$key" else key

    /** v0.36.658: buang thumbnail penyamaran dari memori; hasil yang tiba sesudah wipe tidak disimpan lagi. */
    fun clearIncognito() {
        incognitoGen++
        cache.snapshot().keys.filter { it.startsWith("penyamaran:") }.forEach { cache.remove(it) }
    }

    /**
     * v0.36.65: buang hasil yang gagal (tanpa gambar) supaya dicoba lagi; dipanggil tiap daftar temuan dibuka.
     * Hasil yang berhasil dibiarkan. Gagal sekali tidak lagi menempel sampai app di-force close.
     */
    fun forgetFailed() {
        val bad = cache.snapshot().filterValues { it.bitmap == null }.keys
        for (k in bad) cache.remove(k)
    }

    /** Hasil yang sudah ada untuk temuan [key], atau null kalau belum pernah diambil. */
    fun peek(key: String, incognito: Boolean = false): Thumb? = cache.get(cacheKey(key, incognito))

    /**
     * Ambil (memblokir; jangan di utas utama). Sudah ada hasilnya atau sedang diambil utas lain = langsung kembali.
     * [hls] = [url] adalah playlist .m3u8 (master atau media).
     */
    fun load(client: OkHttpClient, key: String, url: String, headers: Map<String, String>, hls: Boolean = false, incognito: Boolean = false) {
        val ck = cacheKey(key, incognito)
        val gen = incognitoGen
        synchronized(inflight) {
            if (cache.get(ck) != null || !inflight.add(ck)) return
        }
        val spend = Spend()
        val t0 = System.nanoTime()
        var out = Thumb(null, 0L)
        try {
            // v0.36.102: cadangan WebView ([WebGet]) tidak lewat klien OkHttp yang dijaga, jadi host lokal ditolak di sini juga
            if (url.toHttpUrlOrNull()?.host?.let { PrivateNet.isPrivateHost(it) } != false) throw IOException("host jaringan lokal")
            out = if (hls) grabHls(client, url, headers, spend, incognito) else grab(client, url, headers, spend)
        } catch (e: Exception) {
            // gagal: dicatat sebagai "tanpa gambar" supaya tidak dicoba lagi
            out = Thumb(null, 0L, 0L, (e.message ?: e.javaClass.simpleName).take(50))
        } catch (_: OutOfMemoryError) {
            out = Thumb(null, 0L, 0L, "RAM sempit")
        } finally {
            out = Thumb(out.bitmap, out.durationMs, spend.bytes, out.why)
            if (!incognito || gen == incognitoGen) cache.put(ck, out)
            synchronized(inflight) { inflight.remove(ck) }
        }
        val ms = (System.nanoTime() - t0) / 1_000_000L
        Log.d(
            TAG,
            "${if (hls) "hls" else "file"} ${url.toHttpUrlOrNull()?.host} bytes=${spend.bytes} ms=$ms " +
                "gambar=${out.bitmap != null} durasi=${out.durationMs} why=${out.why}",
        )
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

    private fun grab(client: OkHttpClient, url: String, headers: Map<String, String>, spend: Spend): Thumb =
        frameOf(RangeSource(client, url, headers, spend), 0L, readDuration = true, seek = true)

    /**
     * Satu frame dari [src]. [readDuration] = durasi dibaca dari berkasnya (file langsung); kalau false, [knownMs] dari playlist
     * dipakai apa adanya (potongan HLS yang terpotong tidak punya durasi yang benar). [seek] = frame diambil di sekitar 10%
     * durasi (paling jauh detik ke-1); false = frame pertama.
     */
    private fun frameOf(src: MediaDataSource, knownMs: Long, readDuration: Boolean, seek: Boolean): Thumb {
        val mmr = MediaMetadataRetriever()
        var ms = knownMs
        return try {
            mmr.setDataSource(src)
            if (readDuration) ms = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            val atUs = if (seek && ms > 0L) minOf(ms * 100L, FRAME_US) else 0L
            // seek=false (potongan HLS): awal TS sering bukan detik 0, jadi tanpa waktu = frame pertama apa pun
            val f = if (seek) {
                mmr.getFrameAtTime(atUs, MediaMetadataRetriever.OPTION_PREVIOUS_SYNC) ?: mmr.getFrameAtTime()
            } else {
                mmr.getFrameAtTime()
            }
            Thumb(f?.let { shrink(it) }, ms.coerceAtLeast(0L), 0L, if (f == null) "frame kosong (codec?)" else "")
        } catch (e: Exception) {
            // durasi sempat terbaca walau frame gagal
            Thumb(null, ms.coerceAtLeast(0L), 0L, "decode: ${e.message ?: e.javaClass.simpleName}".take(50))
        } finally {
            runCatching { mmr.release() }
            runCatching { src.close() }
        }
    }

    /**
     * v0.36.27: HLS. Playlist master: dipilih kualitas video dengan laju bit terendah (gambarnya tetap 160 px, datanya paling
     * sedikit). Dari playlist media diambil bagian inisialisasi (kalau ada EXT-X-MAP) dan awal segmen pertama (paling banyak
     * [HLS_CAP] byte), lalu satu frame dari situ. Durasi diambil dari jumlah EXTINF playlist (kosong untuk siaran langsung).
     * Segmen terenkripsi (AES-128), DRM, playlist subtitle, dan audio saja: tanpa gambar.
     */
    private fun grabHls(client: OkHttpClient, url: String, headers: Map<String, String>, spend: Spend, incognito: Boolean): Thumb {
        val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(HLS_MS)
        val start = url.substringBefore('#')
        var cur = start
        // v0.36.643: dasar relatif = alamat final redirect master. v0.36.646: header disaring
        // per tujuan dari pemilik asal (start) dan tidak ditimpa, jadi segmen yang kembali ke
        // situs asal sesudah varian CDN tetap membawa cookie.
        var (text, baseHost) = fetchText(client, cur, HlsIo.headersFor(headers, start, cur), deadline, spend, incognito)
        cur = baseHost
        if (!HlsParser.isPlaylist(text)) return Thumb(null, 0L, 0L, "bukan playlist")
        val variants = HlsParser.parseMaster(text, cur)
        if (variants != null) {
            val pick = variants.filter { it.height > 0 }
                .ifEmpty { variants.filter { !it.codecs.startsWith("mp4a") } }
                .minByOrNull { if (it.bandwidth > 0L) it.bandwidth else Long.MAX_VALUE }
                ?: return Thumb(null, 0L, 0L, "tanpa pilihan video")
            cur = pick.url
            val got = fetchText(client, cur, HlsIo.headersFor(headers, start, cur), deadline, spend, incognito)
            text = got.first
            baseHost = got.second
            cur = got.second
            if (!HlsParser.isPlaylist(text)) return Thumb(null, 0L, 0L, "playlist kualitas tidak valid")
        }
        val media = HlsParser.parseMedia(text, cur)
        val durMs = if (!media.live && media.durationSec > 0.0) (media.durationSec * 1000.0).toLong() else 0L
        val prob = media.problem
        if (prob != null) return Thumb(null, durMs, 0L, prob.take(50))
        if (media.ext != "ts" && media.ext != "mp4") return Thumb(null, durMs, 0L, "jenis ${media.ext}")
        val hasMap = text.contains("#EXT-X-MAP:")
        val initUnit = if (hasMap) media.units.getOrNull(0) else null
        val segUnit = media.units.getOrNull(if (hasMap) 1 else 0) ?: return Thumb(null, durMs, 0L, "tanpa segmen")
        if (initUnit?.key != null) return Thumb(null, durMs, 0L, "inisialisasi terenkripsi")
        // AES-128: kunci diambil, lalu hanya awal segmen yang dibuka (CBC dari awal tidak butuh sisanya)
        val segKey = segUnit.key
        var keyBytes: ByteArray? = null
        if (segKey != null) {
            if (segUnit.rangeLen >= 0L && segUnit.rangeStart > 0L) return Thumb(null, durMs, 0L, "terenkripsi + byterange")
            keyBytes = fetchBytes(client, segKey.url, HlsIo.headersFor(headers, start, segKey.url), deadline, spend, 256L, incognito).first
            if (keyBytes.size != 16) return Thumb(null, durMs, 0L, "kunci bukan 16 byte")
        }
        val head = if (initUnit != null) {
            slice(client, initUnit, HlsIo.headersFor(headers, start, initUnit.url), deadline, spend, INIT_CAP, incognito)
        } else {
            ByteArray(0)
        }
        var body = slice(client, segUnit, HlsIo.headersFor(headers, start, segUnit.url), deadline, spend, HLS_CAP - head.size, incognito)
        if (keyBytes != null) {
            val n = body.size / 16 * 16
            if (n == 0) return Thumb(null, durMs, 0L, "data terenkripsi kosong")
            val c = Cipher.getInstance("AES/CBC/NoPadding")
            c.init(Cipher.DECRYPT_MODE, SecretKeySpec(keyBytes, "AES"), IvParameterSpec(segUnit.iv ?: ByteArray(16)))
            body = c.doFinal(body, 0, n)
        }
        return frameOf(BytesSource(head + body), durMs, readDuration = false, seek = false)
    }

    /** Isi sebuah alamat (paling banyak [max] byte), memakai sisa waktu dari [deadline]. */
    private fun fetchBytes(client: OkHttpClient, url: String, headers: Map<String, String>, deadline: Long, spend: Spend, max: Long, incognito: Boolean): Pair<ByteArray, String> {
        val left = TimeUnit.NANOSECONDS.toMillis(deadline + spend.extraNs - System.nanoTime())
        if (left <= 0L) throw IOException("waktu habis")
        val req = Request.Builder().url(url)
            .apply { for ((n, v) in headers) header(n, v) }
            .header("Accept-Encoding", "identity")
            .build()
        client.newBuilder().callTimeout(left, TimeUnit.MILLISECONDS).build().newCall(req).execute().use { r ->
            if (r.code == 403 && !incognito) return webBytes(url, deadline, spend, max) to url // v0.36.53: ditolak klien biasa: coba lewat WebView; v0.36.658 penyamaran tidak memakai profil biasa
            if (!r.isSuccessful) throw IOException("HTTP ${r.code}")
            val body = r.body ?: throw IOException("balasan kosong")
            val bytes = HlsIo.readLimited(body.byteStream(), max)
            spend.bytes += bytes.size
            return bytes to r.request.url.toString()
        }
    }

    /** Isi sebuah playlist (paling banyak [PLAYLIST_MAX] byte). */
    private fun fetchText(client: OkHttpClient, url: String, headers: Map<String, String>, deadline: Long, spend: Spend, incognito: Boolean): Pair<String, String> =
        fetchBytes(client, url, headers, deadline, spend, PLAYLIST_MAX, incognito).let { String(it.first, Charsets.UTF_8) to it.second }

    /** Awal sebuah potongan HLS ([u]): paling banyak [cap] byte (permintaan Range; server tanpa Range hanya cocok untuk awal file). */
    private fun slice(client: OkHttpClient, u: HlsUnit, headers: Map<String, String>, deadline: Long, spend: Spend, cap: Int, incognito: Boolean): ByteArray {
        if (cap <= 0) throw IOException("melebihi batas data")
        val left = TimeUnit.NANOSECONDS.toMillis(deadline + spend.extraNs - System.nanoTime())
        if (left <= 0L) throw IOException("waktu habis")
        val from = if (u.rangeLen >= 0L) u.rangeStart.coerceAtLeast(0L) else 0L
        val want = if (u.rangeLen >= 0L) minOf(u.rangeLen, cap.toLong()) else cap.toLong()
        if (want <= 0L) throw IOException("potongan kosong")
        val req = Request.Builder().url(u.url)
            .apply { for ((n, v) in headers) header(n, v) }
            .header("Accept-Encoding", "identity")
            .header("Range", "bytes=$from-${from + want - 1L}")
            .build()
        client.newBuilder().callTimeout(left, TimeUnit.MILLISECONDS).build().newCall(req).execute().use { r ->
            if (r.code == 403 && !incognito) return webSlice(u.url, from, want, deadline, spend) // v0.36.53: ditolak klien biasa: coba lewat WebView; v0.36.658 penyamaran tidak memakai profil biasa
            if (BodyVerdict.classify(r.code, r.header("Content-Type"), konteks = BodyVerdict.Konteks.THUMB) == BodyVerdict.Halaman) throw IOException("bukan media")
            val body = r.body ?: throw IOException("balasan kosong")
            when (r.code) {
                206 -> {}
                200 -> if (from != 0L) throw IOException("server tanpa Range")
                else -> throw IOException("HTTP ${r.code}")
            }
            val data = HitThumbs.readUpTo(body.byteStream(), want.toInt())
            if (data.isEmpty()) throw IOException("data kosong")
            spend.bytes += data.size
            return data
        }
    }

    /** v0.36.53: isi sebuah alamat lewat [WebGet] (WebView tersembunyi), paling banyak [max] byte; memakai sisa waktu dari [deadline]. */
    private fun webBytes(url: String, deadline: Long, spend: Spend, max: Long): ByteArray {
        if (spend.extraNs == 0L) spend.extraNs = TimeUnit.MILLISECONDS.toNanos(WEB_EXTRA_MS)
        val left = TimeUnit.NANOSECONDS.toMillis(deadline + spend.extraNs - System.nanoTime())
        if (left <= 0L) throw IOException("waktu habis")
        val r = WebGet.get(url, null, max, left)
        if (r.code !in 200..299) throw IOException("HTTP ${r.code} (WebView)")
        spend.bytes += r.body.size
        return r.body
    }

    /** v0.36.53: awal sebuah potongan lewat [WebGet] dengan Range; server yang mengabaikan Range (200) hanya cocok untuk awal file. */
    private fun webSlice(url: String, from: Long, wantFull: Long, deadline: Long, spend: Spend): ByteArray {
        if (spend.extraNs == 0L) spend.extraNs = TimeUnit.MILLISECONDS.toNanos(WEB_EXTRA_MS)
        val want = minOf(wantFull, WEB_CAP)
        val left = TimeUnit.NANOSECONDS.toMillis(deadline + spend.extraNs - System.nanoTime())
        if (left <= 0L) throw IOException("waktu habis")
        val r = WebGet.get(url, "bytes=$from-${from + want - 1L}", want, left)
        if (r.code != 206 && !(r.code == 200 && from == 0L)) throw IOException("HTTP ${r.code} (WebView)")
        if (r.body.isEmpty()) throw IOException("data kosong")
        spend.bytes += r.body.size
        return r.body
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

    private fun shrink(b: Bitmap): Bitmap {
        val m = maxOf(b.width, b.height)
        if (m <= MAX_PX) return b
        val k = MAX_PX.toFloat() / m
        val out = Bitmap.createScaledBitmap(b, (b.width * k).toInt().coerceAtLeast(1), (b.height * k).toInt().coerceAtLeast(1), true)
        if (out !== b) b.recycle()
        return out
    }

    /** Sumber data dari byte yang sudah ada di memori (HLS: bagian inisialisasi + awal segmen). */
    private class BytesSource(private val data: ByteArray) : MediaDataSource() {
        override fun getSize(): Long = data.size.toLong()

        override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
            if (position < 0L || position >= data.size) return -1
            val n = minOf(size.toLong(), data.size - position).toInt()
            System.arraycopy(data, position.toInt(), buffer, offset, n)
            return n
        }

        override fun close() {}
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
        private val spend: Spend,
    ) : MediaDataSource() {
        private val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(TOTAL_MS)
        private var total = -1L
        private var bufStart = 0L
        private var buf = ByteArray(0)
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
            if (spend.bytes >= BUDGET) throw IOException("melebihi batas data")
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
                if (BodyVerdict.classify(r.code, r.header("Content-Type"), konteks = BodyVerdict.Konteks.THUMB) == BodyVerdict.Halaman) throw IOException("bukan media")
                val body = r.body ?: throw IOException("balasan kosong")
                when (r.code) {
                    206 -> total = ProbeReading.total206(r.header("Content-Range"), unknown = -1L)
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
                spend.bytes += data.size
            }
        }
    }
}
