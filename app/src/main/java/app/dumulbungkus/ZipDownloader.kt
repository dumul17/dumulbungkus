package app.dumulbungkus

import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import javax.crypto.Cipher
import javax.crypto.CipherInputStream
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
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
) {
    val filePercent: Int
        get() = if (fileTotal > 0) (fileBytes * 100 / fileTotal).toInt().coerceIn(0, 100) else 0

    val overallPercent: Int
        get() = if (overallTotal > 0) (overallBytes * 100 / overallTotal).toInt().coerceIn(0, 100) else 0
}

/**
 * v0.36.104: [EntrySink.begin] diminta melanjutkan dari byte tertentu, tapi sisa (.part) hilang atau lebih pendek sejak dicek.
 * Bukan galat tulis: pemanggil mengulang file itu dari awal, tidak membatalkan seluruh batch.
 */
class ResumeLostException(message: String) : IOException(message)

/** Tujuan tulis satu file hasil unduhan: entry di dalam zip, atau file di dalam folder. */
interface EntrySink {
    /** Besar sisa unduhan file [name] dari sesi sebelumnya (0 = mulai dari awal). Hanya mode folder yang menyimpan sisa. */
    fun partialSize(name: String, size: Long): Long = 0L

    /** Masih bisakah file [name] dilanjutkan dari byte [at]? Mode folder: .part harus ada dan tidak lebih pendek dari [at]. Mode zip: selalu ya. */
    fun validResume(name: String, at: Long): Boolean = true

    /** v0.35.43: identitas file [name] di share ([path], [size] asli); dipanggil sebelum [partialSize] dan [begin]. Mode zip: tidak dipakai. */
    fun tag(name: String, path: String, size: Long, estimated: Boolean = false, variant: String = "", tracked: Boolean = true) {}

    /** Mulai file bernama [name] (boleh berisi "/" untuk subfolder); [resumeAt] > 0: teruskan sisa yang ada mulai byte itu. */
    fun begin(name: String, resumeAt: Long = 0L)
    fun write(b: ByteArray, off: Int, len: Int)

    /** Tutup file yang sedang dibuka, utuh atau terpotong (sisa yang terpotong tetap disimpan). */
    fun end()

    /** File yang barusan ditutup sudah utuh: jadikan hasil akhir (mode folder: ganti nama dari .part). */
    fun complete() {}

    /**
     * v0.36.23: dipanggil sesudah [complete] berhasil, untuk pekerjaan lanjutan di file yang baru utuh (mode folder: ubah .ts HLS
     * ke MP4). [onPct] 0..100 hanya dipanggil kalau ada yang benar-benar dikerjakan (layar menampilkan "Mengubah ke MP4").
     * [cancelled] true = user membatalkan, hentikan secepatnya. Tidak boleh gagal ke luar: file utuh tetap utuh.
     */
    fun afterComplete(onPct: (Int) -> Unit, cancelled: () -> Boolean) {}
}

/** Menulis ke satu zip yang sedang dialirkan. */
class ZipSink(private val zip: ZipOutputStream) : EntrySink {
    override fun begin(name: String, resumeAt: Long) = zip.putNextEntry(ZipEntry(name))
    override fun write(b: ByteArray, off: Int, len: Int) = zip.write(b, off, len)
    override fun end() = zip.closeEntry()
}

/** File yang gagal / tidak lengkap, beserta nama entry-nya di dalam zip dan alasan gagalnya (kalau diketahui). */
class FailedFile(val name: String, val file: RemoteFile, val reason: String = "") {
    /** Satu baris untuk `_gagal.txt` dan layar: nama + alasan. */
    fun label(): String = if (reason.isEmpty()) name else "$name — $reason"
}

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
) {

    private val client: OkHttpClient = RedirectGuard.install(OkHttpClient.Builder())
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    private val noRedirectClient: OkHttpClient = client.newBuilder()
        .followRedirects(false)
        .followSslRedirects(false)
        .build()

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
                    name = if (isPaused()) PAUSE_LABEL else WAIT_NET_LABEL,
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

    /**
     * Koneksi yang sedang dipakai; diputus oleh [abortActive] supaya Jeda/Batal tidak menunggu timeout baca.
     * v0.35.91 (Paralel Drive, P2): sekumpulan, bukan satu, supaya nanti beberapa koneksi untuk satu file (P3) ikut
     * terputus. Tiap koneksi didaftarkan sebelum dijalankan dan dikeluarkan lagi saat selesai (apa pun hasilnya).
     * Sekarang tetap paling banyak satu koneksi sekaligus, jadi perilakunya belum berubah.
     */
    private val activeCalls: MutableSet<Call> = Collections.newSetFromMap(ConcurrentHashMap<Call, Boolean>())

    /**
     * v0.36.116: byte yang ditarik dari jaringan (belum tentu sudah tertulis berurutan). Pengawas stall [DownloadService] memakainya
     * selain byte tertulis: potongan HLS/paralel besar di koneksi lambat belum menggerakkan byte tertulis selama menit-menitan,
     * padahal datanya terus mengalir. Hanya naik.
     */
    val pulledBytes = AtomicLong(0L)

    private fun pulled(n: Int) {
        if (n > 0) pulledBytes.addAndGet(n.toLong())
    }

    /** v0.36.116: >0 selama pengunduh sengaja diam (menyelesaikan sumber, menunggu Wi-Fi/Jeda): bukan stall. */
    private val quietWaits = AtomicInteger(0)
    val inQuietPhase: Boolean get() = quietWaits.get() > 0

    private inline fun <T> quiet(block: () -> T): T {
        quietWaits.incrementAndGet()
        try {
            return block()
        } finally {
            quietWaits.decrementAndGet()
        }
    }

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
        for (call in activeCalls) call.cancel()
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

    /** Status satu file yang sedang ditulis ke zip. */
    private class Entry(val name: String, size: Long) {
        var open = false
        var done = 0L
        var expected = size
        var complete = false
        var lastError = "" // alasan gagal percobaan terakhir, untuk diagnosa
        var sawExpiry = false // v0.36.125: percobaan terakhir dijawab 403/410 (alamat unduh mungkin kedaluwarsa)
        var refetchBlocked = false // v0.36.150: pembacaan ulang share tidak terjadi hanya karena jeda belum lewat atau bacanya gagal (bukan "tidak ada alamat baru")
        var emitAt = 0L // v0.36.7: kapan progres terakhir dikirim (HLS membatasi 5x per detik)

        /** v0.36.24: hanya untuk tampilan. Byte yang sudah sampai dari jaringan tapi belum tertulis berurutan (unduhan paralel). [done] tidak pernah memuatnya. */
        @Volatile
        var ahead = 0L
    }

    /** Konteks bersama selama satu file diunduh (supaya parameter fungsi tidak kepanjangan). */
    private class Ctx(
        val sink: EntrySink,
        val buf: ByteArray,
        val index: Int,
        val total: Int,
        val completedBefore: Long,
        val overallTotal: Long,
        val onProgress: (ZipProgress) -> Unit,
        val allowed: () -> Boolean,
        val check: () -> Unit,
    )

    /** FATAL (v0.36.7, HLS): gagal dan tidak ada gunanya diulang (DRM, siaran langsung, sisa .part tidak cocok). */
    private enum class Pump { COMPLETE, BAD, INTERRUPTED, PAUSED, FATAL }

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
        onProgress: (ZipProgress) -> Unit,
    ): List<FailedFile> = withContext(Dispatchers.IO) {
        val failedFiles = mutableListOf<FailedFile>()
        // nama dihitung dulu menurut urutan asli (sama dengan [plan]), baru urutan unduh boleh berubah
        val named = plan(info, keepFolders, reserveReport = true) // tujuan zip: nama laporan dicadangkan
        val ordered = if (smallFirst) Bandwidth.smallFirst(named) { it.file } else named
        val buf = ByteArray(64 * 1024)
        val okNames = HashSet<String>() // entry yang utuh; sisanya masuk laporan kalau dibatalkan (v0.35.33)
        val overallTotal = info.files.sumOf { it.size }
        var completed = 0L
        var lost = 0L // bagian file gagal yang tidak terunduh: dikeluarkan dari total supaya persen dan kecepatan jujur

        ZipOutputStream(BufferedOutputStream(out, 64 * 1024)).use { zip ->
            zip.setLevel(Deflater.NO_COMPRESSION)
            val sink = ZipSink(zip)

            try {
            ordered.forEachIndexed { i, item ->
                ensureActive()
                val f = item.file
                val name = item.name
                val entry = Entry(name, f.size)
                val ctx = Ctx(sink, buf, i + 1, ordered.size, completed, overallTotal - lost, onProgress, allowed) {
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
    private fun writeCancelReport(zip: ZipOutputStream, unfinished: List<FailedFile>) {
        if (unfinished.isEmpty()) return
        try {
            val report = "File berikut gagal diunduh atau tidak lengkap:\n" +
                unfinished.joinToString("\n") { FailedFile(it.name, it.file, "dibatalkan").label() } + "\n"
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
        val used = ZipNames.newUsed(reserveReport) // v0.36.109: false untuk tujuan folder. v0.36.106: `_gagal.txt` dicadangkan, file asli bernama sama tidak bentrok dengan laporan
        val prefix = info.title.trimEnd('/')
        val root = info.title.trim('/').substringAfterLast('/')
        fun nameOf(f: RemoteFile) = if (keepFolders) entryName(f, prefix, root) else flatName(f)
        // v0.35.18: nama dihitung atas seluruh share (info.all), bukan hanya file terpilih, jadi nama sebuah file tidak
        // bergantung pada centangan. Tanpa itu, unduhan bertahap ke tujuan yang sama (zip digabung atau folder yang
        // sama) bisa memberi nama sama pada dua file berbeda: yang lama tertimpa atau dianggap sudah ada.
        val stable = HashMap<String, String>()
        info.all?.forEach { f -> if (f.path !in stable) stable[f.path] = uniqueName(nameOf(f), used) }
        // v0.36.122: path yang sama dua kali di pilihan = file yang sama; satu saja, supaya zip tidak menerima entry kembar
        return info.files.distinctBy { it.path }.map { f -> FailedFile(stable[f.path] ?: uniqueName(nameOf(f), used), f) }
    }

    /**
     * Mengunduh [items] langsung ke folder (tanpa zip). File yang sudah ada dengan ukuran sama dilewati,
     * jadi mengulang unduhan yang sama hanya mengambil sisanya. File yang belum selesai ditulis sebagai
     * `nama.part` dan tetap disimpan kalau gagal atau dibatalkan, lalu diteruskan dari byte terakhir pada
     * unduhan berikutnya. @return file yang gagal.
     */
    suspend fun downloadToFolder(
        items: List<FailedFile>,
        folder: FolderTarget, // v0.36.194: kontrak, bukan FolderSink konkret (satu-satunya pelaksana produksi)
        allowed: () -> Boolean = { true },
        onProgress: (ZipProgress) -> Unit,
    ): List<FailedFile> = withContext(Dispatchers.IO) {
        val failed = mutableListOf<FailedFile>()
        val buf = ByteArray(64 * 1024)
        val overallTotal = items.sumOf { it.file.size }
        var completed = 0L
        var lost = 0L // bagian file gagal yang tidak terunduh (lihat downloadToZip)
        try {
            items.forEachIndexed { i, item ->
                ensureActive()
                val f = item.file
                val entry = Entry(item.name, f.size)
                val ctx = Ctx(folder, buf, i + 1, items.size, completed, overallTotal - lost, onProgress, allowed) {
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
     * Menggabungkan: isi zip lama ([source]) disalin ke zip baru ([out]), kecuali `_gagal.txt`.
     * [failed] bisa hanya file yang gagal, atau seluruh rencana unduhan (melanjutkan dari zip lama): entry yang sudah
     * utuh cukup disalin tanpa mengunduh. File yang tadinya terpotong tidak dibuang, tapi diteruskan dari byte
     * terakhir (header Range); file yang tidak ada sama sekali diunduh penuh di akhir.
     * Zip yang terpotong (mis. app ditutup paksa) dibaca sampai bagian yang rusak; sisanya diunduh.
     * Zip lama tidak diubah. @return file yang masih gagal (kosong kalau semua utuh sekarang).
     */
    suspend fun mergeToZip(
        failed: List<FailedFile>,
        source: InputStream,
        out: OutputStream,
        allowed: () -> Boolean = { true },
        onProgress: (ZipProgress) -> Unit,
    ): List<FailedFile> = withContext(Dispatchers.IO) {
        val byName = failed.associateBy { it.name }
        val handled = HashSet<String>()
        val still = mutableListOf<FailedFile>()
        val buf = ByteArray(64 * 1024)
        val okNames = HashSet<String>() // lihat downloadToZip
        val seenNames = HashSet<String>() // v0.36.111: nama entry zip lama yang sudah dibaca
        val total = failed.size
        val overallTotal = failed.sumOf { it.file.size }
        var completed = 0L
        var lost = 0L // bagian file gagal yang tidak terunduh (lihat downloadToZip)
        var index = 0
        var lastCopyEmit = 0L

        // progres fase menyalin (index 0 = "menyiapkan"), dibatasi supaya tidak membanjiri layar
        fun copyProgress(label: String, done: Long, size: Long) {
            val now = System.currentTimeMillis()
            if (now - lastCopyEmit < 250L) return
            lastCopyEmit = now
            onProgress(ZipProgress(0, total, "$COPY_LABEL $label", done, size, completed + done, overallTotal - lost))
        }

        ZipOutputStream(BufferedOutputStream(out, 64 * 1024)).use { zip ->
            zip.setLevel(Deflater.NO_COMPRESSION)
            val sink = ZipSink(zip)

            try {
            ZipInputStream(BufferedInputStream(source, 64 * 1024)).use { zin ->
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
                    val ff = byName[name]
                    if (ff == null) {
                        // file yang tidak ada di rencana (atau sudah utuh): salin apa adanya
                        onProgress(ZipProgress(0, total, "$COPY_LABEL $name", 0, 0, completed, overallTotal))
                        zip.putNextEntry(ZipEntry(name))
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
                            zip.write(buf, 0, n)
                        }
                        zip.closeEntry()
                        if (broken) break
                        continue
                    }

                    // file yang ada di rencana: salin bagian yang ada; kalau belum penuh, lanjutkan dari byte terakhir
                    handled += name
                    index++
                    val entry = Entry(name, ff.file.size)
                    var broken = false
                    if (ff.file.size > 0) {
                        zip.putNextEntry(ZipEntry(name))
                        entry.open = true
                        while (true) {
                            ensureActive()
                            val n = try {
                                zin.read(buf)
                            } catch (_: Exception) {
                                broken = true
                                -1
                            }
                            if (n == -1) break
                            zip.write(buf, 0, n)
                            entry.done += n
                            copyProgress(name, entry.done, ff.file.size)
                        }
                    } // ukuran tidak diketahui: bagian lama dibuang, unduh ulang dari awal
                    val ctx = Ctx(sink, buf, index, total, completed, overallTotal - lost, onProgress, allowed) { ensureActive() }
                    val ok = if (entry.open && entry.done >= ff.file.size) {
                        zip.closeEntry()
                        true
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
                    if (broken) break
                }
            }

            // file yang belum punya entry sama sekali di zip lama (atau tidak terbaca karena zip terpotong)
            for (ff in failed) {
                if (ff.name in handled) continue
                ensureActive()
                index++
                val entry = Entry(ff.name, ff.file.size)
                val ctx = Ctx(sink, buf, index, total, completed, overallTotal - lost, onProgress, allowed) { ensureActive() }
                if (copyOne(ctx, ff.file, entry)) {
                    okNames += ff.name
                    completed += maxOf(ff.file.size, entry.done)
                } else {
                    still += FailedFile(ff.name, ff.file, entry.lastError)
                    completed += entry.done
                    lost += (ff.file.size - entry.done).coerceAtLeast(0L)
                }
            }

            } catch (ce: CancellationException) {
                writeCancelReport(zip, failed.filter { it.name !in okNames })
                throw ce
            }

            if (still.isNotEmpty()) {
                val report = "File berikut gagal diunduh atau tidak lengkap:\n" +
                    still.joinToString("\n") { it.label() } + "\n"
                writeReport(zip, report)
            }
        }
        still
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
        c.sink.tag(e.name, f.path, f.size, FolderLedger.estimated(f), FolderLedger.variant(f), FolderLedger.trackable(f))
        if (!e.open && e.done == 0L) e.done = c.sink.partialSize(e.name, f.size)

        // HLS: f.size hanya perkiraan, jadi "sisa sudah penuh" tidak bisa disimpulkan dari ukuran (pumpHls menilainya dari isi playlist)
        if (!e.open && f.size > 0L && e.done >= f.size && !HlsMark.isMarked(f.dlink) && !DashMark.isMarked(f.dlink)) {
            // sisa dari sesi lalu ternyata sudah penuh: tinggal diresmikan
            try {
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
                Thread.sleep(1500L * attempt)
                c.check()
            }
            resumed = false

            waitUntilAllowed(c, e)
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
            if (hlsSrc != null) {
                val r = pumpHls(c, e, hlsSrc, if (hlsSrc.dash) 1 else hlsConnections(extractor))
                if (r == Pump.COMPLETE) {
                    e.complete = true
                    break
                }
                if (r == Pump.PAUSED) {
                    resumed = true
                    continue
                }
                if (r == Pump.FATAL) break
                attempt++
                continue
            }

            // v0.35.92 (Paralel Drive, P3): beberapa koneksi untuk satu file kalau user memintanya dan sumbernya mengizinkan.
            // Apa pun yang salah = turun ke satu koneksi untuk sisa file ini, mulai dari byte terakhir yang tertulis berurutan.
            val conns = if (chunkedOk) connectionsFor(extractor, cur, e) else 1
            if (conns > 1 && sources.isNotEmpty()) {
                val r = pumpChunked(c, cur, e, sources[0], conns) { why ->
                    // sumber opt-in (TeraBox): cooldown hanya kalau sumbernya yang menolak (balasan salah: 403, 429, 200 tanpa Range,
                    // halaman verifikasi). Putus jaringan biasa tidak: file ini sudah turun ke satu koneksi, file berikutnya boleh mencoba lagi
                    if (extractor.stickyFallback && ParallelCooldown.isSignal(why)) {
                        ParallelCooldown.mark(extractor.id)
                        Log.i(PARALEL, "sinyal sumber menolak paralel, cooldown ${ParallelCooldown.MS / 60000} menit id=${extractor.id} alasan=${why?.message.orEmpty()} n=${e.name}")
                    }
                }
                if (r == Pump.COMPLETE) {
                    e.complete = true
                    break
                }
                if (r == Pump.PAUSED) {
                    resumed = true
                    continue
                }
                chunkedOk = false
            }

            val requests = sources.map { Triple(it.tag, buildRequest(it, e.done), it.explainHtml) }

            var result = Pump.BAD
            for ((tag, req, explainHtml) in requests) {
                c.check()
                result = pump(c, req, e, tag, explainHtml)
                if (result != Pump.BAD) break
            }
            if (result == Pump.COMPLETE) {
                e.complete = true
                break
            }
            if (result == Pump.PAUSED) {
                resumed = true
                continue
            }
            // v0.36.125: semua alamat dijawab 403/410 = kemungkinan kedaluwarsa. Baca ulang share, lanjut dari byte terakhir dengan
            // alamat baru; ini tidak menghabiskan jatah percobaan dan tidak menunggu jeda. Tanpa alamat yang lebih baru: seperti biasa.
            if (result == Pump.BAD && e.sawExpiry && LinkRefresh.mayRefresh(refreshes)) {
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
                    sleepChecked(c, ms)
                    resumed = true // Jeda memutus tunggu = ulangi setelah dilanjutkan; selesai tunggu = langsung coba lagi
                    continue
                }
            }
            attempt++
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
        if (e.complete) {
            try {
                c.sink.complete()
            } catch (ex: IOException) {
                e.complete = false
                note(e, "simpan", ex.message.orEmpty().ifEmpty { "gagal mengganti nama file" })
            }
        }
        val dashDone = DashMark.isMarked(f.dlink) && e.name.endsWith(".${DashMark.EXT}", ignoreCase = true) // v0.36.25: video + suara digabung jadi MP4
        if (e.complete && ((HlsMark.isMarked(f.dlink) && e.name.endsWith(".ts", ignoreCase = true)) || dashDone)) {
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
            c.sink.afterComplete(onPct) {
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
     * Catatan ukur kecepatan (langkah ukur v0.31.2, sementara): satu baris `U <jenis> i=<ke>/<total> ... n=<nama>` per
     * kejadian di logcat dengan tag [UKUR], dibaca dan dirangkum oleh `tes ukur`. Dibuang setelah ambang chip Melambat ketemu.
     */
    private fun ukur(c: Ctx, e: Entry, kind: String, extra: String) {
        Log.i(UKUR, "U $kind i=${c.index}/${c.total} $extra n=${e.name}")
    }

    /** Catat alasan gagal (digabung kalau ada lebih dari satu request pada percobaan yang sama). */
    private fun note(e: Entry, tag: String, msg: String) {
        val line = "$tag: $msg"
        e.lastError = if (e.lastError.isEmpty()) line else e.lastError + "; " + line
    }

    /** Alirkan isi respons ke zip. Mengembalikan hasilnya; error tulis ke zip dilempar ke atas. */
    private fun pump(c: Ctx, req: Request, e: Entry, tag: String, explainHtml: ((String) -> String)? = null): Pump {
        val call = client.newCall(req)
        activeCalls.add(call) // didaftarkan dulu, jadi Jeda/Batal yang datang saat menghubungi server ikut memutusnya
        try {
            return pumpCall(c, call, e, tag, explainHtml)
        } finally {
            activeCalls.remove(call)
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

            val input = body.byteStream()
            ukur(c, e, "resp", "code=${r.code} len=${body.contentLength()} done=${e.done} ra=${r.header("Retry-After") ?: "-"} tag=$tag")

            var toSkip = skip
            var lastSkipEmit = 0L
            while (toSkip > 0) {
                c.check()
                waitUntilAllowed(c, e)
                val n = try {
                    input.read(c.buf, 0, minOf(c.buf.size.toLong(), toSkip).toInt()).also { pulled(it) }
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
                            name = SKIP_LABEL,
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
                waitUntilAllowed(c, e)
                val n = try {
                    input.read(c.buf).also { pulled(it) }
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
            result = if (e.expected == 0L || e.done >= e.expected) {
                Pump.COMPLETE
            } else {
                note(e, tag, "data berhenti di ${e.done} dari ${e.expected} byte")
                Pump.INTERRUPTED
            }
        }
        return result
    }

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
    private fun pumpHls(c: Ctx, e: Entry, src: DownloadSource, conns: Int = 1): Pump {
        val loaded = if (src.dash) {
            // v0.36.25: tanpa playlist: dua "potongan" tanpa Range (seluruh trek video, lalu seluruh trek suara kalau ada)
            val tracks = ArrayList<HlsUnit>()
            tracks.add(HlsUnit(src.url, 0L, -1L, null, null))
            src.dashAudio?.let { tracks.add(HlsUnit(it, 0L, -1L, null, null)) }
            HlsLoader.Loaded(src.url, HlsMedia(tracks, false, 0.0, null, DashMark.EXT))
        } else try {
            HlsLoader.load(src.url) { u -> String(hlsGet(u, src.headers, HLS_PLAYLIST_MAX), Charsets.UTF_8) }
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

        // v0.36.132: playlist subtitle WebVTT: potongan kecil, disambung di memori jadi satu file .vtt
        // v0.36.157: nama .vtt juga cukup (segmen subtitle tanpa ekstensi dikira .ts dan dulu disambung mentah, header WEBVTT dobel)
        if (media.ext == "vtt" || e.name.endsWith(".vtt", ignoreCase = true)) return pumpVtt(c, e, src, media, loaded.mediaUrl)

        val units = media.units
        val host = loaded.mediaUrl.toHttpUrlOrNull()?.host
        val idxKey = HlsIndex.keyOf(e.name, units)
        val sizes = HlsIndex.load(idxKey, units.size)
        val keys = HashMap<String, ByteArray>()
        var cum = 0L // posisi awal potongan ini di file hasil
        var finished = 0
        var ok = false
        try {
            // v0.36.8: beberapa koneksi sekaligus. FALLBACK (potongan terlalu besar untuk ditahan di memori) = lanjut satu per satu
            // dari yang sudah tertulis; hasil lain (PAUSED/INTERRUPTED) langsung dikembalikan seperti jalur satu per satu.
            if (conns > 1 && units.size > 1) {
                val pr = hlsParallel(c, e, units, sizes, src, host, conns, idxKey)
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
                        total = hlsUnit(c, e, units[i], src.headers, host, keys, cum)
                        break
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
                if (finished % 10 == 0) HlsIndex.save(idxKey, sizes) // jaga-jaga proses dimatikan paksa (selain itu disimpan di finally)
                if (finished >= 3 && finished < units.size) {
                    // perkiraan total dari rata-rata potongan yang sudah ada; tidak pernah di bawah yang sudah tertulis
                    e.expected = maxOf(e.done, cum * units.size / finished)
                }
            }
            if (e.done > cum) {
                // .part dari sesi lalu lebih besar dari isi playlist sekarang: ini bukan file yang sama, jangan dibilang utuh
                note(e, "hls", "sisa unduhan (${e.done} byte) lebih besar dari isi playlist ($cum byte)")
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
            if (ok) HlsIndex.clear(idxKey) else HlsIndex.save(idxKey, sizes)
        }
    }

    /**
     * v0.36.132: unduh subtitle HLS (potongan WebVTT). Semua potongan diambil berurutan ke memori (kecil), disambung oleh
     * [HlsVtt.merge], lalu ditulis ke [Ctx.sink]. Hasil gabungan selalu sama untuk playlist yang sama, jadi Lanjutkan cukup
     * melewati [Entry.done] byte pertama. Belum didukung: potongan terenkripsi dan BYTERANGE.
     */
    private fun pumpVtt(c: Ctx, e: Entry, src: DownloadSource, media: HlsMedia, mediaUrl: String): Pump {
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
        val host = mediaUrl.toHttpUrlOrNull()?.host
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
                        val got = hlsGet(u.url, HlsIo.headersFor(src.headers, host, u.url), HlsVtt.UNIT_MAX_BYTES)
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
        if (e.done > merged.size) {
            note(e, "hls", "sisa unduhan (${e.done} byte) lebih besar dari subtitle sekarang (${merged.size} byte)")
            return Pump.FATAL
        }
        if (!e.open) {
            c.sink.begin(e.name, e.done)
            e.open = true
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
    ): Long {
        val httpUrl = u.url.toHttpUrlOrNull() ?: throw IOException("alamat potongan tidak valid")
        val hdr = HlsIo.headersFor(headers, host, u.url)

        val cipher: Cipher? = u.key?.let { k ->
            val iv = u.iv ?: throw IOException("IV enkripsi tidak ada")
            val kb = keys.getOrPut(k.url) { hlsGet(k.url, HlsIo.headersFor(headers, host, k.url), HLS_KEY_MAX) }
            if (kb.size != 16) throw IOException("kunci enkripsi bukan 16 byte (${kb.size})")
            val ci = Cipher.getInstance("AES/CBC/PKCS5Padding")
            ci.init(Cipher.DECRYPT_MODE, SecretKeySpec(kb, "AES"), IvParameterSpec(iv))
            ci
        }

        val rb = Request.Builder().url(httpUrl).header("User-Agent", UA)
        for ((n, v) in hdr) rb.header(n, v)
        if (u.rangeLen >= 0L) rb.header("Range", "bytes=${u.rangeStart}-${u.rangeStart + u.rangeLen - 1}")
        val call = client.newCall(rb.build())
        activeCalls.add(call) // supaya Jeda/Batal memutusnya
        try {
            return call.execute().use { r ->
                if (!r.isSuccessful) throw IOException("HTTP ${r.code}")
                val body = r.body ?: throw IOException("balasan kosong")
                var raw: InputStream = body.byteStream()
                var lim: HlsLimit? = null
                if (u.rangeLen >= 0L) {
                    checkUnitRange(r, u)
                    // server yang mengabaikan Range membalas 200 dengan seluruh isi: lewati sampai awal rentang
                    if (r.code == 200 && u.rangeStart > 0L) skipFully(raw, u.rangeStart)
                    lim = HlsLimit(raw, u.rangeLen)
                    raw = lim
                }
                val input: InputStream = if (cipher != null) CipherInputStream(raw, cipher) else raw

                var toSkip = (e.done - cum).coerceAtLeast(0L) // byte potongan ini yang sudah tertulis
                var total = 0L
                while (true) {
                    c.check()
                    if (isPaused()) return@use HLS_PAUSED
                    waitUntilAllowed(c, e)
                    val n = try {
                        input.read(c.buf).also { pulled(it) }
                    } catch (ex: IOException) {
                        if (isPaused()) return@use HLS_PAUSED
                        throw ex
                    }
                    if (n == -1) break
                    total += n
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
                        val now = System.currentTimeMillis()
                        if (now - e.emitAt > 200) {
                            e.emitAt = now
                            emit(c, e)
                        }
                    }
                }
                if (lim != null && lim.remaining > 0L) throw IOException("potongan terpotong: kurang ${lim.remaining} dari ${u.rangeLen} byte")
                total
            }
        } finally {
            activeCalls.remove(call)
        }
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
        idxKey: String,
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
                    val est = if (known > 0L) known else maxOf(seenMax.get(), HLS_UNIT_GUESS_BYTES)
                    val l = HLS_BUDGET.open(minOf(est, HLS_UNIT_MAX_BYTES), force = ahead <= 0)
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
                    val data = hlsFetchUnit(units[first + k], src.headers, host, keys, limiter, stop, l)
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
                waitUntilAllowed(c, e)
                var off = (e.done - cum).coerceIn(0L, chunk.size.toLong()).toInt() // byte potongan ini yang sudah tertulis (Lanjutkan)
                if (off < chunk.size && !e.open) {
                    c.sink.begin(e.name, e.done)
                    e.open = true
                }
                var lastEmit = 0L
                while (off < chunk.size) {
                    c.check()
                    val n = minOf(WRITE_STEP, chunk.size - off)
                    c.sink.write(chunk, off, n)
                    e.done += n
                    off += n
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
                if (finished % 10 == 0) HlsIndex.save(idxKey, sizes)
                if (finished >= 3 && finished < units.size) {
                    e.expected = maxOf(e.done, cum * units.size / finished)
                }
                emit(c, e)
            }
            if (k >= count) return Pump.COMPLETE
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
                        keys[k.url] ?: hlsGet(k.url, HlsIo.headersFor(headers, host, k.url), HLS_KEY_MAX).also { keys[k.url] = it }
                    }
                    if (kb.size != 16) throw HlsFatal("kunci enkripsi bukan 16 byte (${kb.size})")
                    val ci = Cipher.getInstance("AES/CBC/PKCS5Padding")
                    ci.init(Cipher.DECRYPT_MODE, SecretKeySpec(kb, "AES"), IvParameterSpec(iv))
                    ci
                }
                val rb = Request.Builder().url(httpUrl).header("User-Agent", UA)
                for ((n, v) in hdr) rb.header(n, v)
                if (u.rangeLen >= 0L) rb.header("Range", "bytes=${u.rangeStart}-${u.rangeStart + u.rangeLen - 1}")
                val cl = client.newCall(rb.build())
                call = cl
                activeCalls.add(cl)
                return cl.execute().use { r ->
                    if (!r.isSuccessful) throw IOException("HTTP ${r.code}")
                    val body = r.body ?: throw IOException("balasan kosong")
                    var raw: InputStream = body.byteStream()
                    var lim: HlsLimit? = null
                    if (u.rangeLen >= 0L) {
                        checkUnitRange(r, u)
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
                        pulled(n)
                        if (n == -1) break
                        if (out.size() + n > HLS_UNIT_MAX_BYTES) throw HlsTooBig()
                        out.write(buf, 0, n)
                        lease.atLeast(out.size().toLong()) // v0.36.111: isi yang melebihi perkiraan ikut terhitung selagi terbaca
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
                call?.let { activeCalls.remove(it) }
            }
        }
        throw last ?: IOException("potongan gagal")
    }

    /** Ambil isi [url] (playlist atau kunci) ke memori, paling banyak [max] byte. Ikut diputus oleh Jeda/Batal. */
    private fun hlsGet(url: String, headers: Map<String, String>, max: Long): ByteArray {
        val httpUrl = url.toHttpUrlOrNull() ?: throw IOException("alamat tidak valid: ${url.take(80)}")
        val req = Request.Builder().url(httpUrl).header("User-Agent", UA)
            .apply { for ((n, v) in headers) header(n, v) }
            .build()
        val call = client.newCall(req)
        activeCalls.add(call)
        try {
            return call.execute().use { r ->
                if (!r.isSuccessful) throw IOException("HTTP ${r.code}")
                val body = r.body ?: throw IOException("balasan kosong")
                HlsIo.readLimited(body.byteStream(), max)
            }
        } finally {
            activeCalls.remove(call)
        }
    }

    /** v0.36.104: potongan HLS BYTERANGE yang dijawab 206 harus mulai dan berakhir di rentang yang diminta. */
    private fun checkUnitRange(r: okhttp3.Response, u: HlsUnit) {
        if (r.code != 206) return
        val problem = ResumeCheck.rangeProblem(r.header("Content-Range"), r.body?.contentLength() ?: -1L, u.rangeStart, u.rangeLen)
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

    /**
     * v0.35.93 (P4): ukuran potongan untuk [conns] koneksi. Pilihan user (4, 8, 16 MB) dikecilkan setengah-setengah
     * sampai ([conns] + 1) potongan tidak melewati [BUFFER_CAP_BYTES], karena sebanyak itu yang bisa menumpuk di memori.
     */
    private fun chunkBytesFor(conns: Int): Long {
        val mb = try {
            chunkMb()
        } catch (_: Exception) {
            4
        }
        var bytes = mb.coerceIn(4, 16) * 1024L * 1024
        while (bytes > CHUNK_BYTES && (conns + 1) * bytes > BUFFER_CAP_BYTES) bytes /= 2
        return maxOf(bytes, CHUNK_BYTES)
    }

    /** v0.35.93 (P4): pembatas laju total semua koneksi satu file, atau null kalau user tidak memasang batas. */
    private fun rateLimiter(): RateLimiter? {
        val mb = try {
            rateMbPerSec()
        } catch (_: Exception) {
            0
        }
        return if (mb > 0) RateLimiter(mb * 1024L * 1024) else null
    }

    /**
     * v0.35.92 (Paralel Drive, P3): satu file ditarik per potongan ([CHUNK_BYTES]) oleh [conns] koneksi sekaligus, tapi
     * ditulis ke [EntrySink] satu per satu menurut urutan byte oleh thread ini saja. [Entry.done] hanya naik untuk byte
     * yang sudah tertulis berurutan, jadi Lanjutkan, `.part`, dan identitasnya sama seperti satu koneksi. Potongan yang
     * sudah tertarik tapi belum tertulis paling banyak [conns] + 1 (batas memori).
     * Hasil: COMPLETE, PAUSED, atau yang lain = turun ke satu koneksi ([pump]) untuk sisanya mulai dari [Entry.done].
     */
    private fun pumpChunked(c: Ctx, f: RemoteFile, e: Entry, src: DownloadSource, conns: Int, onFail: (Throwable?) -> Unit = {}): Pump {
        val start = e.done
        val size = f.size
        val chunkBytes = chunkBytesFor(conns)
        val limiter = rateLimiter()
        val count = ((size - start + chunkBytes - 1) / chunkBytes).toInt()
        val window = conns + 1
        val ready = ConcurrentHashMap<Int, ByteArray>()
        val nextClaim = AtomicInteger(0)
        val written = AtomicInteger(0)
        val stop = AtomicBoolean(false)
        val failure = AtomicReference<String?>(null)
        val failureEx = AtomicReference<Throwable?>(null) // penyebab pertama, untuk membedakan sumber menolak dan jaringan putus
        // v0.36.24: byte yang sudah sampai dari jaringan (potongan yang belum tertulis ikut), supaya bilah bergerak mulus
        // dan tidak melompat per potongan; hanya untuk tampilan
        val fetched = AtomicLong(0)
        val syncAhead = { e.ahead = (minOf(size, start + fetched.get()) - e.done).coerceAtLeast(0L) }
        val t0 = System.currentTimeMillis()
        val b0 = e.done
        Log.i(PARALEL, "mulai conns=$conns potongan=$count mb=${chunkBytes shr 20} batas=${limiter?.mbPerSec ?: 0} mulai=$start ukuran=$size tag=${src.tag} n=${e.name}")

        val worker = Runnable {
            try {
                while (!stop.get()) {
                    val k = nextClaim.get()
                    if (k >= count) break
                    if (k - written.get() >= window) {
                        Thread.sleep(30) // jangan menarik terlalu jauh di depan penulis
                        continue
                    }
                    if (!nextClaim.compareAndSet(k, k + 1)) continue
                    val a = start + k.toLong() * chunkBytes
                    val b = minOf(a + chunkBytes, size) - 1
                    ready[k] = fetchChunk(src, a, b, stop, limiter) { n -> fetched.addAndGet(n.toLong()) }
                }
            } catch (t: Throwable) {
                if (!stop.get() && failure.compareAndSet(null, "${t.javaClass.simpleName} ${t.message.orEmpty()}".trim())) failureEx.set(t)
                stop.set(true)
            }
        }
        val pool = Executors.newFixedThreadPool(conns)
        try {
            repeat(conns) { pool.execute(worker) }
            var k = 0
            var lastWait = 0L
            while (k < count) {
                var data = ready.remove(k)
                while (data == null) {
                    c.check()
                    if (isPaused()) return Pump.PAUSED
                    if (stop.get()) {
                        data = ready.remove(k)
                        break
                    }
                    val nowW = System.currentTimeMillis()
                    if (nowW - lastWait > 200) {
                        lastWait = nowW
                        syncAhead()
                        emit(c, e)
                    }
                    Thread.sleep(40)
                    data = ready.remove(k)
                }
                val chunk = data ?: break // potongan k gagal: yang sudah tertulis tetap dipakai, sisanya satu koneksi
                waitUntilAllowed(c, e)
                if (!e.open) {
                    c.sink.begin(e.name, e.done)
                    e.open = true
                }
                var off = 0
                var lastEmit = 0L
                while (off < chunk.size) {
                    c.check()
                    val n = minOf(WRITE_STEP, chunk.size - off)
                    c.sink.write(chunk, off, n)
                    e.done += n
                    off += n
                    val now = System.currentTimeMillis()
                    if (now - lastEmit > 200) {
                        lastEmit = now
                        syncAhead()
                        emit(c, e)
                    }
                }
                syncAhead()
                emit(c, e)
                written.incrementAndGet()
                k++
            }
            if (e.done >= size) return Pump.COMPLETE
            note(e, "paralel", failure.get() ?: "berhenti di ${e.done} dari $size byte")
            onFail(failureEx.get())
            return Pump.INTERRUPTED
        } finally {
            e.ahead = 0L
            stop.set(true)
            abortActive()
            pool.shutdownNow()
            Log.i(PARALEL, "akhir tag=${src.tag} conns=$conns b=${e.done - b0} ms=${System.currentTimeMillis() - t0} gagal=${failure.get() ?: "-"} n=${e.name}")
        }
    }

    /** Tarik byte [a]..[b] (termasuk) lewat header Range. Diulang [CHUNK_TRIES] kali untuk putus di tengah; balasan yang salah langsung menyerah. */
    private fun fetchChunk(src: DownloadSource, a: Long, b: Long, stop: AtomicBoolean, limiter: RateLimiter?, onBytes: (Int) -> Unit = {}): ByteArray {
        val len = (b - a + 1).toInt()
        var last: IOException? = null
        for (attempt in 0 until CHUNK_TRIES) {
            if (stop.get() || isPaused()) throw IOException("dihentikan")
            if (attempt > 0) Thread.sleep(800L * attempt)
            val req = Request.Builder().url(src.url)
                .header("User-Agent", UA)
                .apply { for ((name, value) in src.headers) header(name, value) }
                .header("Range", "bytes=$a-$b")
                .build()
            val call = client.newCall(req)
            activeCalls.add(call)
            var counted = 0 // byte percobaan ini yang sudah dilaporkan; ditarik lagi kalau percobaannya putus
            try {
                call.execute().use { r ->
                    val body = r.body
                    val html = (r.header("Content-Type") ?: "").startsWith("text/html", ignoreCase = true)
                    val explain = src.explainHtml
                    if (r.code != 206 || body == null) {
                        var why = "HTTP ${r.code}"
                        if (html && explain != null && body != null) {
                            why += ": " + explain(body.textCapped())
                        }
                        throw ChunkFatal(why)
                    }
                    if (html && explain != null) throw ChunkFatal(explain(body.textCapped()))
                    val cr = r.header("Content-Range") ?: ""
                    ResumeCheck.rangeProblem(cr, body.contentLength(), a, len.toLong())?.let { throw ChunkFatal("Content-Range tidak cocok: $cr ($it)") }
                    val buf = ByteArray(len)
                    var off = 0
                    val input = body.byteStream()
                    while (off < len) {
                        if (stop.get()) throw IOException("dihentikan")
                        val want = if (limiter != null) minOf(len - off, LIMIT_READ_STEP) else len - off
                        val n = input.read(buf, off, want)
                        pulled(n)
                        if (n == -1) break
                        off += n
                        counted += n
                        onBytes(n)
                        limiter?.acquire(n, stop)
                    }
                    if (off != len) throw IOException("potongan pendek: $off dari $len byte")
                    return buf
                }
            } catch (fatal: ChunkFatal) {
                throw fatal
            } catch (io: IOException) {
                last = io
                if (counted > 0) onBytes(-counted)
                if (stop.get()) throw io
            } finally {
                activeCalls.remove(call)
            }
        }
        throw last ?: IOException("potongan gagal")
    }

    /** Tahan unduhan selama dijeda user atau [Ctx.allowed] false (mis. menunggu Wi-Fi). Tetap bisa dibatalkan. */
    private fun waitUntilAllowed(c: Ctx, e: Entry) {
        if (!isPaused() && c.allowed()) return
        quiet { waitLoop(c, e) }
    }

    /** v0.36.150: tidur [ms] dalam irisan 500 ms. Batal dilempar [Ctx.check]; Jeda memutus tunggu (true). */
    private fun sleepChecked(c: Ctx, ms: Long): Boolean {
        val until = System.currentTimeMillis() + ms
        while (true) {
            c.check()
            if (isPaused()) return true
            val left = until - System.currentTimeMillis()
            if (left <= 0L) return false
            Thread.sleep(minOf(500L, left))
        }
    }

    private fun waitLoop(c: Ctx, e: Entry) {
        while (isPaused() || !c.allowed()) {
            c.check()
            c.onProgress(
                ZipProgress(
                    index = c.index,
                    total = c.total,
                    name = if (isPaused()) PAUSE_LABEL else WAIT_LABEL,
                    fileBytes = e.done,
                    fileTotal = e.expected,
                    overallBytes = c.completedBefore + e.done,
                    overallTotal = c.overallTotal,
                ),
            )
            Thread.sleep(500)
        }
    }

    private fun emit(c: Ctx, e: Entry) {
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

    private fun buildRequest(src: DownloadSource, from: Long): Request =
        Request.Builder().url(src.url)
            .header("User-Agent", UA)
            .apply {
                for ((name, value) in src.headers) header(name, value)
                if (from > 0) header("Range", "bytes=$from-")
            }
            .build()

    /** HEAD tanpa auto-redirect -> ambil header Location (mis. link CDN bertanda tangan). Gagal = null. */
    private val headProbe = HeadProbe { url, headers ->
        try {
            val req = Request.Builder().url(url).head()
                .header("User-Agent", UA)
                .apply { for ((name, value) in headers) header(name, value) }
                .build()
            val call = noRedirectClient.newCall(req)
            activeCalls.add(call) // supaya Jeda/Batal yang datang saat menghubungi server ikut memutusnya
            try {
                call.execute().use { r ->
                    // Location bisa relatif ("/dl/abc"): jadikan mutlak terhadap alamat yang diminta, kalau tidak Request.Builder.url() melempar
                    r.header("Location")?.takeIf { it.isNotEmpty() }?.let { loc -> r.request.url.resolve(loc)?.toString() ?: loc }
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
        const val UKUR = "BungkusUkur"
        const val REFRESH = "BungkusRefresh" // logcat -s BungkusRefresh: alamat unduh diperbarui setelah 403/410 (v0.36.125)
        const val PARALEL = "BungkusParalel" // logcat -s BungkusParalel: mulai/akhir tiap file yang diunduh paralel
        const val CHUNK_BYTES = 4L * 1024 * 1024 // ukuran potongan terkecil/bawaan; pilihan user (4/8/16 MB) lewat chunkMb
        // v0.35.93: batas atas potongan yang menumpuk di memori. Mengikuti batas heap app (seperempatnya), antara 16 dan 64 MB:
        // HP RAM kecil punya heap sempit, jadi tidak dibiarkan menimbun 64 MB potongan (OutOfMemory)
        val BUFFER_CAP_BYTES: Long = (Runtime.getRuntime().maxMemory() / 4).coerceIn(16L * 1024 * 1024, 64L * 1024 * 1024)

        // koneksi paralel paling banyak supaya ([koneksi] + 1) potongan terkecil tetap muat di BUFFER_CAP_BYTES (64 MB = 15, 16 MB = 3)
        val MAX_CONNS_BY_MEMORY: Int = (BUFFER_CAP_BYTES / CHUNK_BYTES - 1).toInt().coerceAtLeast(1)
        const val LIMIT_READ_STEP = 32 * 1024 // baca per sekian byte kalau ada batas laju, supaya jedanya halus
        const val CHUNK_MIN_BYTES = 32L * 1024 * 1024 // sisa file di bawah ini tidak dibelah
        const val CHUNK_TRIES = 2
        const val HLS_UNIT_TRIES = 3 // percobaan per potongan HLS sebelum percobaan file diulang dari playlist
        const val HLS_PAUSED = -2L // hasil hlsUnit: dijeda
        const val HLS_PLAYLIST_MAX = 8L * 1024 * 1024
        const val VTT_MAX_UNITS = 5000 // v0.36.132: subtitle film panjang bisa ratusan potongan
        const val HLS_KEY_MAX = 4096L
        const val HLS_UNIT_GUESS_BYTES = 2L * 1024 * 1024 // v0.36.111: perkiraan awal potongan HLS yang ukurannya belum diketahui
        val HLS_BUDGET = HlsBudget(BUFFER_CAP_BYTES) // v0.36.111: satu anggaran untuk semua jalur HLS paralel (bukan per unduhan)
        const val HLS_UNIT_MAX_BYTES = 24L * 1024 * 1024 // v0.36.8: potongan lebih besar dari ini tidak ditahan di memori (jalur paralel menyerah)
        const val WRITE_STEP = 64 * 1024
        const val OFFLINE_GRACE_MS = 10_000L
        const val WAIT_LABEL = "Menunggu Wi-Fi…"
        const val WAIT_NET_LABEL = "Menunggu koneksi…"
        const val PAUSE_LABEL = "Dijeda"
        const val SKIP_LABEL = "Melewati bagian yang sudah ada…"
        const val COPY_LABEL = "Menyalin isi zip lama:"
        const val FAIL_REPORT = ZipDirectory.REPORT_NAME
        const val UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36"

        /** Path di dalam zip: dimulai dari nama folder share, tanpa "/" depan dan tanpa "..". */
        fun entryName(f: RemoteFile, prefix: String, root: String): String {
            val raw = f.path.replace('\\', '/')
            val inRoot = prefix.isNotEmpty() && raw.startsWith("$prefix/")
            val rel = if (inRoot) raw.removePrefix("$prefix/") else raw
            val parts = rel.split('/').filter { it.isNotEmpty() && it != "." && it != ".." }
            val joined = parts.joinToString("/").ifEmpty { f.name.ifEmpty { "file" } }
            return if (inRoot && root.isNotEmpty()) "$root/$joined" else joined
        }

        /** Tanpa struktur folder: hanya nama file-nya (nama kembar dibedakan oleh [uniqueName]). */
        fun flatName(f: RemoteFile): String {
            val last = f.path.replace('\\', '/').substringAfterLast('/')
            return if (last.isEmpty() || last == "." || last == "..") f.name.ifEmpty { "file" } else last
        }

        fun uniqueName(name: String, used: MutableSet<String>): String = ZipNames.unique(name, used)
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

/** Balasan yang salah untuk permintaan Range (bukan 206, Content-Range tidak cocok, halaman web): jangan diulang, turun ke satu koneksi. */
/** Sumber menjawab salah (bukan 206, halaman HTML, Content-Range tidak cocok): bukan jaringan putus, jadi tidak diulang. */
internal class ChunkFatal(message: String) : IOException(message)

/** v0.36.8: potongan HLS kebesaran untuk ditahan di memori (jalur paralel turun ke satu per satu). */
private class HlsTooBig : IOException("potongan HLS terlalu besar")

/** v0.36.8: galat potongan HLS yang tidak ada gunanya diulang (kunci atau IV salah). */
private class HlsFatal(message: String) : IOException(message)

/**
 * v0.35.93 (Paralel Drive, P4): pembatas laju yang dipakai bersama semua koneksi satu file. Tiap pembacaan memesan
 * jatah waktu; yang kelebihan tidur. Jatah tidak menumpuk saat sepi, jadi tidak ada ledakan setelah jeda.
 */
private class RateLimiter(private val bytesPerSec: Long) {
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
