package app.dumulbungkus.download

import android.util.Log
import app.dumulbungkus.core.textCapped
import okhttp3.Call
import okhttp3.Request
import java.io.IOException

// v0.36.199 (Fase 3b-4): transport sekuensial (satu koneksi, satu respons dialirkan ke EntrySink) dipindah verbatim dari
// ZipDownloader. Hanya tanda tangan, awalan `wire.` dan argumen tunggu yang berubah; isi fungsi sama. Fungsi tunggu/progres/catat
// (waitUntilAllowed, sleepChecked, emit, note, ukur) fungsi bebas internal karena HLS dan chunk paralel yang belum pindah ikut memakainya.
// Hanya PAUSE_LABEL yang internal (dipakai juga awaitNetwork di ZipDownloader); label dan tag lain private di sini.
private const val UKUR = "BungkusUkur"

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
 * Satu bundel [wire] (koneksi + penghitung) dan [isPaused] (kebijakan dari service, lambda konstruktor ZipDownloader sehingga tidak
 * menangkap keadaan basi) untuk semua transport; sekarang baru jalur sekuensial.
 */
internal class SequentialTransport(
    private val wire: EngineWire,
    private val isPaused: () -> Boolean,
    private val labels: ProgressLabels = ProgressLabels(),
) {
    /** Alirkan isi respons ke zip. Mengembalikan hasilnya; error tulis ke zip dilempar ke atas. */
    fun pump(c: Ctx, req: Request, e: Entry, tag: String, explainHtml: ((String) -> String)? = null): Pump {
        val call = wire.client.newCall(req)
        wire.activeCalls.add(call) // didaftarkan dulu, jadi Jeda/Batal yang datang saat menghubungi server ikut memutusnya
        try {
            return pumpCall(c, call, e, tag, explainHtml)
        } finally {
            wire.activeCalls.remove(call)
        }
    }

    private fun pumpCall(c: Ctx, call: Call, e: Entry, tag: String, explainHtml: ((String) -> String)? = null): Pump {
        c.check()
        if (isPaused()) return Pump.PAUSED
        val resp = try {
            call.execute()
        } catch (ex: IOException) {
            if (isPaused()) return Pump.PAUSED
            note(e, tag, "${ex.javaClass.simpleName} ${ex.message.orEmpty()}".trim())
            return Pump.BAD
        }

        var result = Pump.BAD
        resp.use { r ->
            val body = r.body
            val resuming = e.done > 0L
            // lanjutan harus dijawab 206. Kalau server mengabaikan Range dan membalas 200 (file dari awal),
            // bagian yang sudah ada dilewati dulu supaya tidak tertempel dua kali.
            val skip = if (resuming && r.code == 200) e.done else 0L
            val okCode = if (!resuming) r.isSuccessful else (r.code == 206 || r.code == 200)
            if (!okCode || body == null) {
                var why = "HTTP ${r.code}" + if (resuming) " (minta lanjut dari byte ${e.done})" else ""
                // sumber yang memeriksa (Drive): halaman galatnya memuat alasan (tidak publik, dihapus, kuota)
                if (explainHtml != null && body != null && (r.header("Content-Type") ?: "").startsWith("text/html", ignoreCase = true)) {
                    val page = try {
                        body.textCapped()
                    } catch (_: IOException) {
                        ""
                    }
                    why += ": " + explainHtml(page)
                }
                ukur(c, e, "bad", "code=${r.code} ra=${r.header("Retry-After") ?: "-"} resume=${if (resuming) 1 else 0}")
                if (LinkRefresh.isExpiry(r.code)) e.sawExpiry = true
                note(e, tag, why)
                return@use
            }

            // v0.36.104: lanjutan harus terbukti sambungan dari byte yang sudah ada: awal, akhir, dan total Content-Range, panjang
            // badan, dan (kalau server mengirim ulang dari awal) ukuran file harus cocok. Belum ada yang tertulis di sesi ini
            // (.part dari sesi lalu): bagian lama dianggap basi dan file diulang dari awal; kalau sudah menulis, hanya gagal.
            // v0.36.587 (M11): validator versi byte lama wajib cocok sebelum satu byte pun disambung.
            // Ukuran sama tidak membuktikan versi sama. Belum terbuka = ulang dari awal; sudah terbuka
            // (entry zip salinan lama / byte sesi ini) = gagal terang, jangan sambung campuran.
            val ifRange = call.request().header("If-Range")
            if (resuming && ifRange != null) {
                val problem = ResumeCheck.validatorProblem(ifRange, r.code, r.header("ETag"), r.header("Last-Modified"))
                if (problem != null) {
                    ukur(c, e, "bad", "code=${r.code} want=${e.done} why=$problem")
                    note(e, tag, "lanjutan ditolak: $problem")
                    if (!e.open) {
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
            if (e.done == 0L) {
                e.validator = ResumeCheck.validator(r.header("ETag"), r.header("Last-Modified"))
                e.validatorSource = tag
                c.sink.saveValidator(e.name, e.validator, tag)
            }

            if (resuming) {
                val problem = ResumeCheck.resumeProblem(r.code, r.header("Content-Range"), body.contentLength(), e.done, e.expected)
                if (problem != null) {
                    ukur(c, e, "bad", "code=${r.code} cr=${r.header("Content-Range")} want=${e.done} why=$problem")
                    note(e, tag, "lanjutan ditolak: $problem")
                    if (!e.open) e.done = 0L
                    return@use
                }
            }

            // sumber yang memeriksa: halaman web (peringatan, kuota, tidak publik) bukan file, jangan ditulis ke zip
            if (explainHtml != null && (r.header("Content-Type") ?: "").startsWith("text/html", ignoreCase = true)) {
                val page = try {
                    body.textCapped()
                } catch (_: IOException) {
                    ""
                }
                note(e, tag, explainHtml(page))
                return@use
            }

            if (e.done == 0L && e.expected == 0L) {
                e.expected = body.contentLength().coerceAtLeast(0L)
            }

            // v0.36.570 (NB-L1): Content-Length sudah melewati rencana = tolak sebelum satu byte pun ditulis
            if (!resuming && e.expected > 0L && body.contentLength() > e.expected) {
                note(e, tag, "server mengirim lebih dari ukuran rencana (${e.expected} byte)")
                result = Pump.FATAL
                return@use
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
            // sejak awal lebih besar dari rencana juga bukan lengkap). Ukuran tidak diketahui: EOF bersih = lengkap.
            result = if (e.expected == 0L || e.done == e.expected) {
                Pump.COMPLETE
            } else {
                note(e, tag, "data berhenti di ${e.done} dari ${e.expected} byte")
                Pump.INTERRUPTED
            }
        }
        return result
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
