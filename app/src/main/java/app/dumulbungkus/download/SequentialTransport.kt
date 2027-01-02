package app.dumulbungkus.download

import android.util.Log
import app.dumulbungkus.core.BodyVerdict
import app.dumulbungkus.core.CompletionProof
import app.dumulbungkus.core.textCapped
import okhttp3.Call
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.util.Locale

// v0.36.199 (Fase 3b-4): transport sekuensial (satu koneksi, satu respons dialirkan ke EntrySink) dipindah verbatim dari
// ZipDownloader. Hanya tanda tangan, awalan `wire.` dan argumen tunggu yang berubah; isi fungsi sama. Fungsi tunggu/progres/catat
// (waitUntilAllowed, sleepChecked, emit, note, ukur) fungsi bebas internal karena HLS dan chunk paralel yang belum pindah ikut memakainya.
// Hanya PAUSE_LABEL yang internal (dipakai juga awaitNetwork di ZipDownloader); label dan tag lain private di sini.
private const val UKUR = "BungkusUkur"

/** v0.36.677: penerjemah vonis probe ke tabel akibat CompletionProof, dikunci test. */
internal fun ResumeCheck.EndProof.keBukti(): CompletionProof.BuktiAkhir = when (this) {
    ResumeCheck.EndProof.COMPLETE -> CompletionProof.BuktiAkhir.LENGKAP
    ResumeCheck.EndProof.MORE -> CompletionProof.BuktiAkhir.MASIH_ADA
    ResumeCheck.EndProof.SHRUNK -> CompletionProof.BuktiAkhir.MENYUSUT
    ResumeCheck.EndProof.CHANGED -> CompletionProof.BuktiAkhir.BERUBAH
    ResumeCheck.EndProof.UNPROVEN -> CompletionProof.BuktiAkhir.TAK_TERBUKTI
    ResumeCheck.EndProof.ERROR -> CompletionProof.BuktiAkhir.GALAT
}

/**
 * Catatan ukur kecepatan (langkah ukur v0.31.2, sementara): satu baris `U <jenis> i=<ke>/<total> ... n=<nama>` per
 * kejadian di logcat dengan tag [UKUR], dibaca dan dirangkum oleh `tes ukur`. Dibuang setelah ambang chip Melambat ketemu.
 */
internal fun ukur(c: Ctx, e: Entry, kind: String, extra: String) {
    Log.i(UKUR, "U $kind i=${c.index}/${c.total} $extra n=${e.name}")
}

/** Catat alasan gagal (digabung kalau ada lebih dari satu request pada percobaan yang sama). */
internal fun note(e: Entry, tag: String, msg: String) {
    val line = "$tag: $msg"
    e.lastError = if (e.lastError.isEmpty()) line else e.lastError + "; " + line
}

/**
 * v0.36.686: ringkasan diagnosa balasan gagal untuk alasan gagal di kartu Antrean/`_gagal.txt`.
 * Hanya host, status, jumlah nama/entri Cookie yang benar-benar ada di request tiap hop,
 * ada/tidaknya Accept/Sec-Fetch-*, kelas Accept-Encoding, dan media type akhir tanpa parameter.
 * Path, query, fragment, userinfo, nama/nilai cookie, dan nilai header lain tidak pernah dibaca
 * untuk keluaran ini, jadi aman ditempel ke alasan gagal tab biasa maupun penyamaran. Request
 * dibaca dari `networkResponse` bila ada: `Response.request` adalah request sebelum interceptor
 * jaringan, sedangkan request pada `networkResponse` adalah yang benar-benar terkirim sesudah
 * header jaringan ditambah dan header rahasia dibuang RedirectGuard, sehingga penurunan jumlah
 * cookie di hop redirect terlihat apa adanya. Tanpa `networkResponse` (mis. balasan cache),
 * request luar dipakai sebagai cadangan.
 */
internal object DownloadDiag {
    fun ringkas(r: Response): String {
        val hops = ArrayList<Response>()
        var cur: Response? = r
        while (cur != null) {
            hops += cur
            cur = cur.priorResponse
        }
        hops.reverse()
        val chain = hops.mapIndexed { i, hop -> hop(i + 1, hop) }.joinToString(" -> ")
        return "diag686[$chain; ct=${contentType(r.header("Content-Type"))}]"
    }

    private fun hop(n: Int, r: Response): String {
        // networkResponse.request = request terkirim; r.request belum melewati interceptor jaringan.
        val req = (r.networkResponse ?: r).request
        val cookieNames = req.headers("Cookie").flatMap { it.split(';') }.mapNotNull { pair ->
            val p = pair.trim()
            val eq = p.indexOf('=')
            if (eq <= 0) null else p.substring(0, eq).trim().takeIf { it.isNotEmpty() }
        }
        val accept = if (req.header("Accept") != null) 1 else 0
        val secFetch = if (req.headers.names().any { it.startsWith("Sec-Fetch-", ignoreCase = true) }) 1 else 0
        val encoding = when (req.header("Accept-Encoding")?.trim()?.lowercase(Locale.ROOT)) {
            null -> "-"
            "identity" -> "identity"
            "gzip" -> "gzip"
            else -> "lain"
        }
        return "$n:${req.url.host.take(96)} ${r.code} cookie=${cookieNames.toSet().size}/${cookieNames.size} " +
            "accept=$accept secFetch=$secFetch encoding=$encoding"
    }

    /** Media type saja: parameter (charset/nama/token) dibuang, bentuk tak dikenal jadi `lain`. */
    fun contentType(raw: String?): String {
        val type = raw.orEmpty().substringBefore(';').trim().lowercase(Locale.ROOT)
        if (type.isEmpty()) return "-"
        val valid = type.length <= 64 && type.matches(Regex("[a-z0-9!#$&^_.+-]+/[a-z0-9!#$&^_.+-]+"))
        return if (valid) type else "lain"
    }
}

/**
 * Satu bundel [wire] (koneksi + penghitung) dan [isPaused] (kebijakan dari service, lambda konstruktor ZipDownloader sehingga tidak
 * menangkap keadaan basi) untuk semua transport; sekarang baru jalur sekuensial.
 */
internal class SequentialTransport(
    private val wire: EngineWire,
    private val isPaused: () -> Boolean,
    private val labels: ProgressLabels = ProgressLabels(),
) {
    /** Alirkan isi respons ke zip. Mengembalikan hasilnya; error tulis ke zip dilempar ke atas. */
    fun pump(c: Ctx, req: Request, e: Entry, tag: String, explainHtml: ((String) -> String)? = null, followHtml: ((String, String) -> String?)? = null): Pump {
        val call = wire.client.newCall(req)
        wire.activeCalls.add(call) // didaftarkan dulu, jadi Jeda/Batal yang datang saat menghubungi server ikut memutusnya
        try {
            return pumpCall(c, call, e, tag, explainHtml, followHtml)
        } finally {
            wire.activeCalls.remove(call)
        }
    }

    private fun pumpCall(c: Ctx, call: Call, e: Entry, tag: String, explainHtml: ((String) -> String)?, followHtml: ((String, String) -> String?)?): Pump {
        c.check()
        if (isPaused()) return Pump.PAUSED
        val resp = try {
            call.execute()
        } catch (ex: IOException) {
            if (isPaused()) return Pump.PAUSED
            note(e, tag, "${ex.javaClass.simpleName} ${ex.message.orEmpty()}".trim())
            return Pump.BAD
        }

        // v0.36.813: halaman web dari sumber ber-[followHtml] ditangani SEBELUM penilaian lanjutan di bawah. Halaman itu
        // 200 tanpa validator, jadi kalau sampai ke sana .part dianggap basi dan hitungannya kembali ke nol.
        if (followHtml != null && resp.isSuccessful &&
            BodyVerdict.classify(resp.code, resp.header("Content-Type"), konteks = BodyVerdict.Konteks.PLAIN, explainAda = explainHtml != null) == BodyVerdict.Halaman
        ) {
            val page = resp.use {
                try {
                    it.body?.textCapped(256 * 1024).orEmpty() // v0.36.825: form bisa di luar 20 KB pertama
                } catch (_: IOException) {
                    ""
                }
            }
            val next = followHtml(page, call.request().url.toString())
            if (next == null) {
                note(e, tag, explainHtml!!(page) + " " + DownloadDiag.ringkas(resp))
                return Pump.BAD
            }
            // Range, If-Range, dan header lain sama; cukup sekali: halaman kedua hanya dicatat
            return pump(c, call.request().newBuilder().url(next).build(), e, tag, explainHtml) { _, _ -> null }
        }

        var result = Pump.BAD
        resp.use { r ->
            val body = r.body
            val resuming = e.done > 0L
            // lanjutan harus dijawab 206. Kalau server mengabaikan Range dan membalas 200 (file dari awal),
            // bagian yang sudah ada dilewati dulu supaya tidak tertempel dua kali.
            val skip = if (resuming && r.code == 200) e.done else 0L
            // v0.36.592 (M11 sisa): lanjutan dijawab 416 = server menyatakan byte yang diminta sudah
            // melewati akhir file. Itu bukti akhir hanya kalau totalnya persis byte yang sudah ada
            // (sisa sesi lalu ternyata sudah penuh tapi ukurannya tidak pernah diketahui); total lebih
            // besar = masih ada isi, lebih kecil = versi menyusut, tanpa total = tidak terbukti.
            if (resuming && r.code == 416) {
                // v0.36.600: validator lemah tidak ada di If-Range, jadi ambil dari catatan entry
                // (hanya sumber pemiliknya) supaya 416 ber-ETag lemah berubah tidak diresmikan.
                val saved416 = e.validator?.takeIf { ResumeCheck.sameValidatorSource(e.validatorSource, tag) }
                    ?: call.request().header("If-Range")
                val proof = ResumeCheck.endProof(416, r.header("Content-Range"), body?.contentLength() ?: -1L, e.done, saved416, r.header("ETag"), r.header("Last-Modified"), e.expected)
                // v0.36.600 r2: sisa penuh seukuran rencana + 416 tanpa total tidak membuktikan apa-apa
                // (validator beda sudah jadi CHANGED di atas). Diresmikan seperti probe akhir, jangan
                // FATAL selamanya: server yang sama akan menjawab sama di setiap sesi.
                // v0.36.677: akibat 416 satu pintu CompletionProof.sesudah416 (sisa penuh
                // seukuran rencana + tak terbukti tetap diresmikan di tabelnya).
                when (CompletionProof.sesudah416(proof.keBukti(), e.open, e.expected, e.done)) {
                    CompletionProof.Aksi416.SELESAI -> {
                        if (!e.open) {
                            try {
                                c.sink.begin(e.name, e.done)
                            } catch (x: ResumeLostException) {
                                note(e, tag, "sisa unduhan hilang: ${x.message}")
                                e.done = 0L
                                return@use
                            }
                            e.open = true
                        }
                        e.expected = e.done
                        result = Pump.COMPLETE
                    }
                    CompletionProof.Aksi416.PUTUS -> {
                        val total = ResumeCheck.endProofTotal(416, r.header("Content-Range"), -1L)
                        if (total > 0L && e.expected == 0L) e.expected = total
                        note(e, tag, "server masih punya isi sesudah byte ${e.done} dari $total byte")
                        result = Pump.INTERRUPTED
                    }
                    CompletionProof.Aksi416.ULANG_NOL_BUANG_VALIDATOR, CompletionProof.Aksi416.FATAL -> {
                        // sisa belum terbuka bisa diulang dari awal; byte yang sudah masuk sink tidak bisa dipotong
                        note(e, tag, if (proof == ResumeCheck.EndProof.SHRUNK) {
                            "file di server menyusut di bawah " + if (e.expected > 0L) "ukuran rencana (${e.expected} byte)" else "byte yang sudah ada (${e.done} byte)"
                        } else "lanjutan ditolak: validator file berubah")
                        if (!e.open) {
                            e.done = 0L
                            e.validator = null
                            e.validatorSource = null
                            c.sink.saveValidator(e.name, null, null)
                            result = Pump.BAD
                        } else result = Pump.FATAL
                    }
                    CompletionProof.Aksi416.FATAL_TAK_TERBUKTI -> {
                        note(e, tag, "akhir file tidak terbukti: server menjawab 416 tanpa ukuran file")
                        result = Pump.FATAL
                    }
                }
                return@use
            }
            val okCode = if (!resuming) r.isSuccessful else (r.code == 206 || r.code == 200)
            if (!okCode || body == null) {
                var why = "HTTP ${r.code}" + if (resuming) " (minta lanjut dari byte ${e.done})" else ""
                // sumber yang memeriksa (Drive): halaman galatnya memuat alasan (tidak publik, dihapus, kuota)
                if (body != null && BodyVerdict.classify(r.code, r.header("Content-Type"), konteks = BodyVerdict.Konteks.PLAIN, explainAda = explainHtml != null) == BodyVerdict.Halaman) {
                    val page = try {
                        body.textCapped()
                    } catch (_: IOException) {
                        ""
                    }
                    why += ": " + explainHtml!!(page)
                }
                ukur(c, e, "bad", "code=${r.code} ra=${r.header("Retry-After") ?: "-"} resume=${if (resuming) 1 else 0}")
                if (LinkRefresh.isExpiry(r.code)) e.sawExpiry = true
                note(e, tag, why + " " + DownloadDiag.ringkas(r))
                return@use
            }

            // v0.36.104: lanjutan harus terbukti sambungan dari byte yang sudah ada: awal, akhir, dan total Content-Range, panjang
            // badan, dan (kalau server mengirim ulang dari awal) ukuran file harus cocok. Belum ada yang tertulis di sesi ini
            // (.part dari sesi lalu): bagian lama dianggap basi dan file diulang dari awal; kalau sudah menulis, hanya gagal.
            // v0.36.587 (M11): validator versi byte lama wajib cocok sebelum satu byte pun disambung.
            // Ukuran sama tidak membuktikan versi sama. Belum terbuka = ulang dari awal; sudah terbuka
            // (entry zip salinan lama / byte sesi ini) = gagal terang, jangan sambung campuran.
            val ifRange = call.request().header("If-Range")
            // v0.36.594: validator lemah tidak dikirim If-Range, tapi tetap dibandingkan di sini;
            // hanya sumber pemiliknya yang boleh dinilai, sumber lain tidak ditebak.
            val savedValidator = ifRange ?: e.validator?.takeIf {
                ResumeCheck.isWeak(it) && ResumeCheck.sameValidatorSource(e.validatorSource, tag)
            }
            if (resuming && savedValidator != null) {
                val problem = ResumeCheck.validatorProblem(savedValidator, r.code, r.header("ETag"), r.header("Last-Modified"))
                if (problem != null) {
                    ukur(c, e, "bad", "code=${r.code} want=${e.done} why=$problem")
                    note(e, tag, "lanjutan ditolak: $problem")
                    // v0.36.677: akibat masalah validator satu pintu CompletionProof.masalahResume
                    if (CompletionProof.masalahResume(CompletionProof.JenisMasalah.VALIDATOR, e.open) ==
                        CompletionProof.AksiMasalah.ULANG_NOL_BUANG_VALIDATOR
                    ) {
                        e.done = 0L
                        e.validator = null
                        e.validatorSource = null
                        c.sink.saveValidator(e.name, null, null)
                    } else {
                        result = Pump.FATAL
                    }
                    return@use
                }
            }
            // v0.36.624: 206 segar tak diminta dinilai sebelum validator ditangkap/byte ditulis;
            // slice mulai bukan 0 bukan file utuh. BAD: percobaan berikut meminta lagi.
            if (!resuming) {
                val fresh = ResumeCheck.freshProblem(r.code, r.header("Content-Range"), body.contentLength(), e.expected)
                if (fresh != null) {
                    ukur(c, e, "bad", "code=${r.code} cr=${r.header("Content-Range")} why=$fresh")
                    note(e, tag, "balasan 206 tidak diminta ditolak: $fresh")
                    // v0.36.677: 206 segar = BURUK tanpa reset, satu pintu masalahResume
                    if (CompletionProof.masalahResume(CompletionProof.JenisMasalah.SEGAR, e.open) ==
                        CompletionProof.AksiMasalah.FATAL
                    ) result = Pump.FATAL
                    return@use
                }
            }
            if (resuming) {
                val problem = ResumeCheck.resumeProblem(r.code, r.header("Content-Range"), body.contentLength(), e.done, e.expected)
                if (problem != null) {
                    ukur(c, e, "bad", "code=${r.code} cr=${r.header("Content-Range")} want=${e.done} why=$problem")
                    note(e, tag, "lanjutan ditolak: $problem")
                    // v0.36.677: masalah rentang sink tertutup nolkan byte saja, validator
                    // dipertahankan; sink terbuka tetap BURUK (result awal), bukan FATAL.
                    if (CompletionProof.masalahResume(CompletionProof.JenisMasalah.RENTANG, e.open) ==
                        CompletionProof.AksiMasalah.ULANG_NOL_SAJA
                    ) e.done = 0L
                    return@use
                }
            }

            // sumber yang memeriksa: halaman web (peringatan, kuota, tidak publik) bukan file, jangan ditulis ke zip
            if (BodyVerdict.classify(r.code, r.header("Content-Type"), konteks = BodyVerdict.Konteks.PLAIN, explainAda = explainHtml != null) == BodyVerdict.Halaman) {
                val page = try {
                    body.textCapped()
                } catch (_: IOException) {
                    ""
                }
                note(e, tag, explainHtml!!(page) + " " + DownloadDiag.ringkas(r))
                return@use
            }

            // v0.36.592: total terbukti dari header diadopsi kapan pun ukuran rencana belum diketahui,
            // bukan hanya dari nol. Lanjutan 206 yang rentangnya lebih pendek dari totalnya dulu
            // dinyatakan COMPLETE di EOF karena expected tetap 0; sekarang EOF di bawah total =
            // INTERRUPTED dan percobaan berikut melanjutkan sisanya.
            if (e.expected == 0L) {
                e.expected = if (r.code == 206) {
                    ResumeCheck.parse(r.header("Content-Range"))?.total?.takeIf { it > 0L } ?: 0L
                } else {
                    body.contentLength().coerceAtLeast(0L)
                }
            }

            // v0.36.570 (NB-L1): Content-Length sudah melewati rencana = tolak sebelum satu byte pun ditulis
            if (!resuming && e.expected > 0L && body.contentLength() > e.expected) {
                note(e, tag, "server mengirim lebih dari ukuran rencana (${e.expected} byte)")
                result = Pump.FATAL
                return@use
            }

            // v0.36.679: validator ditangkap sesudah vonis halaman dan cek oversize header.
            // Balasan yang ditolak (halaman galat / lebih besar dari rencana) tidak boleh
            // meninggalkan label versinya untuk byte percobaan berikutnya.
            if (e.done == 0L) {
                e.validator = ResumeCheck.validator(r.header("ETag"), r.header("Last-Modified"))
                e.validatorSource = tag
                c.sink.saveValidator(e.name, e.validator, tag)
            }

            val input = body.byteStream()
            ukur(c, e, "resp", "code=${r.code} len=${body.contentLength()} done=${e.done} ra=${r.header("Retry-After") ?: "-"} tag=$tag")

            var toSkip = skip
            var lastSkipEmit = 0L
            while (toSkip > 0) {
                c.check()
                waitUntilAllowed(c, e, wire, isPaused, labels)
                val n = try {
                    input.read(c.buf, 0, minOf(c.buf.size.toLong(), toSkip).toInt()).also { wire.pulled(it) }
                } catch (ex: IOException) {
                    if (isPaused()) {
                        result = Pump.PAUSED
                        return@use
                    }
                    note(e, tag, "putus saat melewati bagian lama: ${ex.message.orEmpty()}".trim())
                    return@use
                }
                if (n == -1) {
                    note(e, tag, "respons lebih pendek dari bagian yang sudah ada")
                    return@use
                }
                toSkip -= n
                val now = System.currentTimeMillis()
                if (now - lastSkipEmit > 500) {
                    lastSkipEmit = now
                    c.onProgress(
                        ZipProgress(
                            index = c.index,
                            total = c.total,
                            name = labels.skipExisting,
                            fileBytes = skip - toSkip,
                            fileTotal = skip,
                            overallBytes = c.completedBefore + e.done,
                            overallTotal = c.overallTotal,
                        ),
                    )
                }
            }

            if (!e.open) {
                try {
                    c.sink.begin(e.name, e.done)
                } catch (x: ResumeLostException) {
                    note(e, tag, "sisa unduhan hilang: ${x.message}")
                    e.done = 0L // diulang dari awal di percobaan berikutnya
                    return@use
                }
                e.open = true
            }

            var lastEmit = 0L
            val t0 = System.currentTimeMillis()
            val b0 = e.done
            var lastS = t0
            var lastSB = e.done
            while (true) {
                c.check()
                if (isPaused()) {
                    result = Pump.PAUSED // tutup koneksi; setelah dilanjutkan, minta lagi dari byte terakhir
                    return@use
                }
                waitUntilAllowed(c, e, wire, isPaused, labels)
                val n = try {
                    input.read(c.buf).also { wire.pulled(it) }
                } catch (ex: IOException) {
                    if (isPaused()) {
                        result = Pump.PAUSED // koneksi sengaja diputus karena Jeda
                        return@use
                    }
                    ukur(c, e, "cut", "b=${e.done - b0} ms=${System.currentTimeMillis() - t0} why=${ex.javaClass.simpleName}")
                    note(e, tag, "putus di tengah: ${ex.message.orEmpty()}".trim())
                    result = Pump.INTERRUPTED // putus di tengah, akan dilanjutkan
                    return@use
                }
                if (n == -1) break
                // v0.36.562 (M11): ukuran rencana diketahui tapi server mengirim lebih banyak = ini bukan file yang
                // direncanakan (versi lain, badan galat HTTP 200). Dulu kelebihannya ikut tertulis dan EOF dinyatakan
                // COMPLETE. Potongan yang melewati batas tidak ditulis sama sekali (menulis sampai pas batas akan
                // membuat sisa .part tampak utuh pada percobaan berikut), percobaan ini gagal.
                if (e.expected > 0L && e.done + n > e.expected) {
                    ukur(c, e, "bad", "oversize done=${e.done} n=$n exp=${e.expected}")
                    note(e, tag, "server mengirim lebih dari ukuran rencana (${e.expected} byte)")
                    result = Pump.FATAL // mengulang akan ketemu file yang sama; alasannya jangan tertimpa penolakan resume
                    return@use
                }
                c.sink.write(c.buf, 0, n)
                e.done += n
                val now = System.currentTimeMillis()
                if (now - lastS >= 2000) {
                    ukur(c, e, "samp", "b=${e.done} ms=${now - t0} bps=${(e.done - lastSB) * 1000 / (now - lastS)}")
                    lastS = now
                    lastSB = e.done
                }
                if (now - lastEmit > 200) {
                    lastEmit = now
                    emit(c, e)
                }
            }
            ukur(c, e, "end", "b=${e.done - b0} ms=${System.currentTimeMillis() - t0} exp=${e.expected}")
            // v0.36.562 (M11): lengkap hanya kalau persis ukuran rencana (kelebihan sudah ditolak di atas; done yang
            // sejak awal lebih besar dari rencana juga bukan lengkap).
            // v0.36.592 (M11 sisa): ukuran tidak diketahui bukan lagi EOF bersih = lengkap. Terminator
            // chunked yang dikirim server lebih awal tidak terbedakan dari file yang memang segitu,
            // jadi akhir file dibuktikan lewat probe Range dari byte terakhir (lihat [probeEnd]);
            // tidak terbukti = gagal terang, byte yang sudah tertulis tetap di .part/entry.
            result = when (CompletionProof.eofPlain(e.expected, e.done)) {
                CompletionProof.AksiEof.SELESAI -> Pump.COMPLETE
                CompletionProof.AksiEof.PUTUS -> {
                    note(e, tag, "data berhenti di ${e.done} dari ${e.expected} byte")
                    Pump.INTERRUPTED
                }
                CompletionProof.AksiEof.PROBE_AKHIR -> probeEnd(c, call, e, tag, explainHtml)
            }
        }
        return result
    }

    /**
     * v0.36.592 (M11 sisa): cari bukti bahwa EOF bersih tanpa ukuran yang diketahui ternyata terlalu dini.
     * Satu permintaan `Range: bytes=<done>-<done>` (+ `If-Range` validator byte lama, hanya ke sumber
     * pemiliknya) dinilai [ResumeCheck.endProof]: terbukti habis atau tidak terbukti apa-apa = COMPLETE
     * (terminator chunked tetap penanda akhir yang sah; banyak server mengabaikan Range atau memberi
     * link sekali pakai); masih ada isi = INTERRUPTED dengan total terbukti diadopsi supaya percobaan
     * berikut melanjutkan sisanya; menyusut/berubah = FATAL, byte tertulis tidak dibuang. Galat
     * jaringan/sementara = INTERRUPTED, percobaan berikut meminta Range dari byte yang sama.
     */
    private fun probeEnd(c: Ctx, call: Call, e: Entry, tag: String, explainHtml: ((String) -> String)? = null): Pump {
        c.check()
        if (isPaused()) return Pump.PAUSED
        val req = call.request().newBuilder()
            .header("Range", "bytes=${e.done}-${e.done}")
            .apply {
                val v = ResumeCheck.ifRangeValidator(e.validator)
                if (v != null && ResumeCheck.sameValidatorSource(e.validatorSource, tag)) header("If-Range", v)
                else removeHeader("If-Range")
            }
            .build()
        val probe = wire.client.newCall(req)
        wire.activeCalls.add(probe)
        try {
            val resp = try {
                probe.execute()
            } catch (ex: IOException) {
                if (isPaused()) return Pump.PAUSED
                note(e, tag, "akhir file belum terbukti: probe gagal (${ex.javaClass.simpleName} ${ex.message.orEmpty()})".trim())
                return Pump.INTERRUPTED
            }
            resp.use { r ->
                val cr = r.header("Content-Range")
                val cl = r.body?.contentLength() ?: -1L
                val saved = if (e.validator != null && ResumeCheck.sameValidatorSource(e.validatorSource, tag)) e.validator else null
                // halaman web dari sumber yang memeriksa bukan isi file: panjangnya tidak dinilai
                val page = r.isSuccessful && BodyVerdict.classify(r.code, r.header("Content-Type"), konteks = BodyVerdict.Konteks.PLAIN, explainAda = explainHtml != null) == BodyVerdict.Halaman
                val proof = if (page) ResumeCheck.EndProof.UNPROVEN else ResumeCheck.endProof(r.code, cr, cl, e.done, saved, r.header("ETag"), r.header("Last-Modified"), e.expected)
                ukur(c, e, "probe", "code=${r.code} cr=$cr cl=$cl done=${e.done} proof=$proof")
                return when (CompletionProof.sesudahProbe(proof.keBukti())) {
                    CompletionProof.AksiProbe.SELESAI -> {
                        e.expected = e.done
                        Pump.COMPLETE
                    }
                    CompletionProof.AksiProbe.PUTUS_ADOPSI_TOTAL -> {
                        val total = ResumeCheck.endProofTotal(r.code, cr, cl)
                        if (total > 0L) e.expected = total
                        note(e, tag, "server masih punya isi sesudah byte ${e.done}" + if (total > 0L) " dari $total byte" else "")
                        Pump.INTERRUPTED
                    }
                    CompletionProof.AksiProbe.FATAL_MENYUSUT -> {
                        note(e, tag, "file di server menyusut di bawah " + if (e.expected > 0L) "ukuran rencana (${e.expected} byte)" else "byte yang sudah ada (${e.done} byte)")
                        Pump.FATAL
                    }
                    CompletionProof.AksiProbe.FATAL_BERUBAH -> {
                        note(e, tag, "lanjutan ditolak: validator file berubah")
                        Pump.FATAL
                    }
                    CompletionProof.AksiProbe.PUTUS_GALAT -> {
                        note(e, tag, "akhir file belum terbukti: probe dijawab HTTP ${r.code}")
                        Pump.INTERRUPTED
                    }
                }
            }
        } finally {
            wire.activeCalls.remove(probe)
        }
    }
}

/** Tahan unduhan selama dijeda user atau [Ctx.allowed] false (mis. menunggu Wi-Fi). Tetap bisa dibatalkan. */
internal fun waitUntilAllowed(c: Ctx, e: Entry, wire: EngineWire, isPaused: () -> Boolean, labels: ProgressLabels = ProgressLabels()) {
    if (!isPaused() && c.allowed()) return
    wire.quiet { waitLoop(c, e, isPaused, labels) }
}

/** v0.36.150: tidur [ms] dalam irisan 500 ms. Batal dilempar [Ctx.check]; Jeda memutus tunggu (true). */
internal fun sleepChecked(c: Ctx, ms: Long, isPaused: () -> Boolean): Boolean {
    val until = System.currentTimeMillis() + ms
    while (true) {
        c.check()
        if (isPaused()) return true
        val left = until - System.currentTimeMillis()
        if (left <= 0L) return false
        Thread.sleep(minOf(500L, left))
    }
}

private fun waitLoop(c: Ctx, e: Entry, isPaused: () -> Boolean, labels: ProgressLabels) {
    while (isPaused() || !c.allowed()) {
        c.check()
        c.onProgress(
            ZipProgress(
                index = c.index,
                total = c.total,
                name = if (isPaused()) labels.paused else labels.waitWifi,
                fileBytes = e.done,
                fileTotal = e.expected,
                overallBytes = c.completedBefore + e.done,
                overallTotal = c.overallTotal,
            ),
        )
        Thread.sleep(500)
    }
}

internal fun emit(c: Ctx, e: Entry) {
    c.onProgress(
        ZipProgress(
            index = c.index,
            total = c.total,
            name = e.name,
            fileBytes = e.done + e.ahead,
            fileTotal = e.expected,
            overallBytes = c.completedBefore + e.done + e.ahead,
            overallTotal = c.overallTotal,
        ),
    )
}
