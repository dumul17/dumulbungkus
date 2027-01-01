package app.dumulbungkus.download

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import app.dumulbungkus.R
import app.dumulbungkus.core.ShareInfo
import app.dumulbungkus.core.SubfolderLane
import app.dumulbungkus.storage.Prefs
import app.dumulbungkus.storage.SafPerms
import app.dumulbungkus.storage.Sessions
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * v0.36.313 (bedah [DownloadFlow] batch 3): mode zip tanpa pemilih lokasi (zip di folder zip tersimpan) dipindah verbatim
 * dari [DownloadFlow]. Pintu publik `DownloadFlow.startZipAuto`/`startZipRetryAuto`/`onZipFolderPicked` tetap sebagai
 * penerus, jadi `ComposeHostActivity` tidak berubah. Tiga hal yang masih milik [DownloadFlow] masuk lewat lambda:
 * [ignoreWhileChecking], [startZip] (identitas tangkapan alur ini dioper ke sana), dan [retryZipName].
 * Kartu persiapan di kedua jalur sengaja `job = null` (zip kosong dibuat di tengah tahap, tidak aman dibatalkan).
 */
internal class AutoZipFlow(
    private val ctx: Context,
    private val probe: TargetProbe,
    private val prepare: PrepareSlot,
    private val retryState: RetryState,
    private val resumeState: ResumeState,
    private val checkState: CheckState,
    private val uiScope: CoroutineScope,
    private val onNotice: (text: CharSequence, long: Boolean) -> Unit,
    private val ignoreWhileChecking: () -> Boolean,
    private val startZip: (Uri, CapturedStart) -> Unit,
    private val retryZipName: (Uri) -> String,
) {
    private fun say(res: Int, long: Boolean = false) = onNotice(ctx.getText(res), long)

    private fun say(text: String, long: Boolean = false) = onNotice(text, long)

    // ---------- zip di folder zip tersimpan (v0.31.0) ----------

    private sealed interface AutoZip {
        /** [uri]: zip yang akan ditulis. [old] + [finalName]: gabungan dengan zip lama bernama sama yang akan diganti. */
        class Ready(
            val uri: Uri,
            val old: Uri? = null,
            val finalName: String? = null,
            /** Zip lama bernama sama ada tapi struktur foldernya beda dengan setelan sekarang: tidak digabung (v0.35.20). */
            val structureDiffers: Boolean = false,
        ) : AutoZip

        /** Zip bernama sama sudah utuh dan berisi semua file yang diminta: tidak ada yang perlu diunduh. */
        class Complete(val count: Int) : AutoZip

        object Failed : AutoZip

        /** Zip lama yang cocok sedang ditulis atau akan diganti oleh unduhan lain di antrean (v0.35.30): tahan dulu. */
        object Busy : AutoZip
    }

    /**
     * Mode zip tanpa pemilih lokasi: zip dibuat di folder zip tersimpan ([Prefs.zipFolder]). Belum ada folder atau
     * folder tidak bisa dipakai lagi: [pick] membuka pemilih folder. Zip bernama sama di folder itu: kalau catatan
     * unduhan menunjukkan link yang sama, zip gabungan ditulis dengan nama sementara lalu menggantikan zip lama
     * ([onFinished]); kalau link beda atau tidak dikenal, zip baru memakai nama "x (1).zip" dan zip lama tidak disentuh.
     */
    fun startZipAuto(pick: () -> Unit) {
        if (ignoreWhileChecking()) return
        // v0.36.655 (M4): identitas beku dari onDownload menang atas Cek Beranda sekarang; pemilih folder zip
        // dan coroutine persiapan tidak boleh mengganti link/info/penyamaran unduhan yang sudah diputuskan
        val frozen = resumeState.resumeCtx
        // v0.36.629: sesudah pemilih folder zip, proses yang sempat mati kehilangan bahan Cek; beri tahu
        val info = frozen?.info ?: checkState.selectedInfo() ?: run {
            say(R.string.picker_state_lost, long = true)
            return
        }
        val name = retryState.pendingName
        val link = frozen?.link ?: checkState.currentLink
        val privateGrab = frozen?.incognito ?: checkState.incognito // v0.36.653 r2: tangkap sebelum coroutine
        // v0.36.661: identitas dibekukan ke slot sebelum pemilih folder zip pertama juga; callback pemilih
        // masuk lagi ke sini dan tidak boleh membaca Cek yang sudah berganti selagi pemilih terbuka
        if (frozen == null) resumeState.resumeCtx = ResumeCtx(link, info, info.title, privateGrab)
        val tree = Prefs.zipFolder(ctx)?.let { Uri.parse(it) }
        if (tree == null) {
            pick()
            return
        }
        // v0.36.655 r2: tangkap sesudah slot diisi, sebelum coroutine; kartu persiapan tidak memblokir layar,
        // jadi Download B bisa menimpa slot selagi A disiapkan dan A tetap harus memakai identitas A
        val mine = CapturedStart(resumeState.resumeCtx, retryState.retryInfo, retryState.redoName, retryState.redoSource, retryState.redoPlan)
        val sized = if (Sessions.sameLink(link, checkState.currentLink) && privateGrab == checkState.incognito) {
            DownloadHub.refreshSizes(info, checkState.selectedInfo())
        } else {
            info
        }
        uiScope.launch {
            // v0.35.57: kartu persiapan tanpa Batal (job null): zip kosong dibuat di tengah tahap ini, jadi tidak aman dibatalkan
            val pid = prepare.begin(sized.title, R.string.prepare_stage_target, null)
            try {
                val dir = withContext(Dispatchers.IO) { probe.usableZipDir(tree) }
                if (dir == null) {
                    if (Prefs.zipFolder(ctx) == tree.toString()) Prefs.setZipFolder(ctx, null)
                    // v0.36.661: tulis-balik wajib cek kepemilikan slot (lihat CapturedStart.tulisBalikSlot)
                    if (!mine.tulisBalikSlot(resumeState, retryState)) {
                        say(R.string.prepare_superseded, long = true)
                        return@launch
                    }
                    say(R.string.folder_saved_gone, long = true)
                    pick()
                    return@launch
                }
                val keep = Prefs.keepFolders(ctx)
                prepare.stage(pid, R.string.prepare_stage_zip)
                when (val t = withContext(Dispatchers.IO) { prepareAutoZip(dir, name, link, sized, keep, privateGrab) }) {
                    is AutoZip.Complete -> {
                        if (resumeState.resumeCtx === mine.ctx) resumeState.resumeCtx = null
                        if (retryState.retryInfo === mine.retry) retryState.retryInfo = null
                        say(ctx.getString(R.string.zip_exists_complete, t.count), long = true)
                    }
                    AutoZip.Failed -> {
                        if (resumeState.resumeCtx === mine.ctx) resumeState.resumeCtx = null
                        if (retryState.retryInfo === mine.retry) retryState.retryInfo = null
                        say(R.string.zip_create_fail, long = true)
                    }
                    AutoZip.Busy -> {
                        if (resumeState.resumeCtx === mine.ctx) resumeState.resumeCtx = null
                        if (retryState.retryInfo === mine.retry) retryState.retryInfo = null
                        say(R.string.zip_target_busy, long = true)
                    }
                    is AutoZip.Ready -> {
                        say(ctx.getString(R.string.zip_folder_use, dir.name.orEmpty()))
                        if (t.structureDiffers) say(R.string.zip_structure_differs, long = true)
                        val mergePlan = if (t.old != null && t.finalName != null) {
                            retryState.autoMerge = t.uri to t.finalName
                            RetryPlan(
                                t.old, ZipDownloader().plan(sized, keep, reserveReport = true), full = true,
                                link = link, title = sized.title, incognito = privateGrab,
                            )
                        } else {
                            mine.retry
                        }
                        // rencana gabungan dioper langsung, bukan lewat slot yang bisa milik unduhan lain;
                        // kartunya diambil alih startZip (id baru), jadi finally di bawah tidak menutupnya
                        startZip(
                            t.uri,
                            if (mergePlan === mine.retry) mine else CapturedStart(mine.ctx, mergePlan, null, null, null),
                        )
                    }
                }
            } finally {
                prepare.end(pid)
            }
        }
    }

    /**
     * Coba ulang atau Lanjutkan zip tanpa pemilih lokasi (v0.35.19): zip gabungan dibuat di folder zip tersimpan,
     * bernama usulan [MainViewModel.pendingName] ("x (lengkap).zip", diberi nomor kalau sudah ada). Pemilih sistem
     * membawa app ke latar belakang dan di HP yang memorinya sempit prosesnya bisa mati selagi pemilih terbuka.
     * [fallback] (pemilih biasa) dipakai kalau belum ada folder zip, foldernya rusak, atau "Tanya lokasi zip tiap
     * kali" aktif. [MainViewModel.retryInfo] dibiarkan; [startZip] yang memakainya.
     */
    fun startZipRetryAuto(fallback: () -> Unit) {
        val tree = Prefs.zipFolder(ctx)?.let { Uri.parse(it) }
        if (tree == null || Prefs.askZipLocation(ctx)) {
            fallback()
            return
        }
        val name = retryState.pendingName
        // v0.36.655 r2: ctx + rencana coba ulang ditangkap sebelum coroutine, termasuk kalau salah satunya kosong
        val mine = CapturedStart(resumeState.resumeCtx, retryState.retryInfo, retryState.redoName, retryState.redoSource, retryState.redoPlan)
        uiScope.launch {
            // v0.35.57: kartu persiapan tanpa Batal (zip kosong dibuat di tengah tahap ini)
            val label = mine.ctx?.title ?: mine.retry?.title.orEmpty()
            val pid = prepare.begin(label, R.string.prepare_stage_target, null)
            try {
                val dir = withContext(Dispatchers.IO) { probe.usableZipDir(tree) }
                if (dir == null) {
                    if (Prefs.zipFolder(ctx) == tree.toString()) Prefs.setZipFolder(ctx, null)
                    // v0.36.661: tulis-balik wajib cek kepemilikan slot (lihat CapturedStart.tulisBalikSlot)
                    if (!mine.tulisBalikSlot(resumeState, retryState)) {
                        say(R.string.prepare_superseded, long = true)
                        return@launch
                    }
                    say(R.string.folder_saved_gone, long = true)
                    fallback()
                    return@launch
                }
                prepare.stage(pid, R.string.prepare_stage_zip)
                val fresh = withContext(Dispatchers.IO) {
                    try {
                        val files = mine.ctx?.info?.files ?: mine.retry?.failed?.map { it.file }.orEmpty()
                        ZipTargets.ensureLaneDir(ctx, dir, SubfolderLane.dari(files.map { it.source }))?.let { tujuan ->
                            tujuan.createFile("application/zip", probe.freeZipName(tujuan, name))?.uri
                        }?.takeIf { SafFinal.terbuktiKosongUri(ctx, it) }
                    } catch (_: Exception) {
                        null
                    }
                }
                if (fresh == null) {
                    if (retryState.retryInfo === mine.retry) retryState.retryInfo = null
                    if (resumeState.resumeCtx === mine.ctx) resumeState.resumeCtx = null
                    say(R.string.zip_create_fail, long = true)
                    return@launch
                }
                say(ctx.getString(R.string.zip_folder_use, dir.name.orEmpty()))
                startZip(fresh, mine)
            } finally {
                prepare.end(pid)
            }
        }
    }

    /** Pemilih folder zip selesai: ingat folder itu (izin persisten), lalu lanjutkan unduhan yang menunggu. */
    fun onZipFolderPicked(tree: Uri) {
        // v0.36.629: SafPerms (kuota izin persisten); gagal = folder dianggap tidak bisa dipakai di bawah, lalu dilupakan
        val keep = DownloadHub.keepUris(listOfNotNull(retryState.retryInfo?.source?.toString()))
        SafPerms.take(ctx, tree, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION, keep)
        Prefs.setZipFolder(ctx, tree.toString())
        startZipAuto { }
    }

    /**
     * Siapkan zip tujuan di [dir] untuk nama [name]. Blokir: thread IO.
     *
     * v0.35.20: zip lama dipakai ulang (digabung, atau dinyatakan sudah lengkap) hanya kalau catatannya menunjukkan link
     * yang sama DAN struktur folder yang sama dengan setelan sekarang [keep]. Kandidatnya zip bernama [name] atau
     * "x (n).zip" (hasil zip terpisah sebelumnya) supaya Download berulang tidak menumpuk zip baru. Struktur beda =
     * nama entry beda, penggabungan akan menyalin yang lama dan mengunduh semuanya lagi (isi dobel), jadi dipisah.
     * "Sudah lengkap" dinilai dari nama entry (tanpa laporan gagal), bukan jumlah entry.
     */
    private fun prepareAutoZip(dir: DocumentFile, name: String, link: String, info: ShareInfo, keep: Boolean, incognito: Boolean = false): AutoZip = try {
        // v0.35.25: pilihan zip lama ada di satu tempat ([ZipTargets]), dipakai juga oleh chip di Beranda ([ShareScan])
        // v0.36.660: Grab penyamaran tidak memakai zip lama catatan biasa: tidak dinyatakan
        // sudah lengkap, tidak digabung, zip+catatan sesi biasa tidak diganti/dihapus.
        // Kandidat nama tetap dicek supaya zip penyamaran lahir dengan nama bebas berikutnya.
        val lane = SubfolderLane.dari(info.files.map { it.source })
        val m = ZipTargets.matchLane(dir, lane, name, if (incognito) emptyList() else Sessions.load(ctx).filter { !it.folder }, link, keep) { probe.looksLikeZip(it.uri) }
        val usable = m.usable
        val home = m.home
        // v0.35.30: zip itu sedang ditulis atau akan diganti oleh unduhan lain: dipakai ulang sekarang berarti sumber
        // gabungan hilang saat giliran ini tiba. Aturan yang sama dengan chip Beranda (ShareScan)
        if (usable != null && usable.uri.toString() in DownloadHub.busyZips()) {
            AutoZip.Busy
        } else if (usable != null && home != null) {
            val plan = ZipDownloader().plan(info, keep, reserveReport = true)
            if (probe.isCompleteZip(usable.uri, plan)) {
                AutoZip.Complete(plan.size)
            } else {
                // v0.36.790: gabungan ditulis di folder zip lamanya, jadi zip lama di root tidak digeser
                home.createFile("application/zip", probe.freeZipName(home, retryZipName(usable.uri)))?.takeIf { SafFinal.terbuktiKosongUri(ctx, it.uri) }
                    ?.let { AutoZip.Ready(it.uri, old = usable.uri, finalName = usable.name) } ?: AutoZip.Failed
            }
        } else {
            val tujuan = ZipTargets.ensureLaneDir(ctx, dir, lane)
            // v0.36.799 (M5): null = daftar gagal dibaca; jangan dianggap folder kosong
            val isi = tujuan?.let { SafFinal.namaAnak(ctx, it.uri) }
            if (tujuan == null || isi == null) {
                AutoZip.Failed
            } else if (ZipTargets.urutKandidat(isi, name) { it }.isEmpty()) {
                tujuan.createFile("application/zip", name)?.takeIf { SafFinal.terbuktiKosongUri(ctx, it.uri) }
                    ?.let { AutoZip.Ready(it.uri, structureDiffers = m.structureDiffers) } ?: AutoZip.Failed
            } else {
                // nama sudah dipakai tapi link beda, tidak dikenal, atau struktur foldernya beda: zip lama tidak disentuh
                tujuan.createFile("application/zip", probe.uniqueZipName(tujuan, name))?.takeIf { SafFinal.terbuktiKosongUri(ctx, it.uri) }
                    ?.let { AutoZip.Ready(it.uri, structureDiffers = m.structureDiffers) } ?: AutoZip.Failed
            }
        }
    } catch (_: Exception) {
        AutoZip.Failed
    }
}
