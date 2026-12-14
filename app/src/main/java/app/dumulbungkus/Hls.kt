package app.dumulbungkus

import android.content.Context
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * v0.36.7: unduh video HLS (playlist .m3u8) dari browser mini atau link yang ditempel.
 *
 * Isi file ini murni (tanpa jaringan): pembaca playlist ([HlsParser]), pemuat dua tingkat master -> media ([HlsLoader]), dan
 * catatan ukuran segmen untuk Lanjutkan ([HlsIndex]). Pengunduhannya ada di [ZipDownloader.pumpHls].
 *
 * Yang didukung: playlist VOD (ada EXT-X-ENDLIST), segmen .ts dan fMP4 (EXT-X-MAP), EXT-X-BYTERANGE, enkripsi AES-128.
 * Yang tidak: siaran langsung, SAMPLE-AES / DRM, dan audio yang terpisah dari video digabung ke videonya (hasilnya tanpa suara;
 * sejak v0.36.132 trek suara itu bisa diunduh sendiri, begitu juga subtitle WebVTT).
 *
 * Penyambung ke bagian lain: [HlsMark] (penanda di alamat file), [HlsChoice] (pilihan kualitas untuk layar), [HlsIo] (pembantu
 * baca jaringan). Deteksi playlist ada di [DirectExtractor.fetch], pilihan kualitas di [BrowserActivity] dan di daftar file Beranda.
 */

/** Satu pilihan kualitas di playlist master. [audioSeparate]: suaranya di playlist lain, jadi video ini saja tanpa suara. */
class HlsVariant(
    val url: String,
    val bandwidth: Long,
    val width: Int,
    val height: Int,
    val codecs: String,
    val audioSeparate: Boolean,
) {
    /** Teks pendek untuk daftar pilihan, mis. "720p · 2.4 Mbps". */
    fun label(): String {
        val res = if (height > 0) "${height}p" else "audio/tanpa resolusi"
        val rate = if (bandwidth > 0) " · " + String.format(Locale.US, "%.1f Mbps", bandwidth / 1_000_000.0) else ""
        return res + rate
    }
}

/**
 * v0.36.132: satu trek tambahan di playlist master (`EXT-X-MEDIA` yang punya URI sendiri). [type] = "AUDIO" (suara terpisah,
 * bisa diunduh sebagai file hanya-audio) atau "SUBTITLES" (teks WebVTT).
 */
class HlsRendition(
    val type: String,
    val url: String,
    val name: String,
    val lang: String,
    val groupId: String,
) {
    /** Nama pendek untuk daftar pilihan dan nama file: NAME, kalau kosong LANGUAGE, kalau kosong kosong. */
    fun title(): String = name.ifEmpty { lang }
}

/** Kunci enkripsi segmen. Hanya AES-128 yang bisa dibuka. */
class HlsKey(val method: String, val url: String, val iv: ByteArray?)

/**
 * Satu potongan yang diunduh dan disambung berurutan: segmen, atau bagian inisialisasi fMP4 (EXT-X-MAP).
 * [rangeLen] < 0 = seluruh isi alamatnya. [iv] sudah final (dari playlist, atau dari nomor urut segmen).
 */
class HlsUnit(
    val url: String,
    val rangeStart: Long,
    val rangeLen: Long,
    val key: HlsKey?,
    val iv: ByteArray?,
)

/**
 * Hasil membaca playlist media. [problem] terisi kalau tidak bisa diunduh (alasannya untuk user); [live] = tidak ada
 * EXT-X-ENDLIST. [ext] = ekstensi file hasil gabungan (ts, mp4, aac, mp3).
 */
class HlsMedia(
    val units: List<HlsUnit>,
    val live: Boolean,
    val durationSec: Double,
    val problem: String?,
    val ext: String,
    /** v0.36.157: ekstensi segmen pertama apa adanya (huruf kecil), kosong kalau tanpa ekstensi; [ext] jatuh ke "ts" untuk itu. */
    val segExt: String = "",
)

object HlsParser {
    private val ATTR = Regex("([A-Za-z0-9-]+)=(\"[^\"]*\"|[^,]*)")

    fun isPlaylist(text: String): Boolean = text.trimStart('\uFEFF', ' ', '\n', '\r', '\t').startsWith("#EXTM3U")

    fun resolve(base: String, ref: String): String = base.toHttpUrlOrNull()?.resolve(ref)?.toString() ?: ref

    private fun attrs(s: String): Map<String, String> {
        val out = HashMap<String, String>()
        for (m in ATTR.findAll(s)) out[m.groupValues[1].uppercase(Locale.ROOT)] = m.groupValues[2].trim().removeSurrounding("\"") // v0.36.169 (audit #6): nama atribut huruf kecil juga dikenali
        return out
    }

    private fun lines(text: String): List<String> = text.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()

    /** Daftar kualitas kalau [text] playlist master (ada EXT-X-STREAM-INF), atau null kalau playlist media. */
    fun parseMaster(text: String, base: String): List<HlsVariant>? {
        val all = lines(text)
        if (all.none { it.startsWith("#EXT-X-STREAM-INF") }) return null
        // kelompok audio yang punya playlist sendiri (URI): video dari kelompok itu tidak membawa suara
        val audioWithUri = HashSet<String>()
        for (l in all) {
            if (!l.startsWith("#EXT-X-MEDIA:")) continue
            val a = attrs(l.substringAfter(':'))
            if (a["TYPE"].equals("AUDIO", ignoreCase = true) && !a["URI"].isNullOrEmpty()) a["GROUP-ID"]?.let { audioWithUri.add(it) }
        }
        val out = ArrayList<HlsVariant>()
        var i = 0
        while (i < all.size) {
            val l = all[i]
            if (l.startsWith("#EXT-X-STREAM-INF:")) {
                val a = attrs(l.substringAfter(':'))
                var j = i + 1
                while (j < all.size && all[j].startsWith("#")) j++
                if (j < all.size) {
                    val res = a["RESOLUTION"].orEmpty().split('x', 'X')
                    out.add(
                        HlsVariant(
                            url = resolve(base, all[j]),
                            bandwidth = a["BANDWIDTH"]?.toLongOrNull() ?: a["AVERAGE-BANDWIDTH"]?.toLongOrNull() ?: 0L,
                            width = res.getOrNull(0)?.toIntOrNull() ?: 0,
                            height = res.getOrNull(1)?.toIntOrNull() ?: 0,
                            codecs = a["CODECS"].orEmpty(),
                            audioSeparate = a["AUDIO"]?.let { it in audioWithUri } ?: false,
                        ),
                    )
                    i = j
                }
            }
            i++
        }
        return out
    }

    /**
     * v0.36.132: trek AUDIO dan SUBTITLES di playlist master yang punya URI sendiri (yang tanpa URI sudah ada di dalam video,
     * jadi bukan trek terpisah). Urutannya mengikuti playlist.
     *
     * v0.36.169 (audit #6): kembar = alamat, jenis, bahasa, DAN nama yang sama (kelompok yang mengulang trek yang sama tidak
     * menggandakannya); dua bahasa yang kebetulan menunjuk satu alamat sama-sama ditawarkan, tidak lagi satu hilang. Trek yatim
     * (kelompoknya tidak dipakai satu pun EXT-X-STREAM-INF) dibuang, tapi hanya kalau jenis itu memang dirujuk oleh kualitas mana
     * pun; master yang tidak merujuk kelompok sama sekali dibiarkan apa adanya.
     */
    fun parseRenditions(text: String, base: String): List<HlsRendition> {
        val all = lines(text)
        val usedAudio = HashSet<String>()
        val usedSubs = HashSet<String>()
        for (l in all) {
            if (!l.startsWith("#EXT-X-STREAM-INF:")) continue
            val a = attrs(l.substringAfter(':'))
            a["AUDIO"]?.takeIf { it.isNotEmpty() }?.let { usedAudio.add(it) }
            a["SUBTITLES"]?.takeIf { it.isNotEmpty() }?.let { usedSubs.add(it) }
        }
        val out = ArrayList<HlsRendition>()
        val seen = HashSet<String>()
        for (l in all) {
            if (!l.startsWith("#EXT-X-MEDIA:")) continue
            val a = attrs(l.substringAfter(':'))
            val type = a["TYPE"].orEmpty().uppercase(Locale.ROOT)
            if (type != "AUDIO" && type != "SUBTITLES") continue
            val uri = a["URI"].orEmpty()
            if (uri.isEmpty()) continue
            val group = a["GROUP-ID"].orEmpty()
            val used = if (type == "AUDIO") usedAudio else usedSubs
            if (used.isNotEmpty() && group !in used) continue // yatim: tidak ada kualitas yang memakainya
            val url = resolve(base, uri)
            val name = a["NAME"].orEmpty()
            val lang = a["LANGUAGE"].orEmpty()
            if (!seen.add(listOf(type, url, lang, name).joinToString("\u0000"))) continue
            out.add(HlsRendition(type, url, name, lang, group))
        }
        return out
    }

    /** Kualitas terbaik: resolusi tertinggi, lalu laju bit tertinggi. */
    fun best(variants: List<HlsVariant>): HlsVariant =
        variants.maxWithOrNull(compareBy<HlsVariant>({ it.height }, { it.bandwidth }))!!

    /** Baca playlist media. Playlist kosong atau tidak bisa diunduh tetap dikembalikan, dengan [HlsMedia.problem] terisi. */
    fun parseMedia(text: String, base: String): HlsMedia {
        var seqBase = 0L
        var key: HlsKey? = null
        var ended = false
        var problem: String? = null
        var dur = 0.0
        var pendingRange: Pair<Long, Long>? = null // (panjang, awal atau -1 = lanjutan dari akhir sebelumnya)
        var lastEnd = 0L
        var lastEndUrl = ""
        var hasInit = false
        var firstSegExt = ""
        var index = 0L
        val units = ArrayList<HlsUnit>()

        for (l in lines(text)) {
            when {
                l.startsWith("#EXT-X-MEDIA-SEQUENCE:") -> seqBase = l.substringAfter(':').trim().toLongOrNull() ?: 0L
                l.startsWith("#EXT-X-ENDLIST") -> ended = true
                l.startsWith("#EXT-X-KEY:") -> {
                    val a = attrs(l.substringAfter(':'))
                    val method = a["METHOD"].orEmpty().uppercase(Locale.ROOT)
                    key = when (method) {
                        "", "NONE" -> null
                        "AES-128" -> HlsKey(method, resolve(base, a["URI"].orEmpty()), ivOf(a["IV"]))
                        else -> {
                            problem = "terenkripsi $method (DRM), tidak bisa diunduh"
                            null
                        }
                    }
                }
                l.startsWith("#EXT-X-MAP:") -> {
                    val a = attrs(l.substringAfter(':'))
                    val uri = a["URI"].orEmpty()
                    if (uri.isNotEmpty()) {
                        val r = a["BYTERANGE"]?.let { byteRange(it) }
                        if (a["BYTERANGE"] != null && r == null && problem == null) problem = "BYTERANGE di EXT-X-MAP tidak valid: ${a["BYTERANGE"]}"
                        val start = if (r != null && r.second >= 0) r.second else 0L
                        // bagian inisialisasi hanya dibuka kalau playlist memberi IV-nya sendiri
                        val k = key?.takeIf { it.iv != null }
                        units.add(HlsUnit(resolve(base, uri), if (r != null) start else 0L, r?.first ?: -1L, k, k?.iv))
                        hasInit = true
                    }
                }
                l.startsWith("#EXTINF:") -> dur += l.substringAfter(':').substringBefore(',').trim().toDoubleOrNull() ?: 0.0
                l.startsWith("#EXT-X-BYTERANGE:") -> {
                    pendingRange = byteRange(l.substringAfter(':'))
                    if (pendingRange == null && problem == null) problem = "EXT-X-BYTERANGE tidak valid: ${l.take(60)}" // v0.36.104: dulu diam-diam dianggap seluruh file
                }
                l.startsWith("#") -> {}
                else -> {
                    val url = resolve(base, l)
                    val seq = seqBase + index
                    index++
                    val r = pendingRange
                    pendingRange = null
                    var start = -1L
                    var len = -1L
                    if (r != null) {
                        len = r.first
                        start = if (r.second >= 0) r.second else if (lastEndUrl == url) lastEnd else 0L
                        lastEnd = start + len
                        lastEndUrl = url
                    }
                    val iv = key?.let { it.iv ?: ivFromSeq(seq) }
                    units.add(HlsUnit(url, start, len, key, iv))
                    if (firstSegExt.isEmpty()) {
                        firstSegExt = url.toHttpUrlOrNull()?.pathSegments?.lastOrNull().orEmpty()
                            .substringAfterLast('.', "").lowercase(Locale.ROOT)
                    }
                }
            }
        }

        if (problem == null && index == 0L) problem = "playlist kosong"
        val ext = when {
            hasInit || firstSegExt == "m4s" || firstSegExt == "mp4" || firstSegExt == "cmfv" -> "mp4"
            firstSegExt == "aac" -> "aac"
            firstSegExt == "mp3" -> "mp3"
            // v0.36.132: playlist subtitle WebVTT diunduh jadi satu file .vtt ([HlsVtt]), bukan lagi ditolak
            firstSegExt == "vtt" || firstSegExt == "webvtt" -> "vtt"
            else -> "ts"
        }
        return HlsMedia(units, !ended, dur, problem, ext, firstSegExt)
    }

    /** "len@off" atau "len" -> (len, off atau -1). */
    private fun byteRange(s: String): Pair<Long, Long>? {
        val len = s.substringBefore('@').trim().toLongOrNull()?.takeIf { it > 0L } ?: return null // v0.36.104: panjang 0 atau negatif ditolak
        val off = if (s.contains('@')) s.substringAfter('@').trim().toLongOrNull()?.takeIf { it >= 0L } ?: -1L else -1L
        return Pair(len, off)
    }

    /** "0x0123..." -> 16 byte (diisi nol di depan kalau lebih pendek); null kalau tidak ada atau tidak valid. */
    private fun ivOf(s: String?): ByteArray? {
        if (s.isNullOrEmpty()) return null
        var h = s.removePrefix("0x").removePrefix("0X")
        if (h.length % 2 != 0) h = "0$h"
        if (h.isEmpty() || h.length > 32 || !h.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) return null
        val raw = ByteArray(h.length / 2) { h.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
        val out = ByteArray(16)
        System.arraycopy(raw, 0, out, 16 - raw.size, raw.size)
        return out
    }

    /** Tanpa IV di playlist: nomor urut segmen sebagai bilangan 128 bit (big-endian). */
    private fun ivFromSeq(seq: Long): ByteArray {
        val out = ByteArray(16)
        for (i in 0 until 8) out[15 - i] = ((seq shr (8 * i)) and 0xFF).toByte()
        return out
    }
}

/**
 * v0.36.132: menyambung potongan WebVTT jadi satu file. Tiap potongan HLS membawa header `WEBVTT` sendiri (dan biasanya
 * `X-TIMESTAMP-MAP`); hanya header potongan pertama yang dipertahankan. Cue yang muncul di dua potongan berurutan (cue yang
 * melintasi batas potongan diulang oleh server) dibuang kembaran persisnya. Murni, tanpa jaringan.
 *
 * Batasnya: `X-TIMESTAMP-MAP` potongan pertama dipakai untuk seluruh file; waktu cue tidak dihitung ulang.
 */
object HlsVtt {
    /** v0.36.135: satu potongan subtitle paling besar ini; file subtitle film penuh biasanya hanya ratusan KB. */
    const val UNIT_MAX_BYTES = 2L * 1024 * 1024

    /** v0.36.135: jumlah semua potongan yang ditahan di memori sebelum disambung (sambungan menyalin lagi, jadi ini batas keras). */
    const val TOTAL_MAX_BYTES = 4L * 1024 * 1024

    /** Sudah melewati anggaran memori subtitle kalau [total] byte sudah terkumpul? */
    fun overBudget(total: Long): Boolean = total > TOTAL_MAX_BYTES

    /**
     * v0.36.148 (audit #12): byte yang sudah sampai tapi belum tertulis untuk progres. Subtitle diambil utuh dari awal tiap kali,
     * jadi pada Lanjutkan [done] byte pertama sudah ada di berkas; yang dihitung hanya sisanya (tampilan memakai done + ahead).
     */
    fun aheadFor(total: Long, done: Long): Long = (total - done).coerceAtLeast(0L)

    fun merge(parts: List<ByteArray>): ByteArray {
        // v0.36.169 (audit #6): cue kembar hanya dibuang kalau muncul di potongan yang sama atau potongan sebelumnya (cue yang melintasi
        // batas segmen diulang di segmen berikutnya). Dulu dedup global, jadi cue sah yang kebetulan sama persis (waktu lokal dan teks)
        // di segmen yang jauh ikut hilang.
        var prev: Set<String> = emptySet()
        val out = StringBuilder()
        for ((i, raw) in parts.withIndex()) {
            var t = String(raw, Charsets.UTF_8).removePrefix("\uFEFF").replace("\r\n", "\n").replace('\r', '\n')
            if (i > 0) t = stripHeader(t)
            val cur = HashSet<String>()
            for (block in t.split("\n\n")) {
                val b = block.trim('\n')
                if (b.isEmpty()) continue
                // header file (WEBVTT...) hanya satu kali
                if (b.contains("-->")) {
                    val dup = b in prev || b in cur
                    cur.add(b) // tetap dicatat: cue panjang yang melintasi tiga segmen atau lebih tetap dikenali
                    if (dup) continue
                }
                if (out.isNotEmpty()) out.append("\n\n")
                out.append(b)
            }
            prev = cur
        }
        if (!out.startsWith("WEBVTT")) out.insert(0, "WEBVTT\n\n")
        out.append('\n')
        return out.toString().toByteArray(Charsets.UTF_8)
    }

    /**
     * Buang blok header (`WEBVTT` sampai baris kosong pertama) kalau ada.
     * v0.36.169 (audit #6): baris kosong/spasi di depan header tidak lagi membuatnya lolos (header dobel), dan header yang langsung
     * disusul cue tanpa baris kosong berhenti di baris cue pertama, tidak ikut membuang cue itu.
     */
    fun stripHeader(t: String): String {
        val s = t.trimStart('\n', ' ', '\t')
        if (!s.startsWith("WEBVTT")) return t
        val lines = s.split('\n')
        var i = 1
        while (i < lines.size && lines[i].isNotBlank() && !lines[i].contains("-->")) i++
        return lines.drop(i).joinToString("\n").trimStart('\n')
    }
}

/** Memuat playlist [url] sampai ke playlist media: kalau yang didapat master, dipilih kualitas terbaik. */
object HlsLoader {
    class Loaded(val mediaUrl: String, val media: HlsMedia)

    /** [getText] mengambil isi sebuah alamat (boleh melempar [IOException]). Bagian #fragment pada [url] dibuang. */
    fun load(url: String, getText: (String) -> String): Loaded {
        var cur = url.substringBefore('#')
        var text = getText(cur)
        if (!HlsParser.isPlaylist(text)) throw IOException("isinya bukan playlist HLS")
        val variants = HlsParser.parseMaster(text, cur)
        if (variants != null) {
            if (variants.isEmpty()) throw IOException("playlist HLS tanpa pilihan kualitas")
            cur = HlsParser.best(variants).url
            text = getText(cur)
            if (!HlsParser.isPlaylist(text)) throw IOException("playlist kualitas bukan playlist HLS")
        }
        return Loaded(cur, HlsParser.parseMedia(text, cur))
    }
}

/**
 * Ukuran tiap potongan setelah diunduh dan dibuka (byte), per unduhan, supaya Lanjutkan tahu potongan mana yang berisi byte
 * ke-N di file `.part` tanpa mengunduh ulang semuanya. Di memori, dan di SharedPreferences kalau [init] sudah dipanggil
 * (service unduhan memanggilnya). Ukuran -1 = belum diketahui.
 */
object HlsIndex {
    private var prefs: android.content.SharedPreferences? = null
    private const val MEM_MAX = 40

    /** v0.36.109: LRU berbatas. Isinya juga penanda "dipakai sesi ini" yang melindungi catatan dari pembersihan di [save]. */
    private val mem: MutableMap<String, LongArray> = java.util.Collections.synchronizedMap(
        object : java.util.LinkedHashMap<String, LongArray>(16, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, LongArray>?): Boolean = size > MEM_MAX
        },
    )

    fun init(ctx: Context) {
        if (prefs == null) prefs = ctx.applicationContext.getSharedPreferences("hls_index", Context.MODE_PRIVATE)
    }

    /**
     * Kunci tetap untuk unduhan yang sama. v0.36.116: seluruh potongan ikut di-hash (alamat tanpa query, karena token di query
     * berganti tiap sesi, ditambah rentang byte-nya), bukan hanya potongan pertama; dua video bernama sama dengan jumlah potongan
     * sama dan potongan pertama sama (mis. intro bersama) tidak lagi berbagi catatan ukuran.
     */
    fun keyOf(name: String, units: List<HlsUnit>): String {
        val md = MessageDigest.getInstance("SHA-1")
        md.update(name.toByteArray())
        md.update(units.size.toString().toByteArray())
        for (u in units) {
            md.update(0)
            md.update(u.url.substringBefore('?').toByteArray())
            md.update("|${u.rangeStart}|${u.rangeLen}".toByteArray())
        }
        return md.digest().joinToString("") { String.format("%02x", it) }
    }

    fun load(key: String, size: Int): LongArray {
        val out = LongArray(size) { -1L }
        val saved = mem[key] ?: prefs?.getString(key, null)?.let { s ->
            s.split(',').map { it.toLongOrNull() ?: -1L }.toLongArray()
        }?.also { mem[key] = it } // v0.36.108: dibaca = dipakai sesi ini, dilindungi dari pembersihan di save()
        if (saved != null) for (i in 0 until minOf(size, saved.size)) out[i] = saved[i]
        return out
    }

    fun save(key: String, sizes: LongArray) {
        mem[key] = sizes.copyOf()
        val p = prefs ?: return
        val ed = p.edit()
        // catatan unduhan yang ditinggalkan tidak menumpuk; yang dipakai sesi ini (lane lain yang masih jalan) tidak ikut dibuang
        if (p.all.size > 30) for (k in p.all.keys) if (k != key && !mem.containsKey(k)) ed.remove(k)
        ed.putString(key, sizes.joinToString(",")).apply()
    }

    fun clear(key: String) {
        mem.remove(key)
        prefs?.edit()?.remove(key)?.apply()
    }
}

/**
 * Penanda "ini playlist HLS" pada alamat file: fragment `#hls` (tidak pernah sampai ke server, dibuang [HlsLoader.load] dan
 * [SniffHeaders.keyOf], jadi kunci link dan header titipan tidak berubah). Dipasang [DirectExtractor] di [RemoteFile.dlink], dibaca
 * [DirectExtractor.resolveDownload] untuk memilih [DownloadSource.hls]. Link yang disimpan di riwayat boleh memuatnya.
 */
object HlsMark {
    private const val TAG = "hls"

    fun mark(url: String): String = url.substringBefore('#') + "#" + TAG

    fun isMarked(url: String): Boolean = url.substringAfter('#', "") == TAG

    fun plain(url: String): String = url.substringBefore('#')

    /**
     * Pilihan awal di Beranda kalau hasil Cek berupa beberapa kualitas dari satu video (semua berpenanda): hanya yang pertama
     * (terbaik, daftarnya terurut dari yang terbaik). Null = bukan kasus itu, pakai aturan biasa (semua tercentang).
     */
    fun preselect(files: List<RemoteFile>): Set<String>? =
        if (files.size > 1 && files.all { isMarked(it.dlink) }) setOf(files.first().path) else null
}

/**
 * Satu pilihan kualitas untuk user: [variant] dari playlist master, beserta hasil membaca playlist medianya ([media]; hanya yang
 * bisa diunduh yang sampai ke layar, jadi di layar tidak pernah null).
 */
class HlsChoice(
    val variant: HlsVariant,
    val media: HlsMedia?,
    /** v0.36.132: teks pilihan untuk trek tambahan (hanya audio, subtitle). Null = pilihan kualitas video biasa. */
    val extraLabel: String? = null,
    /** v0.36.132: "video" (kualitas biasa), "audio" (trek suara terpisah), atau "sub" (subtitle WebVTT). */
    val kind: String = "video",
) {
    /**
     * Perkiraan ukuran file hasil (byte) = laju bit x durasi; 0 = tidak bisa diperkirakan. BANDWIDTH di playlist adalah laju
     * puncak, jadi angkanya cenderung sedikit di atas ukuran sebenarnya (itu arah yang aman untuk perkiraan ruang kosong).
     */
    val sizeEstimate: Long = run {
        val d = media?.durationSec ?: 0.0
        if (variant.bandwidth > 0L && d > 0.0) (variant.bandwidth / 8.0 * d).toLong() else 0L
    }

    /** Teks satu baris untuk daftar pilihan, mis. "720p · 2.4 Mbps · ≈ 350 MB". */
    fun label(): String {
        if (extraLabel != null) return extraLabel
        val b = StringBuilder(variant.label())
        if (sizeEstimate > 0L) b.append(" · ≈ ").append(formatSize(sizeEstimate))
        if (variant.audioSeparate) b.append(" · tanpa suara")
        return b.toString()
    }
}

/**
 * v0.36.145 (audit #16): balasan melebihi batas [HlsIo.readLimited]. Tetap [IOException] (pemanggil lama yang menangkap
 * IOException tidak berubah), tapi bertipe sendiri supaya pemanggil yang tahu mengulang tidak ada gunanya bisa menandainya FATAL.
 */
class ResponseTooLargeException(message: String = "balasan terlalu besar") : IOException(message)

/** Pembantu jaringan yang dipakai bersama [DirectExtractor] dan [ZipDownloader]. */
object HlsIo {
    /** Baca seluruh [input]; lebih dari [max] byte = [ResponseTooLargeException] (playlist atau kunci yang tidak masuk akal besarnya). */
    fun readLimited(input: InputStream, max: Long): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8 * 1024)
        var total = 0L
        while (true) {
            val n = input.read(buf)
            if (n == -1) break
            total += n
            if (total > max) throw ResponseTooLargeException()
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }

    /**
     * Header untuk [url]. Cookie dan Authorization hanya ikut ke host yang sama dengan [baseHost] (host playlist): segmen di CDN
     * lain tidak boleh menerima cookie situs asal. User-Agent dan Referer tetap ikut.
     */
    fun headersFor(headers: Map<String, String>, baseHost: String?, url: String): Map<String, String> {
        val host = url.toHttpUrlOrNull()?.host
        if (host == null || host == baseHost) return headers
        return headers.filterKeys { !it.equals("Cookie", ignoreCase = true) && !it.equals("Authorization", ignoreCase = true) }
    }
}
