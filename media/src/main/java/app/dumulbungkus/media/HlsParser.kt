package app.dumulbungkus.media

import java.io.IOException
import java.util.Locale
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * v0.36.7: unduh video HLS (playlist .m3u8) dari browser mini atau link yang ditempel.
 *
 * Isi file ini murni (tanpa jaringan): pembaca playlist ([HlsParser]), WebVTT ([HlsVtt]), dan pemuat dua tingkat master -> media
 * ([HlsLoader]). v0.36.189 (Fase 3a): lapisan lain yang dulu satu berkas dengan ini dipecah ke berkas sendiri, isinya tidak
 * berubah: [HlsIndex] (catatan ukuran segmen untuk Lanjutkan, SharedPreferences), [HlsMark] (penanda di alamat file), [HlsChoice]
 * (model pilihan kualitas untuk layar), [HlsIo] (pembantu baca jaringan). Pengunduhannya ada di [HlsTransport.pumpHls].
 *
 * Yang didukung: playlist VOD (ada EXT-X-ENDLIST), segmen .ts dan fMP4 (EXT-X-MAP), EXT-X-BYTERANGE, enkripsi AES-128.
 * Yang tidak: siaran langsung, SAMPLE-AES / DRM, dan audio yang terpisah dari video digabung ke videonya (hasilnya tanpa suara;
 * sejak v0.36.132 trek suara itu bisa diunduh sendiri, begitu juga subtitle WebVTT).
 *
 * Deteksi playlist ada di [DirectExtractor.fetch], pilihan kualitas di [BrowserActivity] dan di daftar file Beranda.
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
    /**
     * v0.36.640 r3: tanda identitas varian master (resolusi, bandwidth, codecs, audio terpisah)
     * untuk [HlsIndex.tokenKeyOf]. Nama segmen yang sama di direktori varian lain (720p vs 1080p)
     * bukan token CDN: tanpa tanda ini retry yang berganti varian menyambung ekor varian baru ke
     * prefix varian lama di batas segmen (sejak 644 batas itu diverifikasi CRC, tanda ini tetap
     * menolak ganti varian yang segmen batasnya kebetulan identik). Urutan/kapitalisasi
     * codecs dinormalkan supaya master yang sama tidak dianggap varian lain.
     */
    fun identitySign(): String =
        "${width}x$height|$bandwidth|" +
            codecs.split(',').map { it.trim().lowercase(Locale.ROOT) }.filter { it.isNotEmpty() }.sorted().joinToString(",") +
            "|$audioSeparate"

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
) {
    /** Vonis bisa-tidaknya playlist ini diunduh; akibatnya (galat ramah/skip/FATAL) milik pemanggil. */
    sealed interface Vonis {
        data class Masalah(val problem: String) : Vonis
        data object Live : Vonis
    }

    /**
     * v0.36.675 (batch refactor 12): satu pintu vonis unduh playlist. Urutan
     * masalah-sebelum-live persis semua jalur unduh lama (Cek tunggal, pilihan
     * kualitas, rendition, pumpHls); thumbnail sengaja tidak ikut pintu ini
     * karena live tetap diambil gambarnya. Null = boleh diunduh.
     */
    fun vonisUnduh(): Vonis? = problem?.let { Vonis.Masalah(it) } ?: if (live) Vonis.Live else null

    /**
     * Gerbang subtitle WebVTT yang sama di Cek rendition dan pumpVtt: kunci
     * dinilai sebelum BYTERANGE, string persis lama. Batas jumlah/anggaran
     * potongan tetap hanya di pump (memasukkannya ke sini mengubah Cek).
     */
    fun vttProblem(): String? = when {
        units.any { it.key != null } -> "subtitle terenkripsi tidak bisa diunduh"
        units.any { it.rangeLen >= 0L } -> "subtitle dengan BYTERANGE belum didukung"
        else -> null
    }
}

object HlsParser {
    private val ATTR = Regex("([A-Za-z0-9-]+)=(\"[^\"]*\"|[^,]*)")

    fun isPlaylist(text: String): Boolean = text.trimStart('\uFEFF', ' ', '\n', '\r', '\t').startsWith("#EXTM3U")

    fun resolve(base: String, ref: String): String = base.toHttpUrlOrNull()?.resolve(ref)?.toString() ?: ref

    private fun attrs(s: String): Map<String, String> {
        val out = HashMap<String, String>()
        for (m in ATTR.findAll(s)) out[m.groupValues[1].uppercase(Locale.ROOT)] = m.groupValues[2].trim().removeSurrounding("\"") // v0.36.169 (audit #6): nama atribut huruf kecil juga dikenali
        return out
    }

    /**
     * v0.36.641: daftar atribut EXT-X-KEY/EXT-X-MAP dibaca ketat. Atribut duplikat, token tanpa
     * `=`, spasi di sekitar `=`, atau kutip tidak tertutup mengembalikan null; nilai rusak tidak
     * boleh tertimpa nilai sah berikutnya (last-wins) lalu lolos validasi.
     */
    private fun attrsStrict(s: String): Map<String, String>? {
        if (s.isBlank()) return null
        val tokens = ArrayList<String>()
        var start = 0
        var quoted = false
        for (i in s.indices) {
            when (s[i]) {
                '"' -> quoted = !quoted
                ',' -> if (!quoted) {
                    tokens.add(s.substring(start, i))
                    start = i + 1
                }
            }
        }
        if (quoted) return null
        tokens.add(s.substring(start))
        // v0.36.641 r2: koma di ujung diterima parser lama; hanya token kosong terakhir yang diabaikan,
        // koma ganda/awal tetap token kosong di tengah dan ditolak di bawah.
        if (tokens.size > 1 && tokens.last().isBlank()) tokens.removeAt(tokens.lastIndex)
        val out = HashMap<String, String>()
        for (raw in tokens) {
            val token = raw.trim()
            val eq = token.indexOf('=')
            if (eq <= 0) return null
            val name = token.substring(0, eq)
            if (!name.all { it.isLetterOrDigit() || it == '-' }) return null
            var value = token.substring(eq + 1)
            if (value.startsWith(" ") || value.endsWith(" ")) return null
            value = value.trim()
            if (value.startsWith("\"") || value.endsWith("\"")) {
                if (value.length < 2 || !value.startsWith("\"") || !value.endsWith("\"")) return null
                value = value.substring(1, value.length - 1)
                if ('"' in value) return null
            } else if ('"' in value) return null
            val key = name.uppercase(Locale.ROOT)
            if (out.put(key, value) != null) return null
        }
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
                // v0.36.823: STREAM-INF tanpa URI tidak boleh mengambil URI milik STREAM-INF berikutnya
                while (j < all.size && all[j].startsWith("#") && !all[j].startsWith("#EXT-X-STREAM-INF:")) j++
                if (j < all.size && !all[j].startsWith("#")) {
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
        var seqSeen = false
        var key: HlsKey? = null
        var ended = false
        var problem: String? = null
        var dur = 0.0
        var pendingRange: Pair<Long, Long>? = null // (panjang, awal atau -1 = lanjutan dari akhir sebelumnya)
        var lastEnd = 0L
        var lastEndUrl = ""
        var rangeChainBroken = false // segmen/MAP utuh di tengah memutus rantai lanjutan
        var hasInit = false
        var mapAwaitingSegment = false // v0.36.644: MAP terakhir belum diikuti segmen (yatim/dobel)
        var firstSegExt = ""
        var index = 0L
        val units = ArrayList<HlsUnit>()
        fun markProblem(message: String) {
            if (problem == null) problem = message
        }

        for (l in lines(text)) {
            when {
                l.startsWith("#EXT-X-MEDIA-SEQUENCE:") -> {
                    val raw = l.substringAfter(':').trim()
                    val parsed = raw.takeIf { it.isNotEmpty() && it.all(Char::isDigit) }?.toLongOrNull()
                    if (seqSeen || index > 0L || parsed == null) {
                        markProblem("EXT-X-MEDIA-SEQUENCE tidak valid: ${l.take(60)}")
                    } else {
                        seqBase = parsed
                    }
                    seqSeen = true
                }
                l == "#EXT-X-ENDLIST" -> {
                    if (pendingRange != null) markProblem("EXT-X-BYTERANGE tanpa segmen")
                    if (mapAwaitingSegment) markProblem("EXT-X-MAP tanpa segmen")
                    pendingRange = null
                    ended = true
                }
                l.startsWith("#EXT-X-KEY:") -> {
                    val a = attrsStrict(l.substringAfter(':'))
                    if (a == null) {
                        markProblem("EXT-X-KEY tidak valid: ${l.take(60)}")
                        key = null
                    } else {
                        val method = a["METHOD"]?.uppercase(Locale.ROOT)
                        val keyFormat = a["KEYFORMAT"]
                        when {
                            method.isNullOrEmpty() -> {
                                markProblem("EXT-X-KEY tanpa METHOD")
                                key = null
                            }
                            keyFormat != null && !keyFormat.equals("identity", ignoreCase = true) -> {
                                markProblem("KEYFORMAT $keyFormat tidak didukung")
                                key = null
                            }
                            method == "NONE" -> key = null
                            method == "AES-128" -> {
                                val uri = a["URI"].orEmpty()
                                if (uri.isEmpty()) markProblem("EXT-X-KEY AES-128 tanpa URI")
                                val iv = ivOf(a["IV"])
                                if (a["IV"] != null && iv == null) markProblem("IV AES-128 tidak valid: ${a["IV"]}")
                                key = HlsKey(method, resolve(base, uri), iv)
                            }
                            else -> {
                                markProblem("terenkripsi $method (DRM), tidak bisa diunduh")
                                key = null
                            }
                        }
                    }
                }
                l.startsWith("#EXT-X-MAP:") -> {
                    // v0.36.644: MAP yatim/dobel/sesudah ENDLIST dulu jadi unit init di ekor atau
                    // init dobel lalu COMPLETE korup; kembar segmen sesudah ENDLIST (641).
                    if (ended) markProblem("EXT-X-MAP sesudah EXT-X-ENDLIST")
                    if (mapAwaitingSegment) markProblem("EXT-X-MAP ganda tanpa segmen")
                    if (pendingRange != null) markProblem("EXT-X-BYTERANGE menyeberangi EXT-X-MAP")
                    pendingRange = null
                    val a = attrsStrict(l.substringAfter(':'))
                    val uri = a?.get("URI").orEmpty()
                    if (a == null || uri.isEmpty()) {
                        markProblem("EXT-X-MAP tidak valid: ${l.take(60)}")
                    } else {
                        val r = a["BYTERANGE"]?.let { byteRange(it) }
                        if (a["BYTERANGE"] != null && r == null) markProblem("BYTERANGE di EXT-X-MAP tidak valid: ${a["BYTERANGE"]}")
                        val url = resolve(base, uri)
                        val start = when {
                            r == null -> 0L
                            r.second >= 0 -> r.second
                            lastEndUrl == url -> lastEnd
                            else -> 0L
                        }
                        if (r != null && r.second < 0 && (rangeChainBroken || (lastEndUrl.isNotEmpty() && lastEndUrl != url))) {
                            markProblem("BYTERANGE di EXT-X-MAP lanjutan tanpa rentang sebelumnya")
                        }
                        if (r != null && r.first > Long.MAX_VALUE - start) {
                            markProblem("BYTERANGE di EXT-X-MAP tidak valid: lanjutan melewati batas")
                        }
                        // bagian inisialisasi hanya dibuka kalau playlist memberi IV-nya sendiri
                        val k = key?.takeIf { it.iv != null }
                        if (!ended) {
                            units.add(HlsUnit(url, if (r != null) start else 0L, r?.first ?: -1L, k, k?.iv))
                            hasInit = true
                            mapAwaitingSegment = true
                        }
                        // v0.36.641 r2: MAP hanya mengisi rantai lanjutan sebelum segmen pertama
                        // (satu berkas MAP+segmen). MAP berulang di tengah tidak boleh menimpa
                        // akhir segmen sebelumnya; lanjutan tanpa offset menyambung segmen itu.
                        if (index == 0L) {
                            if (r != null) {
                                lastEnd = start + r.first
                                lastEndUrl = url
                                rangeChainBroken = false
                            } else {
                                lastEnd = 0L
                                lastEndUrl = ""
                                rangeChainBroken = true
                            }
                        }
                    }
                }
                l.startsWith("#EXTINF:") -> dur += l.substringAfter(':').substringBefore(',').trim().toDoubleOrNull() ?: 0.0
                l.startsWith("#EXT-X-BYTERANGE:") -> {
                    val parsed = byteRange(l.substringAfter(':'))
                    if (pendingRange != null) markProblem("EXT-X-BYTERANGE ganda tanpa segmen")
                    if (parsed == null) markProblem("EXT-X-BYTERANGE tidak valid: ${l.take(60)}")
                    if (pendingRange == null) pendingRange = parsed
                }
                l.startsWith("#") -> {
                    val upper = l.uppercase(Locale.ROOT)
                    val known = listOf(
                        "#EXT-X-MEDIA-SEQUENCE", "#EXT-X-ENDLIST", "#EXT-X-KEY", "#EXT-X-MAP",
                        "#EXT-X-BYTERANGE", "#EXTINF",
                    )
                    if (known.any { upper.startsWith(it) }) markProblem("tag HLS tidak valid: ${l.take(60)}")
                }
                else -> {
                    if (ended) {
                        markProblem("segmen sesudah EXT-X-ENDLIST")
                        continue
                    }
                    val url = resolve(base, l)
                    val seq = seqBase + index
                    if (seq < seqBase) markProblem("EXT-X-MEDIA-SEQUENCE melewati batas")
                    index++
                    mapAwaitingSegment = false
                    val r = pendingRange
                    pendingRange = null
                    var start = -1L
                    var len = -1L
                    if (r != null) {
                        len = r.first
                        start = when {
                            r.second >= 0 -> r.second
                            lastEndUrl == url -> lastEnd
                            !rangeChainBroken && lastEndUrl.isEmpty() -> 0L // rentang pertama: mulai dari awal berkas
                            else -> {
                                markProblem("EXT-X-BYTERANGE lanjutan tanpa rentang sebelumnya")
                                0L
                            }
                        }
                        if (len > Long.MAX_VALUE - start) markProblem("EXT-X-BYTERANGE tidak valid: lanjutan melewati batas")
                        lastEnd = start + len
                        lastEndUrl = url
                        rangeChainBroken = false
                    } else {
                        // segmen utuh memutus rantai lanjutan: rentang berikutnya tidak boleh
                        // menyambung akhir rentang lama yang sudah tidak berhubungan.
                        lastEnd = 0L
                        lastEndUrl = ""
                        rangeChainBroken = true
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
        if (pendingRange != null) markProblem("EXT-X-BYTERANGE tanpa segmen")
        if (mapAwaitingSegment) markProblem("EXT-X-MAP tanpa segmen")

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

    /** "len@off" atau "len" -> (len, off atau -1); offset yang ada tapi rusak = null, bukan lanjutan diam-diam. */
    private fun byteRange(s: String): Pair<Long, Long>? {
        val parts = s.trim().split('@')
        if (parts.size > 2) return null
        val len = parts[0].trim().toLongOrNull()?.takeIf { it > 0L } ?: return null // v0.36.104: panjang 0 atau negatif ditolak
        val off = if (parts.size == 2) parts[1].trim().toLongOrNull()?.takeIf { it >= 0L } ?: return null else -1L
        if (off >= 0L && len > Long.MAX_VALUE - off) return null
        return Pair(len, off)
    }

    /** "0x0123..." -> 16 byte (diisi nol di depan kalau lebih pendek); null kalau tidak ada atau tidak valid. */
    private fun ivOf(s: String?): ByteArray? {
        if (s.isNullOrEmpty()) return null
        var h = s.trim().removePrefix("0x").removePrefix("0X")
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
    /**
     * [mediaUrl] = alamat final playlist media sesudah redirect (dasar menyelesaikan segmen relatif);
     * [headerBase] = alamat final pemilik header (master, atau media langsung) untuk kebijakan header rahasia;
     * [variantSign] = tanda varian master yang dipilih ([HlsVariant.identitySign]); kosong untuk playlist media langsung.
     */
    class Loaded(val mediaUrl: String, val media: HlsMedia, val variantSign: String = "", val headerBase: String = mediaUrl)

    /** Isi playlist + alamat finalnya sesudah redirect; alamat final itulah dasar alamat relatif di dalamnya. */
    class Fetched(val text: String, val finalUrl: String)

    /** [getText] mengambil isi sebuah alamat (boleh melempar [IOException]). Bagian #fragment pada [url] dibuang. */
    fun load(url: String, getText: (String) -> Fetched): Loaded {
        var cur = url.substringBefore('#')
        var got = getText(cur)
        if (!HlsParser.isPlaylist(got.text)) throw IOException("isinya bukan playlist HLS")
        // v0.36.643: relatif diselesaikan dari alamat final redirect, bukan alamat pra-redirect.
        // v0.36.678: sesi memisahkan dasar relatif itu dari pemilik header; di jalur unduh keduanya
        // memang alamat final master yang sama, dinyatakan eksplisit di sini.
        val sesi = PlaylistSession.open(got.text, relativeBase = got.finalUrl, headerOwner = got.finalUrl)
        val headerBase = sesi.headerOwner
        var variantSign = ""
        if (sesi.variants != null) {
            val best = sesi.best() ?: throw IOException("playlist HLS tanpa pilihan kualitas")
            variantSign = best.identitySign()
            cur = best.url
            got = getText(cur)
            if (!HlsParser.isPlaylist(got.text)) throw IOException("playlist kualitas bukan playlist HLS")
        }
        return Loaded(got.finalUrl, PlaylistSession.open(got.text, got.finalUrl, headerBase).media(), variantSign, headerBase)
    }
}
