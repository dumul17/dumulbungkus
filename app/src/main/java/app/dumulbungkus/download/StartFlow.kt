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
    fun startZip(uri: Uri) {
        val retry = retryState.retryInfo
        retryState.retryInfo = null
        // v0.35.50: bahan Lanjutkan dari ResumeJob (link dan judul catatan); dipakai sekali
        val ctx = resumeState.resumeCtx
        resumeState.resumeCtx = null
        // v0.35.29: Unduh penuh ulang (zip lama hilang): rencana penuh dari catatan diunduh ke zip baru, bukan digabung.
        // Cek link catatan sudah selesai di alur Lanjutkan, jadi judul share dan link sudah yang asli (ctx; alur lama: Beranda).
        val redo = retry != null && retry.full && retryState.redoSource == retry.source
        // v0.36.344: kartu gagal Unduh penuh ulang dibawa sampai masuk antrean lalu dibuang di sana;
        // rencana gabungan yang baru dibuat alur Lanjutkan bukan kartu itu, jadi identitasnya tidak cukup
        val redoPlan = if (redo) retryState.redoPlan else null
        val checkIncognito = retry == null && ctx == null && checkState.incognito
        retryState.redoName = null
        retryState.redoSource = null
        retryState.redoPlan = null
        val merge = if (redo) null else retry
        val info = if (retry != null) {
            ShareInfo(title = if (redo) (ctx?.title ?: checkState.check.value.info?.title.orEmpty()) else "", files = retry.failed.map { it.file })
        } else {
            // v0.36.629: proses mati selagi pemilih terbuka = bahan Cek hilang; zip kosong buatan pemilih
            // dibuang dan user diberi tahu, bukan diam meninggalkan zip 0 B yatim
            checkState.selectedInfo() ?: run {
                uiScope.launch(Dispatchers.IO) { SafPerms.discardIfEmpty(this@StartFlow.ctx, uri) }
                say(R.string.picker_state_lost, long = true)
                return
            }
        }
        uiScope.launch {
            val pid = prepare.begin(info.title, R.string.prepare_stage_space, coroutineContext[Job])
            try {
                // + sedikit ruang untuk struktur zip; zip gabungan memuat isi zip lama + file gagal (bagian terpotong ikut
                // dihitung penuh, jadi sedikit berlebih). [full]: zip lama sudah tercakup di rencana, tidak ditambahkan lagi
                // v0.35.21: + sisa unduhan aktif dan yang menunggu di volume yang sama, supaya dua item yang masing-masing
                // "cukup" tapi bersama tidak cukup tidak lolos tanpa peringatan
                val reserve = withContext(Dispatchers.IO) { probe.reservedBytes(uri, toFolder = false) }
                val needed = info.files.sumOf { it.size } + 64L * 1024 + reserve +
                    (if (merge != null && !merge.full) withContext(Dispatchers.IO) { probe.sizeOf(merge.source) } else 0L)
                val free = withContext(Dispatchers.IO) { probe.freeBytesAt(uri) }
                if (free == null || free >= needed) {
                    gate.begin(uri, info, merge, ctx = ctx, retryDone = redoPlan, incognito = checkIncognito)
                } else {
                    dialogs.offer(PendingDialog.Space(uri, info, merge, needed, free, ctx = ctx, retryDone = redoPlan, incognito = checkIncognito)) // v0.36.166: hasil async, tidak menimpa dialog lain
                }
            } catch (e: CancellationException) {
                // v0.35.55: Batal di kartu persiapan (atau layar ditutup): zip kosong buatan pemilih dibuang
                retryState.autoMerge = null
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
        uiScope.launch {
            val label = resumeState.resumeCtx?.title ?: checkState.check.value.info?.title.orEmpty()
            val pid = prepare.begin(label, R.string.prepare_stage_target, coroutineContext[Job])
            try {
                val name = withContext(Dispatchers.IO) { probe.usableFolderName(saved) }
                if (name == null) {
                    if (Prefs.lastFolder(ctx) == saved.toString()) Prefs.setLastFolder(ctx, null)
                    say(R.string.folder_saved_gone, long = true)
                    pick()
                } else {
                    say(ctx.getString(R.string.folder_saved_use, name))
                    startFolder(saved)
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
            gate.begin(plan.source, info, retry = plan, toFolder = true, items = plan.failed, ctx = ResumeCtx(link, info, title))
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
    fun startFolder(tree: Uri) {
        // v0.35.50: bahan Lanjutkan dari ResumeJob (file, link, dan judul catatan); dipakai sekali
        val ctx = resumeState.resumeCtx
        resumeState.resumeCtx = null
        // v0.36.629: proses mati selagi pemilih folder terbuka = bahan hilang; beri tahu, jangan diam
        val checkIncognito = ctx == null && checkState.incognito
        val info = ctx?.info ?: checkState.selectedInfo() ?: run {
            say(R.string.picker_state_lost, long = true)
            return
        }
        uiScope.launch {
            val pid = prepare.begin(info.title, R.string.prepare_stage_space, coroutineContext[Job])
            try {
                val reserve = withContext(Dispatchers.IO) { probe.reservedBytes(tree, toFolder = true) } // v0.35.21
                val total = info.files.sumOf { it.size } + 64L * 1024 + reserve
                prepare.stage(pid, R.string.prepare_stage_folder)
                // v0.35.24: isi folder ternyata memakai struktur yang berlawanan dengan setelan sekarang: beri tahu (mode zip punya toast serupa)
                val other = withContext(Dispatchers.IO) { probe.otherStructureCount(tree, info) }
                if (other > 0) say(this@StartFlow.ctx.getString(R.string.folder_structure_differs, other), long = true)
                val free = withContext(Dispatchers.IO) { probe.freeBytesAtFolder(tree) }
                if (free == null || free >= total) {
                    gate.begin(tree, info, toFolder = true, ctx = ctx, incognito = checkIncognito)
                    return@launch
                }
                val needed = withContext(Dispatchers.IO) { probe.remainingBytes(tree, info, ctx?.link ?: checkState.currentLink) }?.plus(reserve) ?: total
                if (free >= needed) {
                    gate.begin(tree, info, toFolder = true, ctx = ctx, incognito = checkIncognito)
                } else {
                    dialogs.offer(PendingDialog.Space(tree, info, null, needed, free, toFolder = true, ctx = ctx, incognito = checkIncognito)) // v0.36.166
                }
            } finally {
                prepare.end(pid)
            }
        }
    }
}
