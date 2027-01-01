package app.dumulbungkus.download

import android.net.Uri
import app.dumulbungkus.core.ShareInfo
import app.dumulbungkus.core.Sources
import app.dumulbungkus.core.SubfolderLane
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/** Keadaan unduhan yang dilihat layar. Ditulis oleh [DownloadService], dibaca oleh layar Compose. */
sealed interface DownloadUi {
    object Idle : DownloadUi
    data class Running(
        val progress: ZipProgress,
        val speedBps: Long = 0L,
        val paused: Boolean = false,
        val slow: Bandwidth.Slow = Bandwidth.Slow.NONE, // penjelasan kenapa lambat (v0.31.2)
        val lowBattery: Boolean = false, // v0.36.127: jedanya dipasang otomatis karena baterai rendah
        val scheduled: Boolean = false, // v0.36.128: jedanya dipasang otomatis karena di luar jadwal unduh
    ) : DownloadUi
    /** [retry]: bahan tombol Coba ulang (null kalau semua sukses); [merged]: zip ini hasil gabungan coba ulang. */
    data class Finished(
        val total: Int,
        val failed: Int,
        val retry: RetryPlan? = null,
        val merged: Boolean = false,
        val toFolder: Boolean = false, // hasilnya file di folder, bukan zip
        val subfolder: String? = null, // v0.36.791: subfolder sumber tujuan (mode folder); null = root
    ) : DownloadUi
    /**
     * [toFolder]: mode folder (file yang belum selesai berupa .part). [kept]: user memilih menyimpan progres (zip yang
     * belum lengkap dibiarkan, atau .part disimpan); false = sisanya dihapus (v0.35.26).
     */
    data class Cancelled(val toFolder: Boolean = false, val kept: Boolean = false) : DownloadUi
    /** [redo]: kalau ada, tombol Unduh penuh ulang di kartu hasil (zip sumber gabungan hilang, v0.35.29). */
    data class Failed(val message: String, val detail: String?, val redo: RetryPlan? = null) : DownloadUi
}

/**
 * Bahan coba ulang: tujuan yang barusan jadi ([source]: zip, atau folder kalau [folder]) dan file yang gagal / terpotong.
 * Mode zip: digabung ke zip baru. Mode folder: diunduh ulang ke folder yang sama.
 * [full]: zip lama dipilih user (mis. setelah app ditutup paksa), jadi [failed] berisi seluruh rencana unduhan dan
 * yang sudah utuh di zip lama cukup disalin; zip lama sudah tercakup di zip baru, jadi tidak dihitung dua kali untuk ruang.
 * [gone] (v0.35.29): zip lama [source] sudah hilang; rencana ini hanya penanda tombol Unduh penuh ulang di kartu hasil
 * (jalurnya lewat catatan unduhan, lihat DownloadFlow.redoFull), bukan bahan penggabungan.
 */
class RetryPlan(
    val source: Uri,
    val failed: List<FailedFile>,
    val folder: Boolean = false,
    val full: Boolean = false,
    val gone: Boolean = false,
    /** v0.36.344: link + judul unduhan asalnya; coba ulang folder memakainya, bukan link Cek terakhir di Beranda. */
    val link: String = "",
    val title: String = "",
    /** v0.36.634: asal tab penyamaran; coba ulang tetap memakai header memori dan tidak dicatat permanen. */
    val incognito: Boolean = false,
)

/** v0.36.623 r3: merge berhenti karena offline sebelum zip baru ditulis; zip lama utuh, coba ulang dari sana. */
class MergeOfflineException(message: String) : java.io.IOException(message)

/** Zip sumber penggabungan tidak bisa dibuka lagi (dipindah atau dihapus). Dipisah dari galat lain supaya pesannya jelas. */
class SourceGoneException(message: String) : java.io.IOException(message)

/**
 * v0.36.814: zip hasil selesai ditulis tetapi tidak terbukti utuh. Zipnya tidak dibuang
 * (kecuali penyamaran): [redo] menggabungkan dari zip itu lagi, jadi entry yang sudah
 * terunduh dipakai ulang dan kuota tidak dibayar dua kali hanya karena bukti gagal dibaca.
 */
class ZipHasilException(message: String, val redo: RetryPlan) : java.io.IOException(message)

/**
 * v0.36.800 (M8+M9): path file pertama yang benar-benar jadi (relatif folder tujuan, tanpa subfolder lane), dengan nama aktual
 * sesudah bentrok dan ubah MP4. Dipakai untuk menyorot file itu di tab Berkas.
 */
class JadiPertama {
    @Volatile
    var path: String? = null
        private set

    // nama daun yang masih boleh diganti remux; null = file lain sudah menyusul
    private var daunTerbuka: String? = null

    @Synchronized
    fun catat(rencana: String, daun: String) {
        if (path != null) {
            daunTerbuka = null
            return
        }
        val induk = rencana.substringBeforeLast('/', "")
        path = if (induk.isEmpty()) daun else "$induk/$daun"
        daunTerbuka = daun
    }

    @Synchronized
    fun ganti(lama: String, baru: String) {
        val p = path ?: return
        if (daunTerbuka != lama) return
        path = p.dropLast(lama.length) + baru
        daunTerbuka = baru
    }

    @Synchronized
    fun reset() {
        path = null
        daunTerbuka = null
    }
}

/** Pesanan unduhan dari layar ke service: daftar file + lokasi zip yang dipilih user. */
class PendingDownload(
    val info: ShareInfo,
    val uri: Uri,
    val wifiOnly: Boolean = false,
    val keepFolders: Boolean = true,
    val merge: RetryPlan? = null, // kalau ada: gabungkan zip lama ini + unduh ulang yang gagal
    val toFolder: Boolean = false, // [uri] adalah folder (tree) tujuan, bukan file zip
    val items: List<FailedFile>? = null, // mode folder: daftar file beserta namanya (coba ulang); null = hitung dari [info]
    val finalName: String? = null, // zip gabungan di folder zip tersimpan: nama akhirnya setelah zip lama diganti
    val smallFirst: Boolean = false, // dahulukan file TeraBox < 50 MB (v0.35.13); tidak dipakai untuk coba ulang (items/merge)
    val link: String = "", // link share asalnya; dipakai penanda "unduhan terputus" saat item ini mulai berjalan (v0.35.14)
    val label: String = "", // nama untuk daftar Antrean dan notifikasi (judul share atau nama zip); boleh kosong
    val convertMp4: Boolean = true, // v0.36.24: false = unduhan ini tidak mengubah HLS .ts ke MP4 (pilihan di dialog); saklar Opsi tetap berlaku
    val nameClash: NameClash? = null, // v0.36.126: jawaban dialog Tanya untuk unduhan ini; null = ikut setelan Opsi saat jalan
    val ledger: Boolean = true, // v0.36.159: false (tab penyamaran) = tanpa [FolderLedger], catatan sesi, dan penanda aktif persisten
) {
    /** Sumber unduhan ini ([LinkSource.id]); satu share selalu satu sumber. */
    @Volatile var rencanaTampil: Pair<String, Int>? = null
    @Volatile var autoMp4Jalan: Boolean? = null // nilai saklar saat unduhan ini mulai; null = belum jalan
    val jadi = JadiPertama() // v0.36.800 (M8+M9)
    val sourceId: String get() = info.files.firstOrNull()?.source ?: Sources.DEFAULT_ID

    fun planNames(): List<String> = items?.map { it.name } ?: ZipNames.planNames(info, keepFolders, reserveReport = false)


    /**
     * Path yang disorot di tab Berkas: file pertama yang jadi; belum ada = nama rencana. [selesai] false memakai nama mentah,
     * karena sisa unduhannya masih `x.ts.part`, bukan `x.mp4`.
     */
    fun sorotTujuan(selesai: Boolean, autoMp4: Boolean): String = jadi.path
        ?: planNames().firstOrNull()?.let { if (selesai) ZipNames.namaTampil(it, convertMp4, autoMp4Jalan ?: autoMp4) else it }.orEmpty()

    /** Nama tujuan folder; kunci bentrok di DownloadLauncher.submit. */
    fun targetNames(autoMp4: Boolean): Set<String> {
        if (!toFolder) return emptySet()
        val names = planNames()
        val lane = SubfolderLane.dari(info.files.map { it.source })
        val targets = ZipNames.folderTargets(names, convertMp4, autoMp4)
        return targets.flatMapTo(HashSet()) { listOf(SubfolderLane.jalur(lane, it), it) }
    }
}

/** Satu unduhan di antrean (belum berjalan, atau yang sedang berjalan). [id] unik selama proses hidup. */
class QueueItem(val id: Long, val pending: PendingDownload) {
    val sourceId: String get() = pending.sourceId
}

/**
 * Hasil satu unduhan yang sudah berakhir ([state]: Finished, Failed, atau Cancelled), disimpan di [DownloadHub.results]
 * supaya tidak hilang saat item berikutnya langsung jalan. Tampil di Antrean sampai ditutup user.
 * [oldZip], [newZip], [finalZipName]: bahan tawaran hapus zip lama kalau ini hasil gabungan coba ulang; dikosongkan
 * sekali oleh layar ([DownloadFlow.onFinished]) supaya tidak ada dialog dobel.
 */
class ResultItem(
    val id: Long,
    val label: String,
    val sourceId: String,
    val state: DownloadUi,
    val paths: List<String> = emptyList(), // v0.36.757: path file pesanan, untuk ikon media kartu hasil
    val destUri: Uri? = null, // v0.36.795: tujuan unduhan (tree folder / berkas zip), untuk ketuk ikon ke tab Berkas
    val destFolder: Boolean = false,
    val destSubfolder: String = "",
    val destPath: String = "", // path rencana file pertama di dalam folder tujuan; kosong = mode zip
) {
    @Volatile
    var oldZip: Uri? = null

    @Volatile
    var newZip: Uri? = null

    @Volatile
    var finalZipName: String? = null

    /**
     * v0.35.60: Batal + Simpan progres: sesi yang dibiarkan ([resumeUri] = alamat zip atau folder tujuan, [resumeFolder],
     * [resumeLink]); Antrean mencari catatannya di [Sessions] dan memasang tombol Lanjutkan di kartu ini. Null = tidak ada.
     */
    @Volatile
    var resumeUri: String? = null

    @Volatile
    var resumeFolder: Boolean = false

    @Volatile
    var resumeLink: String = ""
}

/**
 * Jembatan sederhana antara layar dan service (keduanya satu proses).
 *
 * v0.35.12 (Fase 5a): keadaan satu unduhan dipindah ke [Slot]; hub memegang peta id -> [Slot].
 * v0.35.73 (Fase 5c-5): satu slot per sumber (TeraBox, Drive), diambil lewat [slotFor]; pintu lama dan slot tunggal
 * sudah tidak ada.
 *
 * v0.35.14 (Fase 5b): antrean berurutan. Layar memasukkan pesanan lewat [enqueue]; service mengambilnya satu per satu
 * ([pollNext], satu unduhan aktif) dan mencatat tiap hasil ke [results]. Antrean hanya di memori: kalau proses mati,
 * item yang belum berjalan hilang (yang sedang berjalan tetap ditandai "terputus" lewat [Sessions]).
 * Kalau proses mati, unduhan memang ikut berhenti dan state ini hilang; yang disimpan hanya penanda "terputus"
 * ([Sessions.markActive] / [Sessions.interruptedAll]) supaya Antrean menawarkan Lanjutkan.
 */
object DownloadHub {
    private val _rencanaRev = MutableStateFlow(0)

    /** Naik = jalur tujuan di kartu Antrean harus dihitung ulang. */
    val rencanaRev: StateFlow<Int> = _rencanaRev
    fun segarkanRencana() { _rencanaRev.value++ }

    /** Keadaan satu unduhan: dulu semuanya global di [DownloadHub]. */
    class Slot {
        private val _state = MutableStateFlow<DownloadUi>(DownloadUi.Idle)
        val state: StateFlow<DownloadUi> = _state

        /** User menekan Jeda: unduhan berhenti sementara dan menunggu [requestPaused] (false) untuk lanjut. */
        @Volatile
        var paused: Boolean = false

        /** Diisi service selama unduhan jalan: memutus koneksi yang sedang berjalan supaya Jeda langsung berlaku. */
        @Volatile
        var onPause: (() -> Unit)? = null

        /**
         * v0.36.127: jeda yang sedang berlaku dipasang otomatis karena baterai rendah (diisi service sebelum [requestPaused]
         * true; Lanjutkan, dari mana pun, menghapusnya). Hanya untuk teks penjelasan di kartu dan notifikasi.
         */
        @Volatile
        var lowBattery: Boolean = false

        /** v0.36.128: seperti [lowBattery], tapi karena unduhan di luar jendela jadwal unduh. */
        @Volatile
        var scheduled: Boolean = false

        fun requestPaused(v: Boolean) {
            paused = v
            if (!v) {
                lowBattery = false
                scheduled = false
            }
            if (v) onPause?.invoke()
            // tombol langsung berubah, tanpa menunggu progres berikutnya. update{} atomik: progres dari thread IO tidak menimpa di tengah
            val lb = lowBattery
            val sc = scheduled
            _state.update { if (it is DownloadUi.Running) it.copy(paused = v, lowBattery = lb && v, scheduled = sc && v) else it }
        }

        fun set(s: DownloadUi) {
            // v0.36.112: progres yang dihitung sebelum Jeda ditekan tidak boleh membawa status Jeda yang basi
            val p = paused
            val lb = lowBattery && p
            val sc = scheduled && p
            _state.value = if (s is DownloadUi.Running && (s.paused != p || s.lowBattery != lb || s.scheduled != sc)) s.copy(paused = p, lowBattery = lb, scheduled = sc) else s
            DownloadHub.refreshRunning()
        }

        val isRunning: Boolean get() = _state.value is DownloadUi.Running
    }

    private val slots = ConcurrentHashMap<String, Slot>()

    private val _scheduleHold = MutableStateFlow(false)

    /** v0.36.128: ada jalur yang menahan item antrean sampai jendela jadwal unduh terbuka (Antrean menampilkan spanduknya). */
    val scheduleHold: StateFlow<Boolean> = _scheduleHold

    fun setScheduleHold(v: Boolean) {
        _scheduleHold.value = v
    }

    /** Slot dengan id ini (id = [LinkSource.id] sumbernya); dibuat kalau belum ada. */
    private fun slot(id: String): Slot = slots.getOrPut(id) { Slot() }

    /**
     * Slot unduhan sumber [sourceId]. v0.35.73 (5c-5): satu slot per sumber, jadi TeraBox dan Drive punya keadaan
     * (progres, Jeda) sendiri-sendiri. Pembaca yang sudah lewat sini sejak 5c-4 tidak perlu diubah.
     */
    fun slotFor(sourceId: String): Slot = slot(sourceId)

    /** Kosongkan pesan hasil lama di semua slot yang tidak sedang berjalan (dulu `if (!isRunning) set(Idle)`). */
    fun clearIdle() {
        slots.values.forEach { if (!it.isRunning) it.set(DownloadUi.Idle) }
    }

    // ---- Pintu lama (state, paused, onPause, requestPaused, set) dihapus di v0.35.72 (5c-4b): semua pembaca lewat slot ----

    private val runLock = Any()
    private val _anyRunning = MutableStateFlow(false)

    /**
     * v0.35.72 (5c-4b): true selama ada slot yang berstatus Running. Untuk layar yang cuma perlu tahu "ada unduhan
     * berjalan" (kunci menu, badge Antrean, pindai ulang Berkas) tanpa peduli sumbernya.
     */
    val anyRunning: StateFlow<Boolean> = _anyRunning

    internal fun refreshRunning() {
        synchronized(runLock) { _anyRunning.value = slots.values.any { it.isRunning } }
    }

    /** Ada slot yang berjalan (v0.35.71: semua slot). */
    val isRunning: Boolean get() = slots.values.any { it.isRunning }

    /** Progres tiap slot yang sedang Running (kosong kalau tidak ada); dibaca saat dibutuhkan, bukan dikoleksi. */
    fun runningProgresses(): List<ZipProgress> =
        slots.values.mapNotNull { (it.state.value as? DownloadUi.Running)?.progress }

    // ---- Antrean berurutan (v0.35.14, Fase 5b) ----

    private const val MAX_RESULTS = 20
    private val ids = AtomicLong(0)
    private val lock = Any()

    private val _queue = MutableStateFlow<List<QueueItem>>(emptyList())

    /** Item yang menunggu giliran, urutan = urutan masuk. */
    val queue: StateFlow<List<QueueItem>> = _queue

    private val _activeMap = MutableStateFlow<Map<String, QueueItem>>(emptyMap())

    /**
     * v0.35.68 (5c-1): item yang sedang diproses, satu per sumber ([QueueItem.sourceId]). Terisi sejak [pollNext],
     * sebelum state jadi Running. Sekarang service hanya menjalankan satu jalur, jadi isinya paling banyak satu.
     */
    val activeItems: StateFlow<Map<String, QueueItem>> = _activeMap

    private fun setActiveMap(m: Map<String, QueueItem>) {
        _activeMap.value = m
    }

    /**
     * v0.35.73 (5c-5): item aktif yang jadi acuan notifikasi progres tunggal (dan Batal tanpa id): yang paling dulu mulai.
     * Peta aktif dibuat ulang tiap perubahan (`+` / `-` menghasilkan LinkedHashMap), jadi urutannya urutan mulai.
     */
    fun primaryActive(): QueueItem? = _activeMap.value.values.firstOrNull()

    private val _results = MutableStateFlow<List<ResultItem>>(emptyList())

    /** Hasil unduhan yang sudah berakhir, yang paling lama di depan; maksimal [MAX_RESULTS]. */
    val results: StateFlow<List<ResultItem>> = _results

    /** Ada unduhan yang berjalan, sedang diambil service, atau menunggu giliran. */
    val isBusy: Boolean get() = isRunning || _activeMap.value.isNotEmpty() || _queue.value.isNotEmpty()

    /**
     * Pesanan yang sedang berjalan (kalau ada) lalu yang menunggu, urutan antrean (v0.35.30: dipindah dari DownloadFlow
     * supaya penjaga Download, chip Beranda, dan Berkas membaca satu daftar yang sama).
     */
    fun inFlight(): List<PendingDownload> {
        val q = _queue.value
        val out = ArrayList<PendingDownload>(q.size + 1)
        _activeMap.value.values.forEach { out.add(it.pending) }
        q.forEach { out.add(it.pending) }
        return out
    }

    /**
     * v0.36.664 (refactor jalur kembar batch 2): keep-set izin SAF satu pintu — tujuan semua unduhan
     * berjalan/antre (termasuk penyamaran tanpa catatan sesi) + sumber gabungannya, ditambah [extra]
     * rujukan pemanggil yang belum tercatat (mis. sumber retry). Dulu dibangun ulang di lima pemilih
     * folder/zip; rujukan baru cukup ditambah di sini supaya izinnya tidak ikut terlepas SafPerms.
     */
    fun keepUris(extra: Collection<String> = emptyList()): HashSet<String> {
        val keep = HashSet<String>(extra)
        for (p in inFlight()) {
            keep.add(p.uri.toString())
            p.merge?.let { keep.add(it.source.toString()) }
        }
        return keep
    }

    /**
     * Zip yang sedang dipakai unduhan aktif atau yang menunggu (v0.35.30): zip yang ditulis, dan zip lama yang jadi
     * sumber gabungan (akan diganti saat item itu selesai). Dipakai untuk tidak memilih zip itu sebagai zip lama
     * Download baru dan untuk label chip "sedang diunduh". Folder tujuan tidak termasuk (mode folder hanya membaca daftar).
     */
    fun busyZips(): Set<String> {
        val out = HashSet<String>()
        for (p in inFlight()) {
            if (p.toFolder) continue
            out.add(p.uri.toString())
            p.merge?.source?.let { out.add(it.toString()) }
        }
        return out
    }

    private val _sessionsTick = MutableStateFlow(0)

    /**
     * Naik tiap kali service mengubah catatan unduhan ([Sessions]) di luar jangkauan layar (mis. Batal lalu Hapus membuang
     * zip dan catatannya, v0.35.27). Layar menaikkan `sessionsRev` supaya daftar di Lainnya dan Antrean dibaca ulang.
     */
    val sessionsTick: StateFlow<Int> = _sessionsTick

    fun touchSessions() {
        _sessionsTick.update { it + 1 }
    }

    fun nextId(): Long = ids.incrementAndGet()

    /** Masukkan [p] ke ujung antrean. Service harus dijalankan sesudahnya (kalau belum jalan, ia mulai mengambil). */
    fun enqueue(p: PendingDownload): QueueItem = synchronized(lock) {
        val item = QueueItem(nextId(), p)
        _queue.value = _queue.value + item
        item
    }

    /**
     * Ambil item paling depan dan tandai aktif; null kalau antrean kosong. Hanya dipanggil service.
     * [sourceId] (v0.35.68): hanya ambil item sumber itu (null = item paling depan dari sumber mana pun, seperti dulu);
     * null juga dikembalikan kalau sumber itu sudah punya item aktif (satu unduhan aktif per sumber).
     */
    fun pollNext(sourceId: String? = null): QueueItem? = synchronized(lock) {
        val cur = _queue.value
        val act = _activeMap.value
        val first = cur.firstOrNull { sourceId == null || it.sourceId == sourceId }
        if (first != null && !act.containsKey(first.sourceId)) {
            _queue.value = cur.filter { it.id != first.id }
            setActiveMap(act + (first.sourceId to first))
            first
        } else {
            null
        }
    }

    /**
     * Service selesai dengan item aktif (apa pun hasilnya). [sourceId] (v0.35.68): hanya lepas item sumber itu;
     * null (bawaan, perilaku lama) melepas semuanya.
     */
    fun endActive(sourceId: String? = null) = synchronized(lock) {
        setActiveMap(if (sourceId == null) emptyMap() else _activeMap.value - sourceId)
    }

    /** Buang satu item yang masih menunggu (belum berjalan); null kalau sudah diambil service atau tidak ada. */
    fun removeQueued(id: Long): QueueItem? = synchronized(lock) {
        val cur = _queue.value
        val hit = cur.firstOrNull { it.id == id }
        if (hit != null) _queue.value = cur.filter { it.id != id }
        hit
    }

    /** Buang semua item yang masih menunggu; yang sedang berjalan tidak disentuh. */
    fun clearQueue(): List<QueueItem> = synchronized(lock) {
        val cur = _queue.value
        _queue.value = emptyList()
        cur
    }

    fun addResult(r: ResultItem) {
        _results.update { (it + r).takeLast(MAX_RESULTS) }
    }

    fun dismissResult(id: Long) {
        _results.update { cur -> cur.filter { it.id != id } }
    }

    fun clearResults() {
        _results.value = emptyList()
    }

    /** Murni, diuji: pesanan folder dengan daftar [items] ini adalah coba ulang dari rencana folder ([source], [failed]). */
    internal fun isFolderRetryOf(source: String, failed: List<String>, target: String, items: List<String>): Boolean =
        source == target && failed.toSet() == items.toSet()

    /**
     * v0.36.343: coba ulang mode folder masuk antrean tanpa [RetryPlan] ([PendingDownload.merge] khusus zip), jadi
     * [dismissRetry] tidak pernah kena. Kartunya dikenali dari folder tujuan + daftar nama file yang gagal.
     */
    fun dismissFolderRetry(p: PendingDownload) {
        val items = p.items?.map { it.name } ?: return
        if (!p.toFolder) return
        val target = p.uri.toString()
        _results.update { cur ->
            cur.filterNot { r ->
                val plan = (r.state as? DownloadUi.Finished)?.retry
                plan != null && plan.folder &&
                    isFolderRetryOf(plan.source.toString(), plan.failed.map { it.name }, target, items)
            }
        }
    }

    /** Murni, diuji: link asal coba ulang; catatan sesi hanya cadangan, link Cek terakhir tidak pernah dipakai. */
    internal fun originLink(planLink: String, sessionLink: String?): String =
        planLink.ifBlank { sessionLink.orEmpty() }

    /** Murni, diuji v0.36.634: rencana coba ulang penyamaran kalau pesanan asal atau bahan gabungannya penyamaran. */
    internal fun planIncognito(ledger: Boolean, mergeIncognito: Boolean?): Boolean =
        !ledger || mergeIncognito == true

    /**
     * Murni, diuji v0.36.655: gabungan centangan beku + daftar catatan dari info beku yang sama ([ShareInfo.all]),
     * bukan dari pohon Cek Beranda yang bisa sudah berganti link selagi dialog Lanjutkan menggantung.
     */
    internal fun unionInfo(info: ShareInfo, paths: Collection<String>): ShareInfo {
        val keep = info.files.mapTo(HashSet()) { it.path } + paths
        val all = info.all ?: info.files
        return info.copy(files = all.filter { it.path in keep }, all = all)
    }

    /**
     * Murni, diuji v0.36.655: segarkan hanya ukuran yang selesai diukur ([ShareInfo] Cek yang sama) ke info beku;
     * daftar file, dlink, dan identitas beku tidak berubah. Pemanggil wajib memastikan link+penyamaran sama.
     */
    internal fun refreshSizes(frozen: ShareInfo, current: ShareInfo?): ShareInfo {
        if (current == null) return frozen
        val sizes = current.files.filter { !it.sizeUnknown }.associate { it.path to it.size }
        if (sizes.isEmpty()) return frozen
        return frozen.copy(
            files = frozen.files.map { f -> sizes[f.path]?.let { f.copy(size = it, sizeUnknown = false) } ?: f },
            all = frozen.all?.map { f -> sizes[f.path]?.let { f.copy(size = it, sizeUnknown = false) } ?: f },
        )
    }

    /** Murni, diuji v0.36.634/653: pesanan penyamaran kalau coba ulang/redo-nya penyamaran, atau unduhan segar dari Cek Grab penyamaran. */
    internal fun submitIncognito(retryIncognito: Boolean?, retryDoneIncognito: Boolean?, checkIncognito: Boolean = false): Boolean =
        retryIncognito == true || retryDoneIncognito == true || checkIncognito

    /**
     * Coba ulang [plan] sudah diantrekan: kartu hasil asalnya tidak perlu tampil lagi. v0.36.344: kartu gagal
     * Unduh penuh ulang ([DownloadUi.Failed.redo], zip sumber hilang) ikut dibuang, bukan hanya kartu selesai.
     */
    fun dismissRetry(plan: RetryPlan) {
        _results.update { cur ->
            cur.filter {
                (it.state as? DownloadUi.Finished)?.retry !== plan &&
                    (it.state as? DownloadUi.Failed)?.redo !== plan
            }
        }
    }
}
