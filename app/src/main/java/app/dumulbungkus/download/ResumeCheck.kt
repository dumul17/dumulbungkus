package app.dumulbungkus.download


/**
 * v0.36.104: pemeriksa balasan permintaan `Range`. Murni (tanpa Android), jadi gampang diuji.
 *
 * Lanjutan unduhan hanya aman kalau byte baru benar-benar sambungan dari byte yang sudah ada. Dulu hanya awal `Content-Range`
 * yang dicek, dan header yang tidak ada dipercaya begitu saja. Sekarang awal, akhir, total, dan panjang badan dicocokkan, dan
 * balasan yang tidak bisa dibuktikan sambungan ditolak (pemanggil mengulang file itu dari awal kalau belum ada yang tertulis).
 */
object ResumeCheck {
    /** [total] -1 = server menulis `*` (tidak diketahui). */
    class Range(val start: Long, val end: Long, val total: Long)

    private val CR = Regex("""bytes\s+(\d+)-(\d+)/(\d+|\*)""", RegexOption.IGNORE_CASE)
    private val CR_UNSATISFIED = Regex("""bytes\s+\*/(\d+)""", RegexOption.IGNORE_CASE)

    fun parse(header: String?): Range? {
        val m = CR.find(header?.trim().orEmpty()) ?: return null
        val start = m.groupValues[1].toLongOrNull() ?: return null
        val end = m.groupValues[2].toLongOrNull() ?: return null
        val t = m.groupValues[3]
        val total = if (t == "*") -1L else t.toLongOrNull() ?: return null
        return Range(start, end, total)
    }

    /**
     * Lanjutan file dari byte [done] ([expected] = ukuran penuh yang diharapkan, 0 = tidak diketahui; [contentLength] -1 = tidak
     * diketahui). Null = sah; selain itu alasan penolakan.
     */
    fun resumeProblem(code: Int, contentRange: String?, contentLength: Long, done: Long, expected: Long): String? {
        if (code == 200) {
            // server mengabaikan Range dan mengirim dari awal: bagian lama dilewati, jadi file-nya harus file yang sama
            if (contentLength >= 0L && expected > 0L && contentLength != expected) {
                return "ukuran file di server $contentLength beda dari $expected"
            }
            return null
        }
        if (code != 206) return null
        val r = parse(contentRange)
        if (r == null) {
            // header wajib di 206; tanpanya hanya diterima kalau panjang sisa persis cocok dengan yang diharapkan
            return if (expected > 0L && contentLength >= 0L && done + contentLength == expected) null else "Content-Range tidak ada atau tidak terbaca"
        }
        if (r.start != done) return "Content-Range mulai di ${r.start}, diminta $done"
        if (r.end < r.start) return "Content-Range terbalik: ${r.start}-${r.end}"
        if (r.total >= 0L) {
            if (expected > 0L && r.total != expected) return "ukuran file di server ${r.total} beda dari $expected"
            if (r.end >= r.total) return "Content-Range melewati ukuran file: ${r.end}/${r.total}"
        }
        if (contentLength >= 0L && contentLength != r.end - r.start + 1L) return "panjang balasan $contentLength tidak cocok dengan Content-Range"
        return null
    }

    /**
     * v0.36.624: balasan 206 untuk permintaan TANPA Range (unduhan segar, segmen HLS/DASH
     * non-BYTERANGE, playlist/kunci). Dulu tidak dinilai: slice `bytes 500-1499/1000`
     * ditulis dari byte 0 dan dinyatakan COMPLETE, awalan file hilang. Sah hanya kalau
     * mulai di 0 dan rentang/total/panjangnya konsisten; 206 tanpa Content-Range tidak
     * membuktikan mulai di 0, jadi ditolak walau panjangnya pas ukuran rencana.
     * Rentang parsial mulai 0 sah: EOF di bawah total jadi INTERRUPTED dan dilanjutkan.
     */
    fun freshProblem(code: Int, contentRange: String?, contentLength: Long, expected: Long, requireFull: Boolean = false): String? {
        if (code != 206) return null
        val r = parse(contentRange) ?: return "206 tanpa Content-Range yang terbaca"
        // segmen/playlist tidak dilanjutkan dari tengah: parsial ber-total diketahui bukan utuh,
        // dan total * tidak membuktikan rentang ini seluruh isi (v0.36.625: 0-499/* bukan segmen utuh)
        if (requireFull && r.total < 0L) return "206 total tidak diketahui ${r.start}-${r.end}/*, bukan bukti isi utuh"
        if (requireFull && r.end + 1L < r.total) return "206 parsial ${r.start}-${r.end}/${r.total}, bukan isi utuh"
        return resumeProblem(code, contentRange, contentLength, 0L, expected)
    }

    private val HTTP_DATE = Regex("""[A-Z][a-z]{2}, \d{2} [A-Z][a-z]{2} \d{4} \d{2}:\d{2}:\d{2} GMT""")
    // Bentuk tanggal HTTP lama yang wajib bisa dibaca penerima (RFC 9110): RFC 850 dan asctime.
    private val HTTP_DATE_RFC850 = Regex("""[A-Z][a-z]+, \d{2}-[A-Z][a-z]{2}-\d{2} \d{2}:\d{2}:\d{2} GMT""")
    private val HTTP_DATE_ASCTIME = Regex("""[A-Z][a-z]{2} [A-Z][a-z]{2} [ \d]\d \d{2}:\d{2}:\d{2} \d{4}""")

    /** v0.36.594: ETag lemah (`W/"..."`), hanya bukti positif versi berubah, bukan bukti byte sama. */
    fun isWeak(v: String?): Boolean = v?.startsWith("W/\"") == true && v.endsWith("\"")

    /** Validator yang boleh dikirim sebagai `If-Range`: kuat/tanggal saja, lemah tidak pernah cocok kuat. */
    fun ifRangeValidator(v: String?): String? = v?.takeUnless { isWeak(it) }

    /**
     * v0.36.645 r2: validator tersimpan benar-benar kuat (ETag kuat atau tanggal HTTP sah),
     * bukan sekadar bukan-lemah. Bentuk rusak dari catatan lama tidak boleh jadi izin
     * menyambung sisa plain ukuran-tak-diketahui.
     */
    fun strongValidator(v: String?): Boolean =
        v != null && !isWeak(v) && (validator(v, null) == v || validator(null, v) == v)

    /**
     * v0.36.587 (M11): validator `If-Range`: ETag kuat atau tanggal Last-Modified.
     * v0.36.594: tanpa keduanya, ETag lemah tetap dicatat sebagai validator lunak. Ia tidak
     * membuktikan byte sama dan tidak dikirim sebagai `If-Range` (perbandingan kuatnya tidak
     * pernah cocok, server patuh akan membalas 200 dan membuang bandwidth), tapi kalau nilainya
     * BERUBAH di balasan lanjutan itu bukti positif versi/semantik file berubah, jadi sambungan
     * ditolak. Sama atau tidak ada header = tidak membuktikan apa-apa, perilaku lama jalan terus:
     * bukti positif saja yang membatalkan, jangan bikin unduhan yang sekarang berhasil jadi gagal.
     */
    fun validator(etag: String?, lastModified: String?): String? {
        val e = etag?.trim().orEmpty()
        if (e.length >= 2 && e.first() == '"' && e.last() == '"') return e
        val d = lastModified?.trim().orEmpty()
        if (HTTP_DATE.matches(d) || HTTP_DATE_RFC850.matches(d) || HTTP_DATE_ASCTIME.matches(d)) return d
        return e.takeIf { isWeak(it) }
    }

    /**
     * Pemilik validator [owner] boleh dipakai sumber [tag]? Tag sama, catatan lama tanpa pemilik,
     * keluarga TeraBox (CDN hasil redirect dlink), atau keluarga Drive (`drive-api` lama, `drive`,
     * `drive-uc`: file yang sama, If-Range tetap membuktikan validator cocok sebelum byte disambung).
     * Tanpa ini sesi yang probe CDN-nya gagal hanya menyisakan dlink, dlink dilewati, dan `.part`
     * nyangkut permanen walau byte-nya bisa dilanjutkan lewat dlink dengan If-Range yang sama.
     */
    fun sameValidatorSource(owner: String?, tag: String): Boolean =
        owner == null || owner == tag ||
            (owner in setOf("CDN", "dlink") && tag in setOf("CDN", "dlink")) ||
            (owner in setOf("drive-api", "drive", "drive-uc") && tag in setOf("drive-api", "drive", "drive-uc"))

    /** Header validator sejenis dengan [saved]: ETag dibandingkan dengan ETag, tanggal dengan tanggal. */
    fun validatorSameKind(saved: String, etag: String?, lastModified: String?): String? = when {
        isWeak(saved) -> etag?.trim()?.takeIf { isWeak(it) }
        saved.startsWith("\"") -> validator(etag, null)?.takeUnless { isWeak(it) }
        else -> validator(null, lastModified)
    }

    /**
     * Lanjutan dengan validator tersimpan [saved]. Perbandingan hanya sejenis header: tersimpan ETag
     * tapi balasan hanya membawa Last-Modified (atau sebaliknya) bukan bukti berubah.
     * Balasan 200 (Range diabaikan/server tanpa Range) diterima hanya kalau validator sejenisnya
     * sama persis, jadi jalur lewati-bagian-lama tetap jalan; tanpa header sejenis atau beda,
     * ditolak sebelum ditulis. Balasan 206 tanpa header sejenis diterima: server yang
     * menghormati `If-Range` sudah membuktikan kecocokannya dengan memilih 206.
     */
    fun validatorProblem(saved: String?, code: Int, etag: String?, lastModified: String?): String? {
        if (saved == null) return null
        val now = validatorSameKind(saved, etag, lastModified)
        if (isWeak(saved)) {
            // lunak: hanya perubahan yang terbukti membatalkan; header hilang/sama bukan kegagalan
            return if (now == null || now == saved) null else "validator lemah file berubah"
        }
        if (code == 200) {
            return if (now == saved) null else "validator berubah atau Range diabaikan"
        }
        return if (now == null || now == saved) null else "validator file berubah"
    }

    /**
     * Potongan tepat [wantLen] byte mulai [start] (potongan paralel, BYTERANGE HLS) yang dijawab 206. Server boleh menjawab lebih
     * pendek (ujung file), tidak boleh lebih panjang, dan harus mulai di tempat yang diminta. Null = sah.
     */
    fun rangeProblem(contentRange: String?, contentLength: Long, start: Long, wantLen: Long, expectedTotal: Long = 0L): String? {
        val r = parse(contentRange)
        if (r == null) {
            return if (contentLength >= 0L && contentLength == wantLen) null else "Content-Range tidak ada atau tidak terbaca"
        }
        if (r.start != start) return "Content-Range mulai di ${r.start}, diminta $start"
        if (r.end < r.start) return "Content-Range terbalik: ${r.start}-${r.end}"
        if (r.end > start + wantLen - 1L) return "Content-Range melebihi rentang yang diminta: ${r.start}-${r.end}"
        // v0.36.600: total Content-Range potongan paralel wajib sama dengan ukuran rencana;
        // file yang berubah ukuran tidak boleh diterima hanya karena rentang rencananya terpenuhi.
        if (r.total >= 0L && r.end >= r.total) return "Content-Range melewati ukuran file: ${r.end}/${r.total}"
        if (expectedTotal > 0L && r.total >= 0L && r.total != expectedTotal) {
            return "ukuran file di server ${r.total} beda dari $expectedTotal"
        }
        if (contentLength >= 0L && contentLength != r.end - r.start + 1L) return "panjang balasan $contentLength tidak cocok dengan Content-Range"
        return null
    }

    /** ETag kuat/tanggal yang terbukti seversi dengan ETag lemah yang dikenal. */
    class WeakProof(val strong: String?, val date: String?)

    /**
     * v0.36.617 (M-A): ETag kuat/tanggal hanya jadi bukti pemaaf kalau ia pernah datang
     * SEBALASAN dengan ETag lemah yang dikenal persis. Tanggal/kuat yang tertangkap dari
     * potongan tanpa ETag (atau ETag lain) tidak terikat ke byte lama: potongan-1 tanpa
     * ETag + tanggal D2 lalu potongan-2 `W/"v2"` + D2 dulu dimaafkan jadi COMPLETE
     * campuran, padahal D2 tidak pernah membuktikan byte warisan `W/"v1"` satu versi.
     */
    fun tiedWeakProof(knownWeak: String?, weakNow: String?, strongNow: String?, dateNow: String?): WeakProof? =
        if (knownWeak != null && weakNow == knownWeak && (strongNow != null || dateNow != null)) {
            WeakProof(strongNow, dateNow)
        } else {
            null
        }

    /**
     * v0.36.600: ETag lemah potongan paralel yang berubah hanya dimaafkan kalau balasan yang
     * sama membawa ETag kuat/tanggal yang sudah dikenal sama persis (node berbeda, file sama).
     * v0.36.617: "sudah dikenal" wajib terikat lewat [tiedWeakProof], bukan sekadar
     * tertangkap lebih dulu di sesi yang sama.
     */
    fun weakChunkProblem(
        knownWeak: String?, weakNow: String?,
        tiedStrong: String?, strongNow: String?,
        tiedDate: String?, dateNow: String?,
    ): String? {
        if (knownWeak == null || weakNow == null || weakNow == knownWeak) return null
        val provenSame = (strongNow != null && strongNow == tiedStrong) ||
            (dateNow != null && dateNow == tiedDate)
        return if (provenSame) null else "validator lemah file berubah di tengah unduhan paralel"
    }

    /** v0.36.592: total dari `Content-Range 416 (bytes bintang/total)` (balasan 416), null kalau tidak disebut. */
    fun unsatisfiedTotal(header: String?): Long? =
        CR_UNSATISFIED.find(header?.trim().orEmpty())?.groupValues?.get(1)?.toLongOrNull()

    /** v0.36.592: vonis probe akhir file untuk ukuran yang tidak diketahui. */
    enum class EndProof { COMPLETE, MORE, SHRUNK, CHANGED, UNPROVEN, ERROR }

    /**
     * v0.36.592 (M11 sisa): balasan probe `Range: bytes=[done]-[done]` (+ `If-Range` validator byte lama)
     * sesudah EOF bersih tanpa ukuran rencana/Content-Length. Gagal hanya kalau ada BUKTI: 206 mulai
     * di [done] atau 416 total lebih besar = masih ada isi ([EndProof.MORE], pemanggil mengadopsi totalnya
     * lalu melanjutkan), 416 total lebih kecil = menyusut, 206/416 dengan validator beda = berubah.
     * 200 = Range diabaikan: Content-Length persis/lebih panjang dari versi yang sama ikut dinilai,
     * selain itu (chunked, versi lain) dan penolakan 4xx = [EndProof.UNPROVEN], tidak membuktikan apa-apa.
     * 408/429/5xx = galat sementara ([EndProof.ERROR], boleh dicoba lagi).
     * v0.36.613: [expected] ukuran rencana (0 = tidak diketahui) ikut dinilai. Total server yang
     * persis byte yang sudah ada tapi di bawah rencana bukan COMPLETE: file menyusut/berubah versi
     * sejak direncanakan, sama seperti EOF di bawah rencana yang ditolak jalur streaming.
     */
    fun endProof(code: Int, contentRange: String?, contentLength: Long, done: Long, savedValidator: String?, etag: String?, lastModified: String?, expected: Long = 0L): EndProof {
        var otherVersion = false
        if (savedValidator != null) {
            val now = validatorSameKind(savedValidator, etag, lastModified)
            // v0.36.600: ETag lemah yang berubah adalah bukti positif di kode apa pun, termasuk
            // probe 200 yang mengabaikan Range; jangan dibuang jadi UNPROVEN/COMPLETE.
            if (isWeak(savedValidator) && code in setOf(200, 206, 416) && now != null && now != savedValidator) return EndProof.CHANGED
            if (code == 200) otherVersion = now != savedValidator
            if ((code == 206 || code == 416) && now != null && now != savedValidator) return EndProof.CHANGED
        }
        return when (code) {
            416 -> {
                val total = unsatisfiedTotal(contentRange) ?: return EndProof.UNPROVEN
                when {
                    expected > 0L && total < expected -> EndProof.SHRUNK
                    expected > 0L && total > expected -> EndProof.CHANGED
                    total == done -> EndProof.COMPLETE
                    total > done -> EndProof.MORE
                    else -> EndProof.SHRUNK
                }
            }
            206 -> {
                val r = parse(contentRange) ?: return EndProof.ERROR
                if (r.start == done && r.end >= r.start) EndProof.MORE else EndProof.ERROR
            }
            200 -> when {
                otherVersion -> EndProof.UNPROVEN
                expected > 0L && contentLength in 0 until expected -> EndProof.SHRUNK
                expected > 0L && contentLength > expected -> EndProof.CHANGED
                contentLength == done -> EndProof.COMPLETE
                contentLength > done -> EndProof.MORE
                else -> EndProof.UNPROVEN
            }
            408, 429 -> EndProof.ERROR
            in 400..499 -> EndProof.UNPROVEN
            else -> EndProof.ERROR
        }
    }

    /** v0.36.623 r2 (M-C): tiga hasil probe validator zip lama. */
    enum class ZipProbe { PROVEN, CHANGED, UNCHECKED }

    /**
     * v0.36.623 (M-C) r2: probe satu byte di [probeAt] (byte terakhir entry utuh, atau byte pertama
     * yang belum ada pada entry sebagian) + `If-Range` validator kuat/tanggal membuktikan entry zip
     * lama ([done] byte dari [expected]) masih satu versi dengan server?
     * [ZipProbe.PROVEN] hanya bukti positif: 206 mulai tepat di [probeAt] dengan total persis, atau
     * 200 dengan validator sejenis sama persis dan ukuran persis. Validator lemah wajib sama persis
     * di balasan (header hilang bukan bukti). Validator/total/rentang beda = [ZipProbe.CHANGED]
     * (unduh ulang). 403/410 (alamat mungkin kedaluwarsa), 408/429/5xx = [ZipProbe.UNCHECKED]:
     * gangguan sesaat bukan bukti versi berubah, pemanggil me-retry/refresh dan menghentikan merge
     * bila tetap tidak bisa dicek, bukan mengubah entry sehat jadi "(lama)".
     */
    fun zipProbeVerdict(
        saved: String?, code: Int, contentRange: String?, contentLength: Long,
        done: Long, expected: Long, probeAt: Long, etag: String?, lastModified: String?,
    ): ZipProbe {
        if (saved == null || done <= 0L || expected <= 0L || done > expected) return ZipProbe.CHANGED
        val now = validatorSameKind(saved, etag, lastModified)
        if (now != null && now != saved) return ZipProbe.CHANGED // bukti positif versi berubah, kode apa pun
        return when (code) {
            206 -> {
                val r = parse(contentRange) ?: return ZipProbe.CHANGED
                // 206 menjawab If-Range kuat/tanggal = server sendiri yang membuktikan kecocokan;
                // lemah tidak dikirim If-Range, jadi headernya wajib ada dan sama persis.
                if (r.start == probeAt && r.end >= r.start && r.total == expected && (!isWeak(saved) || now == saved))
                    ZipProbe.PROVEN else ZipProbe.CHANGED
            }
            200 -> if (now == saved && contentLength == expected) ZipProbe.PROVEN else ZipProbe.CHANGED
            403, 410, 408, 429 -> ZipProbe.UNCHECKED
            in 500..599 -> ZipProbe.UNCHECKED
            else -> ZipProbe.CHANGED
        }
    }

    /** Total terbukti dari balasan probe [endProof] yang [EndProof.MORE], 0 kalau server tidak menyebutnya. */
    fun endProofTotal(code: Int, contentRange: String?, contentLength: Long): Long = when (code) {
        416 -> unsatisfiedTotal(contentRange) ?: 0L
        206 -> parse(contentRange)?.total?.takeIf { it > 0L } ?: 0L
        200 -> contentLength.coerceAtLeast(0L)
        else -> 0L
    }
}
