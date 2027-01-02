package app.dumulbungkus.download

import android.util.Log
import app.dumulbungkus.core.RequestSpec
import app.dumulbungkus.core.CompletionProof
import app.dumulbungkus.core.DashMark
import app.dumulbungkus.core.DownloadSource
import app.dumulbungkus.core.MediaKind
import app.dumulbungkus.core.RemoteFile
import app.dumulbungkus.core.ShareInfo
import app.dumulbungkus.core.ExtractScope
import app.dumulbungkus.extract.Extractor
import app.dumulbungkus.core.HeadProbe
import app.dumulbungkus.core.FailureKind
import app.dumulbungkus.core.FreeName
import app.dumulbungkus.core.ProbeReading
import app.dumulbungkus.core.SourcePlan
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * Progres unduhan: file ke-[index] dari [total], [fileBytes] dari [fileTotal] byte,
 * dan progres keseluruhan [overallBytes] dari [overallTotal] byte.
 */
data class ZipProgress(
    val index: Int,
    val total: Int,
    val name: String,
    val fileBytes: Long,
    val fileTotal: Long,
    val overallBytes: Long,
    val overallTotal: Long,
    /** v0.36.24: >= 0 = file ini sudah utuh dan sedang diubah ke MP4 (persen pengubahan); -1 = unduhan biasa. */
    val remuxPercent: Int = -1,
    /** v0.36.718: false = ada file tanpa ukuran rencana, total keseluruhan tidak bisa dihitung. */
    val totalPasti: Boolean = true,
) {
    val filePercent: Int
        get() = if (fileTotal > 0) (fileBytes * 100 / fileTotal).toInt().coerceIn(0, 100) else 0

    val overallPercent: Int
        get() = if (overallTotal > 0) (overallBytes * 100 / overallTotal).toInt().coerceIn(0, 100) else 0

    // v0.36.717 r2: satu file tanpa ukuran rencana: yang ditampilkan progres file ini,
    // supaya kartu, notifikasi, dan sisa waktu membaca angka yang sama
    private val pakaiFile get() = overallTotal <= 0L && total == 1 && fileTotal > 0
    val shownBytes get() = if (pakaiFile) fileBytes else overallBytes
    val shownTotal get() = if (pakaiFile) fileTotal else if (totalPasti) overallTotal else 0L
    val shownPercent get() = if (shownTotal > 0) (shownBytes * 100 / shownTotal).toInt().coerceIn(0, 100) else 0
}

/** File yang gagal / tidak lengkap, beserta nama entry-nya di dalam zip dan alasan gagalnya (kalau diketahui). */
class FailedFile(val name: String, val file: RemoteFile, val reason: String = "") {
    /** Satu baris untuk `_gagal.txt` dan layar: nama + alasan. */
    fun label(): String = if (reason.isEmpty()) name else "$name — $reason"
}

/**
 * Hasil [ZipDownloader.mergeToZip] (v0.36.562, H4): [still] file rencana yang masih gagal (bahan coba ulang), dan
 * [brokenExtra] baris entry luar rencana yang korup / sisa zip lama yang tidak terbaca. [brokenExtra] bukan bahan coba
 * ulang (tidak ada sumber unduhnya), tapi ikut hitungan gagal dan `_gagal.txt`: gabungan yang memuatnya tidak lengkap,
 * jadi zip lama tidak boleh terhapus otomatis atau digantikan.
 */
class MergeResult(val still: List<FailedFile>, val brokenExtra: List<String>)

/**
 * Mengunduh semua file hasil [Extractor] satu per satu dan langsung
 * menuliskannya ke satu file .zip (streaming, tanpa file sementara).
 * Tanpa kompresi, karena musik/video/foto sudah terkompresi, jadi cepat dan hemat baterai.
 *
 * Ketahanan:
 * - Link CDN di-resolve saat file mau diunduh (bukan saat Cek), jadi tidak sempat kedaluwarsa.
 * - Tiap file dicoba sampai [MAX_ATTEMPTS] kali. Kalau putus di tengah jalan, dilanjutkan
 *   dengan header Range ke entry zip yang sama, bukan mengulang dari nol.
 */
data class ProgressLabels(
    val paused: String = "Dijeda",
    val waitWifi: String = "Menunggu Wi-Fi…",
    val skipExisting: String = "Melewati bagian yang sudah ada…",
    val waitNet: String = "Menunggu koneksi…",
    val copyZip: String = "Menyalin isi zip lama:",
    val cancelled: String = "dibatalkan",
    val checkValidator: String = "Memeriksa validator %1\$d/%2\$d %3\$s",
    val validatorOffline: String = "Validator %1\$s belum bisa dicek karena offline; zip lama tidak diubah, coba lagi nanti",
)

class ZipDownloader(
    /** [Extractor] untuk sebuah file (lewat [RemoteFile.source]); dia yang menentukan alamat dan header unduhannya. */
    private val extractorFor: (RemoteFile) -> Extractor? = { null },
    private val isPaused: () -> Boolean = { false },
    /** Sistem melaporkan ada koneksi internet? Kalau tidak (mode pesawat, tanpa sinyal), percobaan tidak dihabiskan sia-sia. */
    private val isOnline: () -> Boolean = { true },
    /**
     * v0.35.92 (Paralel Drive, P3): berapa koneksi yang diminta user untuk satu file (1 = satu koneksi, bawaan).
     * Dibaca tiap file; dibatasi lagi oleh [Extractor.maxConnections] sumbernya.
     */
    private val parallelConnections: () -> Int = { 1 },
    /** v0.35.93 (P4): ukuran potongan pilihan user dalam MB (4, 8, atau 16). Dibaca tiap file. */
    private val chunkMb: () -> Int = { 4 },
    /** v0.35.93 (P4): batas laju total unduhan paralel dalam MB/s; 0 = tanpa batas. Dibaca tiap file. */
    private val rateMbPerSec: () -> Int = { 0 },
    private val labels: ProgressLabels = ProgressLabels(),
) {

    /** v0.36.198 (Fase 3b-3): koneksi dan penghitung bersama semua jalur transport tinggal di [EngineWire]; di sini hanya penunjuk. */
    private val wire = EngineWire()
    private val noRedirectClient: OkHttpClient get() = wire.noRedirectClient
    /** v0.36.199 (Fase 3b-4): jalur transport sekuensial ([SequentialTransport.pump]); satu bundel [wire] + [isPaused] untuk transport berikutnya. */
    private val sequential = SequentialTransport(wire, isPaused, labels)

    /** v0.36.200 (Fase 3b-5): jalur chunk paralel ([ChunkedTransport.pumpChunked]); [connectionsFor] tetap keputusan di sini. */
    private val chunked = ChunkedTransport(wire, isPaused, chunkMb, rateMbPerSec, { abortActive() }, labels)

    /** v0.36.204 (Fase 3b-6): jalur HLS/VTT ([HlsTransport.pumpHls]); pembatas lajunya milik [chunked] karena membaca [rateMbPerSec]. */
    private val hls = HlsTransport(wire, isPaused, { chunked.rateLimiter() }, { abortActive() }, labels)

    /** Sudah menyerah menunggu koneksi: file berikutnya langsung ditandai gagal selama koneksi belum kembali. */
    @Volatile
    private var gaveUp = false

    /**
     * Pastikan ada koneksi sebelum mencoba. Kalau tidak ada, tunggu sampai [OFFLINE_GRACE_MS] (pindah Wi-Fi ke data
     * seluler butuh beberapa detik); Jeda tidak menghabiskan waktu tunggu. Masih tidak ada: false, dan file berikutnya
     * langsung gagal tanpa menunggu lagi, jadi tanpa koneksi unduhan selesai dengan cepat dan tombol Coba ulang muncul.
     */
    private fun awaitNetwork(c: Ctx, e: Entry): Boolean {
        if (isOnline()) {
            gaveUp = false
            return true
        }
        if (gaveUp) return false
        var until = System.currentTimeMillis() + OFFLINE_GRACE_MS
        while (System.currentTimeMillis() < until) {
            c.check()
            if (isPaused()) until = System.currentTimeMillis() + OFFLINE_GRACE_MS
            c.onProgress(
                ZipProgress(
                    index = c.index,
                    total = c.total,
                    name = if (isPaused()) labels.paused else labels.waitNet,
                    fileBytes = e.done,
                    fileTotal = e.expected,
                    overallBytes = c.completedBefore + e.done,
                    overallTotal = c.overallTotal,
                ),
            )
            Thread.sleep(500)
            if (isOnline()) {
                gaveUp = false
                return true
            }
        }
        gaveUp = true
        return false
    }

    private val activeCalls: MutableSet<Call> get() = wire.activeCalls // [EngineWire.activeCalls]

    /** v0.36.116: lihat [EngineWire.pulledBytes]. Pengawas stall [DownloadService] membacanya. */
    val pulledBytes: AtomicLong get() = wire.pulledBytes

    /** v0.36.116: lihat [EngineWire.inQuietPhase]. */
    val inQuietPhase: Boolean get() = wire.inQuietPhase

    private inline fun <T> quiet(block: () -> T): T = wire.quiet(block)

    /**
     * v0.36.125: link share yang sedang diunduh (diisi service sebelum tiap item mulai). Dipakai untuk membaca ulang daftar file
     * kalau alamat unduh kedaluwarsa di tengah unduhan ([LinkRefresh]). Kosong = tidak ada yang bisa diperbarui. Mengganti link
     * membuang hasil pembacaan ulang item sebelumnya.
     */
    @Volatile
    var shareLink: String = ""
        set(v) {
            field = v
            freshFiles = emptyMap()
            freshAt = 0L
            lastRefetch = 0L
        }

    /** path -> file dengan alamat unduh hasil pembacaan ulang terakhir; dipakai file-file berikutnya supaya daftar share tidak dibaca tiap file. */
    @Volatile
    private var freshFiles: Map<String, RemoteFile> = emptyMap()

    @Volatile
    private var freshAt = 0L

    @Volatile
    private var lastRefetch = 0L

    @Volatile
    private var refreshScope: ExtractScope? = null

    /** Putuskan semua koneksi yang sedang berjalan (aman dipanggil dari thread mana pun). */
    fun abortActive() {
        wire.abortCalls()
        refreshScope?.cancel()
    }

    /** Hasil pembacaan ulang yang belum basi untuk file [f] (dicocokkan lewat path), atau null. */
    private fun cachedFresh(f: RemoteFile): RemoteFile? {
        val at = freshAt
        if (at == 0L || System.currentTimeMillis() - at > LinkRefresh.CACHE_TTL_MS) return null
        return freshFiles[LinkRefresh.cacheKey(f)]
    }

    /** File [f] dengan alamat terbaru yang diketahui (file lain di share ini mungkin sudah memicu pembacaan ulang), atau [f] sendiri. */
    private fun latest(f: RemoteFile): RemoteFile = LinkRefresh.usable(f, cachedFresh(f)) ?: f

    /**
     * Alamat unduh [cur] ditolak (403/410): cari alamat baru untuk file [orig]. Pertama dari hasil pembacaan ulang yang sudah ada
     * (file lain sudah memicunya), kalau tidak, baca ulang daftar share lewat [Extractor.refreshFiles] (paling cepat tiap
     * [LinkRefresh.MIN_GAP_MS]). Null = tidak ada alamat yang lebih baru: percobaan ulang biasa.
     */
    private fun refreshedFile(extractor: Extractor, orig: RemoteFile, cur: RemoteFile, e: Entry): RemoteFile? {
        val link = shareLink
        e.refetchBlocked = false
        if (link.isBlank()) return null
        LinkRefresh.usable(cur, cachedFresh(orig))?.let { return it }
        val now = System.currentTimeMillis()
        if (!LinkRefresh.mayRefetch(now, lastRefetch)) {
            e.refetchBlocked = true // v0.36.150 (audit #3): ditunda jeda, bukan ditolak; pemanggil menunggu jeda berlalu
            return null
        }
        lastRefetch = now
        val scope = ExtractScope()
        refreshScope = scope
        var list: List<RemoteFile>? = null
        try {
            list = quiet { extractor.refreshFiles(link, scope) }
        } catch (ce: CancellationException) {
            lastRefetch = 0L // Jeda/Batal memutus pembacaan ini: bukan alasan menahan percobaan berikutnya. Pembatalan sungguhan dicek pemanggil lewat c.check()
        } finally {
            refreshScope = null
        }
        if (list == null) {
            e.refetchBlocked = true // v0.36.150: bacanya gagal (jaringan/Jeda/Batal), bukan share yang tidak punya alamat baru
            return null
        }
        freshFiles = list.associateBy { LinkRefresh.cacheKey(it) }
        freshAt = System.currentTimeMillis()
        val got = LinkRefresh.usable(cur, LinkRefresh.find(list, orig))
        Log.i(REFRESH, "alamat diperbarui=${got != null} file=${e.name} share=${list.size} berkas")
        return got
    }

    /**
     * @return file yang gagal / tidak lengkap (kosong kalau semua sukses), supaya bisa dicoba ulang.
     * Coroutine yang dibatalkan akan melempar CancellationException.
     */
    suspend fun downloadToZip(
        info: ShareInfo,
        out: OutputStream,
        allowed: () -> Boolean = { true },
        keepFolders: Boolean = true,
        smallFirst: Boolean = false,
        privateResume: Boolean = false,
        onProgress: (ZipProgress) -> Unit,
    ): List<FailedFile> = withContext(Dispatchers.IO) {
        val failedFiles = mutableListOf<FailedFile>()
        // nama dihitung dulu menurut urutan asli (sama dengan [plan]), baru urutan unduh boleh berubah
        val named = plan(info, keepFolders, reserveReport = true) // tujuan zip: nama laporan dicadangkan
        val ordered = if (smallFirst) Bandwidth.smallFirst(named) { it.file } else named
        val buf = ByteArray(64 * 1024)
        val okNames = HashSet<String>() // entry yang utuh; sisanya masuk laporan kalau dibatalkan (v0.35.33)
        val overallTotal = info.files.sumOf { it.size }
        val pasti = info.files.none { it.size <= 0L }
        val kirim = { p: ZipProgress -> onProgress(p.copy(totalPasti = pasti)) }
        var completed = 0L
        var lost = 0L // bagian file gagal yang tidak terunduh: dikeluarkan dari total supaya persen dan kecepatan jujur

        ZipOutputStream(BufferedOutputStream(out, 64 * 1024)).use { zip ->
            zip.setLevel(Deflater.NO_COMPRESSION)
            val sink = ZipSink(zip, privateResume)

            try {
            ordered.forEachIndexed { i, item ->
                ensureActive()
                val f = item.file
                val name = item.name
                val entry = Entry(name, f.size)
                val ctx = Ctx(sink, buf, i + 1, ordered.size, completed, overallTotal - lost, kirim, allowed) {
                    ensureActive()
                }
                if (copyOne(ctx, f, entry)) {
                    okNames += name
                    completed += maxOf(f.size, entry.done)
                } else {
                    failedFiles += FailedFile(name, f, entry.lastError)
                    completed += entry.done
                    lost += (f.size - entry.done).coerceAtLeast(0L)
                }
            }
            } catch (ce: CancellationException) {
                // v0.35.33: Batal menutup zip lewat close(); entry yang sedang ditulis ikut tertutup dan zip tampak utuh.
                // Laporan memberi tahu file mana yang belum utuh supaya Berkas menilai Belum lengkap dan bisa dilanjutkan
                writeCancelReport(zip, ordered.filter { it.name !in okNames })
                throw ce
            }

            if (failedFiles.isNotEmpty()) {
                val report = "File berikut gagal diunduh atau tidak lengkap:\n" +
                    failedFiles.joinToString("\n") { it.label() } + "\n"
                writeReport(zip, report)
            }
        }
        failedFiles
    }

    /**
     * v0.36.106: tulis `_gagal.txt` di akhir zip. Entry kembar (ZipException) hanya menggagalkan laporannya: file yang gagal tetap
     * dikembalikan ke pemanggil untuk dicoba ulang, dan zip yang isinya sudah utuh tidak dibuang oleh galat yang menyebar ke atas.
     * Galat tulis yang sebenarnya (IOException lain) tetap dilempar.
     */
    private fun writeReport(zip: ZipOutputStream, report: String) {
        try {
            zip.putNextEntry(ZipEntry(FAIL_REPORT))
            zip.write(report.toByteArray(Charsets.UTF_8))
            zip.closeEntry()
        } catch (e: java.util.zip.ZipException) {
            Log.w("ZipDownloader", "tulis laporan gagal (entry kembar?)", e)
        }
    }

    /** Tulis `_gagal.txt` untuk zip yang dibatalkan: [unfinished] = file yang belum utuh. Galat menulis tidak boleh menutupi pembatalan. */
    private fun writeCancelReport(zip: ZipOutputStream, unfinished: List<FailedFile>, extraLines: List<String> = emptyList()) {
        if (unfinished.isEmpty() && extraLines.isEmpty()) return
        try {
            val report = "File berikut gagal diunduh atau tidak lengkap:\n" +
                (unfinished.map { FailedFile(it.name, it.file, labels.cancelled).label() } + extraLines).joinToString("\n") + "\n"
            zip.putNextEntry(ZipEntry(FAIL_REPORT))
            zip.write(report.toByteArray(Charsets.UTF_8))
            zip.closeEntry()
        } catch (e: Exception) {
            Log.w("ZipDownloader", "tulis laporan batal gagal", e)
        }
    }

    /**
     * Nama tiap file di tujuan (path relatif, nama kembar dibedakan), dihitung sekali supaya coba ulang memakai nama yang sama.
     * [reserveReport] sengaja tanpa nilai bawaan (v0.36.163): true untuk tujuan zip (nama `_gagal.txt` dicadangkan untuk laporan),
     * false untuk tujuan folder. Dulu bawaannya true, jadi ringkasan folder bisa menamai file asli `_gagal.txt` jadi `_gagal (2).txt`.
     */
    fun plan(info: ShareInfo, keepFolders: Boolean, reserveReport: Boolean): List<FailedFile> {
        val names = ZipNames.planNames(info, keepFolders, reserveReport) // v0.36.563 (H6): badan murninya di ZipNames
        return info.files.distinctBy { it.path }.mapIndexed { i, f -> FailedFile(names[i], f) }
    }

    /**
     * Mengunduh [items] langsung ke folder (tanpa zip). File yang sudah ada dengan ukuran sama dilewati,
     * jadi mengulang unduhan yang sama hanya mengambil sisanya. File yang belum selesai ditulis sebagai
     * `nama.part` dan tetap disimpan kalau gagal atau dibatalkan, lalu diteruskan dari byte terakhir pada
     * unduhan berikutnya. @return file yang gagal.
     *
     * v0.36.210 (remux C langkah 4): [afterComplete] pekerjaan sesudah file utuh (ubah `.ts` HLS ke MP4, gabung `.dash`), diisi pemanggil
     * ([FolderRemux.afterComplete] di produksi); dulu kontrak [FolderTarget]. Default tidak berbuat apa-apa. Menerima laporan
     * [CompletedFile] dari [FolderTarget.completeFile], tidak boleh gagal ke luar.
     */
    suspend fun downloadToFolder(
        items: List<FailedFile>,
        folder: FolderTarget, // v0.36.194: kontrak, bukan FolderSink konkret (satu-satunya pelaksana produksi)
        allowed: () -> Boolean = { true },
        afterComplete: (CompletedFile?, (Int) -> Unit, () -> Boolean) -> Unit = { _, _, _ -> },
        onProgress: (ZipProgress) -> Unit,
    ): List<FailedFile> = withContext(Dispatchers.IO) {
        val failed = mutableListOf<FailedFile>()
        val buf = ByteArray(64 * 1024)
        val overallTotal = items.sumOf { it.file.size }
        val pasti = items.none { it.file.size <= 0L }
        val kirim = { p: ZipProgress -> onProgress(p.copy(totalPasti = pasti)) }
        var completed = 0L
        var lost = 0L // bagian file gagal yang tidak terunduh (lihat downloadToZip)
        try {
            items.forEachIndexed { i, item ->
                ensureActive()
                val f = item.file
                val entry = Entry(item.name, f.size)
                val ctx = Ctx(folder, buf, i + 1, items.size, completed, overallTotal - lost, kirim, allowed, folder::completeFile, afterComplete) {
                    ensureActive()
                }
                val ok = if (folder.alreadyThere(item.name, f)) {
                    entry.done = f.size // sudah ada dan utuh: lewati
                    emit(ctx, entry)
                    true
                } else {
                    copyOne(ctx, f, entry)
                }
                if (ok) {
                    completed += maxOf(f.size, entry.done)
                } else {
                    failed += FailedFile(item.name, f, entry.lastError)
                    completed += entry.done
                    lost += (f.size - entry.done).coerceAtLeast(0L)
                }
            }
        } catch (t: Throwable) {
            folder.abort() // tutup file yang sedang ditulis; sisanya (.part) disimpan untuk dilanjutkan
            throw t
        }
        failed
    }

    /**
     * Menggabungkan: isi zip lama disalin ke zip baru ([out]), kecuali `_gagal.txt`. [source] dibuka dua kali
     * (v0.36.562, H4): lintasan pertama memeriksa tiap entry sampai habis (CRC dicek [ZipInputStream] di akhir entry),
     * lintasan kedua menyalin yang terbukti utuh. Dulu satu lintasan: entry korup (CRC tidak cocok) tetap tertulis
     * sebagian lalu zip baru memberi CRC baru atas byte korup itu, entry rencana yang lebih panjang dari rencana
     * diterima apa adanya, dan entry di luar rencana yang rusak hilang diam-diam — gabungan dilaporkan sukses dan zip
     * lama bisa terhapus otomatis. Sekarang entry rencana yang korup atau kepanjangan tidak disalin sama sekali dan
     * diunduh ulang penuh; entry luar rencana yang korup tidak disalin dan dilaporkan di [MergeResult.brokenExtra]
     * (ikut `_gagal.txt` dan hitungan gagal, jadi zip lama tidak terhapus otomatis).
     * [failed] bisa hanya file yang gagal, atau seluruh rencana unduhan (melanjutkan dari zip lama).
     * v0.36.623 (M-C): entry rencana hanya disalin/diteruskan kalau validator di komentar/extra entry-nya
     * terbukti masih satu versi dengan server (probe satu byte sebelum byte lama masuk zip baru). Entry
     * tanpa validator (zip sebelum 623) atau validator berubah disisihkan dan diunduh ulang penuh; kalau
     * unduh ulangnya gagal, isi lama diselamatkan sebagai "(lama)" (tidak beranak kalau salinan "(lama)"
     * berukuran+CRC sama persis sudah ada; beda isi disimpan "(lama 2)") dan file tetap dilaporkan gagal.
     * v0.36.623 r3: probe belum bisa dicek karena offline menghentikan merge sebelum zip baru ditulis
     * (zip lama utuh). Online tapi satu file tetap belum bisa dicek sesudah retry/refresh (403 kuota,
     * 410, 500 terus): isi lamanya dipertahankan dengan nama+validator asli (belum terverifikasi,
     * diprobe lagi di Lanjutkan berikutnya), file itu dilaporkan gagal, file lain tetap digabung.
     * File yang tidak ada sama sekali diunduh penuh di akhir.
     * Zip yang terpotong (mis. app ditutup paksa) dibaca sampai bagian yang rusak; sisanya diunduh.
     * Zip lama tidak diubah.
     */
    suspend fun mergeToZip(
        failed: List<FailedFile>,
        source: () -> InputStream,
        out: OutputStream,
        allowed: () -> Boolean = { true },
        privateResume: Boolean = false,
        onProgress: (ZipProgress) -> Unit,
    ): MergeResult = withContext(Dispatchers.IO) {
        val byName = failed.associateBy { it.name }
        val handled = HashSet<String>()
        val still = mutableListOf<FailedFile>()
        val brokenExtra = mutableListOf<String>() // entry luar rencana yang korup / sisa zip lama yang tidak terbaca
        val buf = ByteArray(64 * 1024)
        val okNames = HashSet<String>() // lihat downloadToZip
        val seenNames = HashSet<String>() // v0.36.111: nama entry zip lama yang sudah dibaca
        // v0.36.601: nama yang sudah/akan tertulis di zip baru; entry luar rencana yang namanya
        // dibersihkan ("../a.txt" -> "a.txt") tidak boleh bentrok dengan rencana/laporan.
        val usedOut = HashSet<String>(byName.keys).apply { add(FAIL_REPORT) }
        val setAsideOld = LinkedHashSet<String>() // v0.36.580 r4 + v0.36.623: entry lama yang tidak disalin di lintasan utama (HLS/DASH, tanpa bukti validator)
        val total = failed.size
        val overallTotal = failed.sumOf { it.file.size }
        val pasti = failed.none { it.file.size <= 0L }
        val kirim = { p: ZipProgress -> onProgress(p.copy(totalPasti = pasti)) }
        var completed = 0L
        var lost = 0L // bagian file gagal yang tidak terunduh (lihat downloadToZip)
        var index = 0
        var lastCopyEmit = 0L

        // progres fase menyalin (index 0 = "menyiapkan"), dibatasi supaya tidak membanjiri layar
        fun copyProgress(label: String, done: Long, size: Long) {
            val now = System.currentTimeMillis()
            if (now - lastCopyEmit < 250L) return
            lastCopyEmit = now
            kirim(ZipProgress(0, total, "${labels.copyZip} $label", done, size, completed + done, overallTotal - lost))
        }

        // lintasan pertama: periksa saja, tidak menulis apa pun. Entry sesudah yang korup tidak bisa dienumerasi lagi
        // lewat aliran, jadi kerusakan di tengah dicatat sebagai sisa yang tidak terbaca (kecuali entry korupnya sendiri
        // di luar rencana: itu sudah terhitung lewat brokenExtra).
        val scan = scanOldZip(source, buf) { ensureActive() }
        if (scan.damaged) {
            val badName = scan.entries.entries.firstOrNull { it.value.broken }?.key
            if (badName == null || badName in byName) brokenExtra += "(sisa isi zip lama tidak terbaca)"
        }

        // v0.36.623 r2: semua probe validator dijalankan SEBELUM zip baru dibuka. Hasil belum-bisa-dicek
        // (offline/gangguan sesaat) menghentikan merge di sini; zip lama tidak diubah dan tidak ada
        // entry sehat yang berubah jadi "(lama)" hanya karena jaringan sedang jelek.
        val probeVerdicts = HashMap<String, ResumeCheck.ZipProbe>()
        val uncheckedKeep = HashSet<String>() // r3: online tapi belum bisa dicek; isi lama dipertahankan apa adanya
        var probeIndex = 0
        var uncheckedStreak = 0 // v0.36.625: server error untuk semua file tidak di-retry satu-satu ratusan kali
        for (ff in failed) {
            val state = scan.entries[ff.name] ?: continue
            if (!CompletionProof.probeZipLayak(ff.file.kind.sizeIsEstimate, state.broken, state.done, ff.file.size, state.truncated)) continue
            probeIndex++
            kirim(ZipProgress(0, total, labels.checkValidator.format(probeIndex, total, ff.name), 0, 0, completed, overallTotal))
            val (verdict, offline) = when {
                state.validator == null -> ResumeCheck.ZipProbe.CHANGED to false
                // Tiga file beruntun belum bisa dicek (online) belum tentu server mati: bisa tiga file
                // yang memang dihapus/dikuota. Sisanya tetap diprobe, tapi sekali saja tanpa retry,
                // jeda, atau refresh; yang berhasil mereset streak, yang gagal dipertahankan belum
                // terverifikasi + dilaporkan gagal. Tanpa ini share ratusan file me-retry tiap file
                // 3x + jeda, tapi melewati sisanya mengunci file sehat di belakang file rusak.
                else -> probeZipValidator(
                    ff, state, allowed, singleAttempt = uncheckedStreak >= MAX_UNCHECKED_STREAK,
                ) { ensureActive() }
            }
            // file tanpa validator tidak menghubungi server: tidak mereset streak error massal
            uncheckedStreak = when {
                verdict == ResumeCheck.ZipProbe.UNCHECKED && !offline -> uncheckedStreak + 1
                state.validator == null -> uncheckedStreak
                else -> 0
            }
            if (verdict == ResumeCheck.ZipProbe.UNCHECKED && offline) {
                throw MergeOfflineException(labels.validatorOffline.format(ff.name))
            }
            if (verdict == ResumeCheck.ZipProbe.UNCHECKED) uncheckedKeep += ff.name
            probeVerdicts[ff.name] = verdict
        }

        ZipOutputStream(BufferedOutputStream(out, 64 * 1024)).use { zip ->
            zip.setLevel(Deflater.NO_COMPRESSION)
            val sink = ZipSink(zip, privateResume)

            try {
            ZipInputStream(BufferedInputStream(source(), 64 * 1024)).use { zin ->
                while (true) {
                    ensureActive()
                    // zip yang terpotong tidak punya akhir yang rapi: berhenti di bagian yang rusak, sisanya diunduh di bawah
                    val src = try {
                        zin.nextEntry
                    } catch (_: Exception) {
                        null
                    } ?: break
                    val name = src.name
                    if (name == FAIL_REPORT) continue
                    // v0.36.111: zip lama buatan alat lain bisa memuat nama yang sama dua kali; ZipOutputStream menolak entry kembar
                    // dan melempar ZipException yang membatalkan seluruh gabungan. Yang pertama dipakai, sisanya dilewati.
                    if (!seenNames.add(name)) {
                        Log.w("ZipDownloader", "entry kembar di zip lama dilewati: $name")
                        continue
                    }
                    val state = scan.entries[name]
                    val ff = byName[name]
                    if (ff == null) {
                        if (state == null || state.broken || state.truncated) {
                            // korup (atau muncul sesudah bagian rusak): jangan salin byte-nya ke zip baru, laporkan
                            brokenExtra += "$name — isi zip lama rusak, tidak disalin"
                            break
                        }
                        // file yang tidak ada di rencana (atau sudah utuh): salin isinya, namanya
                        // dibersihkan dulu (v0.36.601): zip lama buatan alat lain bisa memuat
                        // "../nama", "/nama", "..\nama", "C:/nama" dan itu tidak diteruskan
                        // jadi zip-slip di zip baru. Bentrok sesudah dibersihkan diberi nomor.
                        val outName = ZipNames.unique(ZipNames.safeEntryPath(name), usedOut) +
                            if (name.endsWith('/') || name.endsWith('\\')) "/" else ""
                        kirim(ZipProgress(0, total, "${labels.copyZip} $outName", 0, 0, completed, overallTotal))
                        sink.beginRaw(outName, src.extra) // v0.36.623: extra/komentar validator diteruskan
                        var broken = false
                        while (true) {
                            ensureActive()
                            val n = try {
                                zin.read(buf)
                            } catch (_: Exception) {
                                broken = true
                                -1
                            }
                            if (n == -1) break
                            sink.write(buf, 0, n)
                        }
                        sink.end()
                        if (broken) {
                            brokenExtra += "$name — isi zip lama rusak, tidak disalin"
                            break
                        }
                        continue
                    }

                    // v0.36.580 r3 (H5 sisa): file HLS/DASH tidak disalin dari zip lama. Byte salinan masuk zip baru
                    // sebelum playlist dibaca, jadi batas terverifikasi catatan ukuran+CRC tidak bisa memotongnya
                    // di pumpHls (entry sudah open) dan segmen yang berubah bisa tersambung jadi COMPLETE campuran.
                    // Entry lama dikuras, file diunduh ulang penuh di bawah; harga kuota, bukan file campuran.
                    // r4: kalau unduh ulangnya gagal (link kedaluwarsa), isinya diselamatkan sesudah semua unduhan.
                    if (ff.file.kind.sizeIsEstimate) {
                        Log.i("ZipDownloader", "entry HLS/DASH zip lama tidak disalin, unduh ulang: $name")
                        if (state != null && !state.broken && state.done > 0L) setAsideOld += name
                        if (drainEntry(zin, buf) { ensureActive() } != DRAIN_OK) break
                        continue
                    }
                    // v0.36.570 (NB-M3): entry terpotong persis di ukuran rencana belum terbukti utuh: CRC/
                    // descriptor-nya adalah bagian yang hilang, jadi byte-nya tidak disalin apa adanya.
                    // Aliran memang habis di entry ini, jadi berhenti membaca; file diunduh ulang penuh di bawah.
                    if (state != null && state.truncated && ff.file.size > 0 && state.done == ff.file.size) {
                        Log.w("ZipDownloader", "entry zip lama terpotong persis di ukuran rencana, unduh ulang: $name")
                        if (state.done > 0L) setAsideOld += name // v0.36.623: gagal unduh ulang = diselamatkan "(lama)"
                        break
                    }
                    if (state == null || state.broken) {
                        // korup: byte lamanya tidak dipercaya dan tidak diselamatkan, file diunduh ulang penuh
                        // di bawah (tidak ditandai handled). Alirannya dikuras supaya entry berikutnya tetap terbaca;
                        // kalau pengurasan ikut gagal, sisanya memang tidak terbaca dan file rencana diunduh di bawah.
                        Log.w("ZipDownloader", "entry zip lama tidak dipakai, unduh ulang: $name")
                        if (drainEntry(zin, buf) { ensureActive() } != DRAIN_OK) break
                        continue
                    }
                    // v0.36.623 (M-C): entry kosong tidak disalin: entry barunya dibuka sesudah validator
                    // tertangkap, jadi komentarnya ikut tertulis untuk Lanjutkan berikutnya.
                    if (state.done == 0L && ff.file.size > 0L) {
                        if (drainEntry(zin, buf) { ensureActive() } != DRAIN_OK) break
                        continue
                    }
                    // r3: belum bisa dicek padahal online: salin isi lama nama+validator asli, laporkan gagal,
                    // jangan unduh ulang buta dan jangan kunci file lain. Probe lagi di Lanjutkan berikutnya.
                    if (name in uncheckedKeep) {
                        handled += name; index++
                        sink.beginWithValidator(name, state.validator, state.validatorSource)
                        var copied = 0L; var brokenKeep = false
                        while (true) { ensureActive(); val n = try { zin.read(buf) } catch (_: Exception) { brokenKeep = true; -1 }
                            if (n == -1) break; sink.write(buf, 0, n); copied += n; copyProgress(name, copied, ff.file.size) }
                        sink.end()
                        still += FailedFile(ff.name, ff.file, if (brokenKeep) "isi zip lama rusak" else "validator belum bisa dicek; isi lama dipertahankan belum terverifikasi")
                        completed += copied; lost += (ff.file.size - copied).coerceAtLeast(0L)
                        if (brokenKeep) break
                        continue
                    }
                    // v0.36.623 (M-C): kepanjangan, ukuran rencana tidak diketahui, atau validator tidak
                    // terbukti satu versi = byte lama tidak disalin/disambung. Disisihkan, diunduh ulang
                    // penuh di bawah, dan diselamatkan "(lama)" kalau unduh ulangnya gagal. Entry kosong
                    // tidak punya byte yang perlu dibuktikan, jalurnya seperti dulu.
                    if (CompletionProof.salinZipTanpaBukti(state.done, ff.file.size, probeVerdicts[name] == ResumeCheck.ZipProbe.PROVEN)) {
                        Log.i("ZipDownloader", "entry zip lama tanpa bukti validator, unduh ulang: $name")
                        setAsideOld += name
                        if (drainEntry(zin, buf) { ensureActive() } != DRAIN_OK) break
                        continue
                    }

                    // file yang ada di rencana: salin bagian yang ada; kalau belum penuh, lanjutkan dari byte terakhir
                    handled += name
                    index++
                    val entry = Entry(name, ff.file.size)
                    entry.validator = state.validator // v0.36.623: terbukti probe; resume menilai lagi di copyOne
                    entry.validatorSource = state.validatorSource
                    var broken = false
                    var streamDead = false // zip lama habis di tengah entry ini: sesudah file ini tidak ada entry lagi
                    if (ff.file.size > 0) {
                        sink.beginWithValidator(name, state.validator, state.validatorSource)
                        entry.open = true
                        entry.prefilled = true // byte salinan zip lama; pumpHls wajib memverifikasinya dulu (580 r3)
                        while (true) {
                            ensureActive()
                            val n = try {
                                zin.read(buf)
                            } catch (ex: Exception) {
                                if (isTruncation(ex)) streamDead = true else broken = true
                                -1
                            }
                            if (n == -1) break
                            sink.write(buf, 0, n)
                            entry.done += n
                            copyProgress(name, entry.done, ff.file.size)
                        }
                    } // ukuran tidak diketahui: bagian lama dibuang, unduh ulang dari awal
                    val ctx = Ctx(sink, buf, index, total, completed, overallTotal - lost, kirim, allowed) { ensureActive() }
                    val salinan = CompletionProof.salinanZip(broken, streamDead, entry.open, entry.done, ff.file.size)
                    val ok = if (salinan == CompletionProof.SalinanZip.SAH) {
                        sink.end()
                        true
                    } else if (salinan == CompletionProof.SalinanZip.RUSAK) {
                        // v0.36.570 (NB-M3): aliran habis persis di ukuran rencana (berubah sejak lintasan
                        // pemeriksaan): CRC tidak terbukti, jangan dinyatakan utuh seperti di atas.
                        // berubah sejak lintasan pemeriksaan: jangan dinyatakan utuh, jangan disambung dari byte korup
                        entry.lastError = "isi zip lama rusak"
                        if (entry.open) sink.end()
                        false
                    } else {
                        copyOne(ctx, ff.file, entry)
                    }
                    if (ok) {
                        okNames += ff.name
                        completed += maxOf(ff.file.size, entry.done)
                    } else {
                        still += FailedFile(ff.name, ff.file, entry.lastError)
                        completed += entry.done
                        lost += (ff.file.size - entry.done).coerceAtLeast(0L)
                    }
                    if (broken || streamDead) break
                }
            }

            // file yang belum punya entry sama sekali di zip lama (atau tidak terbaca karena zip terpotong/rusak,
            // atau entry lamanya korup/kepanjangan sehingga sengaja tidak disalin)
            for (ff in failed) {
                if (ff.name in handled) continue
                ensureActive()
                index++
                val entry = Entry(ff.name, ff.file.size)
                val ctx = Ctx(sink, buf, index, total, completed, overallTotal - lost, kirim, allowed) { ensureActive() }
                if (copyOne(ctx, ff.file, entry)) {
                    okNames += ff.name
                    completed += maxOf(ff.file.size, entry.done)
                } else {
                    still += FailedFile(ff.name, ff.file, entry.lastError)
                    completed += entry.done
                    lost += (ff.file.size - entry.done).coerceAtLeast(0L)
                }
            }

            // v0.36.580 r4 + v0.36.623: unduh ulang gagal = zip baru tidak boleh kehilangan yang sudah ada
            // di zip lama (bisa jadi file utuh). Disalin terpisah bernama "(lama)", tidak pernah disambung
            // ke unduhan baru. Rescue hanya dilewati kalau salinan "(lama)" yang sudah ikut tersalin
            // berukuran+CRC sama persis dengan isi yang mau diselamatkan (tidak beranak); beda isi
            // (mis. "(lama)" versi v0, entry rencana v1) tetap diselamatkan sebagai "(lama 2)".
            val rescue = setAsideOld.filterTo(HashSet()) { name ->
                if (name in okNames) return@filterTo false
                val lama = lamaName(name)
                val lamaState = scan.entries[lama]
                val state = scan.entries[name]
                lama in byName || lamaState == null || lamaState.broken || lamaState.truncated ||
                    state == null || lamaState.done != state.done || lamaState.crc != state.crc
            }
            if (rescue.isNotEmpty()) {
                val used = usedOut // v0.36.601: bentrok dinilai terhadap nama yang benar-benar tertulis
                ZipInputStream(BufferedInputStream(source(), 64 * 1024)).use { zin ->
                    while (rescue.isNotEmpty()) {
                        ensureActive()
                        val src = try {
                            zin.nextEntry
                        } catch (_: Exception) {
                            null
                        } ?: break
                        if (!rescue.remove(src.name)) continue
                        sink.beginRaw(oldCopyName(src.name, used), src.extra)
                        while (true) {
                            ensureActive()
                            val n = try {
                                zin.read(buf)
                            } catch (_: Exception) {
                                -1
                            }
                            if (n == -1) break
                            sink.write(buf, 0, n)
                        }
                        sink.end()
                    }
                }
            }

            } catch (ce: CancellationException) {
                writeCancelReport(zip, failed.filter { it.name !in okNames }, brokenExtra)
                throw ce
            }

            if (still.isNotEmpty() || brokenExtra.isNotEmpty()) {
                val report = "File berikut gagal diunduh atau tidak lengkap:\n" +
                    (still.map { it.label() } + brokenExtra).joinToString("\n") + "\n"
                writeReport(zip, report)
            }
        }
        MergeResult(still, brokenExtra)
    }

    /** v0.36.623: nama salinan lama pertama `a/v.ts` -> `a/v (lama).ts` (tanpa memeriksa bentrok). */
    private fun lamaName(rawName: String): String =
        // v0.36.601: salinan lama tidak meneruskan zip-slip
        FreeName.numbered(ZipNames.safeEntryPath(rawName), 1, FreeName.Konteks.PATH_LIST, FreeName::labelLama)

    /** v0.36.580 r4: `a/v.ts` jadi `a/v (lama).ts`, lalu `(lama 2)`, dst; nama yang sudah dipakai dilewati. */
    private fun oldCopyName(rawName: String, used: MutableSet<String>): String =
        FreeName.bebas(
            FreeName.kandidat(
                ZipNames.safeEntryPath(rawName),
                mulai = 1,
                konteks = FreeName.Konteks.PATH_LIST,
                termasukAsli = false,
                label = FreeName::labelLama,
            ),
        ) { !used.add(it) }!!

    /**
     * v0.36.623 (M-C) r2: buktikan validator entry zip lama masih satu versi dengan server, SEBELUM
     * byte lamanya masuk zip baru dan sebelum zip baru dibuka. Probe satu byte: byte terakhir untuk
     * entry utuh (206, bukan 416 yang sering tanpa ETag dan bisa dijawab tanpa cek If-Range), byte
     * pertama yang belum ada untuk entry sebagian. Vonisnya [ResumeCheck.zipProbeVerdict] tiga macam:
     * terbukti, berubah (unduh ulang), belum bisa dicek. Yang belum bisa dicek di-retry sampai
     * [MAX_ATTEMPTS] kali dan alamatnya di-refresh dulu kalau ditolak 403/410; Jeda/waiting-gate yang
     * memutus probe ditunggu lalu probe diulangi tanpa menghabiskan percobaan. Tetap belum bisa dicek
     * Hasil kedua true hanya bila offline: pemanggil menghentikan merge; UNCHECKED online per file saja.
     * Tanpa extractor/sumber pemilik validator = berubah: unduh ulang yang menentukan, seperti dulu.
     */
    private fun probeZipValidator(
        ff: FailedFile, state: OldEntry, allowed: () -> Boolean, singleAttempt: Boolean = false, check: () -> Unit,
    ): Pair<ResumeCheck.ZipProbe, Boolean> {
        // v0.36.625 r2: sesudah streak error massal, satu request saja per file (tanpa retry/jeda/refresh)
        val maxAttempts = if (singleAttempt) 1 else MAX_ATTEMPTS
        val saved = state.validator ?: return ResumeCheck.ZipProbe.CHANGED to false
        val extractor = extractorFor(ff.file) ?: return ResumeCheck.ZipProbe.CHANGED to false
        val probeAt = if (state.done == ff.file.size) state.done - 1 else state.done
        var cur = latest(ff.file)
        var refreshes = 0
        var refreshWaits = 0
        var attempt = 0
        while (true) {
            // Jeda / menunggu Wi-Fi ditahan seperti unduhan biasa, bukan dianggap tidak terbukti
            quiet {
                while (isPaused() || !allowed()) {
                    check()
                    Thread.sleep(500)
                }
            }
            check()
            if (!awaitProbeOnline(allowed, check)) return ResumeCheck.ZipProbe.UNCHECKED to true
            val sources = try {
                quiet { extractor.resolveDownload(cur, headProbe) }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Exception) {
                check()
                if (isPaused() || !allowed()) continue // Jeda memutus pembacaan: ulangi sesudah lanjut
                if (++attempt >= maxAttempts) return ResumeCheck.ZipProbe.UNCHECKED to false
                Thread.sleep(FailureKind.backoffMs(attempt))
                continue
            }
            val src = sources.firstOrNull {
                !it.hls && !it.dash && ResumeCheck.sameValidatorSource(state.validatorSource, it.tag)
            } ?: return ResumeCheck.ZipProbe.CHANGED to false
            check()
            val req = RequestSpec(src.url, UA, src.headers, range = "bytes=$probeAt-$probeAt", ifRange = ResumeCheck.ifRangeValidator(saved), browserDownload = src.browserDownload).build()
            val call = wire.client.newCall(req)
            activeCalls.add(call) // Jeda/Batal ikut memutus probe
            val verdict = try {
                quiet { call.execute() }.use { r ->
                    ResumeCheck.zipProbeVerdict(
                        saved, r.code, r.header("Content-Range"), r.body?.contentLength() ?: -1L,
                        state.done, ff.file.size, probeAt, r.header("ETag"), r.header("Last-Modified"),
                    ) to r.code
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Exception) {
                check() // Batal yang memutus probe dilempar di sini, bukan dianggap belum bisa dicek
                if (isPaused() || !allowed()) continue // Jeda memutus probe: tunggu, ulangi, percobaan utuh
                if (++attempt >= maxAttempts) return ResumeCheck.ZipProbe.UNCHECKED to false
                Thread.sleep(FailureKind.backoffMs(attempt))
                continue
            } finally {
                activeCalls.remove(call)
            }
            if (verdict.first != ResumeCheck.ZipProbe.UNCHECKED) return verdict.first to false
            // alamat kedaluwarsa: baca ulang share dulu, probe lagi dengan alamat segar
            if (SourcePlan.probeBolehRefresh(singleAttempt, verdict.second, LinkRefresh.mayRefresh(refreshes))) {
                val probeEntry = Entry(ff.name, ff.file.size)
                val fresh = refreshedFile(extractor, ff.file, cur, probeEntry)
                check()
                if (fresh != null) {
                    cur = fresh
                    refreshes++
                    continue
                }
                if (isPaused() || !allowed()) continue
                if (probeEntry.refetchBlocked && LinkRefresh.mayWait(refreshWaits)) {
                    // r3: refresh ketahan jeda minimum bukan kegagalan probe; tunggu jeda, percobaan utuh
                    refreshWaits++
                    Thread.sleep(LinkRefresh.gapLeft(System.currentTimeMillis(), lastRefetch).coerceAtLeast(500L))
                    continue
                }
            }
            if (++attempt >= maxAttempts) return ResumeCheck.ZipProbe.UNCHECKED to false
            Thread.sleep(FailureKind.backoffMs(attempt))
        }
    }

    /** Tunggu koneksi untuk probe sampai [OFFLINE_GRACE_MS]; Jeda/gate tidak menghabiskan waktu tunggu. */
    private fun awaitProbeOnline(allowed: () -> Boolean, check: () -> Unit): Boolean {
        if (isOnline()) return true
        var until = System.currentTimeMillis() + OFFLINE_GRACE_MS
        while (System.currentTimeMillis() < until) {
            check()
            if (isPaused() || !allowed()) until = System.currentTimeMillis() + OFFLINE_GRACE_MS
            Thread.sleep(500)
            if (isOnline()) return true
        }
        return false
    }

    /**
     * Keadaan satu entry zip lama sesudah dibaca di lintasan pemeriksaan: [done] byte terbaca, [broken] = korup di
     * tengah (CRC tidak cocok dsb), [truncated] = berkas berhenti di tengah entry (app ditutup paksa; byte yang
     * terbaca adalah awalan yang sah, jadi entry rencana diteruskan dari byte terakhir seperti dulu).
     */
    private class OldEntry(
        val done: Long,
        /** v0.36.623 r2: CRC32 byte yang terbaca; pembanding rescue "(lama)" beda isi. */
        val crc: Long = 0L,
        val broken: Boolean,
        val truncated: Boolean = false,
        /** v0.36.623 (M-C): validator dari komentar/extra entry, null = zip sebelum 623 / alat lain. */
        val validator: String? = null,
        val validatorSource: String? = null,
    )

    /** Hasil lintasan pemeriksaan zip lama: entry pertama per nama + [damaged] = ada bagian yang tidak terbaca. */
    private class OldScan(val entries: Map<String, OldEntry>, val damaged: Boolean)

    /**
     * Lintasan pertama [mergeToZip]: baca semua entry zip lama sampai habis tanpa menulis, supaya entry korup ketahuan
     * SEBELUM byte-nya masuk zip baru (sesudah tertulis, CRC barunya mencuci byte korup jadi tampak utuh). Berhenti di
     * entry pertama yang rusak: sesudah itu aliran tidak bisa dipercaya lagi. Zip terpotong yang bersih (app ditutup
     * paksa, entry terakhir pendek tanpa galat) bukan [OldScan.damaged]: sisanya memang diteruskan/diunduh seperti dulu.
     */
    private fun scanOldZip(source: () -> InputStream, buf: ByteArray, check: () -> Unit): OldScan {
        val entries = LinkedHashMap<String, OldEntry>()
        var damaged = false
        ZipInputStream(BufferedInputStream(source(), 64 * 1024)).use { zin ->
            while (true) {
                check()
                val src = try {
                    zin.nextEntry
                } catch (_: Exception) {
                    damaged = true
                    null
                } ?: break
                val name = src.name
                if (name == FAIL_REPORT || name in entries) {
                    when (drainEntry(zin, buf, check)) {
                        DRAIN_OK -> continue
                        DRAIN_TRUNCATED -> break // berkas habis di entry ini: tidak ada entry sesudahnya, bukan kerusakan
                        else -> {
                            damaged = true
                            break
                        }
                    }
                }
                var done = 0L
                val crc = java.util.zip.CRC32()
                var broken = false
                var truncated = false
                while (true) {
                    check()
                    val n = try {
                        zin.read(buf)
                    } catch (ex: Exception) {
                        if (isTruncation(ex)) truncated = true else broken = true
                        -1
                    }
                    if (n == -1) break
                    crc.update(buf, 0, n)
                    done += n
                }
                val v = ZipEntryValidator.decode(src.extra)
                entries[name] = OldEntry(done, crc.value, broken, truncated, v?.first, v?.second)
                if (broken) {
                    damaged = true
                    break
                }
                if (truncated) break // berkas habis di tengah entry ini: tidak ada entry sesudahnya
            }
        }
        return OldScan(entries, damaged)
    }

    /** Berkas berhenti di tengah entry (bukan korup): byte yang sudah terbaca adalah awalan yang sah. */
    private fun isTruncation(ex: Exception): Boolean =
        ex is java.io.EOFException ||
            (ex is java.util.zip.ZipException && ex.message.orEmpty().contains("unexpected EOF", ignoreCase = true))

    /** Kuras sisa entry yang sedang terbuka: [DRAIN_OK] habis bersih, [DRAIN_TRUNCATED] berkas habis di tengah, [DRAIN_BROKEN] korup. */
    private fun drainEntry(zin: ZipInputStream, buf: ByteArray, check: () -> Unit): Int {
        while (true) {
            check()
            val n = try {
                zin.read(buf)
            } catch (ex: Exception) {
                return if (isTruncation(ex)) DRAIN_TRUNCATED else DRAIN_BROKEN
            }
            if (n == -1) return DRAIN_OK
        }
    }

    /**
     * Nama [limit] entry pertama di zip ([source]), tanpa `_gagal.txt`. Dipakai untuk menebak apakah zip lama dibuat dengan
     * atau tanpa struktur folder. Zip yang terpotong dibaca sampai bagian yang rusak.
     */
    fun peekEntryNames(source: InputStream, limit: Int): List<String> {
        val names = mutableListOf<String>()
        try {
            ZipInputStream(BufferedInputStream(source, 64 * 1024)).use { zin ->
                while (names.size < limit) {
                    val e = zin.nextEntry ?: break
                    if (e.name != FAIL_REPORT) names += e.name
                }
            }
        } catch (_: Exception) {
            // zip terpotong: pakai nama yang sempat terbaca
        }
        return names
    }

    /**
     * Satu file: coba sampai [MAX_ATTEMPTS] kali, lanjut dari byte terakhir kalau putus.
     * Jeda dari user tidak menghabiskan percobaan. Mode folder: sisa dari sesi lalu (.part) diteruskan.
     */
    private fun copyOne(c: Ctx, f: RemoteFile, e: Entry): Boolean {
        c.sink.tag(e.name, f.path, f.size, FolderLedger.resumeEstimated(f), FolderLedger.variant(f), FolderLedger.trackable(f)) // v0.36.645: plain-unknown hanya disambung bila FolderSink punya validator kuat
        if (!e.open && e.done == 0L) e.done = c.sink.partialSize(e.name, f.size)
        if (e.done > 0L && e.validator == null) {
            c.sink.partialValidator(e.name)?.let { (v, src) -> e.validator = v; e.validatorSource = src }
        }

        // v0.36.562 (M11/H4): sisa yang lebih panjang dari ukuran rencana bukan file ini; jangan diresmikan, jangan
        // diteruskan. Sisa dibiarkan apa adanya (user bisa menghapusnya), file ini gagal dengan alasan jelas.
        if (CompletionProof.sisaKepanjangan(e.open, f.size, e.done, f.kind.sizeIsEstimate)) {
            note(e, "sisa", "sisa unduhan ${e.done} byte lebih besar dari ukuran rencana ${f.size} byte")
            return false
        }

        // HLS: f.size hanya perkiraan, jadi "sisa sudah penuh" tidak bisa disimpulkan dari ukuran (pumpHls menilainya dari isi playlist)
        if (CompletionProof.sisaPenuhDiresmikan(e.open, f.size, e.done, f.kind.sizeIsEstimate, e.validator != null)) {
            // v0.36.600: sisa penuh yang punya validator tidak diresmikan buta; ia lewat probe
            // Range di loop bawah (416/200 dinilai validatornya) sebelum dinyatakan utuh.
            // Tanpa validator tidak ada bukti yang bisa dicek, perilaku lama tetap jalan.
            // sisa dari sesi lalu ternyata sudah penuh: tinggal diresmikan
            try {
                c.sink.saveValidator(e.name, e.validator, e.validatorSource) // v0.36.623: komentar entry zip
                c.sink.begin(e.name, e.done)
                e.open = true
                e.complete = true
            } catch (x: ResumeLostException) {
                Log.w("ZipDownloader", "sisa ${e.name} hilang sebelum diresmikan, mulai dari awal: ${x.message}")
                e.done = 0L // .part hilang di antara pengecekan dan pembukaan: diulang dari awal di loop di bawah
            }
        }

        val extractor = extractorFor(f)
        if (extractor == null) note(e, "sumber", "sumber unduhan tidak dikenali")

        var cur = latest(f) // v0.36.125: alamat terbaru yang diketahui (file lain di share ini mungkin sudah memicu pembacaan ulang)
        var refreshes = 0
        var refreshWaits = 0 // v0.36.150 (audit #3): berapa kali file ini menunggu jeda baca-ulang berlalu
        var attempt = 0
        var resumed = false // baru lanjut dari jeda: tidak perlu menunggu jeda antar percobaan
        var chunkedOk = true // v0.35.92: gagal sekali di file ini = sisanya satu koneksi (tidak dicoba lagi)
        while (extractor != null && !e.complete && attempt < MAX_ATTEMPTS) {
            c.check()
            if (!awaitNetwork(c, e)) {
                note(e, "jaringan", "tidak ada koneksi internet")
                break
            }
            if (attempt > 0 && !resumed) {
                Thread.sleep(FailureKind.backoffMs(attempt))
                c.check()
            }
            resumed = false

            waitUntilAllowed(c, e, wire, isPaused, labels)
            e.lastError = "" // hanya alasan percobaan terakhir yang disimpan
            e.sawExpiry = false
            // .part hilang atau terpotong sejak dicek (dihapus pihak lain, folder berubah): mulai dari awal, jangan lanjut ke lubang.
            // Dicek SEBELUM request dibuat supaya header Range sejalan dengan e.done, dan tanpa melempar yang membatalkan seluruh batch.
            if (!e.open && e.done > 0L && !c.sink.validResume(e.name, e.done)) {
                Log.w("ZipDownloader", "sisa ${e.name} hilang/terpotong, mulai dari awal (dulu ${e.done}B)")
                e.done = 0L
            }
            emit(c, e) // tampilkan nama file dulu, jangan diam di "Menyiapkan…" selama menghubungi server

            try {
            // v0.36.106: galat dari sumber (token, alamat rusak) menggagalkan percobaan file ini saja, bukan seluruh batch
            val sources = try {
                quiet { extractor.resolveDownload(cur, headProbe) } // v0.36.116: menyelesaikan sumber bisa lama, bukan stall
            } catch (ce: CancellationException) {
                throw ce
            } catch (x: Exception) {
                note(e, "sumber", x.message.orEmpty().ifEmpty { x.javaClass.simpleName })
                attempt++
                continue
            }

            // v0.36.7: playlist HLS tidak lewat jalur Range per file; segmennya diambil lalu disambung berurutan.
            // v0.36.8: jumlah koneksi mengikuti setelan paralel (dibatasi sumbernya); 1 = satu per satu seperti v0.36.7
            // v0.36.25: DASH Facebook memakai jalur yang sama (dua potongan: video, lalu suara), selalu satu koneksi: potongannya seluruh file
            val hlsSrc = sources.firstOrNull { it.hls || it.dash }
            if (hlsSrc != null && SourcePlan.langkah(adaHls = true, koneksiParalel = null) == SourcePlan.Langkah.HLS) {
                val r = hls.pumpHls(c, e, hlsSrc, if (hlsSrc.dash) 1 else hlsConnections(extractor))
                when (SourcePlan.sesudahHls(r.keHasil())) {
                    SourcePlan.Aksi.SELESAI -> {
                        e.complete = true
                        break
                    }
                    SourcePlan.Aksi.ULANG_GRATIS -> {
                        resumed = true
                        continue
                    }
                    SourcePlan.Aksi.BERHENTI -> break
                    else -> { // COBA_LAGI
                        attempt++
                        continue
                    }
                }
            }

            // v0.35.92 (Paralel Drive, P3): beberapa koneksi untuk satu file kalau user memintanya dan sumbernya mengizinkan.
            // Apa pun yang salah = turun ke satu koneksi untuk sisa file ini, mulai dari byte terakhir yang tertulis berurutan.
            // validator byte lama milik sumber lain: paralel hanya memakai sources[0], jangan kirim
            // validator itu ke sumber yang salah; jalur sekuensial di bawah memilih sumber yang cocok
            // Pemilik validator tidak muncul lagi di daftar sumber (mis. probe CDN gagal dan yang
            // tersisa bukan keluarga validatornya): jangan lewati semua sumber selamanya. Belum
            // terbuka = ulang dari nol, .part lama disisihkan begin() jadi (lama). Sudah terbuka
            // (entry zip/byte sesi ini) tidak bisa dipotong, tetap gagal terang lewat jalur lewati.
            // v0.36.677: gerbang validator sumber satu pintu CompletionProof.gerbangSumber
            val gerbang = CompletionProof.gerbangSumber(
                done = e.done, adaValidator = e.validator != null, lemah = ResumeCheck.isWeak(e.validator),
                adaPemilik = e.validatorSource != null, open = e.open, adaSumber = sources.isNotEmpty(),
                pemilikDiDaftar = sources.any { ResumeCheck.sameValidatorSource(e.validatorSource, it.tag) },
                pertamaCocok = sources.firstOrNull()?.let { ResumeCheck.sameValidatorSource(e.validatorSource, it.tag) } == true,
            )
            if (gerbang.resetPemilikHilang) {
                note(e, "validator", "sumber pemilik validator ${e.validatorSource} tidak ada, ulang dari awal")
                e.done = 0L
                e.validator = null
                e.validatorSource = null
                c.sink.saveValidator(e.name, null, null)
            }
            val chunkSourceOk = gerbang.paralelBoleh
            val conns = if (chunkedOk && chunkSourceOk) connectionsFor(extractor, cur, e) else 1
            if (SourcePlan.langkah(adaHls = false, koneksiParalel = conns) == SourcePlan.Langkah.PARALEL_LALU_SEKUENSIAL && sources.isNotEmpty()) {
                val r = chunked.pumpChunked(c, cur, e, sources[0], conns) { why ->
                    // sumber opt-in (TeraBox): cooldown hanya kalau sumbernya yang menolak (balasan salah: 403, 429, 200 tanpa Range,
                    // halaman verifikasi). Putus jaringan biasa tidak: file ini sudah turun ke satu koneksi, file berikutnya boleh mencoba lagi
                    if (extractor.stickyFallback && ParallelCooldown.isSignal(why)) {
                        ParallelCooldown.mark(extractor.id)
                        Log.i(PARALEL, "sinyal sumber menolak paralel, cooldown ${ParallelCooldown.MS / 60000} menit id=${extractor.id} alasan=${why?.message.orEmpty()} n=${e.name}")
                    }
                }
                when (SourcePlan.sesudahParalel(r.keHasil())) {
                    SourcePlan.Aksi.SELESAI -> {
                        e.complete = true
                        break
                    }
                    SourcePlan.Aksi.ULANG_GRATIS -> {
                        resumed = true
                        continue
                    }
                    else -> chunkedOk = false // JATUH_SEKUENSIAL: attempt yang sama
                }
            }

            var result = Pump.BAD
            for (src in sources) {
                c.check()
                // v0.36.587 (M11): masih ada byte lama bervalidator sumber lain; sumber ini tidak
                // boleh menyambung di atasnya tanpa If-Range (mis. sesudah sumber pertama FATAL
                // karena validator beda, e.done tidak berubah). Lewati selama byte lama masih ada.
                if (!CompletionProof.bolehSumber(e.done, e.validator != null, ResumeCheck.isWeak(e.validator), ResumeCheck.sameValidatorSource(e.validatorSource, src.tag))) {
                    note(e, src.tag, "dilewati: byte lama dari sumber ${e.validatorSource}")
                    continue
                }
                // v0.36.570 (NB-L1): request dibangun per sumber dari byte terakhir SAAT INI, dan oversize
                // (FATAL) dari satu sumber tidak mematikan sumber berikutnya: badan galat/versi lain dari
                // sumber pertama masih bisa digantikan sumber kedua yang benar. Semua sumber oversize =
                // hasil akhir FATAL, percobaan tidak diulang seperti dulu. Pindah sumber hanya kalau tidak ada byte tertulis.
                val before = e.done
                result = sequential.pump(c, buildRequest(src, e), e, src.tag, src.explainHtml, src.followHtml)
                // byte dari sumber yang ternyata salah sudah tertulis: sumber lain tidak boleh menyambung di atasnya
                if (!SourcePlan.lanjutSumberBerikutnya(result.keHasil(), byteTertulis = e.done != before)) break
            }
            // v0.36.672 (batch refactor 9): aksi sesudah sekuensial diputuskan SourcePlan; FATAL semua
            // sumber oversize (M11/NB-L1) berhenti, refresh kedaluwarsa (v0.36.125) tidak makan jatah.
            when (SourcePlan.sesudahSekuensial(result.keHasil(), e.sawExpiry, LinkRefresh.mayRefresh(refreshes))) {
                SourcePlan.Aksi.SELESAI -> {
                    e.complete = true
                    break
                }
                SourcePlan.Aksi.ULANG_GRATIS -> {
                    resumed = true
                    continue
                }
                SourcePlan.Aksi.BERHENTI -> break
                SourcePlan.Aksi.REFRESH -> {
                    val fresh = refreshedFile(extractor, f, cur, e)
                    c.check() // Batal yang memutus pembacaan ulang dilempar di sini, bukan dianggap gagal biasa
                    if (fresh != null) {
                        cur = fresh
                        refreshes++
                        resumed = true
                        note(e, "alamat", "diperbarui setelah ditolak server ($refreshes)")
                        continue
                    }
                    if (isPaused()) {
                        resumed = true // Jeda memutus pembacaan ulang tadi: bukan kegagalan, ulangi setelah dilanjutkan
                        continue
                    }
                    // v0.36.150 (audit #3): dulu pembacaan ulang yang gagal atau tertunda jeda 15 dtk langsung memakai satu jatah percobaan;
                    // percobaan berikutnya (backoff 1,5 dtk lalu 3 dtk) kena 403 lagi sebelum jeda lewat, dan 3 jatah habis tanpa pernah
                    // sempat membaca ulang. Sekarang tunggu sisa jeda (paling banyak MAX_WAITS kali) lalu coba lagi tanpa memakai jatah.
                    if (e.refetchBlocked && LinkRefresh.mayWait(refreshWaits)) {
                        refreshWaits++
                        val ms = LinkRefresh.gapLeft(System.currentTimeMillis(), lastRefetch)
                        note(e, "alamat", "menunggu ${(ms + 999L) / 1000L} dtk sebelum membaca ulang daftar share")
                        sleepChecked(c, ms, isPaused)
                        resumed = true // Jeda memutus tunggu = ulangi setelah dilanjutkan; selesai tunggu = langsung coba lagi
                        continue
                    }
                    attempt++
                }
                else -> attempt++ // COBA_LAGI
            }
            } catch (x: ResumeLostException) {
                // v0.36.104: sisa (.part) hilang atau terpotong tepat saat dibuka: ulang file ini dari awal, bukan batalkan batch
                Log.w("ZipDownloader", "sisa ${e.name} hilang saat dibuka, mulai dari awal: ${x.message}")
                note(e, "sisa", x.message.orEmpty())
                e.done = 0L
                e.open = false
                attempt++
            }
        }

        if (e.open) c.sink.end()
        var done: CompletedFile? = null // v0.36.208: laporan file final untuk afterComplete; null = tidak ada yang diresmikan
        if (e.complete) {
            try {
                done = c.complete()
            } catch (ex: IOException) {
                e.complete = false
                note(e, "simpan", ex.message.orEmpty().ifEmpty { "gagal mengganti nama file" })
            }
        }
        val dashDone = f.kind == MediaKind.DASH && e.name.endsWith(".${DashMark.EXT}", ignoreCase = true) // v0.36.25: video + suara digabung jadi MP4
        if (e.complete && ((f.kind == MediaKind.HLS && e.name.endsWith(".ts", ignoreCase = true)) || dashDone)) {
            // v0.36.23: HLS .ts yang baru utuh diubah ke MP4 (mode folder; mode zip tidak berbuat apa-apa). Batal dari user
            // menghentikan pengubahan, lalu diteruskan ke atas seperti biasa.
            var cancel: CancellationException? = null
            var lastPct = -1
            var lastAt = 0L
            val onPct: (Int) -> Unit = { pct ->
                val now = System.currentTimeMillis()
                if (pct != lastPct && (pct <= 0 || pct >= 100 || now - lastAt > 200)) {
                    lastPct = pct
                    lastAt = now
                    c.onProgress(
                        ZipProgress(
                            index = c.index,
                            total = c.total,
                            name = e.name,
                            fileBytes = e.done,
                            fileTotal = maxOf(e.expected, e.done),
                            overallBytes = c.completedBefore + e.done,
                            overallTotal = c.overallTotal,
                            remuxPercent = pct.coerceIn(0, 100),
                        ),
                    )
                }
            }
            c.afterComplete(done, onPct) {
                try {
                    c.check()
                    false
                } catch (ex: CancellationException) {
                    cancel = ex
                    true
                }
            }
            cancel?.let { throw it }
        }
        emit(c, e)
        return e.complete
    }

    /**
     * v0.36.8: berapa koneksi untuk potongan HLS. Sama dengan setelan paralel file biasa ([parallelConnections]), dibatasi
     * [Extractor.maxConnections] sumbernya. 1 = satu per satu seperti v0.36.7. Tidak butuh dukungan Range: tiap koneksi mengambil
     * satu segmen utuh (segmen HLS memang file terpisah).
     */
    private fun hlsConnections(x: Extractor): Int {
        val asked = try {
            parallelConnections()
        } catch (_: Exception) {
            1
        }
        return minOf(asked, x.maxConnections, MAX_CONNS_BY_MEMORY).coerceAtLeast(1)
    }
    /**
     * v0.35.92 (Paralel Drive, P3): berapa koneksi yang dipakai untuk [f] (1 = cara lama). Syaratnya: user meminta lebih
     * dari 1, sumbernya mengizinkan ([Extractor.maxConnections]), ukuran file diketahui, dan sisanya cukup besar.
     */
    private fun connectionsFor(x: Extractor, f: RemoteFile, e: Entry): Int {
        val asked = try {
            parallelConnections()
        } catch (_: Exception) {
            1
        }
        val n = minOf(asked, x.maxConnections, MAX_CONNS_BY_MEMORY)
        if (n <= 1) return 1
        if (x.stickyFallback && ParallelCooldown.active(x.id)) return 1
        if (f.sizeUnknown || f.size <= 0L) return 1
        if (f.size - e.done < CHUNK_MIN_BYTES) return 1
        return n
    }

    private fun buildRequest(src: DownloadSource, e: Entry): Request =
        // v0.36.587 (M11): If-Range hanya validator dari sumber yang sama.
        RequestSpec(
            src.url, UA, src.headers,
            range = if (e.done > 0) "bytes=${e.done}-" else null,
            ifRange = if (e.done > 0) ResumeCheck.ifRangeValidator(e.validator)
                ?.takeIf { ResumeCheck.sameValidatorSource(e.validatorSource, src.tag) } else null,
            browserDownload = src.browserDownload,
        ).build()

    /** HEAD tanpa auto-redirect -> ambil header Location (mis. link CDN bertanda tangan). Gagal = null. */
    private val headProbe = HeadProbe { url, headers ->
        try {
            val req = RequestSpec(url, UA, headers, head = true).build()
            val call = noRedirectClient.newCall(req)
            activeCalls.add(call) // supaya Jeda/Batal yang datang saat menghubungi server ikut memutusnya
            try {
                call.execute().use { r ->
                    // Location bisa relatif ("/dl/abc"): jadikan mutlak terhadap alamat yang diminta, kalau tidak Request.Builder.url() melempar
                    ProbeReading.resolveLocation(r.request.url, r.header("Location"))
                }
            } finally {
                activeCalls.remove(call)
            }
        } catch (_: Exception) {
            null
        }
    }

    private companion object {
        const val MAX_ATTEMPTS = 3
        const val MAX_UNCHECKED_STREAK = 3 // v0.36.625 r2: sesudah ini probe sisa file sekali saja, tanpa retry/jeda/refresh
        const val REFRESH = "BungkusRefresh" // logcat -s BungkusRefresh: alamat unduh diperbarui setelah 403/410 (v0.36.125)

        // v0.36.833: koneksi paralel paling banyak supaya ([koneksi] + 1) potongan lantai 1 MB tetap muat di
        // BUFFER_CAP_BYTES (64 MB = 63, 16 MB = 15), dan tidak pernah melewati plafon pilihan 32
        val MAX_CONNS_BY_MEMORY: Int = maxConnsByMemory(BUFFER_CAP_BYTES)
        const val CHUNK_MIN_BYTES = 32L * 1024 * 1024 // sisa file di bawah ini tidak dibelah
        const val OFFLINE_GRACE_MS = 10_000L
        const val FAIL_REPORT = ZipDirectory.REPORT_NAME
        const val DRAIN_OK = 0
        const val DRAIN_TRUNCATED = 1
        const val DRAIN_BROKEN = 2

    }
}

/** Balasan yang salah untuk permintaan Range (bukan 206, Content-Range tidak cocok, halaman web): jangan diulang, turun ke satu koneksi. */
/** Sumber menjawab salah (bukan 206, halaman HTML, Content-Range tidak cocok): bukan jaringan putus, jadi tidak diulang. */
internal class ChunkFatal(message: String) : IOException(message)

/**
 * v0.35.93 (Paralel Drive, P4): pembatas laju yang dipakai bersama semua koneksi satu file. Tiap pembacaan memesan
 * jatah waktu; yang kelebihan tidur. Jatah tidak menumpuk saat sepi, jadi tidak ada ledakan setelah jeda.
 */
internal class RateLimiter(private val bytesPerSec: Long) {
    val mbPerSec: Long get() = bytesPerSec shr 20
    private var nextFree = System.nanoTime()

    @Synchronized
    private fun reserve(n: Int): Long {
        val now = System.nanoTime()
        val start = maxOf(now, nextFree)
        nextFree = start + n * 1_000_000_000L / bytesPerSec
        return start - now
    }

    fun acquire(n: Int, stop: AtomicBoolean) {
        var waitMs = reserve(n) / 1_000_000L
        while (waitMs > 0 && !stop.get()) {
            val s = minOf(waitMs, 100L)
            Thread.sleep(s)
            waitMs -= s
        }
    }
}

/** Cermin Pump ke [SourcePlan.Hasil] (core tidak mengimpor download). */
internal fun Pump.keHasil(): SourcePlan.Hasil = when (this) {
    Pump.COMPLETE -> SourcePlan.Hasil.SELESAI
    Pump.BAD -> SourcePlan.Hasil.BURUK
    Pump.INTERRUPTED -> SourcePlan.Hasil.PUTUS
    Pump.PAUSED -> SourcePlan.Hasil.JEDA
    Pump.FATAL -> SourcePlan.Hasil.FATAL
}
