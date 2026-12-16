package app.dumulbungkus.media

import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.util.Base64
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.json.JSONObject
import java.io.IOException
import java.net.URLDecoder
import java.net.URLEncoder
import java.nio.ByteBuffer
import java.util.Locale

/**
 * v0.36.25: penanda pada alamat file untuk DASH Facebook (video dan suara dua file terpisah, digabung jadi satu MP4).
 * Bentuknya `alamat-video#dash=<JSON di-encode>`; JSON memuat alamat suara (`a`, boleh kosong) dan judul (`t`). Alamat video
 * dipakai apa adanya sebagai kunci header titipan ([SniffHeaders.keyOf] membuang #fragment), jadi Referer dan cookie browser
 * mini ikut untuk kedua alamat. Sama seperti [HlsMark], boleh tersimpan di riwayat dan catatan Lanjutkan.
 */
object DashMark {
    private const val TAG = "dash="

    /** Ekstensi file sementara: dua MP4 berurutan, digabung jadi `.mp4` setelah utuh ([FolderRemux.afterComplete]). */
    const val EXT = "dash"

    class Parts(val video: String, val audio: String?, val title: String)

    fun make(video: String, audio: String?, title: String): String {
        val body = JSONObject().put("a", audio.orEmpty()).put("t", title).toString()
        return video.substringBefore('#') + "#" + TAG + URLEncoder.encode(body, "UTF-8")
    }

    fun isMarked(url: String): Boolean = url.substringAfter('#', "").startsWith(TAG)

    fun plain(url: String): String = url.substringBefore('#')

    fun parse(url: String): Parts? {
        val frag = url.substringAfter('#', "")
        if (!frag.startsWith(TAG)) return null
        return try {
            val o = JSONObject(URLDecoder.decode(frag.substring(TAG.length), "UTF-8"))
            Parts(plain(url), o.optString("a").ifEmpty { null }, o.optString("t"))
        } catch (_: Exception) {
            null
        }
    }
}

/**
 * v0.36.25: pengenal trek DASH Facebook dari alamat request. Pemutar Facebook mengambil video dan suara sebagai dua file MP4
 * terpisah di fbcdn.net, per potongan lewat `bytestart` dan `byteend` di alamatnya; tanpa kedua parameter itu alamatnya
 * menjadi seluruh file trek. Jenis trek dibaca dari `efg` (base64 dari JSON dengan `vencode_tag`, mis. `dash_h264-basic-gen2_720p`
 * untuk video dan `dash_ln_heaac_vbr3_audio` untuk suara). Murni kecuali pembacaan base64 (android.util.Base64).
 */
object FbDash {
    /** [url] = alamat seluruh trek (tanpa bytestart/byteend), [label] = mis. "720p" atau "720p VP9"; "audio" untuk suara. */
    class Found(val url: String, val audio: Boolean, val label: String)

    private val RES = Regex("(\\d{3,4})p")

    private fun isFbHost(host: String): Boolean = host == "fbcdn.net" || host.endsWith(".fbcdn.net")

    /** Trek DASH Facebook, atau null kalau [url] bukan itu (alamat lain tetap ditangani pengintai biasa). */
    fun track(url: String): Found? {
        if (!url.contains("fbcdn.net", ignoreCase = true)) return null // v0.36.113: hot path: bukan CDN Facebook, tanpa parse
        val u = url.toHttpUrlOrNull() ?: return null
        if (u.scheme != "https" || !isFbHost(u.host)) return null
        val last = u.pathSegments.lastOrNull().orEmpty().lowercase(Locale.ROOT)
        if (!last.endsWith(".mp4")) return null
        val tag = (efgTag(u) ?: return null).lowercase(Locale.ROOT)
        if (!tag.contains("dash")) return null
        val audio = tag.contains("audio")
        val whole = u.newBuilder()
            .removeAllQueryParameters("bytestart")
            .removeAllQueryParameters("byteend")
            .fragment(null)
            .build()
            .toString()
        return Found(whole, audio, if (audio) "audio" else labelOf(tag))
    }

    private fun labelOf(tag: String): String {
        val q = RES.find(tag)?.groupValues?.get(1)?.let { "${it}p" } ?: "video"
        val codec = when {
            tag.contains("vp9") -> " VP9"
            tag.contains("av1") -> " AV1"
            else -> ""
        }
        return q + codec
    }

    private fun efgTag(u: HttpUrl): String? {
        val raw = u.queryParameter("efg") ?: return null
        val bytes = try {
            Base64.decode(raw, Base64.URL_SAFE)
        } catch (_: IllegalArgumentException) {
            try {
                Base64.decode(raw, Base64.DEFAULT)
            } catch (_: IllegalArgumentException) {
                return null
            }
        }
        return try {
            JSONObject(String(bytes, Charsets.UTF_8)).optString("vencode_tag").ifEmpty { null }
        } catch (_: Exception) {
            null
        }
    }
}

/**
 * v0.36.25: file `.dash` = dua file MP4 yang ditulis berurutan (video, lalu suara kalau ada). Batas keduanya dicari dengan
 * menyusuri kotak (box) tingkat atas; kotak `ftyp` kedua adalah awal file berikutnya. Hanya header yang dibaca.
 */
object DashFile {
    /** Daftar [offset, panjang] tiap MP4 di dalam [uri] (ukuran [size]). Tidak bisa dibaca = satu potongan seluruh file. */
    fun parts(ctx: Context, uri: Uri, size: Long): List<LongArray> {
        val whole = listOf(longArrayOf(0L, size))
        val pfd = try {
            ctx.contentResolver.openFileDescriptor(uri, "r")
        } catch (_: Exception) {
            null
        } ?: return whole
        return ParcelFileDescriptor.AutoCloseInputStream(pfd).use { ins ->
            val ch = ins.channel
            val starts = ArrayList<Long>()
            starts.add(0L)
            val hdr = ByteBuffer.allocate(16)
            var pos = 0L
            while (pos + 8L <= size) {
                hdr.clear()
                val n = ch.read(hdr, pos)
                if (n < 8) break
                val size32 = hdr.getInt(0).toLong() and 0xFFFFFFFFL
                val type = String(hdr.array(), 4, 4, Charsets.ISO_8859_1)
                var box = size32
                if (size32 == 1L) {
                    if (n < 16) break
                    box = hdr.getLong(8)
                } else if (size32 == 0L) {
                    box = size - pos
                }
                if (box < 8L || pos + box > size) break
                if (type == "ftyp" && pos > 0L) starts.add(pos)
                pos += box
            }
            if (starts.size < 2) {
                whole
            } else {
                starts.mapIndexed { i, s ->
                    val end = if (i + 1 < starts.size) starts[i + 1] else size
                    longArrayOf(s, end - s)
                }
            }
        }
    }

    /** Salin [length] byte mulai [offset] dari [src] ke [dst] (ditimpa). Dibatalkan atau gagal = [IOException]. */
    fun copyRange(ctx: Context, src: Uri, offset: Long, length: Long, dst: Uri, cancelled: () -> Boolean) {
        val pfd = ctx.contentResolver.openFileDescriptor(src, "r") ?: throw IOException("file sumber tidak bisa dibuka")
        ParcelFileDescriptor.AutoCloseInputStream(pfd).use { ins ->
            val ch = ins.channel
            val out = ctx.contentResolver.openOutputStream(dst, "wt") ?: throw IOException("tujuan tidak bisa ditulis")
            out.use { o ->
                val buf = ByteBuffer.allocate(256 * 1024)
                var pos = offset
                var left = length
                while (left > 0L) {
                    if (cancelled()) throw IOException("dibatalkan")
                    buf.clear()
                    buf.limit(minOf(left, buf.capacity().toLong()).toInt())
                    val n = ch.read(buf, pos)
                    if (n <= 0) throw IOException("sumber terpotong")
                    o.write(buf.array(), 0, n)
                    pos += n
                    left -= n
                }
            }
        }
    }
}
