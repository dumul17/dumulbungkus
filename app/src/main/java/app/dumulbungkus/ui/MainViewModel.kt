package app.dumulbungkus.ui

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.dumulbungkus.R
import app.dumulbungkus.core.CatatanDebug
import app.dumulbungkus.core.HlsMark
import app.dumulbungkus.core.UrlHost
import app.dumulbungkus.core.RemoteFile
import app.dumulbungkus.core.ShareInfo
import app.dumulbungkus.download.Bandwidth
import app.dumulbungkus.download.CheckState
import app.dumulbungkus.download.CheckUi
import app.dumulbungkus.download.DialogSlot
import app.dumulbungkus.download.DownloadHub
import app.dumulbungkus.download.ErrorMessages
import app.dumulbungkus.download.FileState
import app.dumulbungkus.download.PendingDialog
import app.dumulbungkus.download.PrepareSlot
import app.dumulbungkus.download.PrepareUi
import app.dumulbungkus.download.ResumeCtx
import app.dumulbungkus.download.ResumeState
import app.dumulbungkus.download.ResumeUi
import app.dumulbungkus.download.RetryPlan
import app.dumulbungkus.download.RetryState
import app.dumulbungkus.download.ScanRaw
import app.dumulbungkus.download.ScanUi
import app.dumulbungkus.download.ShareScan
import app.dumulbungkus.download.ZipNames
import app.dumulbungkus.core.DriveLinks
import app.dumulbungkus.core.ExtractScope
import app.dumulbungkus.extract.Extractor
import app.dumulbungkus.extract.FriendlyException
import app.dumulbungkus.extract.NoFilesException
import app.dumulbungkus.extract.Extractors
import app.dumulbungkus.extract.HeadlessFailed
import app.dumulbungkus.extract.HeadlessFetch
import app.dumulbungkus.core.LinkFinder
import app.dumulbungkus.extract.NoSessionException
import app.dumulbungkus.core.Sources
import app.dumulbungkus.extract.VerifyException
import app.dumulbungkus.media.ExternalPlay
import app.dumulbungkus.media.FileKind
import app.dumulbungkus.media.PlayMode
import app.dumulbungkus.media.PlayProxy
import app.dumulbungkus.media.fileKind
import app.dumulbungkus.storage.History
import app.dumulbungkus.storage.Prefs
import app.dumulbungkus.storage.ResumeRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Daftar baris yang terlihat + ringkasan pilihan. */
data class TreeUi(
    val rows: List<Row> = emptyList(),
    val selectedCount: Int = 0,
    val selectedBytes: Long = 0L,
    val totalCount: Int = 0,
    val totalBytes: Long = 0L,
    val selectedUnknown: Int = 0, // file terpilih yang ukurannya belum diketahui (ukuran terpilih = batas bawah)
    val totalUnknown: Int = 0,
    val limitedCount: Int = 0, // file terpilih (TeraBox) di atas ambang batas akun gratis, lihat [Bandwidth]
    val limitedBytes: Long = 0L,
    val allState: Int = CHECK_NONE, // keadaan "Pilih semua": file di folder yang sedang dibuka (atau hasil cari)
    val searching: Boolean = false, // ada kata kunci cari: daftar berisi hasil cari saja
    val path: String = "", // folder yang sedang dibuka ("" = akar share); jalurnya seperti [FolderNode.path]
    val sort: HomeSort = HomeSort.ASLI, // urutan daftar (v0.35.10), diingat antar sesi
    val desc: Boolean = false,
    val visibleCount: Int = 0, // jumlah file yang sedang terlihat (hasil cari, atau semua)
    val kindCounts: Map<FileKind, Int> = emptyMap(), // jumlah file per jenis di antara yang terlihat
    val kindAllSelected: Set<FileKind> = emptySet(), // jenis yang semua file terlihatnya sudah dicentang
    // v0.35.63: chip pilih cepat "< 50 MB" dan "Sebagian" punya dua cakupan. Cakupan LINK (field di bawah): seluruh link,
    // di folder mana pun (saat cari: hasil cari). Cakupan FOLDER (field ...Folder...): hanya folder yang sedang dibuka,
    // hanya terisi kalau sedang di dalam folder dan tidak sedang cari.
    val smallCount: Int = 0, // file TeraBox di cakupan link, ukuran diketahui, di bawah ambang akun gratis ([Bandwidth.LIMIT_BYTES])
    val bigVisibleCount: Int = 0, // file TeraBox di cakupan link di atas ambang (chip "< 50 MB" hanya berguna kalau ada)
    val smallOnlySelected: Boolean = false, // yang tercentang di cakupan link hanyalah semua file di bawah ambang
    val smallFolderCount: Int = 0,
    val bigFolderCount: Int = 0,
    val smallFolderOnlySelected: Boolean = false,
    val doneVisibleCount: Int = 0, // file terlihat yang sudah utuh di folder tujuan (hasil pemindai mode folder)
    val partCount: Int = 0, // file di cakupan link berstatus sebagian (.part) di folder tujuan (v0.35.11)
    val partOnlySelected: Boolean = false, // yang tercentang di cakupan link hanya yang sebagian
    val partFolderCount: Int = 0,
    val partFolderOnlySelected: Boolean = false,
    val todoCount: Int = 0, // file terlihat yang BELUM utuh di folder tujuan (belum ada, sebagian, atau ukuran belum diketahui)
    val todoOnlySelected: Boolean = false, // yang terlihat dan tercentang hanyalah semua file yang belum utuh
)

/** Kemajuan pengukuran ukuran file yang menyusul setelah daftar tampil (lihat [Extractor.fillSizes]). */
data class SizingUi(val done: Int, val total: Int)

/** Menyimpan hasil Cek dan pilihan file, jadi tidak hilang saat layar berubah. */
class MainViewModel(app: Application) : AndroidViewModel(app) {

    /**
     * v0.36.227: teks progres Cek yang lama (mis. Drive: membaca folder, memverifikasi lewat halaman web); kosong = tidak ada.
     * Dulu global `CheckProgress`; sekarang bagian state Cek milik ViewModel ini, dibaca layar lewat [checkProgress].
     */
    private val _checkProgress = MutableStateFlow("")
    val checkProgress: StateFlow<String> = _checkProgress

    private val extractors = Extractors(app, onProgress = { _checkProgress.value = it })
    private val privateExtractors = Extractors(app, onProgress = { _checkProgress.value = it }, privateHeaders = true)

    private fun extractorsFor(incognito: Boolean): Extractors = if (incognito) privateExtractors else extractors

    private val _check = MutableStateFlow(CheckUi())
    val check: StateFlow<CheckUi> = _check

    private val _tree = MutableStateFlow(TreeUi())
    val tree: StateFlow<TreeUi> = _tree

    private val _sizing = MutableStateFlow<SizingUi?>(null)
    val sizing: StateFlow<SizingUi?> = _sizing
    private var sizingJob: Job? = null

    /** Chip status zip/folder (v0.31.1): hasil pemindaian setelah Cek link, dibandingkan dengan file yang dicentang. */
    private val _scan = MutableStateFlow<ScanUi>(ScanUi.None)
    val scan: StateFlow<ScanUi> = _scan
    private var scanJob: Job? = null
    private var scanRaw: ScanRaw? = null
    private var scanSel: Set<String>? = null // centangan yang dipakai hasil [scan] sekarang (untuk tahu kapan perlu dihitung ulang)

    private var fileTree: FileTree? = null
    private var selected: Set<String> = emptySet() // path file yang dicentang
    private var path: String = "" // folder yang sedang dibuka (v0.35.9: masuk-keluar folder, bukan pohon bertingkat)
    private var sort: HomeSort = HomeSort.values().getOrElse(Prefs.homeSort(app)) { HomeSort.ASLI }
    private var desc: Boolean = Prefs.homeDesc(app)
    private var query: String = "" // kata kunci cari; kosong = tampil pohon biasa

    private var lastUrl: String = "" // link dari Cek terakhir, untuk riwayat
    var checkIncognito: Boolean = false // v0.36.653: Cek terakhir dari Grab tab penyamaran
        private set

    /** Rencana coba ulang yang menunggu lokasi zip baru dipilih (di sini supaya selamat dari recreate Activity). */
    var retryInfo: RetryPlan? = null

    /** Nama usulan file zip di pemilih lokasi simpan (diisi sebelum pemilih dibuka). */
    var pendingName: String = "terabox.zip"
    /** Unduh penuh ulang (zip sumber gabungan hilang, v0.35.29): nama zip lama dari catatan; null = bukan alur ini. */
    var redoName: String? = null
    /** Zip lama yang hilang untuk alur itu; [redoName] hanya berlaku kalau rencana yang datang memang untuk zip ini. */
    var redoSource: android.net.Uri? = null
    /** v0.36.344: kartu gagal Unduh penuh ulang; dibuang saat penggantinya masuk antrean. */
    var redoPlan: RetryPlan? = null

    /** Zip gabungan di folder zip tersimpan: (Uri zip baru, nama akhir). Hanya berlaku untuk zip dengan Uri itu. */
    var autoMerge: Pair<android.net.Uri, String>? = null

    /** v0.36.219 (P8b): pintu coba ulang/gabung zip untuk [DownloadFlow] ([RetryState]); hanya meneruskan ke lima properti di atas. */
    val retryState: RetryState = object : RetryState {
        override var retryInfo: RetryPlan?
            get() = this@MainViewModel.retryInfo
            set(v) {
                this@MainViewModel.retryInfo = v
            }
        override var pendingName: String
            get() = this@MainViewModel.pendingName
            set(v) {
                this@MainViewModel.pendingName = v
            }
        override var redoName: String?
            get() = this@MainViewModel.redoName
            set(v) {
                this@MainViewModel.redoName = v
            }
        override var redoSource: android.net.Uri?
            get() = this@MainViewModel.redoSource
            set(v) {
                this@MainViewModel.redoSource = v
            }
        override var redoPlan: RetryPlan?
            get() = this@MainViewModel.redoPlan
            set(v) {
                this@MainViewModel.redoPlan = v
            }
        override var autoMerge: Pair<android.net.Uri, String>?
            get() = this@MainViewModel.autoMerge
            set(v) {
                this@MainViewModel.autoMerge = v
            }
    }

    /** Penawaran link dari clipboard: penanda supaya clipboard yang sama tidak ditawarkan dua kali. */
    var lastClipStamp: Long = 0L
    var lastOfferedLink: String? = null

    /**
     * Permintaan pindah tab dari luar layar (menu Bagikan, tap notifikasi, Lanjutkan dari zip lama yang perlu Cek).
     * Layar induk membacanya sekali lalu mengosongkannya; objek baru tiap permintaan, jadi tujuan yang sama dua kali
     * tetap terbaca.
     */
    var tabRequest: TabRequest? by mutableStateOf<TabRequest?>(null)

    /** Link dari clipboard yang ditawarkan ke user (kartu di layar Compose); null = tidak ada tawaran. */
    var clipOffer: String? by mutableStateOf<String?>(null)

    /**
     * Pakai [link] (dari Riwayat, clipboard, atau menu Bagikan): isi kolom lalu langsung Cek.
     * @return false kalau Cek sedang berjalan (tidak diganggu). Unduhan yang berjalan tidak menghalangi (v0.35.14).
     */
    fun useLink(link: String, incognito: Boolean = false): Boolean {
        if (_check.value.loading) return false
        clipOffer = null
        linkText = link
        check(link, fromGrab = incognito, inheritIncognito = incognito)
        return true
    }

    /** Dialog yang menunggu keputusan user (lihat [PendingDialog]); selamat dari recreate Activity. */
    var pendingDialog: PendingDialog? by mutableStateOf<PendingDialog?>(null) // state Compose: layar Compose ikut berubah

    /** v0.36.156 (audit #8): dialog yang datang belakangan (hasil kerja async) selagi dialog lain masih terbuka menunggu di sini. */
    private val dialogQueue = DialogQueue<PendingDialog>()

    /**
     * Tampilkan [d] dari hasil kerja async (pemindaian bentrok, tawaran hapus zip lama): kalau sudah ada dialog terbuka, [d] ikut
     * antre dan tampil sesudahnya ([drainDialog]), tidak menimpanya. Dulu timpa-menimpa membuang dialog yang sedang dijawab, dan
     * tawaran hapus zip lama hilang untuk selamanya karena hasilnya sudah ditandai ditawarkan.
     */
    fun offerDialog(d: PendingDialog) {
        dialogQueue.offer(pendingDialog, d)?.let { pendingDialog = it }
    }

    /** Dipanggil layar saat [pendingDialog] kosong: tampilkan dialog antrean berikutnya kalau ada. */
    fun drainDialog() {
        dialogQueue.next(pendingDialog)?.let { pendingDialog = it }
    }

    /** v0.36.217 (P7): pintu dialog untuk [DownloadFlow] ([DialogSlot]); hanya meneruskan ke [pendingDialog] dan [offerDialog]. */
    val dialogSlot: DialogSlot = object : DialogSlot {
        override var current: PendingDialog?
            get() = pendingDialog
            set(v) {
                pendingDialog = v
            }

        override fun offer(d: PendingDialog) = offerDialog(d)
    }

    /** Link dari Cek terakhir. */
    val currentLink: String get() = lastUrl

    /** Isi kolom link di UI Compose (UI lama memakai view sendiri). Di ViewModel supaya selamat dari recreate Activity. */
    var linkText by mutableStateOf("")

    /** Isi kolom cari di UI Compose; dikosongkan tiap hasil Cek baru (sama dengan [query]). */
    var searchText by mutableStateOf("")

    /** User mengetik di kolom cari: simpan teksnya dan terapkan sebagai kata kunci. */
    fun onSearch(text: String) {
        searchText = text
        setQuery(text)
    }

    /** Naik tiap catatan unduhan ([Sessions]) berubah, supaya kartu Data di tab Lainnya membaca ulang daftarnya. */
    var sessionsRev by mutableIntStateOf(0)

    /** Satu kali: pemilih lokasi berikutnya langsung pemilih folder (Lanjutkan catatan folder, user memilih folder lain). */
    var forcePickFolder: Boolean = false

    /**
     * v0.35.54: dialog ringkasan Lanjutkan folder yang baru ditutup karena user memilih Lanjutkan atau Pilih folder lain.
     * Dibawa ke [pickBack] kalau pemilih folder benar-benar dibuka; [openPicker] mengosongkannya tiap kali dipanggil.
     */
    var resumeBack: PendingDialog.ResumeFolder? = null

    /** v0.35.54: dialog yang dimunculkan lagi kalau pemilih folder Lanjutkan ditutup (Back); dipakai sekali. */
    var pickBack: PendingDialog.ResumeFolder? = null

    /** v0.35.55: persiapan unduhan yang sedang berjalan (kartu "Menyiapkan unduhan" di Antrean); null = tidak ada. */
    var preparing: PrepareUi? by mutableStateOf<PrepareUi?>(null)
    private var prepareSeq = 0L

    /** Mulai persiapan; hasilnya id yang dipakai [stagePrepare] dan [endPrepare]. Panggil dari thread utama. */
    fun beginPrepare(label: String, stage: Int, job: Job?): Long {
        val id = ++prepareSeq
        preparing = PrepareUi(id, label, stage, job)
        return id
    }

    /** Ganti tahap kartu, hanya kalau kartunya masih milik [id]. */
    fun stagePrepare(id: Long, stage: Int) {
        val p = preparing
        if (p != null && p.id == id) preparing = p.copy(stage = stage)
    }

    /** Tutup kartu, hanya kalau masih milik [id] (persiapan yang lebih baru tidak ikut tertutup). */
    fun endPrepare(id: Long) {
        if (preparing?.id == id) preparing = null
    }

    /** v0.36.218 (P8a): pintu persiapan untuk [DownloadFlow] ([PrepareSlot]); hanya meneruskan ke [preparing]/[beginPrepare]/[stagePrepare]/[endPrepare]. */
    val prepareSlot: PrepareSlot = object : PrepareSlot {
        override val current: PrepareUi?
            get() = preparing

        override fun begin(label: String, stage: Int, job: Job?): Long = beginPrepare(label, stage, job)

        override fun stage(id: Long, stage: Int) = stagePrepare(id, stage)

        override fun end(id: Long) = endPrepare(id)
    }

    /** Folder tujuan unduhan yang dilanjutkan dari catatan (mode folder); dipakai sekali oleh pemilih lokasi lalu dikosongkan. */
    var resumeFolder: android.net.Uri? = null

    /**
     * Lanjutkan catatan folder lewat "Pilih ulang": user diminta mengubah centangan di Beranda, lalu Download memakai folder
     * catatan ini ([ComposeHostActivity.onDownload]). Dikosongkan saat dipakai atau saat Cek link baru dimulai.
     */
    var reselect: ResumeRequest? by mutableStateOf<ResumeRequest?>(null)

    /** v0.35.42: nama folder untuk spanduk \"Pilih ulang\". */
    var reselectFolder = ""

    /**
     * v0.35.50 (ResumeJob): panel proses Lanjutkan, lepas dari Cek dan centangan Beranda. Null = tidak ada Lanjutkan yang
     * sedang diperiksa. Di sini supaya selamat dari recreate Activity; kelanjutannya digerakkan layar induk (efek
     * di ComposeHostActivity), jadi recreate di tengah jalan tidak membuatnya macet.
     */
    var resumeUi: ResumeUi? by mutableStateOf<ResumeUi?>(null)

    /** v0.35.42: ringkasan Lanjutkan folder sedang dihitung (penjaga ketukan kedua). Sejak v0.35.50 = tahap panel proses. */
    val checkingFolder: Boolean get() = resumeUi is ResumeUi.CheckingFolder

    /**
     * Bahan Lanjutkan (link, judul, file catatan) dari ResumeJob. Diisi di titik keputusan user tepat sebelum pemilih
     * lokasi dan dipakai sekali oleh [DownloadFlow.startZip] atau startFolder, jadi unduhan itu
     * memakai link catatan, bukan [currentLink] milik Beranda. Dikosongkan saat dipakai, saat batal, dan saat Download
     * atau Coba ulang biasa dimulai.
     */
    var resumeCtx: ResumeCtx? = null

    /** v0.36.750: Pilih ulang tetap Lanjutkan; tandai konteks beku supaya boleh ambil jalur bebas. */
    fun tandaiLanjutan() {
        resumeCtx = resumeCtx?.let { ResumeCtx(it.link, it.info, it.title, it.incognito, lanjutan = true) }
    }

    /** v0.36.655 (M4): bekukan identitas unduhan segar (link+centangan+penyamaran) saat tombol Download ditekan. */
    fun freezeDownloadIdentity(selected: ShareInfo, title: String) {
        resumeCtx = ResumeCtx(currentLink, selected, title, checkIncognito)
    }

    /** Pilih ulang yang menunggu Cek link-nya di Beranda (link catatan belum dimuat di Beranda). */
    var pendingReselect: ResumeRequest? = null

    private var resumeJob: Job? = null

    /**
     * Cek link catatan [req] di latar tanpa menyentuh Cek, centangan, atau tab Beranda: hasilnya hanya masuk ke
     * [resumeUi]. [known]: hasil Cek yang sudah ada untuk link yang sama (dipakai langsung, tanpa Cek ulang). File catatan
     * yang ukurannya belum diketahui (folder Drive) diukur dulu, karena ringkasan folder dan unduhan butuh ukuran.
     * Sumber yang minta verifikasi gagal di sini ([ResumeUi.Failed.verify]); jalan keluarnya di panel gagal.
     */
    fun startResumeJob(req: ResumeRequest, known: ShareInfo?) {
        resumeJob?.cancel()
        resumeUi = ResumeUi.Checking(req)
        val link = req.session.link
        resumeJob = viewModelScope.launch {
            try {
                val extractor = extractors.forUrl(link.trim())
                var info = known ?: run {
                    _checkProgress.value = ""
                    fetchHeadlessAware(extractor ?: extractors.fallback, link)
                }
                val wanted = req.session.paths.toHashSet()
                val todo = info.files.filter { it.sizeUnknown && it.path in wanted }
                if (todo.isNotEmpty() && extractor != null) {
                    resumeUi = ResumeUi.Checking(req, sizing = true)
                    val sizes = java.util.concurrent.ConcurrentHashMap<String, Long>()
                    extractor.fillSizes(todo) { path, size -> sizes[path] = size }
                    val before = info
                    info = before.copy(
                        files = before.files.map { f -> sizes[f.path]?.let { f.copy(size = it, sizeUnknown = false) } ?: f },
                    )
                }
                resumeUi = ResumeUi.Checked(req, info)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val f = ErrorMessages.from(getApplication<Application>(), e)
                resumeUi = when (e) {
                    is NoSessionException -> ResumeUi.Failed(
                        req,
                        getApplication<Application>().getString(R.string.err_nosession),
                        f.detail,
                        verify = false,
                        relogin = true,
                    )
                    // headless gagal: layar web dibuka dari panel (v0.35.65)
                    is VerifyException -> ResumeUi.Web(req, f.message, f.detail)
                    else -> ResumeUi.Failed(req, f.message, f.detail, false)
                }
            } finally {
                if (!_check.value.loading) _checkProgress.value = ""
            }
        }
    }

    /**
     * v0.35.65: seperti `extractor.fetch(link)`, tapi kalau sumber minta verifikasi dicoba dulu lewat [HeadlessFetch]
     * (cara yang sama dengan Cek Beranda). Gagal = [VerifyException] dengan alasannya di pesan, supaya panel Lanjutkan
     * membuka layar web ([ResumeUi.Web]) tanpa lewat Beranda.
     */
    private suspend fun fetchHeadlessAware(extractor: Extractor, link: String): ShareInfo = try {
        extractor.fetch(link)
    } catch (v: VerifyException) {
        _checkProgress.value = getApplication<Application>().getString(R.string.br_check_verifying_web)
        val l = (LinkFinder.find(link) ?: link).trim()
        try {
            HeadlessFetch.fetch(getApplication<Application>(), if (l.startsWith("http", ignoreCase = true)) l else "https://$l")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (e is HeadlessFailed && e.noSession) throw NoSessionException(e.reason)
            val why = (e as? HeadlessFailed)?.reason ?: e.message.orEmpty()
            throw VerifyException(getApplication<Application>().getString(R.string.br_check_web_fail_msg, v.message, why))
        } finally {
            _checkProgress.value = ""
        }
    }

    /**
     * v0.35.66: Login ulang dari panel gagal Lanjutkan (diisi saat tombol diketuk). Kosong = dari Cek Beranda. Dipakai
     * [afterRelogin] untuk mengulang yang tadi gagal; disimpan di sini supaya selamat dari recreate Activity.
     */
    var reloginFor: ResumeRequest? = null

    /** Layar login ditutup: kalau login tersimpan ([saved]), ulang Cek Beranda atau Lanjutkan yang tadi gagal. */
    fun afterRelogin(saved: Boolean) {
        val r = reloginFor
        reloginFor = null
        if (!saved) return
        if (r != null) {
            startResumeJob(r, null)
        } else if (!_check.value.loading && lastUrl.isNotBlank()) {
            check(lastUrl, fromGrab = checkIncognito)
        }
    }

    private var resumeWebFor: ResumeUi.Web? = null // panel Web yang layar webnya sudah dibuka

    /** True hanya sekali untuk tiap [ResumeUi.Web] (di ViewModel supaya selamat dari recreate Activity). */
    fun claimResumeWeb(u: ResumeUi.Web): Boolean {
        if (u === resumeWebFor) return false
        resumeWebFor = u
        return true
    }

    /** Layar web (dibuka dari panel Lanjutkan) memberi daftar file: lanjut seperti hasil Cek biasa. */
    fun resumeWebInfo(u: ResumeUi.Web, info: ShareInfo) {
        if (resumeUi === u) resumeUi = ResumeUi.Checked(u.req, info)
    }

    /** Layar web ditutup tanpa hasil: panel gagal (Coba lagi / Buka di Beranda / Tutup). */
    fun resumeWebFailed(u: ResumeUi.Web) {
        if (resumeUi === u) resumeUi = ResumeUi.Failed(u.req, u.message, u.detail, true)
    }

    /** Batal di panel proses (atau Tutup di panel gagal): hentikan Cek-nya dan tutup panel. */
    fun cancelResumeJob() {
        resumeJob?.cancel()
        resumeJob = null
        resumeUi = null
    }

    /** v0.36.220 (P8c): pintu Lanjutkan untuk [DownloadFlow] ([ResumeState]); hanya meneruskan ke properti dan fungsi di atas. */
    val resumeState: ResumeState = object : ResumeState {
        override var resumeCtx: ResumeCtx?
            get() = this@MainViewModel.resumeCtx
            set(v) {
                this@MainViewModel.resumeCtx = v
            }

        override var resumeUi: ResumeUi?
            get() = this@MainViewModel.resumeUi
            set(v) {
                this@MainViewModel.resumeUi = v
            }

        override var pendingResume: ResumeRequest?
            get() = this@MainViewModel.pendingResume
            set(v) {
                this@MainViewModel.pendingResume = v
            }

        override var pendingReselect: ResumeRequest?
            get() = this@MainViewModel.pendingReselect
            set(v) {
                this@MainViewModel.pendingReselect = v
            }

        override var resumeBack: PendingDialog.ResumeFolder?
            get() = this@MainViewModel.resumeBack
            set(v) {
                this@MainViewModel.resumeBack = v
            }

        override var reselect: ResumeRequest?
            get() = this@MainViewModel.reselect
            set(v) {
                this@MainViewModel.reselect = v
            }

        override var resumeFolder: android.net.Uri?
            get() = this@MainViewModel.resumeFolder
            set(v) {
                this@MainViewModel.resumeFolder = v
            }

        override var reselectFolder: String
            get() = this@MainViewModel.reselectFolder
            set(v) {
                this@MainViewModel.reselectFolder = v
            }

        override var forcePickFolder: Boolean
            get() = this@MainViewModel.forcePickFolder
            set(v) {
                this@MainViewModel.forcePickFolder = v
            }

        override fun startResumeJob(req: ResumeRequest, known: ShareInfo?) = this@MainViewModel.startResumeJob(req, known)

        override fun cancelResumeJob() = this@MainViewModel.cancelResumeJob()
    }

    /** v0.36.221 (P8d): pintu hasil Cek/link untuk [DownloadFlow] ([CheckState]); hanya meneruskan ke anggota ViewModel yang sama. */
    val checkState: CheckState = object : CheckState {
        override val check: StateFlow<CheckUi>
            get() = this@MainViewModel.check

        override val selectedCount: Int
            get() = this@MainViewModel.tree.value.selectedCount

        override val currentLink: String
            get() = this@MainViewModel.currentLink

        override val incognito: Boolean
            get() = this@MainViewModel.checkIncognito

        override var clipOffer: String?
            get() = this@MainViewModel.clipOffer
            set(v) {
                this@MainViewModel.clipOffer = v
            }

        override var linkText: String
            get() = this@MainViewModel.linkText
            set(v) {
                this@MainViewModel.linkText = v
            }

        override fun selectedInfo(): ShareInfo? = this@MainViewModel.selectedInfo()

        override fun unionCount(paths: Collection<String>): Int = this@MainViewModel.unionCount(paths)

        override fun selectOnly(paths: Collection<String>, add: Boolean): Int = this@MainViewModel.selectOnly(paths, add)

        override fun check(url: String) = this@MainViewModel.check(url, inheritIncognito = false) // Lanjutkan/catatan lama tetap normal

        override fun rescan() = this@MainViewModel.rescan()
    }

    /** Zip lama yang dipilih untuk dilanjutkan dan menunggu hasil Cek link-nya (di sini supaya selamat dari recreate Activity). */
    var pendingResume: ResumeRequest? = null

    /** Centang hanya file di [paths] yang ada di hasil Cek ([add]: tambahkan ke centangan sekarang). @return jumlah yang cocok. */
    fun selectOnly(paths: Collection<String>, add: Boolean = false): Int {
        val info = _check.value.info ?: return 0
        val known = info.files.map { it.path }.toHashSet()
        val hit = paths.filter { it in known }
        selected = if (add) selected + hit else hit.toHashSet()
        publish()
        return hit.size
    }

    /** Jumlah file kalau centangan sekarang digabung dengan [paths] (yang ada di hasil Cek). */
    fun unionCount(paths: Collection<String>): Int {
        val info = _check.value.info ?: return 0
        val known = info.files.map { it.path }.toHashSet()
        return (selected + paths.filter { it in known }).size
    }

    private fun remember(url: String, info: ShareInfo, incognito: Boolean = checkIncognito) {
        if (!incognito && url.isNotEmpty()) runCatching { History.add(getApplication<Application>(), url, info) }
    }

    /** v0.36.700: hasil Cek masuk log debug; host dipangkas CatatanDebug, URL tidak pernah ikut. */
    private fun catatExtract(url: String, jenis: String, jumlahFile: Long = -1, incognito: Boolean = false) {
        val link = LinkFinder.find(url) ?: url.trim()
        val penuh = if (link.startsWith("http", ignoreCase = true)) link else "https://$link"
        // mode samaran tidak mencatat domain; host hanya dari origin web yang sah, bukan potongan teks bebas
        val host = if (incognito) "" else
            UrlHost.webOrigin(penuh)?.substringAfter("://")?.takeIf { '.' in it }.orEmpty()
        CatatanDebug.catat(CatatanDebug.Kategori.EXTRACT, jenis, host, ukuran = jumlahFile)
    }

    private fun jenisGalatExtract(e: Exception): String = when (e) {
        is VerifyException -> "Verify"
        is NoFilesException -> "NoFiles"
        is NoSessionException -> "NoSession"
        is FriendlyException -> "Friendly"
        is java.net.SocketTimeoutException -> "Timeout"
        is java.net.UnknownHostException -> "UnknownHost"
        is java.io.IOException -> "IO"
        else -> "lain"
    }

    fun check(url: String, fromGrab: Boolean = false, inheritIncognito: Boolean = true) {
        if (_check.value.loading) return
        // v0.36.653 r2: menekan Cek lagi untuk link yang sama tidak membatalkan penyamaran Grab;
        // link lain yang diketik manual tetap Cek biasa. Dihitung sebelum lastUrl ditimpa.
        val incognito = fromGrab || (inheritIncognito && checkIncognito && url.isNotBlank() && lastUrl.isNotBlank() &&
            Sources.keyOf(url) == Sources.keyOf(lastUrl))
        reselect = null
        clearTree()
        lastUrl = url
        checkIncognito = incognito
        _check.value = CheckUi(loading = true, incognito = incognito)
        viewModelScope.launch {
            _checkProgress.value = ""
            _check.value = try {
                // link yang tidak dikenali tetap dicoba lewat sumber bawaan, supaya pesan galatnya sama seperti dulu
                val sources = extractorsFor(incognito)
                val info = (sources.forUrl(url.trim()) ?: sources.fallback).fetch(url)
                catatExtract(url, if (info.warnings.isEmpty()) "ok" else "sebagian", info.files.size.toLong(), incognito)
                setInfo(info)
                remember(url, info, incognito)
                CheckUi(info = info, incognito = incognito)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                catatExtract(url, jenisGalatExtract(e), incognito = incognito)
                if (e is VerifyException && !incognito) headlessCheck(url, e) else {
                    val f = ErrorMessages.from(getApplication<Application>(), e)
                    CheckUi(error = f.message, detail = f.detail, incognito = incognito)
                }
            }
            _checkProgress.value = ""
            _check.value.info?.let { startSizing(url, it, incognito) }
            rescan()
        }
    }

    /**
     * v0.35.64: TeraBox minta verifikasi: coba ambil daftar lewat WebView tanpa jendela ([HeadlessFetch]). Berhasil =
     * hasil Cek biasa. Gagal = cara lama (layar web dibuka, [CheckUi.needsWeb]) supaya tidak ada yang mundur;
     * penyebab gagalnya ikut di detail teknis.
     */
    private suspend fun headlessCheck(url: String, verify: VerifyException): CheckUi {
        val app = getApplication<Application>()
        _checkProgress.value = app.getString(R.string.br_check_verifying_web)
        val link = LinkFinder.find(url) ?: url.trim()
        return try {
            val info = HeadlessFetch.fetch(app, if (link.startsWith("http", ignoreCase = true)) link else "https://$link")
            catatExtract(url, "ok_web", info.files.size.toLong())
            setInfo(info)
            remember(url, info)
            CheckUi(info = info)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            catatExtract(url, "gagal_web")
            if (e is HeadlessFailed && e.noSession) {
                return CheckUi(
                    error = app.getString(R.string.err_nosession),
                    detail = app.getString(R.string.detail_fmt, app.getString(R.string.br_check_web_detail, e.reason)),
                    relogin = true,
                )
            }
            val f = ErrorMessages.from(app, verify)
            val why = (e as? HeadlessFailed)?.reason ?: e.message.orEmpty()
            CheckUi(error = f.message, detail = app.getString(R.string.detail_fmt, app.getString(R.string.br_check_web_fail_detail, why)), needsWeb = true)
        }
    }

    /**
     * Ukur file yang ukurannya belum diketahui (folder Drive) di latar, sambil daftar sudah bisa dipakai. Hasil
     * dikumpulkan lalu diterapkan tiap ±0,8 dtk (bukan per file) supaya daftar tidak dibangun ulang ribuan kali.
     */
    private fun startSizing(url: String, info: ShareInfo, incognito: Boolean) {
        sizingJob?.cancel()
        val todo = info.files.filter { it.sizeUnknown }
        val extractor = extractorsFor(incognito).forUrl(url.trim())
        if (todo.isEmpty() || extractor == null) {
            _sizing.value = null
            return
        }
        val total = todo.size
        val pending = java.util.concurrent.ConcurrentHashMap<String, Long>()
        _sizing.value = SizingUi(0, total)
        sizingJob = viewModelScope.launch {
            var done = 0
            fun flush() {
                if (pending.isEmpty()) return
                val batch = HashMap(pending)
                batch.keys.forEach { pending.remove(it) }
                done += batch.size
                applySizes(batch)
                _sizing.value = SizingUi(done, total)
            }
            val ticker = launch {
                while (true) {
                    delay(800)
                    flush()
                }
            }
            try {
                extractor.fillSizes(todo) { path, size -> pending[path] = size }
            } finally {
                ticker.cancel()
            }
            flush()
            _sizing.value = null
            rescan() // ukuran sudah lengkap: folder baru bisa dinilai utuh atau tidak
        }
    }

    /** Isi ukuran yang baru terukur ke hasil Cek; pilihan, folder terbuka, dan kata kunci cari tidak berubah. */
    private fun applySizes(sizes: Map<String, Long>) {
        val c = _check.value
        val info = c.info ?: return
        val files = info.files.map { f -> sizes[f.path]?.let { f.copy(size = it, sizeUnknown = false) } ?: f }
        val updated = info.copy(files = files)
        _check.value = c.copy(info = updated)
        fileTree = FileTree.build(updated)
        publish()
    }

    /**
     * Pindai ulang zip (mode zip) atau folder tujuan (mode folder) untuk hasil Cek sekarang, di latar. Dipanggil
     * setelah Cek link, setelah ukuran file selesai diukur, saat Opsi ditutup, dan saat unduhan selesai. Tidak
     * memblokir apa pun: chip lama tetap terlihat sampai hasil baru ada, dan "memeriksa" baru muncul kalau lama.
     */
    fun rescan() {
        val info = _check.value.info
        if (info == null) {
            scanJob?.cancel()
            scanRaw = null
            scanSel = null
            _scan.value = ScanUi.None
            return
        }
        scanJob?.cancel()
        // v0.35.30: dipindai juga selagi unduhan jalan (Beranda tidak terkunci, chip dipakai untuk memutuskan). Hanya
        // membaca; zip yang sedang dipakai unduhan aktif atau antre tidak dibuka, chipnya "sedang diunduh"
        val busyZips = DownloadHub.busyZips()
        val app = getApplication<Application>()
        val link = lastUrl
        val zipName = ZipNames.fileName(info)
        val toFolder = Prefs.toFolder(app)
        val keep = Prefs.keepFolders(app)
        val askZip = Prefs.askZipLocation(app)
        val incognito = _check.value.incognito // v0.36.660: ditangkap sebelum coroutine pindai
        scanJob = viewModelScope.launch {
            val busy = launch {
                delay(300)
                _scan.value = ScanUi.Busy
            }
            val raw = try {
                withContext(Dispatchers.IO) { ShareScan.scan(app, info, link, zipName, toFolder, keep, askZip, busyZips, incognito) }
            } finally {
                busy.cancel()
            }
            scanRaw = raw
            refreshScan()
            publish() // chip "Belum utuh" ikut hasil pindai
        }
    }

    /** Hitung ulang chip dari hasil mentah terakhir dan centangan sekarang (tanpa baca file). */
    private fun refreshScan() {
        val raw = scanRaw ?: return
        val info = _check.value.info ?: return
        scanSel = selected
        _scan.value = ShareScan.summarize(raw, info.copy(files = info.files.filter { it.path in selected }, all = info.files), Prefs.keepFolders(getApplication<Application>()))
    }

    private var webLaunchedFor: CheckUi? = null // hasil Cek yang WebView-nya sudah dibuka

    /**
     * True hanya sekali untuk tiap hasil Cek yang butuh WebView. Disimpan di sini (bukan di Activity)
     * karena Activity dibuat ulang saat layar diputar, sedangkan ViewModel tetap hidup.
     */
    fun claimWebLaunch(c: CheckUi): Boolean {
        if (!c.needsWeb || c === webLaunchedFor) return false
        webLaunchedFor = c
        return true
    }

    /** Hasil dari layar web (WebFetchActivity): tampilkan seperti hasil Cek biasa. */
    fun useWebInfo(info: ShareInfo) {
        clearTree()
        setInfo(info)
        remember(lastUrl, info)
        _check.value = CheckUi(info = info, incognito = checkIncognito)
        rescan()
    }

    /** WebView ditutup tanpa hasil: baru sekarang pesan verifikasi (yang disimpan sejak Cek) ditampilkan. */
    fun webFailed() {
        val c = _check.value
        if (c.needsWeb) _check.value = c.copy(needsWeb = false)
    }

    // ---------- pilihan file ----------

    fun onCheck(row: Row) {
        if (row.isFolder) toggleFolder(row.key) else toggleFile(row.key)
    }

    /**
     * v0.35.97: putar file video dari link lewat pemutar luar (tanpa unduh). Alamat dihitung saat ditekan, di thread IO.
     * Hanya untuk file hasil Cek di Beranda ([currentLink]). v0.35.98: [PlayMode.PROXY] = file asli lewat proxy lokal
     * ([PlayProxy]); [PlayMode.DIRECT] = alamat langsung ke server (cara v0.35.97). v0.35.99: [PlayMode.HLS] = streaming
     * resmi sumbernya (playlist M3U8 lewat proxy lokal). Proxy gagal mulai = jatuh ke alamat langsung.
     */
    fun playExternal(row: Row, mode: PlayMode = PlayMode.PROXY) {
        if (row.isFolder) return
        val file = _check.value.info?.files?.firstOrNull { it.path == row.key } ?: return
        val url = lastUrl.trim()
        val sources = extractorsFor(checkIncognito)
        val extractor = sources.forUrl(url) ?: sources.fallback
        viewModelScope.launch {
            toast(R.string.play_resolving)
            val ctx = getApplication<Application>()
            if (mode == PlayMode.HLS) {
                val wantQ = Prefs.hlsQuality(ctx)
                val fallback = Prefs.hlsFallback(ctx)
                // v0.36.119: scope ambilan pertama ini milik job Putar (ViewModel dibersihkan = diputus);
                // refresh playlist saat streaming memakai scope sesi PlayProxy sendiri, tidak ikut terbatalkan
                val hlsScope = ExtractScope().also { it.bind(coroutineContext[Job]) }
                val hls = try {
                    withContext(Dispatchers.IO) { extractor.hlsPlaylist(url, file, wantQ, fallback, hlsScope) }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    android.util.Log.w("BungkusHls", "gagal: ${e.message}", e)
                    toastText(ctx.getString(R.string.br_hls_fail_toast, (e.message ?: e.javaClass.simpleName).take(160)))
                    return@launch
                }
                val local = withContext(Dispatchers.IO) {
                    PlayProxy.startHls(hls) { scope -> extractor.hlsPlaylist(url, file, wantQ, fallback, scope) }
                }
                android.util.Log.i("BungkusHls", "diminta ${wantQ}p fallback=$fallback -> dapat ${hls.quality}p type=${hls.type} tinggi_playlist=${hls.height}")
                // v0.35.108: kabari resolusi yang benar-benar diterima server (berguna untuk mengetes akun gratis)
                if (hls.quality > 0) {
                    val got = if (hls.height > 0) ctx.getString(R.string.hls_got_h, hls.quality, hls.height) else ctx.getString(R.string.hls_got, hls.quality)
                    toastText(if (hls.quality < wantQ) ctx.getString(R.string.hls_downgraded, wantQ, got) else got)
                }
                android.util.Log.i("BungkusHls", "proxy HLS mulai: ${local != null}")
                if (local == null) {
                    toast(R.string.play_fail)
                    return@launch
                }
                try {
                    ExternalPlay.launchUrl(ctx, local, file.name, emptyMap())
                } catch (e: Exception) {
                    android.util.Log.w("BungkusHls", "pemutar gagal dibuka: ${e.message}")
                    toast(R.string.play_no_player)
                }
                return@launch
            }
            val resolve = { ExternalPlay.resolveAll { probe -> extractor.resolveDownload(file, probe) } }
            val list = try {
                withContext(Dispatchers.IO) { resolve() }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                emptyList()
            }
            if (list.isEmpty()) {
                toast(R.string.play_fail)
                return@launch
            }
            // v0.36.647: rahasia Google tidak diserahkan ke pemutar luar, jadi mode Langsung pun lewat Proxy.
            // Semua sumber dicek (bukan cuma yang pertama): cadangan legacy bisa ber-cookie walau utama tidak.
            val googleSecret = list.any { s ->
                DriveLinks.googleHost(s.url) && s.headers.keys.any {
                    it.equals("Cookie", true) || it.equals("Authorization", true) || it.equals("Proxy-Authorization", true)
                }
            }
            val proxied = if (mode == PlayMode.PROXY || googleSecret) {
                withContext(Dispatchers.IO) { PlayProxy.start(list, resolve, file.name, ExternalPlay.mimeOf(file.name)) }
            } else {
                null
            }
            try {
                if (proxied != null) ExternalPlay.launchUrl(ctx, proxied, file.name, emptyMap()) else ExternalPlay.launch(ctx, list.first(), file.name)
            } catch (_: Exception) {
                toast(R.string.play_no_player)
            }
        }
    }

    private fun toastText(text: String) {
        GlassToast.makeText(getApplication<Application>(), text, android.widget.Toast.LENGTH_LONG).show()
    }

    private fun toast(res: Int) {
        GlassToast.makeText(getApplication<Application>(), res, android.widget.Toast.LENGTH_SHORT).show()
    }

    fun onRowClick(row: Row) {
        when {
            !row.isFolder -> toggleFile(row.key)
            row.inSearch -> toggleFolder(row.key) // hasil cari datar: tidak ada masuk-keluar, ketuk = centang
            else -> enterFolder(row.key)
        }
    }

    /** Tampilan daftar file Beranda: grid (true) atau daftar (v0.35.10); diingat antar sesi lewat [Prefs]. */
    var homeGrid by mutableStateOf(Prefs.homeGrid(app))
        private set

    fun selectHomeGrid(grid: Boolean) {
        if (grid == homeGrid) return
        homeGrid = grid
        Prefs.setHomeGrid(getApplication<Application>(), grid)
    }

    /** Urutan daftar (v0.35.10): hanya mengubah urutan baris, bukan pilihan, ukuran, atau urutan unduhan. */
    fun setSort(s: HomeSort) {
        if (s == sort) return
        sort = s
        Prefs.setHomeSort(getApplication<Application>(), sort.ordinal, desc)
        publish()
    }

    fun toggleDesc() {
        desc = !desc
        Prefs.setHomeSort(getApplication<Application>(), sort.ordinal, desc)
        publish()
    }

    /** Masuk ke folder [folderPath] (baris folder diketuk). Path yang tidak ada di pohon diabaikan. */
    fun enterFolder(folderPath: String) {
        val t = fileTree ?: return
        if (folderPath.isEmpty() || folderPath !in t.folderByPath || folderPath == path) return
        path = folderPath
        publish()
    }

    /** Naik satu tingkat (baris "..", tombol Kembali). Di akar tidak melakukan apa-apa. */
    fun goUp() {
        if (path.isEmpty()) return
        path = path.substringBeforeLast('/', "")
        publish()
    }

    /** Lepas semua centang (tombol Kembali di Beranda setelah Cek link). Hasil Cek dan folder yang dibuka tidak berubah. */
    fun clearSelection() {
        if (selected.isEmpty()) return
        selected = emptySet()
        publish()
    }

    fun toggleAll() {
        val t = fileTree ?: return
        val paths = visibleFiles(t).map { it.path }
        if (paths.isEmpty()) return
        selected = if (paths.all { it in selected }) selected - paths.toSet() else selected + paths
        publish()
    }

    /**
     * Pilih cepat per jenis: centang semua file sejenis yang sedang terlihat,
     * atau lepas centangnya kalau semuanya sudah tercentang. Pilihan lain tidak berubah.
     */
    fun selectKind(kind: FileKind) {
        val t = fileTree ?: return
        val paths = visibleFiles(t).filter { it.fileKind == kind }.map { it.path }
        if (paths.isEmpty()) return
        selected = if (paths.all { it in selected }) selected - paths.toSet() else selected + paths
        publish()
    }

    /** File TeraBox di bawah ambang batas akun gratis (ukuran diketahui); lihat [Bandwidth]. */
    private fun isSmallFile(f: RemoteFile): Boolean =
        f.source == Sources.DEFAULT_ID && !f.sizeUnknown && !Bandwidth.isLimitedSize(f.size, f.sizeUnknown)

    private fun isBigFile(f: RemoteFile): Boolean =
        f.source == Sources.DEFAULT_ID && Bandwidth.isLimitedSize(f.size, f.sizeUnknown)

    /**
     * Cakupan pilih cepat (v0.35.63): hasil cari kalau ada kata kunci (dua mode sama), kalau tidak seluruh link
     * ([folderOnly] false) atau hanya folder yang sedang dibuka beserta isinya ([folderOnly] true).
     */
    private fun quickScope(t: FileTree, folderOnly: Boolean): List<RemoteFile> = when {
        query.isNotBlank() -> t.matching(query).map { it.first.file }
        folderOnly -> t.folder(path).allFiles
        else -> t.root.allFiles
    }

    /**
     * Chip "< 50 MB" (v0.35.6): di antara file di cakupan, centang HANYA yang di bawah ambang batas akun gratis
     * (yang di atas ambang dilepas). Ketuk lagi saat itu sudah begitu = lepas semuanya. Pilihan file di luar cakupan
     * tidak berubah. v0.35.63: cakupan bawaan seluruh link (di akar sama seperti dulu); [folderOnly] = hanya folder
     * yang sedang dibuka, chip keduanya di dalam folder.
     */
    fun selectSmall(folderOnly: Boolean = false) {
        val t = fileTree ?: return
        val scope = quickScope(t, folderOnly)
        val small = scope.filter { isSmallFile(it) }.map { it.path }.toSet()
        if (small.isEmpty()) return
        val scopeSelected = scope.filter { it.path in selected }.map { it.path }.toSet()
        val outside = selected - scope.map { it.path }.toSet()
        selected = if (scopeSelected == small) outside else outside + small
        publish()
    }

    /** Status file di folder tujuan dari pemindai (mode folder); null kalau belum ada hasil atau mode zip. */
    private fun folderStates(): Map<String, FileState>? = (scanRaw as? ScanRaw.FolderFound)?.states

    /**
     * Chip "Belum utuh" (v0.35.7): di antara file yang terlihat, centang HANYA yang belum utuh di folder tujuan
     * (belum ada, sebagian, atau ukuran belum diketahui); yang sudah utuh dilepas. Hasilnya tinggal ditekan Download:
     * file utuh tidak masuk rencana, jadi tidak ada lagi pengecekan satu per satu saat mulai. Ketuk lagi saat itu
     * sudah begitu = lepas semuanya (sama dengan chip "< 50 MB"). Pilihan file yang tidak terlihat tidak berubah.
     */
    fun selectTodo() {
        val t = fileTree ?: return
        val states = folderStates() ?: return
        val visible = visibleFiles(t)
        val todo = visible.filter { states[it.path] != FileState.DONE }.map { it.path }.toSet()
        if (todo.isEmpty() || todo.size == visible.size) return // tidak ada yang utuh: chip tidak berguna
        val visibleSelected = visible.filter { it.path in selected }.map { it.path }.toSet()
        val outside = selected - visible.map { it.path }.toSet()
        selected = if (visibleSelected == todo) outside else outside + todo
        publish()
    }

    /**
     * Pilih cepat "Sebagian" (v0.35.11): centang hanya file di cakupan yang unduhannya sebagian (.part) di folder tujuan,
     * untuk melanjutkan yang terputus tanpa ikut mengunduh yang belum mulai. Ketuk lagi saat itu sudah begitu = lepas
     * semuanya. Pilihan file di luar cakupan tidak berubah. v0.35.63: cakupan sama dengan [selectSmall] (seluruh
     * link, atau [folderOnly] = folder yang sedang dibuka).
     */
    fun selectPart(folderOnly: Boolean = false) {
        val t = fileTree ?: return
        val states = folderStates() ?: return
        val scope = quickScope(t, folderOnly)
        val part = scope.filter { states[it.path] == FileState.PART }.map { it.path }.toSet()
        if (part.isEmpty()) return
        val scopeSelected = scope.filter { it.path in selected }.map { it.path }.toSet()
        val outside = selected - scope.map { it.path }.toSet()
        selected = if (scopeSelected == part) outside else outside + part
        publish()
    }

    /** Hitungan chip pilih cepat untuk satu cakupan (v0.35.63); lihat [TreeUi]. */
    private class QuickStats(
        val small: Int = 0,
        val big: Int = 0,
        val smallOnly: Boolean = false,
        val part: Int = 0,
        val partOnly: Boolean = false,
    )

    private fun quickStats(scope: List<RemoteFile>, states: Map<String, FileState>?): QuickStats {
        val small = scope.filter { isSmallFile(it) }
        val chosen = scope.filter { it.path in selected }
        val part = if (states == null) 0 else scope.count { states[it.path] == FileState.PART }
        return QuickStats(
            small = small.size,
            big = scope.count { isBigFile(it) },
            smallOnly = small.isNotEmpty() && chosen.size == small.size && chosen.all { isSmallFile(it) },
            part = part,
            partOnly = part > 0 && chosen.size == part && chosen.all { states?.get(it.path) == FileState.PART },
        )
    }

    /** Lepas centang semua file TeraBox di atas ambang batas akun gratis (ketukan di baris kuning). */
    fun dropLimited() {
        val t = fileTree ?: return
        val big = t.root.allFiles.filter { isBigFile(it) }.map { it.path }.toSet()
        if (big.none { it in selected }) return
        selected = selected - big
        publish()
    }

    fun setQuery(q: String) {
        if (q == query) return
        query = q
        publish()
    }

    /**
     * File yang sedang terlihat: hasil cari kalau ada kata kunci (seluruh share), kalau tidak semua file di bawah folder
     * yang sedang dibuka (di akar = semua file). "Pilih semua", chip jenis, "< 50 MB", dan "Belum utuh" bekerja pada ini.
     */
    private fun visibleFiles(t: FileTree): List<RemoteFile> =
        if (query.isBlank()) t.folder(path).allFiles else t.matching(query).map { it.first.file }

    /** Info yang hanya berisi file terpilih, siap dikirim ke service. Null kalau tidak ada yang dipilih. */
    fun selectedInfo(): ShareInfo? {
        val info = _check.value.info ?: return null
        val files = info.files.filter { it.path in selected }
        if (files.isEmpty()) return null
        return info.copy(files = files, all = info.all ?: info.files)
    }

    private fun toggleFile(path: String) {
        selected = if (path in selected) selected - path else selected + path
        publish()
    }

    private fun toggleFolder(path: String) {
        val folder = fileTree?.folderByPath?.get(path) ?: return
        val paths = folder.allFiles.map { it.path }
        selected = if (paths.all { it in selected }) selected - paths.toSet() else selected + paths
        publish()
    }

    private fun setInfo(info: ShareInfo) {
        val t = FileTree.build(info)
        fileTree = t
        // v0.36.7: playlist HLS dengan beberapa kualitas: hanya yang terbaik tercentang (bukan semua kualitas sekaligus)
        selected = HlsMark.preselect(info.files)?.toHashSet() ?: info.files.map { it.path }.toHashSet()
        query = ""
        searchText = ""
        // share yang isinya folder bersarang (tiap tingkat hanya satu folder): masuk terus sampai ketemu isinya
        var cur = t.root
        while (cur.files.isEmpty() && cur.folders.size == 1) cur = cur.folders.values.first()
        path = cur.path
        publish()
    }

    private fun clearTree() {
        scanJob?.cancel()
        scanRaw = null
        scanSel = null
        _scan.value = ScanUi.None
        sizingJob?.cancel()
        sizingJob = null
        _sizing.value = null
        fileTree = null
        selected = emptySet()
        path = ""
        query = ""
        searchText = ""
        publish()
    }

    private fun publish() {
        val t = fileTree
        if (t == null) {
            _tree.value = TreeUi(sort = sort, desc = desc)
            return
        }
        if (scanRaw != null && selected !== scanSel) refreshScan()
        val all = t.root.allFiles
        val searching = query.isNotBlank()
        val visible = visibleFiles(t)
        val visibleSelected = visible.count { it.path in selected }
        val state = when {
            visibleSelected == 0 -> CHECK_NONE
            visibleSelected == visible.size -> CHECK_ALL
            else -> CHECK_SOME
        }
        val byKind = FileKind.values().associateWith { k -> visible.filter { it.fileKind == k } }
        val limited = all.filter { it.path in selected && it.source == Sources.DEFAULT_ID && Bandwidth.isLimitedSize(it.size, it.sizeUnknown) }
        val visibleChosen = visible.filter { it.path in selected }
        val states = folderStates()
        val doneVisible = if (states == null) 0 else visible.count { states[it.path] == FileState.DONE }
        val todoVisible = visible.size - doneVisible
        // v0.35.63: dua cakupan untuk chip "< 50 MB" dan "Sebagian": seluruh link (saat cari: hasil cari), dan folder ini
        val link = quickStats(if (searching) visible else all, states)
        val folder = if (!searching && path.isNotEmpty()) quickStats(t.folder(path).allFiles, states) else QuickStats()
        _tree.value = TreeUi(
            rows = sortRows(if (searching) t.search(query, selected) else t.children(path, selected), sort, desc),
            selectedCount = selected.size,
            selectedBytes = all.sumOf { if (it.path in selected) it.size else 0L },
            totalCount = all.size,
            totalBytes = t.root.totalSize,
            selectedUnknown = all.count { it.sizeUnknown && it.path in selected },
            totalUnknown = t.root.unknownCount,
            limitedCount = limited.size,
            limitedBytes = limited.sumOf { it.size },
            allState = state,
            searching = searching,
            path = path,
            sort = sort,
            desc = desc,
            visibleCount = visible.size,
            kindCounts = byKind.mapValues { it.value.size },
            kindAllSelected = byKind.filter { (_, fs) -> fs.isNotEmpty() && fs.all { it.path in selected } }.keys,
            smallCount = link.small,
            bigVisibleCount = link.big,
            smallOnlySelected = link.smallOnly,
            smallFolderCount = folder.small,
            bigFolderCount = folder.big,
            smallFolderOnlySelected = folder.smallOnly,
            doneVisibleCount = doneVisible,
            partCount = link.part,
            partOnlySelected = link.partOnly,
            partFolderCount = folder.part,
            partFolderOnlySelected = folder.partOnly,
            todoCount = todoVisible,
            todoOnlySelected = doneVisible > 0 && todoVisible > 0 && visibleChosen.size == todoVisible &&
                visibleChosen.all { states?.get(it.path) != FileState.DONE },
        )
    }
}

/** Tujuan pindah tab ([tab] = urutan tab di layar induk); lihat [MainViewModel.tabRequest]. */
class TabRequest(val tab: Int)
