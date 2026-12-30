package app.dumulbungkus.download

import android.content.Context
import android.net.Uri
import app.dumulbungkus.R
import app.dumulbungkus.core.ShareInfo
import app.dumulbungkus.storage.Prefs
import app.dumulbungkus.storage.Sessions
import app.dumulbungkus.storage.SafPerms
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * v0.36.655 r2: bahan serah-terima satu alur yang ditangkap sebelum coroutine persiapan. Objeknya sendiri
 * penanda "sudah ditangkap", jadi ctx/retry yang memang kosong tidak diisi identitas unduhan lain dari slot.
 */
internal class CapturedStart(
    val ctx: ResumeCtx?,
    val retry: RetryPlan?,
    val redoName: String?,
    val redoSource: Uri?,
    val redoPlan: RetryPlan?,
)

/**
 * v0.36.661: persiapan gagal (folder/zip tersimpan rusak) mengembalikan identitas alur ini ke slot bersama
 * sebelum pemilih dibuka, karena callback pemilih membaca slot. Tulis-balik hanya boleh kalau tiap isi slot
 * masih milik alur ini atau sudah kosong (unduhan lain selesai mengonsumsinya); isi milik unduhan lain yang
 * mulai selagi alur ini disiapkan tidak boleh ditimpa, dan pemilih alur ini tidak boleh dibuka membaca
 * identitas orang lain. False = slot sudah diambil alur lain; pemanggil membatalkan alur ini dengan toast,
 * unduhan lain utuh. Dulu tulis-balik tanpa cek menukar identitas+flag penyamaran dua unduhan.
 */
internal fun CapturedStart.tulisBalikSlot(resumeState: ResumeState, retryState: RetryState): Boolean {
    if (resumeState.resumeCtx !== ctx && resumeState.resumeCtx != null) return false
    if (retryState.retryInfo !== retry && retryState.retryInfo != null) return false
    if (retryState.redoName != redoName && retryState.redoName != null) return false
    if (retryState.redoSource != redoSource && retryState.redoSource != null) return false
    if (retryState.redoPlan !== redoPlan && retryState.redoPlan != null) return false
    resumeState.resumeCtx = ctx
    retryState.retryInfo = retry
    retryState.redoName = redoName
    retryState.redoSource = redoSource
    retryState.redoPlan = redoPlan
    return true
}

/**
 * v0.36.318 (bedah [DownloadFlow] batch 7): mulai unduhan (zip dan folder) dan coba ulang dipindah verbatim dari
 * [DownloadFlow]; pintu publik di sana tetap sebagai penerus. Satu-satunya ubahan isi: `this@DownloadFlow.ctx` di
 * [startFolder] jadi `this@StartFlow.ctx`. `launch` dan penyusunan sesi sengaja tetap di [DownloadFlow] (batch 8).
 */
internal class StartFlow(
    private val ctx: Context,
    private val probe: TargetProbe,
    private val dialogs: DialogSlot,
    private val prepare: PrepareSlot,
    private val retryState: RetryState,
    private val resumeState: ResumeState,
    private val checkState: CheckState,
    private val uiScope: CoroutineScope,
    private val onNotice: (text: CharSequence, long: Boolean) -> Unit,
    private val ignoreWhileChecking: () -> Boolean,
    private val gate: BeginGate,
    private val resume: ResumeFlow,
) {
    private fun say(res: Int, long: Boolean = false) = onNotice(ctx.getText(res), long)

    private fun say(text: String, long: Boolean = false) = onNotice(text, long)

    /**
     * Pemilih zip selesai: cek ruang kosong di lokasi itu, lalu mulai (atau tanya dulu kalau ruangnya kurang).
     * Kalau ada [MainViewModel.retryInfo] ini coba ulang: zip lama + file gagal digabung ke zip baru ini.
     */
    fun startZip(uri: Uri, mine: CapturedStart? = null) {
        // v0.36.655 r2: alur persiapan membawa tangkapannya sendiri; slot hanya dibersihkan kalau masih miliknya,
        // jadi Download B selagi A disiapkan tidak mengganti identitas A dan tidak ikut terhapus oleh A
        val retry = if (mine != null) mine.retry else retryState.retryInfo
        if (retryState.retryInfo === retry) retryState.retryInfo = null
        // v0.35.50: bahan Lanjutkan dari ResumeJob (link dan judul catatan); dipakai sekali
        val ctx = if (mine != null) mine.ctx else resumeState.resumeCtx
        if (resumeState.resumeCtx === ctx) resumeState.resumeCtx = null
        // v0.35.29: Unduh penuh ulang (zip lama hilang): rencana penuh dari catatan diunduh ke zip baru, bukan digabung.
        // Cek link catatan sudah selesai di alur Lanjutkan, jadi judul share dan link sudah yang asli (ctx; alur lama: Beranda).
        val redo = retry != null && retry.full &&
            (if (mine != null) mine.redoSource else retryState.redoSource) == retry.source
        // v0.36.344: kartu gagal Unduh penuh ulang dibawa sampai masuk antrean lalu dibuang di sana;
        // rencana gabungan yang baru dibuat alur Lanjutkan bukan kartu itu, jadi identitasnya tidak cukup
        val redoPlan = if (redo) (if (mine != null) mine.redoPlan else retryState.redoPlan) else null
        // v0.36.655 (M4): identitas unduhan dibekukan saat keputusan diambil (onDownload/Lanjutkan/coba ulang),
        // bukan dibaca ulang dari Cek Beranda sesudah pemilih/dialog. Tanpa ctx beku, rencana coba ulang adalah
        // identitasnya sendiri; unduhan segar tanpa ctx (jalur lama) membekukan Cek saat ini satu kesatuan.
        var frozen = ctx ?: retry?.let {
            ResumeCtx(it.link, ShareInfo(it.title, it.failed.map { f -> f.file }), it.title, it.incognito, lanjutan = true)
        }
        if (mine == null) {
            retryState.redoName = null
            retryState.redoSource = null
            retryState.redoPlan = null
        } else {
            if (retryState.redoName == mine.redoName) retryState.redoName = null
            if (retryState.redoSource == mine.redoSource) retryState.redoSource = null
            if (retryState.redoPlan === mine.redoPlan) retryState.redoPlan = null
        }
        val merge = if (redo) null else retry
        val info = if (retry != null) {
            ShareInfo(title = if (redo) (frozen?.title ?: retry.title) else "", files = retry.failed.map { it.file })
        } else {
            // v0.36.629: proses mati selagi pemilih terbuka = bahan Cek hilang; zip kosong buatan pemilih
            // dibuang dan user diberi tahu, bukan diam meninggalkan zip 0 B yatim
            (frozen?.info ?: checkState.selectedInfo() ?: run {
                uiScope.launch(Dispatchers.IO) { if (SafPerms.discardIfEmpty(this@StartFlow.ctx, uri)) SafFinal.removed(this@StartFlow.ctx, uri) }
                say(R.string.picker_state_lost, long = true)
                return
            }).also { selected ->
                // jalur lama tanpa ctx beku: bekukan Cek saat ini satu kesatuan sebelum async/dialog
                if (frozen == null) frozen = ResumeCtx(checkState.currentLink, selected, selected.title, checkState.incognito)
            }
        }
        // ukuran yang selesai diukur selagi pemilih terbuka tetap dipakai, hanya dari Cek link+mode yang sama
        val sized = if (retry == null && frozen != null &&
            Sessions.sameLink(frozen!!.link, checkState.currentLink) && frozen!!.incognito == checkState.incognito
        ) {
            DownloadHub.refreshSizes(info, checkState.selectedInfo())
        } else {
            info
        }
        val checkIncognito = frozen?.incognito ?: checkState.incognito
        uiScope.launch {
            val pid = prepare.begin(info.title, R.string.prepare_stage_space, coroutineContext[Job])
            try {
                // + sedikit ruang untuk struktur zip; zip gabungan memuat isi zip lama + file gagal (bagian terpotong ikut
                // dihitung penuh, jadi sedikit berlebih). [full]: zip lama sudah tercakup di rencana, tidak ditambahkan lagi
                // v0.35.21: + sisa unduhan aktif dan yang menunggu di volume yang sama, supaya dua item yang masing-masing
                // "cukup" tapi bersama tidak cukup tidak lolos tanpa peringatan
                val reserve = withContext(Dispatchers.IO) { probe.reservedBytes(uri, toFolder = false) }
                val needed = sized.files.sumOf { it.size } + 64L * 1024 + reserve +
                    (if (merge != null && !merge.full) withContext(Dispatchers.IO) { probe.sizeOf(merge.source) } else 0L)
                val free = withContext(Dispatchers.IO) { probe.freeBytesAt(uri) }
                if (free == null || free >= needed) {
                    gate.begin(uri, sized, merge, ctx = frozen, retryDone = redoPlan, incognito = checkIncognito)
                } else {
                    dialogs.offer(PendingDialog.Space(uri, sized, merge, needed, free, ctx = frozen, retryDone = redoPlan, incognito = checkIncognito)) // v0.36.166: hasil async, tidak menimpa dialog lain
                }
            } catch (e: CancellationException) {
                // v0.35.55: Batal di kartu persiapan (atau layar ditutup): zip kosong buatan pemilih dibuang
                if (retryState.autoMerge?.first == uri) retryState.autoMerge = null
                probe.discardEmptyZip(uri)
                throw e
            } finally {
                prepare.end(pid)
            }
        }
    }

    /**
     * Mulai unduhan mode folder ke folder [saved] kalau masih bisa dipakai (izin SAF persisten ada, foldernya ada
     * dan bisa ditulis); kalau tidak, [pick] membuka pemilih folder. Folder tersimpan yang rusak dilupakan supaya
     * pemilih tidak dilewati terus.
     */
    fun startFolderAt(saved: Uri?, pick: () -> Unit) {
        if (ignoreWhileChecking()) return
        if (saved == null) {
            pick()
            return
        }
        // v0.36.655 r2: tangkap sebelum coroutine; Download lain selagi folder diperiksa tidak mengganti identitas ini
        val mine = CapturedStart(resumeState.resumeCtx, retryState.retryInfo, retryState.redoName, retryState.redoSource, retryState.redoPlan)
        val label = mine.ctx?.title ?: checkState.selectedInfo()?.title.orEmpty()
        uiScope.launch {
            val pid = prepare.begin(label, R.string.prepare_stage_target, coroutineContext[Job])
            try {
                val name = withContext(Dispatchers.IO) { probe.usableFolderName(saved) }
                if (name == null) {
                    if (Prefs.lastFolder(ctx) == saved.toString()) Prefs.setLastFolder(ctx, null)
                    // v0.36.661: slot sudah diambil unduhan lain selagi folder diperiksa: batalkan alur ini,
                    // jangan timpa identitasnya dan jangan buka pemilih yang membaca identitas orang lain
                    if (!mine.tulisBalikSlot(resumeState, retryState)) {
                        say(R.string.prepare_superseded, long = true)
                        return@launch
                    }
                    say(R.string.folder_saved_gone, long = true)
                    pick()
                } else {
                    say(ctx.getString(R.string.folder_saved_use, name))
                    startFolder(saved, mine)
                }
            } finally {
                prepare.end(pid)
            }
        }
    }

    /** Coba ulang mode folder: unduh lagi file yang gagal ke folder yang sama (folder sudah dikenal, tanpa pemilih). */
    fun startFolderRetry(plan: RetryPlan) {
        // v0.36.91: folder yang dipindah atau dihapus (atau izinnya hilang) dicek dulu; dulu langsung masuk antrean lalu kartu merah
        uiScope.launch {
            val usable = withContext(Dispatchers.IO) { probe.usableFolderName(plan.source) } != null
            if (!usable) {
                say(R.string.folder_retry_gone, long = true)
                return@launch
            }
            // v0.36.344: link + judul dari unduhan asal (rencana, cadangan catatan sesi), bukan link Cek
            // terakhir di Beranda; tanpa keduanya link kosong, bukan link orang lain yang kebetulan dicek
            // v0.36.634: penyamaran tidak membaca catatan sesi persisten (bisa milik profil biasa di folder sama)
            val session = if (plan.incognito) null else Sessions.find(ctx, plan.source.toString(), null)
            val link = DownloadHub.originLink(plan.link, session?.link)
            val title = plan.title.ifBlank { session?.title.orEmpty() }
            val info = ShareInfo(title = title, files = plan.failed.map { it.file })
            // retry=plan supaya tanda penyamaran ikut lewat dialog MP4/bentrok/Wi-Fi sampai SubmitFlow
            gate.begin(plan.source, info, retry = plan, toFolder = true, items = plan.failed, ctx = ResumeCtx(link, info, title, plan.incognito, lanjutan = true), incognito = plan.incognito)
        }
    }

    /** Nama usulan zip unduh penuh ulang (zip lama hilang, v0.35.29): nama zip lama dari catatan, tanpa tambahan. */
    fun redoZipName(name: String): String = name.trim().ifEmpty { "terabox.zip" }

    /**
     * Tombol Unduh penuh ulang di kartu gagal "Zip sumber sudah tidak ada" (v0.35.29). Memakai jalur Lanjutkan dari catatan:
     * link dari catatan dicek dulu (supaya link, judul, dan struktur folder yang dipakai yang asli, bukan isi kolom Beranda
     * sekarang), file di catatan dicentang, lalu diunduh penuh ke zip baru ([startZip] membedakannya lewat [MainViewModel.redoName]).
     */
    fun redoFull(plan: RetryPlan) {
        // v0.36.634: penyamaran tidak punya catatan sesi dan tidak boleh memakai catatan profil biasa
        val s = if (plan.incognito) null else Sessions.find(ctx, plan.source.toString(), null)
        if (s == null) {
            say(R.string.redo_no_session, long = true)
            return
        }
        retryState.redoName = s.zipName
        retryState.redoSource = plan.source
        retryState.redoPlan = plan // v0.36.344: kartunya dibuang saat penggantinya masuk antrean
        resume.startAutoResume(plan.source, s)
    }

    /** Nama usulan zip gabungan: nama zip lama + " (lengkap)". Nama bisa diubah user di pemilih lokasi. */
    fun retryZipName(source: Uri): String {
        // v0.35.34: buang sufiks " (lengkap)" dan " (n)" berulang sampai bersih, supaya nama tidak menumpuk
        val tail = Regex(" \\(lengkap\\)$| \\(\\d+\\)$")
        var base = (probe.displayNameOf(source) ?: "terabox.zip").removeSuffix(".zip")
        while (true) {
            val next = base.replace(tail, "")
            if (next == base) break
            base = next
        }
        if (base.isBlank()) base = "terabox"
        return "$base (lengkap).zip"
    }

    /**
     * Pemilih folder selesai (mode tanpa zip): cek ruang kosong di folder itu, lalu mulai. File yang sudah ada dengan
     * ukuran sama dilewati, jadi kalau jumlah penuhnya melebihi ruang, yang sudah utuh di folder dikurangkan dulu
     * sebelum menanyakan.
     */
    fun startFolder(tree: Uri, mine: CapturedStart? = null) {
        // v0.35.50: bahan Lanjutkan dari ResumeJob (file, link, dan judul catatan); dipakai sekali
        // v0.36.655 r2: tangkapan kosong tetap kosong; slot unduhan lain tidak dipakai dan tidak dibersihkan
        val ctx = if (mine != null) mine.ctx else resumeState.resumeCtx
        if (resumeState.resumeCtx === ctx) resumeState.resumeCtx = null
        // v0.36.629: proses mati selagi pemilih folder terbuka = bahan hilang; beri tahu, jangan diam
        val selected = if (ctx == null) checkState.selectedInfo() else null
        val info = ctx?.info ?: selected ?: run {
            say(R.string.picker_state_lost, long = true)
            return
        }
        // v0.36.655: tanpa ctx beku, link+info+penyamaran Cek saat ini dibekukan satu kesatuan sebelum async
        val frozen = ctx ?: ResumeCtx(checkState.currentLink, info, info.title, checkState.incognito)
        val checkIncognito = frozen.incognito
        val sized = if (Sessions.sameLink(frozen.link, checkState.currentLink) && frozen.incognito == checkState.incognito) {
            DownloadHub.refreshSizes(info, checkState.selectedInfo())
        } else {
            info
        }
        uiScope.launch {
            val pid = prepare.begin(sized.title, R.string.prepare_stage_space, coroutineContext[Job])
            try {
                val reserve = withContext(Dispatchers.IO) { probe.reservedBytes(tree, toFolder = true) } // v0.35.21
                val total = sized.files.sumOf { it.size } + 64L * 1024 + reserve
                prepare.stage(pid, R.string.prepare_stage_folder)
                // v0.35.24: isi folder ternyata memakai struktur yang berlawanan dengan setelan sekarang: beri tahu (mode zip punya toast serupa)
                val other = if (checkIncognito) 0 else withContext(Dispatchers.IO) { probe.otherStructureCount(tree, sized) } // v0.36.660
                if (other > 0) say(this@StartFlow.ctx.getString(R.string.folder_structure_differs, other), long = true)
                val free = withContext(Dispatchers.IO) { probe.freeBytesAtFolder(tree) }
                if (free == null || free >= total) {
                    gate.begin(tree, sized, toFolder = true, ctx = frozen, incognito = checkIncognito)
                    return@launch
                }
                val needed = withContext(Dispatchers.IO) { probe.remainingBytes(tree, sized, frozen.link, checkIncognito) }?.plus(reserve) ?: total
                if (free >= needed) {
                    gate.begin(tree, sized, toFolder = true, ctx = frozen, incognito = checkIncognito)
                } else {
                    dialogs.offer(PendingDialog.Space(tree, sized, null, needed, free, toFolder = true, ctx = frozen, incognito = checkIncognito)) // v0.36.166
                }
            } finally {
                prepare.end(pid)
            }
        }
    }
}
