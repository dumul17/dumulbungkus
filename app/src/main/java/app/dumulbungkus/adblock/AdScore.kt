package app.dumulbungkus.adblock

/**
 * v0.36.396: skor bayangan (shadow score) permintaan, 0..100, untuk mengukur dulu sebelum ada yang diblokir darinya. Murni: tanpa Android,
 * tanpa state, tanpa impor app (sejajar [BlockPolicy]). v0.36.429 (patch 3): sejak itu [BlockPolicy.decide] membacanya untuk vonis skor
 * (satu jalur, `BlockPolicy.scoreBlocks`), jadi intercept Kotlin dan cermin NETFAIL_JS memakai angka dan ambang yang sama; balasan dan
 * hitungan blokir tetap tidak membacanya.
 * Hasilnya satu `Int` terkemas (skor 7 bit + bitmask alasan di atasnya; [UNRATED] = tidak dinilai) supaya satu permintaan tidak
 * mengalokasi objek hasil. Teks alasan ([label]/[reasonText]) hanya dibuat di panel/Diagnosa, tidak di jalur panas.
 *
 * Tahap 1 ([of]) hanya membaca url + method, satu lintasan, tanpa `split`/`substring`/regex: token dicocokkan UTUH (`badminton`,
 * `address`, `/collective` tidak kena `ad`/`track`/`collect`) lewat [TokenSet]. Tahap 2 ([withContext]) menambah konteks (satu situs,
 * izin, NEVER) dan hanya dipanggil pemanggil untuk skor >= [WATCH], supaya `Site.same` tidak jalan per permintaan.
 */
internal object AdScore {
    const val UNRATED = -1

    /** 40..69: dicatat sebagai pantauan. */
    const val WATCH = 40

    /** >= 70: would-block; sejak v0.36.429 juga vonis blokir sumber daya halaman pihak ketiga di [BlockPolicy.decide]. */
    const val BLOCK = 70

    // bitmask alasan (nilai bit dikunci AdScoreTest)
    const val LABEL_TRACK = 1 // label pertama subdomain = nama pelacak/iklan baku
    const val HOST_TOKEN = 2 // token pelacak di label lain host
    const val PATH_STRONG = 4
    const val PATH_TOKEN = 8
    const val QUERY_TOKEN = 16
    const val POST = 32
    const val MEDIA_EXT = 64 // penurun
    const val THIRD_PARTY = 128
    const val SAME_SITE = 256 // penekan would-block
    const val ALLOWED = 512 // penekan would-block
    const val NEVER = 1024 // penekan would-block

    private const val SCORE_MASK = 0x7F
    private const val SCORE_BITS = 7
    private const val SCAN_PATH = 1024
    private const val SCAN_QUERY = 512

    internal const val W_FIRST = 50
    internal const val W_INNER = 30
    internal const val W_DOMAIN = 15
    internal const val W_PATH_STRONG = 35
    internal const val W_PATH = 20
    internal const val CAP_PATH = 60
    internal const val W_QUERY = 10
    internal const val CAP_QUERY = 20
    internal const val W_POST = 10
    internal const val MEDIA_DROP = 30

    /** Pencocok token utuh tanpa alokasi: daftar per panjang, bandingkan rentang string dengan `regionMatches`. */
    private class TokenSet(words: Collection<String>) {
        private val maxLen = words.maxOf { it.length }
        private val byLen: Array<Array<String>> = Array(maxLen + 1) { n -> words.filter { it.length == n }.toTypedArray() }

        fun has(s: String, from: Int, to: Int): Boolean {
            val n = to - from
            if (n < 2 || n > maxLen) return false
            for (w in byLen[n]) if (s.regionMatches(from, w, 0, n, ignoreCase = true)) return true
            return false
        }
    }

    // v0.36.402: daftar kata dibuka (internal) supaya [AdFrames.rulesJson] membangkitkan JSON untuk penggagal transport di JS dari SUMBER yang sama.
    /** Sumber label yang sama dengan [BlockPolicy.trackLabel], ditambah beberapa nama baku. */
    internal val HOST_LIST: List<String> = BlockPolicy.TRACK_LABELS.sorted() + listOf("ad", "adx", "beacon", "collect", "metrics", "rum", "replay", "trk", "px")
    internal val PATH_STRONG_LIST: List<String> = listOf("collect", "beacon", "pagead", "prebid", "vast", "impression", "impressions", "conversion", "adserver", "adsystem", "adview")
    internal val PATH_LIST: List<String> = listOf("ad", "ads", "adv", "track", "tracker", "tracking", "pixel", "tr", "event", "events", "analytics", "telemetry", "rum", "ima", "click", "clicks", "banner", "banners", "sponsor", "sponsored")
    internal val QUERY_LIST: List<String> = listOf("collect", "beacon", "impression", "conversion", "pixel", "track", "tracking")
    internal val MEDIA_LIST: List<String> = listOf("mp4", "m3u8", "mpd", "webm", "m4s", "ts", "mp3", "m4a", "aac")

    private val HOST_WORDS = TokenSet(HOST_LIST)
    private val PATH_STRONG_WORDS = TokenSet(PATH_STRONG_LIST)
    private val PATH_WORDS = TokenSet(PATH_LIST)
    private val QUERY_WORDS = TokenSet(QUERY_LIST)
    private val MEDIA_EXTS = TokenSet(MEDIA_LIST)

    private fun isTok(c: Char) = c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9'

    private fun pack(score: Int, reasons: Int): Int = score or (reasons shl SCORE_BITS)

    /** Skor 0..100 dari [p] ([of]/[withContext]); [UNRATED] kalau tidak dinilai. */
    fun scoreOf(p: Int): Int = if (p < 0) UNRATED else p and SCORE_MASK

    fun reasonsOf(p: Int): Int = if (p < 0) 0 else p ushr SCORE_BITS

    /** 0 = di bawah [WATCH], 1 = [WATCH]..[BLOCK]-1, 2 = [BLOCK] ke atas, [UNRATED] = tidak dinilai. */
    fun bucket(p: Int): Int {
        val s = scoreOf(p)
        return if (s < 0) UNRATED else if (s < WATCH) 0 else if (s < BLOCK) 1 else 2
    }

    /**
     * Tahap 1: skor dari [url] dan [method] saja. [UNRATED] untuk skema selain http/https dan authority kosong. Tidak membaca pageHost
     * (itu urusan [withContext]), tidak membaca header, tidak menyimpan apa pun.
     */
    fun of(url: String, method: String): Int {
        val n = url.length
        val a = if (url.startsWith("https://", ignoreCase = true)) 8 else if (url.startsWith("http://", ignoreCase = true)) 7 else return UNRATED
        var ae = a
        while (ae < n) {
            val c = url[ae]
            if (c == '/' || c == '?' || c == '#') break
            ae++
        }
        if (ae == a) return UNRATED
        var hs = a
        for (i in a until ae) if (url[i] == '@') hs = i + 1 // userinfo
        var he = ae
        for (i in hs until ae) if (url[i] == ':') { he = i; break } // port
        if (he <= hs) return UNRATED

        var reasons = 0
        // ---- host: label demi label; label pertama (hanya kalau ada subdomain) bobot penuh, label tengah lebih kecil, label domain kecil ----
        var labels = 1
        for (i in hs until he) if (url[i] == '.') labels++
        var host = 0
        var idx = 0
        var ls = hs
        var i = hs
        while (i <= he) {
            if (i == he || url[i] == '.') {
                if (idx < labels - 1 && HOST_WORDS.has(url, ls, i)) {
                    val first = labels >= 3 && idx == 0
                    val w = if (first) W_FIRST else if (idx == labels - 2) W_DOMAIN else W_INNER
                    if (w > host) host = w
                    reasons = reasons or (if (first) LABEL_TRACK else HOST_TOKEN)
                }
                idx++
                ls = i + 1
            }
            i++
        }

        // ---- path (sampai ? atau #, dibatasi SCAN_PATH) ----
        var pe = ae
        val pl = if (ae + SCAN_PATH < n) ae + SCAN_PATH else n
        while (pe < pl) {
            val c = url[pe]
            if (c == '?' || c == '#') break
            pe++
        }
        var strong = 0
        var weak = 0
        var j = ae
        while (j < pe) {
            if (isTok(url[j])) {
                var k = j + 1
                while (k < pe && isTok(url[k])) k++
                if (PATH_STRONG_WORDS.has(url, j, k)) strong++ else if (PATH_WORDS.has(url, j, k)) weak++
                j = k
            } else j++
        }
        var path = strong * W_PATH_STRONG + weak * W_PATH
        if (path > CAP_PATH) path = CAP_PATH
        if (strong > 0) reasons = reasons or PATH_STRONG
        if (weak > 0) reasons = reasons or PATH_TOKEN

        // ---- query (sampai #, dibatasi SCAN_QUERY; hanya token kuat, bobot kecil, token harus utuh) ----
        val qs = if (pe < n && url[pe] == '?') pe + 1 else -1
        var query = 0
        if (qs >= 0) {
            var qe = qs
            val ql = if (qs + SCAN_QUERY < n) qs + SCAN_QUERY else n
            while (qe < ql && url[qe] != '#') qe++
            var q = qs
            while (q < qe) {
                if (isTok(url[q])) {
                    var k = q + 1
                    while (k < qe && isTok(url[k])) k++
                    if (QUERY_WORDS.has(url, q, k)) query += W_QUERY
                    q = k
                } else q++
            }
            if (query > CAP_QUERY) query = CAP_QUERY
            if (query > 0) reasons = reasons or QUERY_TOKEN
        }

        var score = host + path + query
        // POST hanya menguatkan sinyal lain, tidak bisa berdiri sendiri
        if (score > 0 && method.equals("POST", ignoreCase = true)) {
            score += W_POST
            reasons = reasons or POST
        }
        // ekstensi media menurunkan (segmen .ts/.m4s ratusan per video tidak boleh membanjiri would-block)
        var d = pe - 1
        while (d > ae && url[d] != '.' && url[d] != '/') d--
        if (d > ae && url[d] == '.' && MEDIA_EXTS.has(url, d + 1, pe)) {
            score = if (score > MEDIA_DROP) score - MEDIA_DROP else 0
            reasons = reasons or MEDIA_EXT
        }
        if (score > 100) score = 100
        return pack(score, reasons)
    }

    /** Host dari [url] (huruf kecil, tanpa userinfo/port/`www.`); dipakai tahap 2 kalau pemanggil tidak punya host siap (Service Worker). Boleh mengalokasi. */
    fun hostOf(url: String): String {
        val a = if (url.startsWith("https://", ignoreCase = true)) 8 else if (url.startsWith("http://", ignoreCase = true)) 7 else return ""
        var ae = a
        while (ae < url.length && url[ae] != '/' && url[ae] != '?' && url[ae] != '#') ae++
        var hs = a
        for (i in a until ae) if (url[i] == '@') hs = i + 1
        var he = ae
        for (i in hs until ae) if (url[i] == ':') { he = i; break }
        return url.substring(hs, he).lowercase().removeSuffix(".").removePrefix("www.")
    }

    /**
     * Tahap 2: tambah konteks ke [p] (hanya untuk skor >= [WATCH]). [pageKnown] false (host halaman kosong) = pihak ketiga tidak
     * diketahui, jadi [THIRD_PARTY] tidak diklaim. Skornya tidak berubah; yang berubah hanya alasan.
     */
    fun withContext(p: Int, pageKnown: Boolean, same: Boolean, allowed: Boolean, never: Boolean): Int {
        if (p < 0) return p
        var r = reasonsOf(p)
        if (pageKnown) r = r or (if (same) SAME_SITE else THIRD_PARTY)
        if (allowed) r = r or ALLOWED
        if (never) r = r or NEVER
        return pack(scoreOf(p), r)
    }

    /** Would-block: skor >= [BLOCK], terbukti pihak ketiga, dan tidak ditekan satu situs/izin/NEVER. Belum memblokir apa pun. */
    fun wouldBlock(p: Int): Boolean {
        if (scoreOf(p) < BLOCK) return false
        val r = reasonsOf(p)
        return r and THIRD_PARTY != 0 && r and (SAME_SITE or ALLOWED or NEVER) == 0
    }

    private val REASON_NAMES = arrayOf(
        "label-pelacak", "token-host", "token-path-kuat", "token-path", "token-query", "post",
        "ekstensi-media", "pihak-ketiga", "satu-situs", "diizinkan", "never",
    )

    /** Alasan sebagai teks `a+b+c` (kosong kalau tidak ada). Hanya untuk panel/Diagnosa. */
    fun reasonText(p: Int): String {
        val r = reasonsOf(p)
        val sb = StringBuilder()
        for (b in REASON_NAMES.indices) if (r and (1 shl b) != 0) {
            if (sb.isNotEmpty()) sb.append('+')
            sb.append(REASON_NAMES[b])
        }
        return sb.toString()
    }

    /** `skor 82 [a+b]` atau `skor 12`. Hanya untuk panel/Diagnosa. */
    fun label(p: Int): String {
        if (p < 0) return ""
        val t = reasonText(p)
        return "skor " + scoreOf(p) + if (t.isEmpty()) "" else " [$t]"
    }
}
