package app.dumulbungkus.download

import android.util.Log
import app.dumulbungkus.core.BodyVerdict
import app.dumulbungkus.core.DashMark
import app.dumulbungkus.core.DownloadSource
import app.dumulbungkus.media.HlsBudget
import app.dumulbungkus.media.HlsIndex
import app.dumulbungkus.media.HlsIo
import app.dumulbungkus.media.HlsLoader
import app.dumulbungkus.media.HlsMedia
import app.dumulbungkus.media.HlsUnit
import app.dumulbungkus.media.HlsVtt
import app.dumulbungkus.media.ResponseTooLargeException
import okhttp3.Call
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import javax.crypto.Cipher
import javax.crypto.CipherInputStream
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

// v0.36.204 (Fase 3b-6): transport HLS/VTT (satu file dari playlist: potongan diambil, dibuka kalau AES-128, disambung berurutan,
// satu atau beberapa koneksi) dipindah verbatim dari ZipDownloader: `pumpHls`, `pumpVtt`, `hlsUnit`, `hlsParallel`, `hlsFetchUnit`,
// `hlsGet`, `checkUnitRange`, `skipFully`, beserta `HlsLimit`/`HlsTooBig`/`HlsFatal` dan konstanta HLS_*. Hanya tanda tangan dan
// awalan `wire.` yang berubah (`client`/`activeCalls`/`pulled` jadi `wire.`; `rateLimiter`/`abortActive` jadi lambda konstruktor);
// isi fungsi sama, komentar ikut. `hlsConnections` (keputusan berapa koneksi) tetap di ZipDownloader karena memegang
// `parallelConnections` dan `Extractor`, sama seperti `connectionsFor`. `RateLimiter` tidak disentuh.

private const val HLS_UNIT_TRIES = 3 // percobaan per potongan HLS sebelum percobaan file diulang dari playlist
private const val HLS_PAUSED = -2L // hasil hlsUnit: dijeda
private const val HLS_PLAYLIST_MAX = 8L * 1024 * 1024
private const val VTT_MAX_UNITS = 5000 // v0.36.132: subtitle film panjang bisa ratusan potongan
private const val HLS_KEY_MAX = 4096L
private const val HLS_UNIT_GUESS_BYTES = 2L * 1024 * 1024 // v0.36.111: perkiraan awal potongan HLS yang ukurannya belum diketahui
private val HLS_BUDGET = HlsBudget(BUFFER_CAP_BYTES) // v0.36.111: satu anggaran untuk semua jalur HLS paralel (bukan per unduhan)
private const val HLS_UNIT_MAX_BYTES = 24L * 1024 * 1024 // v0.36.8: potongan lebih besar dari ini tidak ditahan di memori (jalur paralel menyerah)

/**
 * Transport HLS/VTT. [wire] = koneksi + penghitung bersama, [isPaused] = kebijakan jeda dari service, [rateLimiter] = pembatas laju
 * pilihan user (dibaca tiap file, null = tanpa batas), [abortActive] = putuskan semua koneksi ZipDownloader.
 */
internal class HlsTransport(
    private val wire: EngineWire,
    private val isPaused: () -> Boolean,
    private val rateLimiter: () -> RateLimiter?,
    private val abortActive: () -> Unit,
    private val labels: ProgressLabels = ProgressLabels(),
) {
    /**
     * v0.36.7: unduh video HLS. Playlist dibaca ([HlsLoader]), lalu tiap potongan (segmen, atau bagian inisialisasi fMP4)
     * diambil berurutan, dibuka kalau AES-128, dan ditulis ke [Ctx.sink] seperti file biasa, jadi Jeda, Batal, zip, folder, dan
     * `.part` bekerja seperti biasa. [Entry.done] selalu = byte yang sudah tertulis di tujuan.
     *
     * Lanjut dari byte [Entry.done] (jeda, putus, atau `.part` dari sesi lalu): ukuran tiap potongan yang sudah selesai dicatat di
     * [HlsIndex], jadi potongan yang seluruhnya sudah tertulis dilewati tanpa mengunduh. Hanya potongan yang memuat byte
     * [Entry.done] diunduh ulang, dan byte di depannya dibuang (kalau enkripsi, setelah dibuka, karena ukuran yang tertulis adalah
     * ukuran hasil buka). Catatan hilang = potongan diunduh dan dihitung ulang sampai [Entry.done] terlewati.
     *
     * v0.36.8: kalau [conns] > 1, potongan diambil beberapa sekaligus ([hlsParallel]) tapi tetap ditulis berurutan, jadi semua
     * aturan Lanjutkan di atas berlaku sama.
     *
     * [RemoteFile.size] di sini hanya perkiraan (laju bit x durasi); ukuran sebenarnya baru ketahuan di ujung, lalu [Entry.expected]
     * disetel ke situ supaya progres berhenti di 100%.
     */
    fun pumpHls(c: Ctx, e: Entry, src: DownloadSource, conns: Int = 1): Pump {
        // v0.36.642: ukuran DASH di Entry.expected adalah total persis hasil probe kedua trek
        // (fetchDash; tidak diketahui = 0), bukan perkiraan laju bit seperti HLS. Ditangkap
        // sebelum apa pun menimpanya, lalu dicocokkan di ujung: trek yang membalas lebih
        // pendek dari probe (termasuk chunked yang ditutup bersih di tengah) dulu diterima
        // utuh dan dilaporkan COMPLETE.
        val dashPlanned = if (src.dash) e.expected else 0L
        // v0.36.646: header + pemilik asal tidak pernah ditimpa hasil saringan. Dulu ownedHeaders
        // menyusut tiap lompatan (master A -> varian CDN B membuang cookie), jadi segmen/kunci yang
        // kembali ke A kehilangan cookie dan 403; sekarang tiap permintaan disaring dari asal.
        val ownedHeaders = src.headers
        val headerOwner = src.headerOwner ?: src.url
        val loaded = if (src.dash) {
            // v0.36.25: tanpa playlist: dua "potongan" tanpa Range (seluruh trek video, lalu seluruh trek suara kalau ada)
            val tracks = ArrayList<HlsUnit>()
            tracks.add(HlsUnit(src.url, 0L, -1L, null, null))
            src.dashAudio?.let { tracks.add(HlsUnit(it, 0L, -1L, null, null)) }
            HlsLoader.Loaded(src.url, HlsMedia(tracks, false, 0.0, null, DashMark.EXT))
        } else try {
            // v0.36.643: alamat final redirect jadi dasar relatif playlist. v0.36.646: header
            // disaring per tujuan dari pemilik asal (headerOwner), bukan dari alamat final:
            // varian di B tanpa cookie, segmen yang kembali ke A tetap membawa cookie.
            HlsLoader.load(src.url) { u ->
                val (bytes, finalUrl) = hlsGet(u, HlsIo.headersFor(ownedHeaders, headerOwner, u), HLS_PLAYLIST_MAX)
                HlsLoader.Fetched(String(bytes, Charsets.UTF_8), finalUrl)
            }
        } catch (ex: IOException) {
            if (isPaused()) return Pump.PAUSED
            note(e, "hls", "playlist: ${ex.message.orEmpty()}".trim())
            return Pump.BAD
        }
        val media = loaded.media
        val problem = media.problem
        if (problem != null) {
            note(e, "hls", problem)
            return Pump.FATAL
        }
        if (media.live) {
            note(e, "hls", "siaran langsung (live) tidak bisa diunduh")
            return Pump.FATAL
        }

        // v0.36.640: identitas playlist terikat byte sesi terbuka. Playlist berubah di tengah
        // sesi (varian terbaik berganti, iklan disisipkan, trek DASH berganti, kunci/IV rotasi)
        // dulu membuang e.done byte playlist baru lalu menyambung ekornya ke prefix lama.
        // Sink terbuka tidak bisa dipotong di sini, jadi gagal terang; sesi baru mulai ulang
        // lewat kunci catatan yang berbeda dan .part lama disisihkan, bukan disambung.
        val resumeIdentity = c.sink.resumeIdentity(e.name)
        // v0.36.660: penyamaran memakai namespace catatan sendiri yang hanya memori
        val privateResume = c.sink.resumePrivate()
        val idxKey = HlsIndex.keyOf(e.name, media.units, resumeIdentity).let { if (privateResume) HlsIndex.privateKey(it) else it }
        // r3: tanda varian master ikut; DASH tidak punya playlist/varian, jadi jalur longgar
        // token path tidak berlaku untuknya (path trek berubah = trek lain, bukan token).
        val tokenKey = HlsIndex.tokenKeyOf(e.name, media.units, resumeIdentity, loaded.variantSign)
        if (e.open && e.done > 0L && e.hlsIdentity != null && e.hlsIdentity != idxKey) {
            // v0.36.640 r2: token CDN di path berganti saat playlist dimuat ulang untuk retry
            // bukan playlist lain selama jumlah/nama/range/IV sama. Catatan dipindah ke kunci
            // baru; CRC prefix di hlsUnit tetap memverifikasi byte batas sebelum ekor ditulis.
            // r3: varian master yang berganti (tanda di tokenKey beda) dan DASH yang path-nya
            // berubah tidak ikut longgar: keduanya FATAL, bukan campuran dua varian/trek.
            if (!src.dash && e.hlsTokenIdentity == tokenKey) {
                HlsIndex.migrate(e.hlsIdentity!!, idxKey, media.units.size)
                e.hlsIdentity = idxKey
            } else {
                note(e, "hls", "playlist berubah di tengah unduhan, sisa tidak disambung ke playlist baru")
                return Pump.FATAL
            }
        }
        if (!e.open || e.done == 0L || e.hlsIdentity == null || e.hlsIdentity == idxKey) {
            e.hlsIdentity = idxKey
            e.hlsTokenIdentity = tokenKey
        }

        // v0.36.132: playlist subtitle WebVTT: potongan kecil, disambung di memori jadi satu file .vtt
        // v0.36.157: nama .vtt juga cukup (segmen subtitle tanpa ekstensi dikira .ts dan dulu disambung mentah, header WEBVTT dobel)
        if (media.ext == "vtt" || e.name.endsWith(".vtt", ignoreCase = true)) return pumpVtt(c, e, src, media, headerOwner, ownedHeaders)

        val units = media.units
        val host = headerOwner // v0.36.646: pemilik header asal; alamat final hanya dasar relatif di HlsLoader
        // v0.36.640 r2: unduhan dijeda dari versi sebelum 640 catatannya masih di kunci lama
        // (tanpa tujuan/kunci/IV). Kalau kunci baru kosong dan sisa byte memang ada, baca kunci
        // lama sekali lalu migrasikan; tanpa sisa, catatan lama tidak dicuri unduhan baru.
        if (!privateResume && e.done > 0L && !HlsIndex.hasRecord(idxKey)) { // penyamaran tidak mewarisi catatan lama/biasa
            HlsIndex.migrate(HlsIndex.legacyKeyOf(e.name, units), idxKey, units.size)
        }
        val sizes = HlsIndex.load(idxKey, units.size)
        // v0.36.572: CRC prefix potongan batas yang sudah tertulis; diperbarui selagi menulis, disimpan di finally
        // dan berkala (proses dimatikan paksa), dicocokkan saat potongan itu diunduh ulang untuk dilanjutkan.
        val prefix = AtomicReference(HlsIndex.loadPrefix(idxKey))
        if (e.done == 0L && prefix.get() != null) { // mulai dari nol: catatan isi sesi lalu tidak berlaku lagi
            prefix.set(null)
            HlsIndex.savePrefix(idxKey, null)
        }
        // mulai dari nol (termasuk sisa hilang yang direset ZipDownloader): CRC ekor sesi
        // terbuka tidak lagi menunjuk byte di tujuan, jangan dinilai lawan tulisan segar.
        if (e.done == 0L) e.hlsTail = null
        // v0.36.576 (DM1): byte yang sudah tertulis sejak catatan terakhir disimpan, dihitung lintas potongan.
        // Dulu penghitungnya per potongan (lastSavedAt direset tiap potongan) dan simpan berkala hanya tiap
        // 10 potongan, jadi potongan 600 KB x 9 = 5,4 MB bisa tertulis tanpa satu pun simpan di tengah:
        // proses dimatikan paksa meninggalkan catatan ukuran+CRC tertinggal jauh di atas 1 MB, dan segmen
        // yang menyusut/berubah isi di jendela lag itu diterima saat resume. Sekarang tiap >= 1 MB byte
        // baru tertulis (sekuensial maupun paralel, termasuk sesudah fallback) catatan diminta simpan;
        // yang masih di luar kendali hanya flush prefs/SAF sesudah permintaan itu.
        // v0.36.580 (H5 sisa): sesi baru (sink belum dibuka) hanya boleh meneruskan byte yang terverifikasi
        // catatan ukuran+CRC. Ekor `.part` sesudah batas itu dipotong balik (FolderSink.begin memotong ke
        // resumeAt; kalau resumeAt 0, `.part` lama disisihkan, bukan dipotong) dan diunduh ulang, supaya segmen yang
        // menyusut/berubah isi selagi catatan tertinggal tidak tersambung bergeser jadi COMPLETE campuran.
        // Lanjut dari zip lama: entry HLS/DASH tidak disalin sama sekali oleh mergeToZip (diunduh ulang penuh),
        // karena byte yang sudah masuk zip baru tidak bisa dipotong di sini. Kalau sumber HLS baru ketahuan saat
        // resolve (jenis rencana bukan HLS/DASH) dan byte salinan zip lama sudah terlanjur masuk, ekor tak
        // terverifikasi tidak diteruskan: FATAL, bukan COMPLETE campuran.
        // Percobaan ulang dalam sesi yang sama (sink sudah dibuka) tidak dipotong: prefix di memori mengikuti
        // tiap tulisan, dan memotong di tengah sink terbuka justru menggeser posisi tulis.
        var resumeBoundary = -1 // potongan pertama yang diunduh ulang sesudah pemotongan
        var resumeWritten = 0L // byte potongan batas yang tadinya sudah tertulis sebelum dipotong
        var truncatedUnverified = false // e.done sesi ini dimundurkan ke batas terverifikasi; .part aslinya bukan persis di batas
        val prefilledBytes = e.prefilled && e.done > 0L // byte salinan zip lama sudah di dalam zip, tidak bisa dipotong/di-restart
        if (prefilledBytes) {
            // byte salinan zip lama sudah di dalam zip baru dan tidak bisa dipotong: hanya boleh diteruskan
            // kalau seluruhnya terverifikasi catatan; selain itu gagal terang, jangan COMPLETE campuran
            if (HlsIndex.verifiedDone(sizes, prefix.get(), e.done) < e.done) {
                note(e, "hls", "sisa dari zip lama tidak terverifikasi catatan ukuran/CRC, tidak diteruskan")
                return Pump.FATAL
            }
            e.prefilled = false // terverifikasi; percobaan ulang sesi ini menulis sendiri
        }
        if (!e.open && e.done > 0L) {
            val verified = HlsIndex.verifiedDone(sizes, prefix.get(), e.done)
            if (verified < e.done) {
                var cumBefore = 0L
                for (i in units.indices) {
                    if (sizes[i] >= 0L && sizes[i] <= verified - cumBefore) {
                        cumBefore += sizes[i]
                    } else {
                        resumeBoundary = i
                        resumeWritten = (e.done - cumBefore).coerceAtLeast(0L)
                        break
                    }
                }
                Log.i("BungkusHls", "sisa tak terverifikasi ${e.done - verified} byte dipotong, diunduh ulang dari byte $verified n=${e.name}")
                truncatedUnverified = true
                e.done = verified
            }
        }
        val sinceSave = AtomicLong(0L)
        val saveIndex = {
            HlsIndex.save(idxKey, sizes)
            HlsIndex.savePrefix(idxKey, prefix.get())
            sinceSave.set(0L)
        }
        val noteWritten: (Long) -> Unit = { n -> if (sinceSave.addAndGet(n) >= 1024L * 1024L) saveIndex() }
        val keys = HashMap<String, ByteArray>()
        var cum = 0L // posisi awal potongan ini di file hasil
        var finished = 0
        var ok = false
        var discard = false // catatan yang bikin resume nyangkut permanen dibuang di finally (DASH 642 r2, batas tanpa CRC 644 r2)
        try {
            // v0.36.644: resume/retry tepat di batas potongan tidak punya byte batas yang
            // diverifikasi CRC: potongan selesai dilewati, potongan berikut already=0.
            // Pindah host/direktori atau rotasi query segmen/kunci dengan nama dan tanda
            // varian sama dulu menyambung ekor versi lain ke prefix lama lalu COMPLETE.
            // Harga: potongan terakhir yang selesai diunduh ulang sekali untuk dicocokkan
            // ukuran+CRC-nya (hlsUnit membuang semua byte-nya, nol yang ditulis) sebelum
            // ekor apa pun ditulis, di jalur paralel maupun sekuensial. Tanpa catatan CRC
            // penuh potongan itu (catatan lama/tertinggal) tidak ada bukti isi: sink
            // belum dibuka mulai ulang dari nol, sink terbuka gagal terang, bukan
            // sambung buta. Batas di potongan terakhir tidak diverifikasi:
            // tidak ada ekor yang bisa tercampur.
            if (e.done > 0L) {
                var cumBefore = 0L
                var boundary = -1
                for (i in units.indices) {
                    val known = sizes[i]
                    // r2: hanya ukuran terbukti yang menandai batas. Prefix CRC yang berakhir
                    // persis di e.done dengan sizes[i] provisional negatif adalah keadaan
                    // normal jeda di tengah potongan, bukan potongan utuh: potongan itu
                    // diunduh ulang dan dicek CRC oleh loop biasa di bawah.
                    if (known < 0L || known > e.done - cumBefore) break
                    if (cumBefore + known == e.done) {
                        boundary = i
                        break
                    }
                    cumBefore += known
                }
                if (boundary >= 0 && boundary < units.lastIndex) {
                    val recorded = prefix.get()?.takeIf {
                        it.index == boundary && it.len == e.done - cumBefore && sizes[boundary] == it.len
                    }
                    if (recorded == null) {
                        if (!e.open && !prefilledBytes && truncatedUnverified) {
                            // Fix CI 644: e.done terlihat persis di batas hanya karena sisa
                            // tak terverifikasi baru saja dipotong ke sini; .part aslinya
                            // berhenti di tengah potongan berikut. Restart di sini membuang
                            // ukuran terbukti + resumeWritten, jadi potongan yang menyusut/
                            // berubah ukuran diterima sebagai versi baru dan sisa lama
                            // disisihkan, padahal perilaku terkunci (562/570) FATAL dan sisa
                            // utuh. Jatuh ke loop biasa: potongan berikut diunduh ulang dan
                            // dinilai lawan ukuran terbukti + byte yang tadinya tertulis.
                        } else if (!e.open && !prefilledBytes) {
                            // r3: proses dimatikan paksa bisa meninggalkan .part persis di
                            // batas sementara catatan CRC masih menunjuk potongan lain.
                            // Sink belum dibuka, jadi sisa lama belum masuk tujuan sesi
                            // ini: mulai ulang dari nol (begin(0) menyisihkan .part lama)
                            // tanpa memunculkan FATAL sekali yang tidak bisa ditindak user.
                            Log.i("BungkusHls", "batas tanpa CRC sink belum dibuka, mulai ulang dari nol n=${e.name}")
                            e.done = 0L
                            sizes.fill(-1L) // r4: ukuran sesi lama ikut dibuang; isi server yang berubah ukuran tidak dinilai lawan catatan lama sesudah putus di tengah
                            prefix.set(null)
                            e.hlsTail = null // mulai ulang dari nol: ekor sesi terbuka ikut dibuang
                            resumeBoundary = -1
                            resumeWritten = 0L
                        } else {
                            // r2: buang catatannya. Kalau disimpan apa adanya, tiap Lanjutkan
                            // menabrak batas yang sama dan FATAL lagi tanpa pernah pulih;
                            // percobaan berikutnya mulai bersih dari nol. Sink terbuka
                            // tidak bisa dipotong di sini, jadi tetap gagal terang.
                            discard = true
                            note(e, "hls", "batas potongan ${boundary + 1} dari ${units.size} tanpa catatan CRC, sisa tidak disambung")
                            return Pump.FATAL
                        }
                    }
                    if (recorded != null) {
                        // r3: di DASH potongan batas adalah seluruh trek video. Kalau trek
                        // suara sedang 403, memverifikasi video dulu membakar kuota penuh
                        // tiap Lanjutkan tanpa peluang selesai. Probe ekor 1 byte dulu;
                        // gagal = INTERRUPTED sebelum video diminta. Probe lolos tidak
                        // melemahkan verifikasi: CRC video tetap dicocokkan penuh.
                        if (src.dash) {
                            val tail = probeDashTail(c, e, units[boundary + 1], ownedHeaders, host)
                            if (tail != null) return tail
                        }
                        var tries = 0
                        while (true) {
                            try {
                                val verifiedSize = hlsUnit(
                                    c, e, units[boundary], ownedHeaders, host, keys, cumBefore,
                                    recorded.len, boundary, prefix, noteWritten,
                                ) { }
                                if (verifiedSize == HLS_PAUSED) return Pump.PAUSED
                                sizes[boundary] = recorded.len // ukuran terbukti dari verifikasi; jangan diunduh ketiga kali
                                break
                            } catch (fatal: HlsFatal) {
                                note(e, "hls", "potongan ${boundary + 1} dari ${units.size}: ${fatal.message.orEmpty()}".trim())
                                return Pump.FATAL
                            } catch (ex: IOException) {
                                if (isPaused()) return Pump.PAUSED
                                tries++
                                if (tries >= HLS_UNIT_TRIES) {
                                    note(e, "hls", "verifikasi batas potongan ${boundary + 1} dari ${units.size}: ${ex.message.orEmpty()}".trim())
                                    return Pump.INTERRUPTED
                                }
                                Thread.sleep(800L * tries)
                                c.check()
                            }
                        }
                    }
                }
            }
            // v0.36.8: beberapa koneksi sekaligus. FALLBACK (potongan terlalu besar untuk ditahan di memori) = lanjut satu per satu
            // dari yang sudah tertulis; hasil lain (PAUSED/INTERRUPTED) langsung dikembalikan seperti jalur satu per satu.
            if (conns > 1 && units.size > 1) {
                val pr = hlsParallel(c, e, units, sizes, src, host, conns, prefix, noteWritten, resumeBoundary, resumeWritten, ownedHeaders)
                if (pr == Pump.COMPLETE) {
                    cum = sizes.sum()
                    finished = units.size
                } else if (pr != null) {
                    return pr
                }
            }
            for (i in units.indices) {
                if (finished >= units.size) break
                c.check()
                val known = sizes[i]
                // v0.36.570 (NB-M2): hanya ukuran terbukti (>= 0) yang boleh melewati potongan; deklarasi
                // Content-Length yang belum terbukti disimpan negatif (lihat hlsUnit) dan tidak dipakai di sini.
                if (known >= 0L && cum + known <= e.done) {
                    cum += known // sudah seluruhnya tertulis
                    finished++
                    // Lanjutkan: potongan yang dilewati juga memperbarui perkiraan total, supaya persen tidak jatuh ke
                    // perkiraan awal (laju bit puncak, atau 0 kalau ukuran tidak diketahui) sampai potongan baru selesai
                    if (finished >= 3 && finished < units.size) e.expected = maxOf(e.done, cum * units.size / finished)
                    continue
                }
                var total = -1L
                var tries = 0
                while (true) {
                    try {
                        total = hlsUnit(c, e, units[i], ownedHeaders, host, keys, cum, sizes[i], i, prefix, noteWritten, if (i == resumeBoundary) resumeWritten else 0L) { sizes[i] = it }
                        break
                    } catch (fatal: HlsFatal) {
                        // v0.36.562 (H5): potongan berubah ukuran dari yang sudah tertulis; mengulang tidak menolong
                        note(e, "hls", "potongan ${i + 1} dari ${units.size}: ${fatal.message.orEmpty()}".trim())
                        return Pump.FATAL
                    } catch (ex: IOException) {
                        if (isPaused()) {
                            total = HLS_PAUSED
                            break
                        }
                        tries++
                        if (tries >= HLS_UNIT_TRIES) {
                            note(e, "hls", "potongan ${i + 1} dari ${units.size}: ${ex.message.orEmpty()}".trim())
                            return Pump.INTERRUPTED
                        }
                        Thread.sleep(800L * tries)
                        c.check()
                    }
                }
                if (total == HLS_PAUSED) return Pump.PAUSED
                sizes[i] = total
                cum += total
                finished++
                if (finished >= 3 && finished < units.size) {
                    // perkiraan total dari rata-rata potongan yang sudah ada; tidak pernah di bawah yang sudah tertulis
                    e.expected = maxOf(e.done, cum * units.size / finished)
                }
            }
            if (cum == 0L || e.done == 0L) {
                // v0.36.581: playlist/segmen membalas 200 kosong tidak boleh jadi COMPLETE 0 byte
                note(e, "hls", "playlist tidak menghasilkan byte apa pun")
                return Pump.FATAL
            }
            if (e.done > cum) {
                // .part dari sesi lalu lebih besar dari isi playlist sekarang: ini bukan file yang sama, jangan dibilang utuh
                note(e, "hls", "sisa unduhan (${e.done} byte) lebih besar dari isi playlist ($cum byte)")
                return Pump.FATAL
            }
            if (dashPlanned > 0L && cum != dashPlanned) {
                // v0.36.642: total trek DASH tidak sama dengan total probe = terpotong atau
                // trek berganti versi; jangan COMPLETE dan jangan tercatat utuh di ledger.
                // r2: buang catatan ukurannya juga. Kalau disimpan, Lanjutkan di folder
                // melewati kedua trek sebagai sudah tertulis, total tetap kurang, lalu
                // FATAL lagi tanpa pernah mengunduh ulang trek yang sekarang utuh.
                discard = true
                note(e, "hls", "trek DASH $cum byte, ukuran probe $dashPlanned byte: tidak utuh, tidak dinyatakan selesai")
                return Pump.FATAL
            }
            if (!e.open) {
                // semua sudah tertulis dari sesi lalu: tetap buka supaya complete() meresmikan file-nya
                c.sink.begin(e.name, e.done)
                e.open = true
            }
            e.expected = e.done
            emit(c, e)
            ok = true
            return Pump.COMPLETE
        } finally {
            if (ok || discard) HlsIndex.clear(idxKey) else saveIndex()
        }
    }

    /**
     * v0.36.644 r3: cek trek ekor DASH (suara) masih bisa diambil sebelum trek
     * video yang sudah selesai diverifikasi ulang penuh. Satu permintaan
     * Range 0-511, badan hanya diintip (peek) untuk membedakan halaman web dari trek
     * samaran berlabel text/html; server yang menolak Range diulang GET
     * biasa dan langsung ditutup sesudah diintip. Hasil null = ekor tersedia,
     * lanjut verifikasi; selain itu Pump yang harus dikembalikan pemanggil.
     */
    private fun probeDashTail(
        c: Ctx,
        e: Entry,
        tail: HlsUnit,
        headers: Map<String, String>,
        host: String?,
    ): Pump? {
        val httpUrl = tail.url.toHttpUrlOrNull() ?: run {
            note(e, "hls", "alamat trek suara tidak valid, verifikasi video ditunda")
            return Pump.INTERRUPTED
        }
        val hdr = HlsIo.headersFor(headers, host, tail.url)
        for (withRange in listOf(true, false)) {
            c.check()
            if (isPaused()) return Pump.PAUSED
            val rb = Request.Builder().url(httpUrl).header("User-Agent", UA)
            for ((n, v) in hdr) rb.header(n, v)
            if (withRange) rb.header("Range", "bytes=0-511") // r2: cukup untuk mengintip awal isi
            val call = wire.segmentClient.newCall(rb.build())
            wire.activeCalls.add(call)
            try {
                val (code, html) = call.execute().use {
                    val page = (it.code == 200 || it.code == 206) && it.body != null &&
                        BodyVerdict.classify(it.code, it.header("Content-Type"), peek = { it.peekBody(512).bytes() }, konteks = BodyVerdict.Konteks.DASH_TAIL) == BodyVerdict.Halaman
                    it.code to page
                }
                if ((code == 200 || code == 206) && html) {
                    note(e, "hls", "trek suara dibalas halaman web (text/html), bukan isi media; login/cookie mungkin kedaluwarsa")
                    return Pump.FATAL
                }
                if (code == 200 || code == 206) return null
                if (withRange && (code == 400 || code == 405 || code == 416)) continue
                if (code == 416) {
                    note(e, "hls", "trek suara kosong: server membalas 416 tanpa isi")
                    return Pump.FATAL
                }
                note(e, "hls", "trek suara HTTP $code, verifikasi video ditunda")
                return Pump.INTERRUPTED
            } catch (ex: IOException) {
                if (isPaused()) return Pump.PAUSED
                note(e, "hls", "trek suara: ${ex.message.orEmpty()}, verifikasi video ditunda".trim())
                return Pump.INTERRUPTED
            } finally {
                wire.activeCalls.remove(call)
            }
        }
        return Pump.INTERRUPTED
    }

    /**
     * v0.36.132: unduh subtitle HLS (potongan WebVTT). Semua potongan diambil berurutan ke memori (kecil), disambung oleh
     * [HlsVtt.merge], lalu ditulis ke [Ctx.sink]. Hasil gabungan selalu sama untuk playlist yang sama, jadi Lanjutkan cukup
     * melewati [Entry.done] byte pertama. Belum didukung: potongan terenkripsi dan BYTERANGE.
     */
    private fun pumpVtt(c: Ctx, e: Entry, src: DownloadSource, media: HlsMedia, mediaUrl: String, ownedHeaders: Map<String, String>): Pump {
        val units = media.units
        if (units.any { it.key != null }) {
            note(e, "hls", "subtitle terenkripsi tidak bisa diunduh")
            return Pump.FATAL
        }
        if (units.any { it.rangeLen >= 0L }) {
            note(e, "hls", "subtitle dengan BYTERANGE belum didukung")
            return Pump.FATAL
        }
        if (units.size > VTT_MAX_UNITS) {
            note(e, "hls", "subtitle terlalu banyak potongan (${units.size})")
            return Pump.FATAL
        }
        val host = mediaUrl // v0.36.646: pemilik header asal playlist subtitle (pemanggil meneruskan headerOwner)
        val parts = ArrayList<ByteArray>(units.size)
        // v0.36.135: total yang ditahan di memori dibatasi ([HlsVtt.TOTAL_MAX_BYTES]) dan progres jalan selama mengambil potongan
        // (lewat Entry.ahead, byte yang sudah sampai tapi belum tertulis); playlist subtitle jahat tidak lagi bisa membuat OOM.
        var total = 0L
        try {
            for ((i, u) in units.withIndex()) {
                c.check()
                var tries = 0
                while (true) {
                    try {
                        val got = hlsGet(
                            u.url,
                            HlsIo.headersFor(ownedHeaders, host, u.url),
                            HlsVtt.UNIT_MAX_BYTES,
                            rejectHtml = true,
                        ).first
                        if (got.isEmpty()) {
                            // v0.36.642: segmen subtitle 200 kosong dulu diterima; merge selalu
                            // menyisipkan header WEBVTT jadi pemeriksaan merged.isEmpty() tidak
                            // pernah kena dan cue segmen itu hilang tapi tetap COMPLETE.
                            // Samakan jalur HLS utama: potongan kosong = FATAL.
                            note(e, "hls", "potongan ${i + 1} dari ${units.size} kosong: server membalas 200 tanpa isi")
                            return Pump.FATAL
                        }
                        total += got.size
                        if (HlsVtt.overBudget(total)) {
                            note(e, "hls", "subtitle terlalu besar (lebih dari ${HlsVtt.TOTAL_MAX_BYTES / 1024 / 1024} MB)")
                            return Pump.FATAL
                        }
                        parts.add(got)
                        e.ahead = HlsVtt.aheadFor(total, e.done)
                        val now = System.currentTimeMillis()
                        if (now - e.emitAt > 200) {
                            e.emitAt = now
                            emit(c, e)
                        }
                        break
                    } catch (fatal: HlsFatal) {
                        if (isPaused()) return Pump.PAUSED
                        note(e, "hls", "potongan ${i + 1} dari ${units.size}: ${fatal.message.orEmpty()}".trim())
                        return Pump.FATAL
                    } catch (big: ResponseTooLargeException) {
                        // v0.36.145 (audit #16): potongan kebesaran tetap kebesaran di percobaan berikutnya; bukan gangguan jaringan
                        if (isPaused()) return Pump.PAUSED
                        note(e, "hls", "potongan ${i + 1} dari ${units.size} lebih dari ${HlsVtt.UNIT_MAX_BYTES / 1024 / 1024} MB (batas subtitle)")
                        return Pump.FATAL
                    } catch (ex: IOException) {
                        if (isPaused()) return Pump.PAUSED
                        tries++
                        if (tries >= HLS_UNIT_TRIES) {
                            note(e, "hls", "potongan ${i + 1} dari ${units.size}: ${ex.message.orEmpty()}".trim())
                            return Pump.INTERRUPTED
                        }
                        Thread.sleep(800L * tries)
                        c.check()
                    }
                }
            }
        } finally {
            e.ahead = 0L
        }
        val merged = HlsVtt.merge(parts)
        if (merged.isEmpty()) {
            note(e, "hls", "subtitle tidak menghasilkan byte apa pun")
            return Pump.FATAL
        }
        if (e.prefilled && e.done > 0L) {
            // v0.36.580 r3: byte salinan zip lama tidak bisa dicocokkan ke hasil gabungan sekarang
            note(e, "hls", "sisa subtitle dari zip lama tidak terverifikasi, tidak diteruskan")
            return Pump.FATAL
        }
        // v0.36.600: hasil gabungan sudah utuh di memori, jadi prefix lama tidak pernah perlu
        // dipercaya. Playlist yang berubah ukuran sama/lebih besar dulu menyambung prefix lama
        // dengan suffix baru jadi COMPLETE campuran. Sisa belum terbuka diulang penuh (begin 0
        // menyisihkan .part lama, tidak menghapusnya); sisa yang sudah masuk sink terbuka tidak
        // bisa dipotong, jadi gagal terang dan sesi berikut mengulang penuh.
        if (e.done > 0L && e.open) {
            note(e, "hls", "sisa subtitle sesi ini tidak terverifikasi hasil gabungan sekarang, tidak diteruskan")
            return Pump.FATAL
        }
        if (!e.open) {
            c.sink.beginFresh(e.name, merged) // v0.36.626: .part se-prefix dipakai ulang, (lama) tidak menumpuk
            e.open = true
            e.done = 0L
        }
        val from = e.done.toInt()
        if (from < merged.size) {
            c.sink.write(merged, from, merged.size - from)
            e.done = merged.size.toLong()
        }
        e.expected = e.done
        emit(c, e)
        return Pump.COMPLETE
    }

    /**
     * Unduh satu potongan, buka kalau terenkripsi, dan tulis byte yang belum ada di tujuan: yang berada sebelum [Entry.done]
     * dibuang. [cum] = posisi awal potongan ini di file hasil. Hasil: ukuran potongan setelah dibuka, atau [HLS_PAUSED] kalau
     * dijeda. Gagal = IOException (dan byte yang sudah tertulis tetap sah; percobaan ulang meneruskannya).
     */
    private fun hlsUnit(
        c: Ctx,
        e: Entry,
        u: HlsUnit,
        headers: Map<String, String>,
        host: String?,
        keys: HashMap<String, ByteArray>,
        cum: Long,
        knownSize: Long = -1L,
        unitIndex: Int = -1,
        prefix: AtomicReference<HlsIndex.Prefix?> = AtomicReference(null),
        noteWritten: (Long) -> Unit = {},
        resumedWritten: Long = 0L,
        onSize: (Long) -> Unit = {},
    ): Long {
        val httpUrl = u.url.toHttpUrlOrNull() ?: throw IOException("alamat potongan tidak valid")
        val hdr = HlsIo.headersFor(headers, host, u.url)

        val cipher: Cipher? = u.key?.let { k ->
            val iv = u.iv ?: throw IOException("IV enkripsi tidak ada")
            val kb = keys.getOrPut(k.url) { hlsGet(k.url, HlsIo.headersFor(headers, host, k.url), HLS_KEY_MAX).first }
            if (kb.size != 16) throw IOException("kunci enkripsi bukan 16 byte (${kb.size})")
            val ci = Cipher.getInstance("AES/CBC/PKCS5Padding")
            ci.init(Cipher.DECRYPT_MODE, SecretKeySpec(kb, "AES"), IvParameterSpec(iv))
            ci
        }

        val rb = Request.Builder().url(httpUrl).header("User-Agent", UA)
        for ((n, v) in hdr) rb.header(n, v)
        if (u.rangeLen >= 0L) rb.header("Range", "bytes=${u.rangeStart}-${u.rangeStart + u.rangeLen - 1}")
        val call = wire.segmentClient.newCall(rb.build())
        wire.activeCalls.add(call) // supaya Jeda/Batal memutusnya
        try {
            return call.execute().use { r ->
                if (!r.isSuccessful) throw IOException("HTTP ${r.code}")
                rejectHtmlUnit(r)
                val body = r.body ?: throw IOException("balasan kosong")
                var raw: InputStream = body.byteStream()
                var lim: HlsLimit? = null
                checkUnitRange(r, u)
                if (u.rangeLen >= 0L) {
                    // server yang mengabaikan Range membalas 200 dengan seluruh isi: lewati sampai awal rentang
                    if (r.code == 200 && u.rangeStart > 0L) skipFully(raw, u.rangeStart)
                    lim = HlsLimit(raw, u.rangeLen)
                    raw = lim
                }
                val input: InputStream = if (cipher != null) CipherInputStream(raw, cipher) else raw

                val already = (e.done - cum).coerceAtLeast(0L) // byte potongan ini yang sudah tertulis
                // v0.36.570 (NB-M2): deklarasi ukuran diperiksa lawan catatan terbukti SEBELUM byte apa pun
                // ditulis. Dulu potongan menyusut yang masih lebih panjang dari [already] menulis ekor versi
                // pendeknya dulu baru FATAL di EOF; resume berikutnya melewati ekor salah itu dan berkas
                // campuran bisa dinyatakan lengkap.
                // v0.36.580: [resumedWritten] = byte potongan ini yang sudah tertulis sebelum ekor tak
                // terverifikasi dipotong di pumpHls. Deklarasi tetap dinilai lawan byte itu, supaya segmen
                // berukuran terbukti yang menyusut tetap FATAL "menyusut" sebelum ekor barunya tertulis,
                // bukan diterima hanya karena titik lanjut sudah dimundurkan.
                val writtenBefore = maxOf(already, resumedWritten)
                if (writtenBefore > 0L && knownSize >= 0L && cipher == null) {
                    val declared = if (u.rangeLen >= 0L) u.rangeLen else body.contentLength()
                    if (declared > 0L && declared != knownSize) {
                        // v0.36.562 (H5): di bawah byte yang sudah tertulis disebut "menyusut", pesannya dipakai user dan test
                        if (declared < writtenBefore) {
                            throw HlsFatal("potongan menyusut: sudah tertulis $writtenBefore byte, sekarang hanya $declared byte")
                        }
                        throw HlsFatal("potongan berubah ukuran: dulu $knownSize byte, sekarang $declared byte")
                    }
                }
                // Ukuran dicatat SEBELUM ditulis supaya potongan yang terhenti di tengah punya pembanding saat
                // dilanjutkan, tapi deklarasi Content-Length belum terbukti: server bisa berbohong/terpotong
                // permanen, dan catatan positifnya membuat resume FATAL selamanya (NB-M2). Deklarasi disimpan
                // negatif (-ukuran-1) sebagai provisional: tidak dipakai melewati potongan, tapi jadi batas dua
                // arah (di bawah byte tertulis atau di atas deklarasi lama = versi lain, v0.36.570 r2); ukuran
                // positif hanya dari EOF terbukti (pemanggil) atau rentang playlist
                // ([HlsUnit.rangeLen], definisi potongannya sendiri dan ditegakkan HlsLimit).
                // deklarasi provisional dari sesi lalu (-1 = tidak ada); tidak ditimpa selama byte potongan ini sudah tertulis
                val provisional = if (knownSize < -1L) -knownSize - 1L else -1L
                if (cipher == null && (knownSize == -1L || (knownSize < 0L && already == 0L))) {
                    if (u.rangeLen > 0L) onSize(u.rangeLen)
                    else if (body.contentLength() > 0L) onSize(-body.contentLength() - 1L)
                }
                // v0.36.572: CRC32 atas byte potongan ini yang sudah ada di tujuan. Byte yang dilewati ([already]
                // pertama) diunduh ulang persis untuk dilanjutkan, jadi CRC-nya bisa dicocokkan dengan catatan
                // sesi lalu sebelum ekor apa pun ditulis; sesudah itu CRC diteruskan atas byte yang baru ditulis
                // (hasil dekripsi kalau terenkripsi, sama seperti yang tertulis) dan dicatat untuk resume
                // berikutnya. Catatan yang panjangnya melebihi [already] tidak dipakai: byte di tujuan lebih
                // pendek dari catatan (sisa dipotong/direset), mencocokkannya berarti menilai byte yang tidak ada.
                val recorded = prefix.get()?.takeIf { it.index == unitIndex && it.len in 1..already }
                // Klaster 1 sweep v646: ekor yang tertulis sesi ini sesudah catatan persisten
                // (prefix ditunda 645) hanya terbukti CRC memori [Entry.hlsTail]. Retry/jeda
                // sink terbuka wajib mencocokkannya juga sebelum ekor baru ditulis: tanpa itu
                // versi yang menyusut di bawah [already] atau beda isi di (recorded.len, already]
                // lolos semua cek ukuran dan potongan berikut tersambung bergeser/campuran.
                // Ekor yang tidak lebih panjang dari catatan persisten sudah tercakup cek itu.
                val tail = e.hlsTail
                    ?.takeIf { it.index == unitIndex && it.len in 1..already && it.len > (recorded?.len ?: 0L) }
                    ?.let { HlsIndex.Prefix(it.index, it.len, it.crc) }
                // v0.36.640: prefix CRC tidak dimajukan sebelum EOF membuktikan ukuran potongan
                // ini masih versi yang tercatat. Dulu segmen berubah ukuran (AES/chunked tanpa
                // deklarasi yang bisa dicek di depan) menulis ekor versi baru, prefix ikut
                // teracuni CRC versi baru, lalu resume berikutnya FATAL selamanya walau server
                // kembali ke versi lama. Jeda/putus sebelum EOF mempertahankan prefix lama;
                // ekor tak terverifikasi dipotong sesi berikutnya.
                // r2: Content-Length/range sekarang yang sama dengan ukuran tercatat adalah
                // bukti versi ukuran yang sama, jadi prefix boleh maju selagi menulis. Tanpa
                // itu jeda kedua pada potongan besar (DASH) tidak pernah memajukan catatan:
                // sesi berikut memotong balik ke jeda pertama selamanya. Ukuran tidak diketahui
                // atau beda tetap ditunda sampai EOF. Terenkripsi: yang dibandingkan panjang
                // ciphertext-nya (ukuran terbukti hasil dekripsi dibulatkan ke blok AES + padding).
                val declared = if (cipher == null) {
                    if (u.rangeLen >= 0L) u.rangeLen else body.contentLength()
                } else if (knownSize >= 0L) {
                    val cipherLen = if (u.rangeLen >= 0L) u.rangeLen else body.contentLength()
                    if (cipherLen == (knownSize / 16L + 1L) * 16L) knownSize else -1L
                } else {
                    -1L
                }
                val deferPrefix = deferHlsPrefix(already, knownSize, provisional, declared)
                val crc = java.util.zip.CRC32()
                // titik cek CRC berurutan: catatan persisten dulu, lalu ekor memori sesi ini
                val crcChecks = listOfNotNull(recorded, tail)
                var crcCheckAt = 0
                var toSkip = already
                var total = 0L
                while (true) {
                    c.check()
                    if (isPaused()) return@use HLS_PAUSED
                    waitUntilAllowed(c, e, wire, isPaused, labels)
                    val n = try {
                        input.read(c.buf).also { wire.pulled(it) }
                    } catch (ex: IOException) {
                        if (isPaused()) return@use HLS_PAUSED
                        throw ex
                    }
                    if (n == -1) break
                    total += n
                    // v0.36.562 (H5): sebagian potongan ini sudah tertulis dan ukurannya tercatat ([knownSize] dari
                    // HlsIndex): potongan yang sekarang lebih panjang adalah versi lain, byte lamanya tidak boleh
                    // disambung. Berhenti sebelum menulis kelebihannya; mengulang tidak menolong (FATAL).
                    if (already > 0L && knownSize >= 0L && total > knownSize) {
                        throw HlsFatal("potongan berubah ukuran: dulu $knownSize byte, sekarang lebih panjang")
                    }
                    // badan HTTP tidak bisa lebih panjang dari Content-Length-nya, jadi melewati deklarasi lama = versi lain
                    if (already > 0L && provisional >= 0L && total > provisional) {
                        throw HlsFatal("potongan berubah ukuran: dulu paling banyak $provisional byte, sekarang lebih panjang")
                    }
                    // CRC prefix+ekor: cocokkan tepat saat byte ke-batas tiap titik cek terbaca,
                    // sebelum ekor ditulis. Potongan sama ukuran beda isi dan yang menyusut di
                    // antara [already] dan deklarasi lama lolos dari semua cek ukuran di atas;
                    // di sini keduanya ketahuan, termasuk beda isi sesudah catatan persisten
                    // yang hanya tercakup CRC ekor memori. Satu chunk bisa melewati dua batas.
                    var crcOff = 0
                    while (crcCheckAt < crcChecks.size && total >= crcChecks[crcCheckAt].len) {
                        val check = crcChecks[crcCheckAt]
                        val cut = (n - (total - check.len)).toInt() // byte chunk ini sampai batas titik cek
                        if (cut > crcOff) crc.update(c.buf, crcOff, cut - crcOff)
                        if (crc.value != check.crc) {
                            throw HlsFatal("potongan berubah isi: byte yang sudah tertulis tidak sama dengan versi sekarang")
                        }
                        crcOff = cut
                        crcCheckAt++
                    }
                    if (crcOff < n) crc.update(c.buf, crcOff, n - crcOff)
                    var off = 0
                    var len = n
                    if (toSkip > 0L) {
                        val s = minOf(toSkip, len.toLong()).toInt()
                        off += s
                        len -= s
                        toSkip -= s
                    }
                    if (len > 0) {
                        if (!e.open) {
                            c.sink.begin(e.name, e.done)
                            e.open = true
                        }
                        c.sink.write(c.buf, off, len)
                        e.done += len
                        // prefix di tujuan sekarang [total] byte dengan CRC ini; dicatat untuk resume berikutnya
                        if (!deferPrefix) prefix.set(HlsIndex.Prefix(unitIndex, total, crc.value))
                        // CRC ekor memori selalu maju mengikuti tulisan sesi ini, juga saat
                        // prefix persisten ditunda: retry sink terbuka memverifikasi sampai
                        // byte terakhir yang benar-benar tertulis, bukan catatan lama saja.
                        e.hlsTail = HlsTail(unitIndex, total, crc.value)
                        noteWritten(len.toLong()) // DM1: simpan berkala lintas potongan, bukan per potongan
                    }
                    // r3: byte yang dilewati (verifikasi batas persis / resume tengah
                    // potongan) tidak menaikkan e.done, tapi unduhan sedang berjalan.
                    // Emit berkala juga di fase skip supaya progres/kecepatan tidak
                    // kelihatan macet selama potongan besar diverifikasi.
                    val now = System.currentTimeMillis()
                    if (now - e.emitAt > 200) {
                        e.emitAt = now
                        emit(c, e)
                    }
                }
                if (total == 0L) throw HlsFatal("potongan kosong: server membalas 200 tanpa isi")
                if (lim != null && lim.remaining > 0L) throw IOException("potongan terpotong: kurang ${lim.remaining} dari ${u.rangeLen} byte")
                // v0.36.572: aliran habis sebelum batas CRC catatan = potongan menyusut di bawah prefix tertulis;
                // tanpa catatan ukuran pun ini tidak boleh diterima (batas potongannya diketahui dari catatan CRC).
                // Catatan CRC bisa tertinggal (proses dimatikan paksa): [already] lalu mencakup potongan berikutnya, jadi
                // yang dianggap menyusut hanya kalau catatannya sendiri lebih panjang dari isi sekarang.
                if (recorded != null && total < recorded.len) {
                    throw HlsFatal("potongan menyusut: sudah tertulis $already byte, sekarang hanya $total byte")
                }
                // Klaster 1 sweep v646: aliran habis di antara catatan persisten dan ekor
                // tertulis sesi ini = menyusut di bawah sink terbuka. Dulu cek di bawah
                // dilewati karena recorded != null dan knownSize tidak diketahui, ukuran
                // pendek diterima, lalu potongan berikut dihitung already bergeser.
                if (tail != null && total < tail.len) {
                    throw HlsFatal("potongan menyusut: sudah tertulis $already byte, sekarang hanya $total byte")
                }
                // v0.36.562 (H5): potongan yang diambil ulang lebih pendek dari byte yang sudah tertulis (playlist/trek
                // berubah antar-sesi, server mengirim versi pendek, dekripsi AES menghasilkan data sebelum padding
                // gagal): dulu ukuran barunya diterima dan potongan berikut tersambung di batas yang salah, hasilnya
                // dinyatakan lengkap tapi korup. Sekarang gagal tetap; sisa dibiarkan, tidak disambung.
                if ((knownSize >= 0L || (recorded == null && provisional >= 0L)) && total < already) { // tanpa catatan ukuran, [already] bisa mencakup potongan berikutnya
                    throw HlsFatal("potongan menyusut: sudah tertulis $already byte, sekarang hanya $total byte")
                }
                if (writtenBefore > 0L && knownSize >= 0L && total != knownSize) {
                    // chunked tanpa deklarasi: ekor versi lain sempat tertulis, tapi resume berikutnya
                    // memotongnya lagi ke batas terverifikasi, jadi tidak pernah jadi COMPLETE campuran
                    if (total < writtenBefore) {
                        throw HlsFatal("potongan menyusut: sudah tertulis $writtenBefore byte, sekarang hanya $total byte")
                    }
                    throw HlsFatal("potongan berubah ukuran: dulu $knownSize byte, sekarang $total byte")
                }
                // EOF terbukti dan semua cek ukuran/CRC lolos: prefix versi ini sah dicatat.
                if (deferPrefix) prefix.set(HlsIndex.Prefix(unitIndex, total, crc.value))
                total
            }
        } finally {
            wire.activeCalls.remove(call)
        }
    }

    /**
     * v0.36.8: unduh potongan HLS oleh [conns] koneksi sekaligus. Pekerja mengambil dan membuka (AES-128) tiap potongan utuh ke
     * memori; thread ini saja yang menulis ke [Ctx.sink], menurut urutan playlist. [Entry.done] hanya naik untuk byte yang sudah
     * tertulis berurutan, jadi Jeda, Batal, `.part`, zip, folder, dan Lanjutkan ([HlsIndex]) sama seperti satu koneksi.
     * Yang sudah tertarik tapi belum tertulis paling banyak [conns] + 1 potongan dan [BUFFER_CAP_BYTES] byte.
     *
     * Hasil: COMPLETE (semua tertulis), PAUSED, INTERRUPTED (satu potongan gagal setelah [HLS_UNIT_TRIES] percobaan; yang sebelumnya
     * sudah tertulis), atau null = ada potongan lebih besar dari [HLS_UNIT_MAX_BYTES] (tidak aman ditahan di memori): panggil
     * lanjutkan satu per satu dari yang sudah tertulis.
     */
    private fun hlsParallel(
        c: Ctx,
        e: Entry,
        units: List<HlsUnit>,
        sizes: LongArray,
        src: DownloadSource,
        host: String?,
        conns: Int,
        prefix: AtomicReference<HlsIndex.Prefix?>,
        noteWritten: (Long) -> Unit = {},
        resumeBoundary: Int = -1,
        resumeWritten: Long = 0L,
        ownedHeaders: Map<String, String> = src.headers,
    ): Pump? {
        // potongan di depan yang seluruhnya sudah tertulis (catatan ukuran ada) dilewati tanpa unduh
        var first = 0
        var cum = 0L
        while (first < units.size && sizes[first] >= 0L && cum + sizes[first] <= e.done) {
            cum += sizes[first]
            first++
        }
        val count = units.size - first
        if (count <= 0) return Pump.COMPLETE
        val workers = minOf(conns, count)
        val limiter = rateLimiter()
        val window = workers + 1
        val ready = ConcurrentHashMap<Int, ByteArray>()
        // v0.36.111: anggaran memori global antar-jalur ([HLS_BUDGET]); tiap potongan memegang satu Lease dari dipesan sampai tertulis
        val leases = ConcurrentHashMap<Int, HlsBudget.Lease>()
        val leaseLock = Any()
        val seenMax = AtomicLong(0L) // potongan terbesar yang sudah terbaca di unduhan ini: perkiraan untuk potongan yang ukurannya belum diketahui
        val nextClaim = AtomicInteger(0)
        val written = AtomicInteger(0)
        val stop = AtomicBoolean(false)
        val tooBig = AtomicBoolean(false)
        val failure = AtomicReference<String?>(null)
        val fatalFailure = AtomicReference<String?>(null)
        val keys = HashMap<String, ByteArray>()
        val t0 = System.currentTimeMillis()
        val b0 = e.done
        Log.i(PARALEL, "mulai hls conns=$workers potongan=$count dari=$first mulai=${e.done} n=${e.name}")

        val worker = Runnable {
            var k = -1
            var lease: HlsBudget.Lease? = null
            try {
                while (!stop.get()) {
                    val next = nextClaim.get()
                    if (next >= count) break
                    val ahead = next - written.get()
                    if (ahead >= window) {
                        Thread.sleep(30)
                        continue
                    }
                    // v0.36.111: pesan byte SEBELUM mengklaim (atomik). Potongan yang paling dekat ditulis (ahead == 0) selalu lolos,
                    // jadi tidak mungkin saling menunggu selamanya; yang lain menunggu sampai anggaran global longgar.
                    val known = sizes[first + next]
                    // v0.36.645: rangeLen playlist ikut perkiraan: BAOS dialokasikan sebesar
                    // itu di muka, lease tebakan 2 MB tidak boleh meloloskannya dari cap.
                    val est = hlsLeaseEstimate(known, seenMax.get(), units[first + next].rangeLen)
                    // v0.36.642: yang ditahan bukan cuma isi potongan: ByteArrayOutputStream
                    // menumbuhkan array dalamnya sampai ~2x isi dan toByteArray() menyalin
                    // sekali lagi, jadi pesanan dihitung 2x perkiraan supaya cap jujur.
                    val l = HLS_BUDGET.open(minOf(est, HLS_UNIT_MAX_BYTES) * 2L, force = ahead <= 0)
                    if (l == null) {
                        Thread.sleep(30)
                        continue
                    }
                    if (!nextClaim.compareAndSet(next, next + 1)) {
                        l.close()
                        continue
                    }
                    lease = l
                    k = next
                    val claimed = k
                    // v0.36.642: prioritas pertumbuhan = potongan yang sedang ditunggu penulis;
                    // dinilai ulang selagi menunggu di growTo, bukan dibekukan saat klaim.
                    val data = hlsFetchUnit(units[first + k], ownedHeaders, host, keys, limiter, stop, l) { written.get() == claimed }
                    l.settle(data.size.toLong())
                    var seen = seenMax.get()
                    while (data.size > seen && !seenMax.compareAndSet(seen, data.size.toLong())) seen = seenMax.get()
                    synchronized(leaseLock) {
                        // unduhan sudah berakhir (finally di bawah sudah melepas semuanya): jangan tinggalkan pesanan yatim
                        if (stop.get()) return@synchronized
                        leases[k] = l
                        ready[k] = data
                        lease = null
                    }
                    k = -1
                }
            } catch (t: HlsTooBig) {
                tooBig.set(true)
                stop.set(true)
            } catch (t: HlsFatal) {
                // v0.36.650: galat potongan yang tidak ada gunanya diulang (halaman HTML,
                // kunci/IV salah) tetap FATAL di jalur paralel, sama seperti sekuensial;
                // dulu semuanya jatuh ke INTERRUPTED lewat failure umum.
                if (!stop.get()) {
                    fatalFailure.compareAndSet(null, "potongan ${first + k + 1} dari ${units.size}: ${t.message.orEmpty()}".trim())
                }
                stop.set(true)
            } catch (t: Throwable) {
                if (!stop.get()) {
                    failure.compareAndSet(null, "potongan ${first + k + 1} dari ${units.size}: ${t.message.orEmpty()}".trim())
                }
                stop.set(true)
            } finally {
                lease?.close() // gagal/dihentikan sebelum potongan sampai ke penulis
            }
        }
        val pool = Executors.newFixedThreadPool(workers)
        var finished = first
        // Lanjutkan: perkiraan total dari potongan yang sudah tertulis, sebelum potongan baru selesai (persen tidak loncat turun)
        if (finished >= 3 && finished < units.size) e.expected = maxOf(e.done, cum * units.size / finished)
        try {
            repeat(workers) { pool.execute(worker) }
            var k = 0
            while (k < count) {
                var data = ready.remove(k)
                while (data == null) {
                    c.check()
                    if (isPaused()) return Pump.PAUSED
                    if (stop.get()) {
                        data = ready.remove(k)
                        break
                    }
                    Thread.sleep(40)
                    data = ready.remove(k)
                }
                val chunk = data ?: break // potongan k gagal atau kebesaran: yang sebelumnya sudah tertulis tetap dipakai
                if (chunk.isEmpty()) {
                    note(e, "hls", "potongan ${first + k + 1} dari ${units.size} kosong: server membalas 200 tanpa isi")
                    return Pump.FATAL
                }
                waitUntilAllowed(c, e, wire, isPaused, labels)
                // v0.36.562 (H5): sama seperti jalur satu koneksi — potongan yang sebagian sudah tertulis tidak boleh
                // menyusut atau berubah ukuran dari catatan HlsIndex. Dulu offset-nya di-clamp dan ukuran baru diterima,
                // potongan berikut tersambung di batas yang salah. Gagal tetap, sisa tidak disambung.
                val already = (e.done - cum).coerceAtLeast(0L)
                val knownSize = sizes[first + k].coerceAtLeast(-1L) // provisional negatif bukan pembanding (NB-M2)
                val raw = sizes[first + k]
                val provisional = if (raw < -1L) -raw - 1L else -1L
                val recorded = prefix.get()?.takeIf { it.index == first + k && it.len in 1..already }
                // Klaster 1 sweep v646, kembar paralelnya: ekor tertulis sesi ini sesudah
                // catatan persisten (mis. ditulis jalur sekuensial yang prefix-nya ditunda,
                // lalu retry masuk paralel) wajib dicocokkan CRC memori sebelum chunk
                // diterima. Tanpa itu chunk menyusut/beda isi di (recorded.len, already]
                // diterima, offset di-clamp, dan potongan berikut tersambung bergeser.
                val tail = e.hlsTail
                    ?.takeIf { it.index == first + k && it.len in 1..already && it.len > (recorded?.len ?: 0L) }
                    ?.let { HlsIndex.Prefix(it.index, it.len, it.crc) }
                // v0.36.576 (DM2): pesan paralel disamakan jalur sekuensial (571): di bawah byte tertulis
                // disebut "menyusut", bukan "berubah ukuran". Perilaku FATAL-nya sama, pesannya yang dulu beda.
                if (already > 0L && provisional >= 0L && recorded == null && chunk.size < already) {
                    note(e, "hls", "potongan ${first + k + 1} dari ${units.size} menyusut: sudah tertulis $already byte, sekarang hanya ${chunk.size} byte")
                    return Pump.FATAL
                }
                if (already > 0L && provisional >= 0L && chunk.size > provisional) {
                    note(e, "hls", "potongan ${first + k + 1} dari ${units.size} berubah ukuran: sudah tertulis $already byte, sekarang ${chunk.size} byte")
                    return Pump.FATAL
                }
                // v0.36.580: sama seperti sekuensial, byte boundary sebelum pemotongan ekor tak
                // terverifikasi tetap jadi pembanding "menyusut" walau titik lanjut sudah dimundurkan
                val writtenBefore = if (first + k == resumeBoundary) maxOf(already, resumeWritten) else already
                if (writtenBefore > 0L && knownSize >= 0L && chunk.size.toLong() != knownSize) {
                    if (chunk.size < writtenBefore) {
                        note(e, "hls", "potongan ${first + k + 1} dari ${units.size} menyusut: sudah tertulis $writtenBefore byte, sekarang hanya ${chunk.size} byte")
                    } else {
                        note(e, "hls", "potongan ${first + k + 1} dari ${units.size} berubah ukuran: sudah tertulis $writtenBefore byte dari $knownSize, sekarang ${chunk.size} byte")
                    }
                    return Pump.FATAL
                }
                // v0.36.572: CRC prefix yang sudah tertulis dicocokkan lawan chunk versi sekarang sebelum ekor
                // ditulis (sama seperti jalur satu koneksi; chunk hasil dekripsi, sama seperti yang tertulis).
                // Klaster 1 sweep v646: titik cek kedua adalah CRC ekor memori sesi ini, supaya
                // byte sesudah catatan persisten ikut terbukti sebelum chunk diterima.
                val crc = java.util.zip.CRC32()
                var crcPos = 0
                for (check in listOfNotNull(recorded, tail)) {
                    if (check.len > chunk.size) {
                        note(e, "hls", "potongan ${first + k + 1} dari ${units.size} menyusut: sudah tertulis $already byte, sekarang hanya ${chunk.size} byte")
                        return Pump.FATAL
                    }
                    crc.update(chunk, crcPos, check.len.toInt() - crcPos)
                    if (crc.value != check.crc) {
                        note(e, "hls", "potongan ${first + k + 1} dari ${units.size} berubah isi: byte yang sudah tertulis tidak sama dengan versi sekarang")
                        return Pump.FATAL
                    }
                    crcPos = check.len.toInt()
                }
                val crcTarget = already.coerceAtMost(chunk.size.toLong()).toInt()
                if (crcTarget > crcPos) crc.update(chunk, crcPos, crcTarget - crcPos)
                var off = already.coerceAtMost(chunk.size.toLong()).toInt() // byte potongan ini yang sudah tertulis (Lanjutkan)
                sizes[first + k] = chunk.size.toLong() // dicatat sebelum ditulis: terhenti di tengah tetap punya pembanding
                if (off < chunk.size && !e.open) {
                    c.sink.begin(e.name, e.done)
                    e.open = true
                }
                var lastEmit = 0L
                while (off < chunk.size) {
                    c.check()
                    val n = minOf(WRITE_STEP, chunk.size - off)
                    c.sink.write(chunk, off, n)
                    crc.update(chunk, off, n)
                    e.done += n
                    off += n
                    prefix.set(HlsIndex.Prefix(first + k, off.toLong(), crc.value))
                    e.hlsTail = HlsTail(first + k, off.toLong(), crc.value) // ekor memori sesi ini, sejajar prefix paralel
                    noteWritten(n.toLong()) // DM1: simpan berkala lintas potongan, bukan per potongan
                    val now = System.currentTimeMillis()
                    if (now - lastEmit > 200) {
                        lastEmit = now
                        emit(c, e)
                    }
                }
                sizes[first + k] = chunk.size.toLong()
                leases.remove(k)?.close() // v0.36.111: sudah tertulis, memorinya boleh dipakai potongan lain
                cum += chunk.size
                finished++
                written.incrementAndGet()
                k++
                if (finished >= 3 && finished < units.size) {
                    e.expected = maxOf(e.done, cum * units.size / finished)
                }
                emit(c, e)
            }
            if (k >= count) return Pump.COMPLETE
            fatalFailure.get()?.let {
                note(e, "hls", it)
                return Pump.FATAL
            }
            if (tooBig.get()) {
                note(e, "hls", "ada potongan lebih besar dari ${HLS_UNIT_MAX_BYTES shr 20} MB, lanjut satu koneksi")
                return null
            }
            note(e, "hls", failure.get() ?: "berhenti di potongan ${first + k + 1} dari ${units.size}")
            return Pump.INTERRUPTED
        } finally {
            stop.set(true)
            abortActive()
            pool.shutdownNow()
            synchronized(leaseLock) {
                for (l in leases.values) l.close()
                leases.clear()
                ready.clear()
            }
            Log.i(PARALEL, "akhir hls conns=$workers b=${e.done - b0} ms=${System.currentTimeMillis() - t0} gagal=${failure.get() ?: "-"} n=${e.name}")
        }
    }

    /**
     * v0.36.8: ambil satu potongan HLS utuh ke memori dan buka kalau AES-128 (dipanggil dari thread pekerja, jadi tidak memakai
     * [Ctx.buf]). Diulang [HLS_UNIT_TRIES] kali untuk galat jaringan. Lebih dari [HLS_UNIT_MAX_BYTES] = [HlsTooBig].
     */
    private fun hlsFetchUnit(
        u: HlsUnit,
        headers: Map<String, String>,
        host: String?,
        keys: HashMap<String, ByteArray>,
        limiter: RateLimiter?,
        stop: AtomicBoolean,
        lease: HlsBudget.Lease,
        priority: () -> Boolean = { true },
    ): ByteArray {
        val httpUrl = u.url.toHttpUrlOrNull() ?: throw IOException("alamat potongan tidak valid")
        val hdr = HlsIo.headersFor(headers, host, u.url)
        var last: IOException? = null
        for (attempt in 0 until HLS_UNIT_TRIES) {
            if (stop.get() || isPaused()) throw IOException("dihentikan")
            if (attempt > 0) Thread.sleep(800L * attempt)
            var call: Call? = null
            try {
                val cipher: Cipher? = u.key?.let { k ->
                    val iv = u.iv ?: throw HlsFatal("IV enkripsi tidak ada")
                    val kb = synchronized(keys) {
                        keys[k.url] ?: hlsGet(k.url, HlsIo.headersFor(headers, host, k.url), HLS_KEY_MAX).first.also { keys[k.url] = it }
                    }
                    if (kb.size != 16) throw HlsFatal("kunci enkripsi bukan 16 byte (${kb.size})")
                    val ci = Cipher.getInstance("AES/CBC/PKCS5Padding")
                    ci.init(Cipher.DECRYPT_MODE, SecretKeySpec(kb, "AES"), IvParameterSpec(iv))
                    ci
                }
                val rb = Request.Builder().url(httpUrl).header("User-Agent", UA)
                for ((n, v) in hdr) rb.header(n, v)
                if (u.rangeLen >= 0L) rb.header("Range", "bytes=${u.rangeStart}-${u.rangeStart + u.rangeLen - 1}")
                val cl = wire.segmentClient.newCall(rb.build())
                call = cl
                wire.activeCalls.add(cl)
                return cl.execute().use { r ->
                    if (!r.isSuccessful) throw IOException("HTTP ${r.code}")
                    rejectHtmlUnit(r)
                    val body = r.body ?: throw IOException("balasan kosong")
                    var raw: InputStream = body.byteStream()
                    var lim: HlsLimit? = null
                    checkUnitRange(r, u)
                    if (u.rangeLen >= 0L) {
                        if (r.code == 200 && u.rangeStart > 0L) skipFully(raw, u.rangeStart)
                        lim = HlsLimit(raw, u.rangeLen)
                        raw = lim
                    }
                    val input: InputStream = if (cipher != null) CipherInputStream(raw, cipher) else raw
                    val out = java.io.ByteArrayOutputStream(if (u.rangeLen in 1..HLS_UNIT_MAX_BYTES) u.rangeLen.toInt() else 256 * 1024)
                    val buf = ByteArray(32 * 1024)
                    while (true) {
                        if (stop.get()) throw IOException("dihentikan")
                        val n = input.read(buf)
                        wire.pulled(n)
                        if (n == -1) break
                        if (out.size() + n > HLS_UNIT_MAX_BYTES) throw HlsTooBig()
                        out.write(buf, 0, n)
                        // v0.36.642: pertumbuhan di atas perkiraan menunggu anggaran (2x isi:
                        // array dalam BAOS + salinan toByteArray), kecuali potongan prioritas
                        // penulis. Dulu atLeast menaikkan tanpa batas dan cap bisa dilampaui jauh.
                        if (!lease.growTo(out.size().toLong() * 2L, priority) { stop.get() || isPaused() }) {
                            throw IOException("dihentikan")
                        }
                        limiter?.acquire(n, stop)
                    }
                    if (lim != null && lim.remaining > 0L) throw IOException("potongan terpotong: kurang ${lim.remaining} dari ${u.rangeLen} byte")
                    out.toByteArray()
                }
            } catch (big: HlsTooBig) {
                throw big
            } catch (fatal: HlsFatal) {
                throw fatal
            } catch (io: IOException) {
                last = io
                if (stop.get()) throw io
            } finally {
                call?.let { wire.activeCalls.remove(it) }
            }
        }
        throw last ?: IOException("potongan gagal")
    }

    /**
     * Ambil isi [url] (playlist, kunci, atau potongan VTT) ke memori + alamat final redirect.
     * Ikut diputus oleh Jeda/Batal. [rejectHtml] hanya untuk potongan VTT: playlist HTML
     * dinilai parser dan kunci HTML tertangkap ukuran 16 byte, sedangkan potongan subtitle
     * HTML dulu ikut ter-merge jadi COMPLETE korup.
     */
    private fun hlsGet(
        url: String,
        headers: Map<String, String>,
        max: Long,
        rejectHtml: Boolean = false,
    ): Pair<ByteArray, String> {
        val httpUrl = url.toHttpUrlOrNull() ?: throw IOException("alamat tidak valid: ${url.take(80)}")
        val req = Request.Builder().url(httpUrl).header("User-Agent", UA)
            .apply { for ((n, v) in headers) header(n, v) }
            .build()
        val call = wire.client.newCall(req)
        wire.activeCalls.add(call)
        try {
            return call.execute().use { r ->
                if (!r.isSuccessful) throw IOException("HTTP ${r.code}")
                if (rejectHtml) rejectHtmlUnit(r, subtitle = true)
                val body = r.body ?: throw IOException("balasan kosong")
                // v0.36.624: playlist/kunci tidak meminta Range; 206 slice bukan isi utuh.
                ResumeCheck.freshProblem(r.code, r.header("Content-Range"), body.contentLength(), 0L, requireFull = true)
                    ?.let { throw IOException("balasan 206 tidak diminta: $it") }
                HlsIo.readLimited(body.byteStream(), max) to r.request.url.toString()
            }
        } finally {
            wire.activeCalls.remove(call)
        }
    }

    /**
     * v0.36.650: cookie segmen kedaluwarsa/CDN mengalihkan ke login atau challenge yang
     * membalas 200 `text/html`. Byte halaman itu bukan segmen/trek/subtitle: tolak sebelum
     * dibaca, ditulis, dicatat ukuran/CRC-nya, atau diterima chunk paralel. r2: label saja
     * tidak cukup — segmen samaran `.html` berisi byte media biner tetap jalan, yang ditolak
     * hanya yang awal isinya memang halaman/teks galat ([BodyVerdict]). Label sah lain
     * (termasuk `application/octet-stream` yang salah label dan `text/vtt`) tetap jalan;
     * galat `application/json` berlabel jujur tidak tertangkap cek ini.
     * [okhttp3.Response.peekBody] tidak menghabiskan badan, pembacaan sesudahnya utuh.
     */
    private fun rejectHtmlUnit(r: okhttp3.Response, subtitle: Boolean = false) {
        if (r.body == null) return // badan kosong dinilai jalur kosong sesudah ini
        if (BodyVerdict.classify(r.code, r.header("Content-Type"), peek = { r.peekBody(512).bytes() }, konteks = if (subtitle) BodyVerdict.Konteks.VTT else BodyVerdict.Konteks.HLS) == BodyVerdict.Halaman) {
            throw HlsFatal("dibalas halaman web (text/html), bukan isi media; login/cookie mungkin kedaluwarsa")
        }
    }

    /** v0.36.104: potongan HLS BYTERANGE yang dijawab 206 harus mulai dan berakhir di rentang yang diminta. */
    private fun checkUnitRange(r: okhttp3.Response, u: HlsUnit) {
        if (r.code != 206) return
        // v0.36.624: segmen non-BYTERANGE tidak meminta Range; 206 slice mulai bukan 0
        // bukan segmen utuh (kembar jalur sekuensial). BYTERANGE tetap dinilai rentangnya.
        val problem = if (u.rangeLen >= 0L) {
            ResumeCheck.rangeProblem(r.header("Content-Range"), r.body?.contentLength() ?: -1L, u.rangeStart, u.rangeLen)
        } else {
            ResumeCheck.freshProblem(r.code, r.header("Content-Range"), r.body?.contentLength() ?: -1L, 0L, requireFull = true)
        }
        if (problem != null) throw IOException("rentang potongan: $problem")
    }

    private fun skipFully(input: InputStream, n: Long) {
        var left = n
        val b = ByteArray(8 * 1024)
        while (left > 0L) {
            val r = input.read(b, 0, minOf(b.size.toLong(), left).toInt())
            if (r == -1) throw IOException("respons lebih pendek dari rentang yang diminta")
            left -= r
        }
    }
}

/** v0.36.7: batasi [inp] ke [left] byte pertama (server HLS yang mengabaikan Range membalas seluruh isi). */
private class HlsLimit(private val inp: InputStream, private var left: Long) : InputStream() {
    /** v0.36.104: byte rentang yang belum sampai; > 0 setelah baca habis = potongan terpotong. */
    val remaining: Long get() = left

    override fun read(): Int {
        if (left <= 0L) return -1
        val b = inp.read()
        if (b >= 0) left--
        return b
    }

    override fun read(b: ByteArray, off: Int, len: Int): Int {
        if (left <= 0L) return -1
        val n = inp.read(b, off, minOf(len.toLong(), left).toInt())
        if (n > 0) left -= n
        return n
    }

    override fun close() = inp.close()
}

/**
 * v0.36.640 r2: tunda majunya prefix CRC hanya kalau potongan ini sudah punya byte/catatan
 * ukuran dan deklarasi sekarang tidak membuktikan ukuran yang sama. [declared] -1 = tidak
 * diketahui (chunked); [knownSize] terbukti menang atas [provisional] deklarasi lama.
 */
internal fun deferHlsPrefix(already: Long, knownSize: Long, provisional: Long, declared: Long): Boolean {
    val recorded = if (knownSize >= 0L) knownSize else provisional
    // v0.36.645: chunked/AES tanpa deklarasi DAN tanpa catatan ukuran bukan bukti versi
    // sama (dulu -1 == -1 dianggap sama): prefix resume tidak maju sebelum EOF, supaya
    // ekor versi lain yang putus di tengah tidak mengacuni CRC dan memblokir versi lama.
    // Harga sadar: jeda berulang di potongan chunked besar tidak memajukan catatan
    // sampai satu sesi mencapai EOF potongan itu.
    return (already > 0L && declared < 0L) || ((already > 0L || recorded >= 0L) && declared != recorded)
}

/**
 * v0.36.645: perkiraan lease satu potongan paralel. Ukuran terbukti/provisional menang,
 * tapi rentang playlist ([rangeLen]) adalah alokasi BAOS di muka yang persis, jadi
 * perkiraan tidak boleh di bawahnya; tanpa ketiganya tebakan/terbesar yang terlihat.
 */
internal fun hlsLeaseEstimate(known: Long, seenMax: Long, rangeLen: Long): Long {
    val base = if (known > 0L) known else if (known < -1L) -known - 1L else maxOf(seenMax, HLS_UNIT_GUESS_BYTES)
    return maxOf(base, rangeLen)
}

/** v0.36.8: potongan HLS kebesaran untuk ditahan di memori (jalur paralel turun ke satu per satu). */
private class HlsTooBig : IOException("potongan HLS terlalu besar")

/** v0.36.8: galat potongan HLS yang tidak ada gunanya diulang (kunci atau IV salah). */
private class HlsFatal(message: String) : IOException(message)
