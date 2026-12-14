package app.dumulbungkus.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import android.system.Os
import android.util.Log
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.core.content.ContextCompat
import androidx.documentfile.provider.DocumentFile
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewModelScope
import app.dumulbungkus.CheckUi
import app.dumulbungkus.DashMark
import app.dumulbungkus.DirectLanes
import app.dumulbungkus.DlSession
import app.dumulbungkus.DownloadHub
import app.dumulbungkus.DownloadService
import app.dumulbungkus.DownloadUi
import app.dumulbungkus.FailedFile
import app.dumulbungkus.FolderLedger
import app.dumulbungkus.FolderSink
import app.dumulbungkus.HlsMark
import app.dumulbungkus.MainViewModel
import app.dumulbungkus.NameClash
import app.dumulbungkus.NetworkCheck
import app.dumulbungkus.PendingDialog
import app.dumulbungkus.PendingDownload
import app.dumulbungkus.QueueItem
import app.dumulbungkus.Prefs
import app.dumulbungkus.R
import app.dumulbungkus.ResultItem
import app.dumulbungkus.ResumeCtx
import app.dumulbungkus.ResumeJob
import app.dumulbungkus.ResumeRequest
import app.dumulbungkus.ResumeUi
import app.dumulbungkus.RetryPlan
import app.dumulbungkus.Sessions
import app.dumulbungkus.ShareInfo
import app.dumulbungkus.Sources
import app.dumulbungkus.TabRequest
import app.dumulbungkus.ZipDownloader
import app.dumulbungkus.ZipTargets
import app.dumulbungkus.ZipDirectory
import app.dumulbungkus.ZipRead
import app.dumulbungkus.formatSize
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.FileInputStream

/**
 * Alur memulai unduhan untuk layar Compose: izin notifikasi, cek ruang kosong, dialog Wi-Fi, mencatat sesi, lalu
 * menyerahkan pesanan ke [DownloadService]. Dialog yang menunggu keputusan disimpan di [MainViewModel.pendingDialog]
 * (selamat dari recreate Activity); tampilannya ada di [PendingDialogHost].
 *
 * Coba ulang (zip dan folder) dan penawaran hapus zip lama ada di sini (langkah 6b), juga Lanjutkan dari zip lama
 * (langkah 6c). [askThenPick]: izin notifikasi lalu pemilih lokasi zip baru; [pickOldZip]: buka pemilih zip lama.
 * Keduanya butuh launcher Activity, jadi disediakan [ComposeHostActivity].
 */
class DownloadFlow(
    private val activity: ComponentActivity,
    private val vm: MainViewModel,
    private val askThenPick: () -> Unit,
    private val pickOldZip: () -> Unit,
) {

    private val resolver get() = activity.contentResolver

    /**
     * v0.35.37: ringkasan folder untuk dialog "Lanjutkan unduhan folder" sedang dihitung (2-3 detik di share besar).
     * Selama itu Lanjutkan dan Download lain diabaikan dengan toast, supaya tidak ada dua alur membuka dialog.
     */
    private fun ignoreWhileChecking(): Boolean {
        val u = vm.resumeUi ?: return false
        // v0.35.50: sama untuk seluruh tahap panel proses Lanjutkan (Cek link, ukuran, folder, gagal)
        val msg = if (u is ResumeUi.CheckingFolder) R.string.resume_checking_folder else R.string.resume_busy
        Toast.makeText(activity, msg, Toast.LENGTH_SHORT).show()
        return true
    }

    fun needsNotificationPermission(): Boolean =
        Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(activity, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED

    /**
     * Pemilih zip selesai: cek ruang kosong di lokasi itu, lalu mulai (atau tanya dulu kalau ruangnya kurang).
     * Kalau ada [MainViewModel.retryInfo] ini coba ulang: zip lama + file gagal digabung ke zip baru ini.
     */
    fun startZip(uri: Uri) {
        val retry = vm.retryInfo
        vm.retryInfo = null
        // v0.35.50: bahan Lanjutkan dari ResumeJob (link dan judul catatan); dipakai sekali
        val ctx = vm.resumeCtx
        vm.resumeCtx = null
        // v0.35.29: Unduh penuh ulang (zip lama hilang): rencana penuh dari catatan diunduh ke zip baru, bukan digabung.
        // Cek link catatan sudah selesai di alur Lanjutkan, jadi judul share dan link sudah yang asli (ctx; alur lama: Beranda).
        val redo = retry != null && retry.full && vm.redoSource == retry.source
        vm.redoName = null
        vm.redoSource = null
        val merge = if (redo) null else retry
        val info = if (retry != null) {
            ShareInfo(title = if (redo) (ctx?.title ?: vm.check.value.info?.title.orEmpty()) else "", files = retry.failed.map { it.file })
        } else {
            vm.selectedInfo() ?: return
        }
        activity.lifecycleScope.launch {
            val pid = vm.beginPrepare(info.title, R.string.prepare_stage_space, coroutineContext[Job])
            try {
                // + sedikit ruang untuk struktur zip; zip gabungan memuat isi zip lama + file gagal (bagian terpotong ikut
                // dihitung penuh, jadi sedikit berlebih). [full]: zip lama sudah tercakup di rencana, tidak ditambahkan lagi
                // v0.35.21: + sisa unduhan aktif dan yang menunggu di volume yang sama, supaya dua item yang masing-masing
                // "cukup" tapi bersama tidak cukup tidak lolos tanpa peringatan
                val reserve = withContext(Dispatchers.IO) { reservedBytes(uri, toFolder = false) }
                val needed = info.files.sumOf { it.size } + 64L * 1024 + reserve +
                    (if (merge != null && !merge.full) withContext(Dispatchers.IO) { sizeOf(merge.source) } else 0L)
                val free = withContext(Dispatchers.IO) { freeBytesAt(uri) }
                if (free == null || free >= needed) {
                    begin(uri, info, merge, ctx = ctx)
                } else {
                    vm.offerDialog(PendingDialog.Space(uri, info, merge, needed, free, ctx = ctx)) // v0.36.166: hasil async, tidak menimpa dialog lain
                }
            } catch (e: CancellationException) {
                // v0.35.55: Batal di kartu persiapan (atau layar ditutup): zip kosong buatan pemilih dibuang
                vm.autoMerge = null
                discardEmptyZip(uri)
                throw e
            } finally {
                vm.endPrepare(pid)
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
        activity.lifecycleScope.launch {
            val label = vm.resumeCtx?.title ?: vm.check.value.info?.title.orEmpty()
            val pid = vm.beginPrepare(label, R.string.prepare_stage_target, coroutineContext[Job])
            try {
                val name = withContext(Dispatchers.IO) { usableFolderName(saved) }
                if (name == null) {
                    if (Prefs.lastFolder(activity) == saved.toString()) Prefs.setLastFolder(activity, null)
                    Toast.makeText(activity, R.string.folder_saved_gone, Toast.LENGTH_LONG).show()
                    pick()
                } else {
                    Toast.makeText(activity, activity.getString(R.string.folder_saved_use, name), Toast.LENGTH_SHORT).show()
                    startFolder(saved)
                }
            } finally {
                vm.endPrepare(pid)
            }
        }
    }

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
        val info = vm.selectedInfo() ?: return
        val tree = Prefs.zipFolder(activity)?.let { Uri.parse(it) }
        if (tree == null) {
            pick()
            return
        }
        val name = vm.pendingName
        val link = vm.currentLink
        activity.lifecycleScope.launch {
            // v0.35.57: kartu persiapan tanpa Batal (job null): zip kosong dibuat di tengah tahap ini, jadi tidak aman dibatalkan
            val pid = vm.beginPrepare(info.title, R.string.prepare_stage_target, null)
            try {
                val dir = withContext(Dispatchers.IO) { usableZipDir(tree) }
                if (dir == null) {
                    if (Prefs.zipFolder(activity) == tree.toString()) Prefs.setZipFolder(activity, null)
                    Toast.makeText(activity, R.string.folder_saved_gone, Toast.LENGTH_LONG).show()
                    pick()
                    return@launch
                }
                val keep = Prefs.keepFolders(activity)
                vm.stagePrepare(pid, R.string.prepare_stage_zip)
                when (val t = withContext(Dispatchers.IO) { prepareAutoZip(dir, name, link, info, keep) }) {
                    is AutoZip.Complete ->
                        Toast.makeText(activity, activity.getString(R.string.zip_exists_complete, t.count), Toast.LENGTH_LONG).show()
                    AutoZip.Failed ->
                        Toast.makeText(activity, R.string.zip_create_fail, Toast.LENGTH_LONG).show()
                    AutoZip.Busy ->
                        Toast.makeText(activity, R.string.zip_target_busy, Toast.LENGTH_LONG).show()
                    is AutoZip.Ready -> {
                        Toast.makeText(activity, activity.getString(R.string.zip_folder_use, dir.name.orEmpty()), Toast.LENGTH_SHORT).show()
                        if (t.structureDiffers) Toast.makeText(activity, R.string.zip_structure_differs, Toast.LENGTH_LONG).show()
                        if (t.old != null && t.finalName != null) {
                            vm.retryInfo = RetryPlan(t.old, ZipDownloader().plan(info, keep, reserveReport = true), full = true)
                            vm.autoMerge = t.uri to t.finalName
                        }
                        startZip(t.uri) // kartunya diambil alih startZip (id baru), jadi finally di bawah tidak menutupnya
                    }
                }
            } finally {
                vm.endPrepare(pid)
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
        val tree = Prefs.zipFolder(activity)?.let { Uri.parse(it) }
        if (tree == null || Prefs.askZipLocation(activity)) {
            fallback()
            return
        }
        val name = vm.pendingName
        activity.lifecycleScope.launch {
            // v0.35.57: kartu persiapan tanpa Batal (zip kosong dibuat di tengah tahap ini)
            val label = vm.resumeCtx?.title ?: vm.check.value.info?.title.orEmpty()
            val pid = vm.beginPrepare(label, R.string.prepare_stage_target, null)
            try {
                val dir = withContext(Dispatchers.IO) { usableZipDir(tree) }
                if (dir == null) {
                    if (Prefs.zipFolder(activity) == tree.toString()) Prefs.setZipFolder(activity, null)
                    Toast.makeText(activity, R.string.folder_saved_gone, Toast.LENGTH_LONG).show()
                    fallback()
                    return@launch
                }
                vm.stagePrepare(pid, R.string.prepare_stage_zip)
                val fresh = withContext(Dispatchers.IO) {
                    try {
                        val use = if (dir.findFile(name) == null) name else uniqueZipName(dir, name)
                        dir.createFile("application/zip", use)?.uri
                    } catch (_: Exception) {
                        null
                    }
                }
                if (fresh == null) {
                    vm.retryInfo = null
                    vm.resumeCtx = null
                    Toast.makeText(activity, R.string.zip_create_fail, Toast.LENGTH_LONG).show()
                    return@launch
                }
                Toast.makeText(activity, activity.getString(R.string.zip_folder_use, dir.name.orEmpty()), Toast.LENGTH_SHORT).show()
                startZip(fresh)
            } finally {
                vm.endPrepare(pid)
            }
        }
    }

    /** Pemilih folder zip selesai: ingat folder itu (izin persisten), lalu lanjutkan unduhan yang menunggu. */
    fun onZipFolderPicked(tree: Uri) {
        try {
            resolver.takePersistableUriPermission(
                tree,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
            )
        } catch (_: Exception) {
            // gagal = folder dianggap tidak bisa dipakai di bawah, lalu dilupakan
        }
        Prefs.setZipFolder(activity, tree.toString())
        startZipAuto { }
    }

    /** Folder zip [tree] kalau masih bisa dipakai (izin baca-tulis persisten, ada, bisa ditulis), selain itu null. Blokir: thread IO. */
    private fun usableZipDir(tree: Uri): DocumentFile? = try {
        val granted = resolver.persistedUriPermissions.any { it.uri == tree && it.isReadPermission && it.isWritePermission }
        val dir = if (granted) DocumentFile.fromTreeUri(activity, tree) else null
        dir?.takeIf { it.exists() && it.canWrite() }
    } catch (_: Exception) {
        null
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
    private fun prepareAutoZip(dir: DocumentFile, name: String, link: String, info: ShareInfo, keep: Boolean): AutoZip = try {
        // v0.35.25: pilihan zip lama ada di satu tempat ([ZipTargets]), dipakai juga oleh chip di Beranda ([ShareScan])
        val m = ZipTargets.match(dir, name, Sessions.load(activity).filter { !it.folder }, link, keep) { looksLikeZip(it.uri) }
        val usable = m.usable
        // v0.35.30: zip itu sedang ditulis atau akan diganti oleh unduhan lain: dipakai ulang sekarang berarti sumber
        // gabungan hilang saat giliran ini tiba. Aturan yang sama dengan chip Beranda (ShareScan)
        if (usable != null && usable.uri.toString() in DownloadHub.busyZips()) {
            AutoZip.Busy
        } else if (usable != null) {
            val plan = ZipDownloader().plan(info, keep, reserveReport = true)
            if (isCompleteZip(usable.uri, plan)) {
                AutoZip.Complete(plan.size)
            } else {
                dir.createFile("application/zip", retryZipName(usable.uri))
                    ?.let { AutoZip.Ready(it.uri, old = usable.uri, finalName = usable.name) } ?: AutoZip.Failed
            }
        } else if (m.candidates.isEmpty()) {
            dir.createFile("application/zip", name)?.let { AutoZip.Ready(it.uri) } ?: AutoZip.Failed
        } else {
            // nama sudah dipakai tapi link beda, tidak dikenal, atau struktur foldernya beda: zip lama tidak disentuh
            dir.createFile("application/zip", uniqueZipName(dir, name))
                ?.let { AutoZip.Ready(it.uri, structureDiffers = m.structureDiffers) } ?: AutoZip.Failed
        }
    } catch (_: Exception) {
        AutoZip.Failed
    }

    /**
     * Zip [uri] sudah memuat semua file [plan] (nama dan, kalau diketahui, ukuran) dan tidak ada laporan `_gagal.txt`.
     * Hanya membaca ujung zip. Blokir: thread IO.
     */
    private fun isCompleteZip(uri: Uri, plan: List<FailedFile>): Boolean = try {
        resolver.openFileDescriptor(uri, "r")?.use { pfd ->
            val r = ZipDirectory.read(FileInputStream(pfd.fileDescriptor).channel)
            r is ZipRead.Listing && !r.entries.containsKey(ZipDirectory.REPORT_NAME) &&
                ZipDirectory.matched(r, plan.map { it.name to (if (it.file.sizeUnknown || it.file.size <= 0L) -1L else it.file.size) }) == plan.size
        } ?: false
    } catch (_: Exception) {
        false
    }

    /** "x.zip" jadi "x (1).zip", "x (2).zip", ... sampai belum dipakai di [dir]. */
    private fun uniqueZipName(dir: DocumentFile, name: String): String {
        val base = name.removeSuffix(".zip")
        var i = 1
        while (dir.findFile("$base ($i).zip") != null) i++
        return "$base ($i).zip"
    }

    /** Nama folder [tree] kalau masih bisa dipakai (izin baca-tulis persisten, ada, bisa ditulis), selain itu null. Blokir: thread IO. */
    private fun usableFolderName(tree: Uri): String? = try {
        val granted = resolver.persistedUriPermissions.any { it.uri == tree && it.isReadPermission && it.isWritePermission }
        val dir = if (granted) DocumentFile.fromTreeUri(activity, tree) else null
        if (dir != null && dir.exists() && dir.canWrite()) dir.name.orEmpty() else null
    } catch (_: Exception) {
        null
    }

    /** Coba ulang mode folder: unduh lagi file yang gagal ke folder yang sama (folder sudah dikenal, tanpa pemilih). */
    fun startFolderRetry(plan: RetryPlan) {
        // v0.36.91: folder yang dipindah atau dihapus (atau izinnya hilang) dicek dulu; dulu langsung masuk antrean lalu kartu merah
        activity.lifecycleScope.launch {
            val usable = withContext(Dispatchers.IO) { usableFolderName(plan.source) } != null
            if (!usable) {
                Toast.makeText(activity, R.string.folder_retry_gone, Toast.LENGTH_LONG).show()
                return@launch
            }
            val info = ShareInfo(title = "", files = plan.failed.map { it.file })
            begin(plan.source, info, toFolder = true, items = plan.failed)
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
        val s = Sessions.find(activity, plan.source.toString(), null)
        if (s == null) {
            Toast.makeText(activity, R.string.redo_no_session, Toast.LENGTH_LONG).show()
            return
        }
        vm.redoName = s.zipName
        vm.redoSource = plan.source
        startAutoResume(plan.source, s)
    }

    /** Nama usulan zip gabungan: nama zip lama + " (lengkap)". Nama bisa diubah user di pemilih lokasi. */
    fun retryZipName(source: Uri): String {
        // v0.35.34: buang sufiks " (lengkap)" dan " (n)" berulang sampai bersih, supaya nama tidak menumpuk
        val tail = Regex(" \\(lengkap\\)$| \\(\\d+\\)$")
        var base = (displayNameOf(source) ?: "terabox.zip").removeSuffix(".zip")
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
        val ctx = vm.resumeCtx
        vm.resumeCtx = null
        val info = ctx?.info ?: vm.selectedInfo() ?: return
        activity.lifecycleScope.launch {
            val pid = vm.beginPrepare(info.title, R.string.prepare_stage_space, coroutineContext[Job])
            try {
                val reserve = withContext(Dispatchers.IO) { reservedBytes(tree, toFolder = true) } // v0.35.21
                val total = info.files.sumOf { it.size } + 64L * 1024 + reserve
                vm.stagePrepare(pid, R.string.prepare_stage_folder)
                // v0.35.24: isi folder ternyata memakai struktur yang berlawanan dengan setelan sekarang: beri tahu (mode zip punya toast serupa)
                val other = withContext(Dispatchers.IO) { otherStructureCount(tree, info) }
                if (other > 0) Toast.makeText(activity, activity.getString(R.string.folder_structure_differs, other), Toast.LENGTH_LONG).show()
                val free = withContext(Dispatchers.IO) { freeBytesAtFolder(tree) }
                if (free == null || free >= total) {
                    begin(tree, info, toFolder = true, ctx = ctx)
                    return@launch
                }
                val needed = withContext(Dispatchers.IO) { remainingBytes(tree, info, ctx?.link ?: vm.currentLink) }?.plus(reserve) ?: total
                if (free >= needed) {
                    begin(tree, info, toFolder = true, ctx = ctx)
                } else {
                    vm.offerDialog(PendingDialog.Space(tree, info, null, needed, free, toFolder = true, ctx = ctx)) // v0.36.166
                }
            } finally {
                vm.endPrepare(pid)
            }
        }
    }

    /**
     * Byte yang masih akan ditulis unduhan aktif (sisanya) dan yang menunggu di antrean, pada volume yang sama dengan
     * tujuan baru [target] (v0.35.21). Volume dikenali dari id sistem berkas zip; tujuan folder atau yang tidak terbaca
     * dihitung ikut (lebih baik peringatan berlebih daripada ruang habis di tengah jalan). Blokir: thread IO.
     */
    private fun reservedBytes(target: Uri, toFolder: Boolean): Long {
        val mine = if (toFolder) null else volumeOf(target)
        fun sameVolume(p: PendingDownload): Boolean {
            if (mine == null || p.toFolder) return true
            val theirs = volumeOf(p.uri) ?: return true
            return theirs == mine
        }
        var sum = 0L
        DownloadHub.activeItems.value.values.forEach { q ->
            if (sameVolume(q.pending)) {
                val prog = (DownloadHub.slotFor(q.sourceId).state.value as? DownloadUi.Running)?.progress
                sum += if (prog != null) (prog.overallTotal - prog.overallBytes).coerceAtLeast(0L)
                else q.pending.info.files.sumOf { it.size }
            }
        }
        for (q in DownloadHub.queue.value) {
            val p = q.pending
            if (!sameVolume(p)) continue
            sum += p.info.files.sumOf { it.size }
            val m = p.merge
            if (m != null && !m.full) sum += sizeOf(m.source)
        }
        return sum
    }

    /** Id sistem berkas tempat [uri] berada, atau null kalau tidak terbaca. Blokir: thread IO. */
    private fun volumeOf(uri: Uri): Long? = try {
        resolver.openFileDescriptor(uri, "r")?.use { Os.fstatvfs(it.fileDescriptor).f_fsid }
    } catch (_: Exception) {
        null
    }

    /**
     * Berapa file terpilih yang sudah utuh di folder [tree] dengan nama menurut struktur yang berlawanan dengan
     * setelan sekarang, padahal nama menurut setelan sekarang belum ada (v0.35.24). File itu akan diunduh lagi dengan
     * nama baru. Blokir: thread IO.
     */
    private fun otherStructureCount(tree: Uri, info: ShareInfo): Int = try {
        val keep = Prefs.keepFolders(activity)
        val sink = FolderSink(activity, tree)
        val here = ZipDownloader().plan(info, keep, reserveReport = false)
        val there = ZipDownloader().plan(info, !keep, reserveReport = false)
        var n = 0
        for (i in here.indices) {
            val a = here[i]
            val b = there[i]
            if (a.name != b.name && !sink.has(a.name, a.file.size) && sink.has(b.name, b.file.size)) n++
        }
        n
    } catch (_: Exception) {
        0
    }

    /** Ruang yang masih dibutuhkan di folder [tree]: file yang sudah utuh di sana tidak dihitung. Null kalau tidak terbaca. */
    private fun remainingBytes(tree: Uri, info: ShareInfo, link: String): Long? = try {
        // v0.36.126: yang dihitung sudah ada mengikuti setelan nama bentrok (Lewati / Ganti nama menganggap lebih banyak file selesai)
        val sink = FolderSink(activity, tree, FolderSink.keyFor(link), clash = Prefs.nameClash(activity).resolved())
        ZipDownloader().plan(info, Prefs.keepFolders(activity), reserveReport = false)
            .filter { !sink.alreadyThere(it.name, it.file) }
            .sumOf { it.file.size } + 64L * 1024
    } catch (_: Exception) {
        null
    }

    /** Opsi "hanya Wi-Fi" aktif tapi koneksi aktif bukan Wi-Fi (data seluler): tanya dulu. Selain itu langsung jalan. */
    private fun begin(
        uri: Uri,
        info: ShareInfo,
        retry: RetryPlan? = null,
        toFolder: Boolean = false,
        items: List<FailedFile>? = null,
        ctx: ResumeCtx? = null,
        convertMp4: Boolean = true,
        mp4Asked: Boolean = false,
        clash: NameClash? = null,
        clashAsked: Boolean = false,
    ) {
        // v0.36.24: HLS .ts ke folder akan diubah ke MP4 dan .ts dihapus: beri tahu sekali sebelum jalan
        if (toFolder && !mp4Asked && Prefs.autoMp4(activity) && !Prefs.mp4Informed(activity) &&
            (items?.map { it.file } ?: info.files).any { HlsMark.isMarked(it.dlink) && it.name.endsWith(".ts", ignoreCase = true) }
        ) {
            vm.pendingDialog = PendingDialog.Mp4(uri, info, retry, toFolder, items, ctx)
            return
        }
        // v0.36.126: setelan nama bentrok = Tanya: periksa folder dulu, tanya hanya kalau ada file yang bentrok. Urutan dialog:
        // ruang, MP4, nama bentrok, Wi-Fi; jawabannya ikut sampai unduhan masuk antrean
        if (toFolder && !clashAsked && Prefs.nameClash(activity) == NameClash.ASK) {
            askClash(uri, info, retry, items, ctx, convertMp4)
            return
        }
        val wifiOnly = Prefs.wifiOnly(activity)
        if (!wifiOnly || !NetworkCheck.notOnWifi(activity)) {
            launch(uri, info, wifiOnly, retry, toFolder, items, ctx, convertMp4, clash)
            return
        }
        vm.pendingDialog = PendingDialog.Wifi(uri, info, retry, toFolder, items, ctx, convertMp4, clash)
    }

    /**
     * v0.36.126: baca isi folder tujuan (kartu persiapan tampil), lalu tanya kalau ada file yang bentrok. Tidak ada yang bentrok =
     * lanjut tanpa dialog, dengan perilaku Otomatis (tidak ada yang perlu diputuskan).
     */
    private fun askClash(uri: Uri, info: ShareInfo, retry: RetryPlan?, items: List<FailedFile>?, ctx: ResumeCtx?, convertMp4: Boolean) {
        activity.lifecycleScope.launch {
            val pid = vm.beginPrepare(info.title, R.string.prepare_stage_folder, coroutineContext[Job])
            val clashing = try {
                withContext(Dispatchers.IO) { clashingNames(uri, info, items) }
            } catch (e: CancellationException) {
                vm.autoMerge = null
                throw e
            } finally {
                vm.endPrepare(pid)
            }
            if (clashing.isEmpty()) {
                begin(uri, info, retry, true, items, ctx, convertMp4, mp4Asked = true, clash = NameClash.AUTO, clashAsked = true)
            } else {
                vm.offerDialog(PendingDialog.Clash(uri, info, retry, items, ctx, convertMp4, clashing.size, clashing.take(3))) // v0.36.156: tidak menimpa dialog lain
            }
        }
    }

    /** Nama file rencana unduhan yang sudah ada di folder [tree] dengan ukuran jelas beda. Isi folder tak terbaca = kosong. Blokir: thread IO. */
    private fun clashingNames(tree: Uri, info: ShareInfo, items: List<FailedFile>?): List<String> = try {
        val plan = items ?: ZipDownloader().plan(info, Prefs.keepFolders(activity), reserveReport = false)
        val reader = DirReader(activity, tree)
        val sink = FolderSink(activity, tree)
        plan.filter { !HlsMark.isMarked(it.file.dlink) && !DashMark.isMarked(it.file.dlink) } // ukuran HLS/DASH hanya perkiraan
            .filter { reader.clashes(it.name, it.file.size) ?: sink.clashes(it.name, it.file.size) }
            .map { it.name }
    } catch (_: Exception) {
        emptyList()
    }

    /** Jawaban dialog nama bentrok: [choice] berlaku untuk unduhan ini saja (setelan Opsi tidak berubah). */
    fun clashChoose(d: PendingDialog.Clash, choice: NameClash) {
        vm.pendingDialog = null
        begin(d.uri, d.info, d.retry, true, d.items, d.ctx, d.convertMp4, mp4Asked = true, clash = choice, clashAsked = true)
    }

    /** Batal dari dialog nama bentrok (mode folder: folder pilihan user tidak pernah dihapus). */
    fun clashCancel(d: PendingDialog.Clash) {
        vm.pendingDialog = null
        vm.autoMerge = null
    }

    // ---------- keputusan dari dialog ----------

    fun spaceContinue(d: PendingDialog.Space) {
        vm.pendingDialog = null
        begin(d.uri, d.info, d.retry, d.toFolder, ctx = d.ctx)
    }

    fun spaceCancel(d: PendingDialog.Space) {
        vm.pendingDialog = null
        vm.autoMerge = null
        // folder pilihan user jangan pernah dihapus; hanya zip kosong buatan pemilih lokasi yang dibuang
        if (!d.toFolder) discardEmptyZip(d.uri)
    }

    /** [wifiOnly] true = tunggu Wi-Fi; false = pakai data seluler untuk unduhan ini saja. */
    fun wifiChoose(d: PendingDialog.Wifi, wifiOnly: Boolean) {
        vm.pendingDialog = null
        launch(d.uri, d.info, wifiOnly, d.retry, d.toFolder, d.items, d.ctx, d.convertMp4, d.clash)
    }

    /** [convert] true = Lanjut dan diingat (tidak ditanya lagi); false = unduhan ini saja tanpa ubah ke MP4. */
    fun mp4Choose(d: PendingDialog.Mp4, convert: Boolean) {
        vm.pendingDialog = null
        if (convert) Prefs.setMp4Informed(activity, true)
        begin(d.uri, d.info, d.retry, d.toFolder, d.items, d.ctx, convertMp4 = convert, mp4Asked = true)
    }

    /** Batal dari dialog MP4 (hanya mode folder, folder pilihan user tidak pernah dihapus). */
    fun mp4Cancel(d: PendingDialog.Mp4) {
        vm.pendingDialog = null
        vm.autoMerge = null
    }

    fun wifiCancel(d: PendingDialog.Wifi) {
        vm.pendingDialog = null
        vm.autoMerge = null
        // folder pilihan user jangan pernah dihapus; hanya zip kosong buatan pemilih lokasi yang dibuang
        if (!d.toFolder) discardEmptyZip(d.uri)
    }

    // ---------- zip lama setelah coba ulang ----------

    /**
     * Dipanggil layar untuk tiap hasil unduhan ([ResultItem]). Kalau zip gabungan baru jadi, zip lama tinggal makan
     * ruang: dihapus otomatis kalau user memilih begitu dan zip baru ukurannya masuk akal (tidak lebih kecil dari zip
     * lama), selain itu ditanya dulu. Sekali per hasil: [ResultItem.oldZip] dikosongkan dulu supaya tidak ada dialog dobel.
     */
    fun onFinished(r: ResultItem) {
        val old = r.oldZip ?: return
        r.oldZip = null
        val fresh = r.newZip
        r.newZip = null
        val finalName = r.finalZipName
        r.finalZipName = null
        val allOk = (r.state as? DownloadUi.Finished)?.failed == 0
        vm.viewModelScope.launch {
            val oldSize = withContext(Dispatchers.IO) { sizeOf(old) }
            val freshSize = withContext(Dispatchers.IO) { fresh?.let { sizeOf(it) } ?: 0L }
            val safe = fresh != null && freshSize > 0 && freshSize + 64L * 1024 >= oldSize
            if (finalName != null && fresh != null && safe && allOk) {
                // zip lama di folder zip tersimpan: diganti zip lengkap yang namanya dikembalikan ke nama asli
                replaceOldZip(old, fresh, finalName)
                return@launch
            }
            if (Prefs.autoDeleteOldZip(activity) && safe) {
                deleteOldZip(old)
            } else {
                // nama dan ukuran supaya jelas apa yang dihapus
                val name = withContext(Dispatchers.IO) { displayNameOf(old) } ?: activity.getString(R.string.old_zip_unnamed)
                val label = if (oldSize > 0) "$name (${formatSize(oldSize)})" else name
                vm.offerDialog(PendingDialog.OldZip(old, label)) // v0.36.156: dialog lain yang terbuka selama pengecekan ukuran tidak ditimpa
            }
        }
    }

    /**
     * Zip gabungan [fresh] sudah lengkap dan masuk akal: hapus zip lama [old], lalu namai zip gabungan [finalName].
     * Kalau zip lama tidak bisa dihapus, keduanya dibiarkan (tidak ada yang hilang); kalau nama tidak bisa dikembalikan,
     * zip gabungan tetap ada dengan nama sementaranya.
     */
    private suspend fun replaceOldZip(old: Uri, fresh: Uri, finalName: String) {
        val deleted = withContext(Dispatchers.IO) {
            try {
                DocumentsContract.deleteDocument(resolver, old)
            } catch (_: Exception) {
                false
            }
        }
        if (!deleted) {
            Toast.makeText(activity, R.string.old_zip_fail, Toast.LENGTH_LONG).show()
            return
        }
        Sessions.remove(activity, old.toString())
        val renamed = withContext(Dispatchers.IO) {
            try {
                DocumentsContract.renameDocument(resolver, fresh, finalName)
            } catch (_: Exception) {
                null
            }
        }
        if (renamed != null) {
            // catatan zip gabungan pindah ke Uri dan nama barunya supaya Lanjutkan tetap mengenalinya
            val rec = Sessions.load(activity).firstOrNull { !it.folder && it.zipUri == fresh.toString() }
            if (rec != null) {
                Sessions.remove(activity, fresh.toString())
                Sessions.add(activity, rec.copy(zipUri = renamed.toString(), zipName = finalName))
            }
        }
        vm.sessionsRev++
        Toast.makeText(activity, if (renamed != null) R.string.zip_replaced else R.string.zip_rename_fail, Toast.LENGTH_LONG).show()
    }

    fun oldZipDelete(d: PendingDialog.OldZip) {
        vm.pendingDialog = null
        deleteOldZip(d.old)
    }

    /** Hapus sekarang dan nyalakan opsi hapus zip lama otomatis (sama dengan checkbox di Opsi). */
    fun oldZipAlways(d: PendingDialog.OldZip) {
        vm.pendingDialog = null
        Prefs.setAutoDeleteOldZip(activity, true)
        deleteOldZip(d.old)
    }

    fun oldZipKeep() {
        vm.pendingDialog = null
    }

    private fun deleteOldZip(old: Uri) {
        val ok = try {
            DocumentsContract.deleteDocument(resolver, old)
        } catch (_: Exception) {
            false
        }
        if (ok) {
            Sessions.remove(activity, old.toString())
            vm.sessionsRev++
        }
        Toast.makeText(activity, if (ok) R.string.old_zip_deleted else R.string.old_zip_fail, Toast.LENGTH_LONG).show()
    }

    // ---------- lanjutkan dari zip lama (6c) ----------

    /** Tombol Lanjutkan dari zip lama: jelaskan dulu; pemilih zip dibuka dari dialognya. */
    fun showResumeIntro() {
        if (DownloadHub.isRunning) return
        vm.pendingDialog = PendingDialog.ResumeIntro
    }

    fun resumeIntroPick() {
        vm.pendingDialog = null
        pickOldZip()
    }

    /** Dialog yang hanya punya tombol batal atau OK: kosongkan saja. */
    fun dismissDialog() {
        vm.pendingDialog = null
    }

    /** Zip lama sudah dipilih: simpan izinnya, pastikan benar zip, lalu tentukan daftar file yang dilanjutkan. */
    fun onOldZipPicked(old: Uri) {
        try {
            resolver.takePersistableUriPermission(
                old,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
            )
        } catch (_: Exception) {
            try {
                resolver.takePersistableUriPermission(old, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            } catch (_: Exception) {
                // izin sementara sudah cukup untuk membaca
            }
        }
        activity.lifecycleScope.launch {
            // jangan sampai file bukan-zip dianggap zip lama lalu ditawarkan untuk dihapus
            val isZip = withContext(Dispatchers.IO) { looksLikeZip(old) }
            if (!isZip) {
                Toast.makeText(activity, R.string.resume_zip_not_zip, Toast.LENGTH_LONG).show()
                return@launch
            }
            val name = withContext(Dispatchers.IO) { displayNameOf(old) }
            decideResume(old, name)
        }
    }

    /** Zip bisa dibuka dan diawali tanda zip (PK). Blokir: panggil dari thread IO. */
    private fun looksLikeZip(uri: Uri): Boolean = try {
        resolver.openInputStream(uri)?.use {
            val head = ByteArray(4)
            it.read(head) == 4 && head[0] == 0x50.toByte() && head[1] == 0x4B.toByte()
        } ?: false
    } catch (_: Exception) {
        false
    }

    /**
     * Lanjutkan dari satu catatan di tab Lainnya: zip (atau folder) sudah diketahui dari catatan, jadi pemilih
     * dilewati. Zip yang sudah dihapus atau izinnya hilang memberi tahu user (catatannya tetap, user yang memutuskan).
     * Catatan mode folder: Cek link, centang file dari catatan, lalu unduh ke folder yang sama; file yang sudah utuh di
     * sana dilewati dan sisa .part diteruskan ([FolderSink]).
     */
    fun resumeFromSession(s: DlSession) {
        if (ignoreWhileChecking()) return
        val old = Uri.parse(s.zipUri)
        // v0.35.15: Lanjutkan boleh saat ada unduhan lain (masuk antrean), kecuali yang ini sendiri sedang jalan atau antre
        if (inQueue(old, s.link, s.folder)) {
            Toast.makeText(activity, R.string.queue_duplicate, Toast.LENGTH_SHORT).show()
            return
        }
        // v0.35.35: catatan lain untuk link dan file yang sama sudah jalan atau antre (alamat zipnya beda): satu unduhan saja
        if (!s.folder) {
            zipDuplicateOf(s.link, s.paths.toHashSet(), s.keepFolders)?.let {
                toastZipDuplicate(it)
                return
            }
        }
        if (s.folder) {
            // mode folder tidak punya zip untuk dicek; foldernya diperiksa setelah Cek link (startFolderAt)
            startAutoResume(old, s)
            return
        }
        activity.lifecycleScope.launch {
            val ok = withContext(Dispatchers.IO) { looksLikeZip(old) }
            if (!ok) {
                vm.pendingDialog = PendingDialog.ResumeGone(s)
                return@launch
            }
            decideResume(old, s.zipName)
        }
    }

    /**
     * Daftar file yang dilanjutkan: dari catatan unduhan zip ini, dari centangan sekarang, atau gabungan keduanya.
     * Kalau dua-duanya ada, user yang memilih.
     */
    private fun decideResume(old: Uri, name: String?) {
        val session = Sessions.find(activity, old.toString(), name)
        val hasSelection = vm.selectedInfo() != null
        if (session == null) {
            if (hasSelection) continueResume(old) else vm.pendingDialog = PendingDialog.UnknownZip
            return
        }
        if (!hasSelection) {
            vm.pendingDialog = PendingDialog.ResumeKnown(old, session)
            return
        }
        val both = if (Sessions.sameLink(session.link, vm.currentLink)) vm.unionCount(session.paths) else null
        vm.pendingDialog = PendingDialog.ResumeChoice(old, session, vm.tree.value.selectedCount, both)
    }

    fun resumeKnownGo(d: PendingDialog.ResumeKnown) {
        vm.pendingDialog = null
        startAutoResume(d.old, d.session)
    }

    /** [which]: 0 = daftar lama, 1 = centangan sekarang, 2 = gabungan. */
    fun resumeChoose(d: PendingDialog.ResumeChoice, which: Int) {
        vm.pendingDialog = null
        when (which) {
            0 -> startAutoResume(d.old, d.session)
            1 -> continueResume(d.old)
            else -> {
                vm.selectOnly(d.session.paths, add = true)
                continueResume(d.old, d.session.keepFolders)
            }
        }
    }

    /**
     * Pakai daftar dari catatan. v0.35.50 (ResumeJob): Cek link catatan dikerjakan [MainViewModel.startResumeJob] lepas
     * dari Cek dan centangan Beranda (tidak pindah tab, pilihan user di Beranda tidak ditimpa); panel proses tampil di
     * tab mana pun ([ResumePanelHost]) dan kelanjutannya digerakkan layar induk lewat [onResumeChecked].
     */
    private fun startAutoResume(old: Uri, session: DlSession) {
        if (vm.resumeUi != null) return
        val c = vm.check.value
        // hasil Cek Beranda untuk link yang sama sudah ada: dipakai langsung, tanpa Cek ulang
        val known = c.info?.takeIf { !c.loading && Sessions.sameLink(session.link, vm.currentLink) }
        vm.startResumeJob(ResumeRequest(old, session), known)
    }

    /** Batal di panel proses: hentikan Cek-nya. */
    fun resumeCancel() {
        vm.cancelResumeJob()
    }

    /** Panel gagal, Coba lagi: Cek link catatan diulang. */
    fun resumeRetry(u: ResumeUi.Failed) {
        vm.startResumeJob(u.req, null)
    }

    /**
     * Panel gagal, Buka di Beranda: jalan lama (Cek di Beranda, jadi spinner, galat, dan halaman web verifikasi kelihatan
     * di sana); begitu hasil Cek ada, Lanjutkan diteruskan lewat panel proses yang sama ([onCheckChanged]).
     */
    fun resumeViaHome(u: ResumeUi.Failed) {
        vm.resumeUi = null
        if (vm.check.value.loading) {
            Toast.makeText(activity, R.string.resume_wait_check, Toast.LENGTH_SHORT).show()
            return
        }
        vm.pendingResume = u.req
        vm.tabRequest = TabRequest(HostTab.Beranda.ordinal) // Cek (spinner, galat, verifikasi web) kelihatan di Beranda
        vm.clipOffer = null
        vm.linkText = u.req.session.link
        DownloadHub.clearIdle() // hapus pesan unduhan lama (slot yang berjalan tidak disentuh)
        vm.check(u.req.session.link)
    }

    /**
     * Dipanggil layar tiap hasil Cek Beranda berubah: Cek lewat Beranda yang menunggu ([resumeViaHome]) diteruskan ke
     * panel proses, dan Pilih ulang yang menunggu Cek link-nya mencentang file catatan lalu memasang spanduknya.
     */
    fun onCheckChanged(c: CheckUi) {
        val req = vm.pendingResume
        if (req != null) {
            when {
                c.info != null && !c.loading -> {
                    vm.pendingResume = null
                    if (Sessions.sameLink(req.session.link, vm.currentLink)) vm.startResumeJob(req, c.info)
                }
                c.error != null && !c.needsWeb && !c.loading -> vm.pendingResume = null // Cek gagal: pesannya sudah tampil
            }
        }
        val re = vm.pendingReselect ?: return
        when {
            c.info != null && !c.loading -> {
                vm.pendingReselect = null
                if (Sessions.sameLink(re.session.link, vm.currentLink)) {
                    vm.selectOnly(re.session.paths)
                    vm.reselect = re
                }
            }
            c.error != null && !c.needsWeb && !c.loading -> vm.pendingReselect = null
        }
    }

    /**
     * Hasil Cek link catatan sudah ada (panel [ResumeUi.Checked], dipanggil layar induk): pilih file catatan yang masih
     * ada di link, lalu zip lanjut ke [continueResume] dan folder ke ringkasan ([ResumeUi.CheckingFolder]). Centangan
     * Beranda tidak disentuh.
     */
    fun onResumeChecked(u: ResumeUi.Checked) {
        val session = u.req.session
        val sel = ResumeJob.select(u.info, session)
        val ctx = sel.ctx
        if (ctx == null) {
            vm.resumeUi = null
            Toast.makeText(activity, R.string.resume_none_match, Toast.LENGTH_LONG).show()
            return
        }
        if (sel.hit < sel.wanted) {
            Toast.makeText(activity, activity.getString(R.string.resume_some_missing, sel.wanted - sel.hit), Toast.LENGTH_LONG).show()
        }
        if (session.folder) {
            // setelan struktur folder mengikuti catatan (v0.35.24); berubah = chip Beranda dihitung ulang (v0.35.37)
            val keepBefore = Prefs.keepFolders(activity)
            applyKeepFromSession(session.keepFolders)
            if (Prefs.keepFolders(activity) != keepBefore) vm.rescan()
            vm.resumeUi = ResumeUi.CheckingFolder(u.req, ctx)
        } else {
            vm.resumeUi = null
            continueResume(u.req.old, session.keepFolders, ctx)
        }
    }

    /**
     * Lanjutkan mode folder: ringkasan dulu (berapa file sudah utuh di folder, berapa yang akan diunduh, atau folder tidak
     * bisa dipakai) supaya user tahu sebelum apa pun diunduh. Dijalankan efek layar induk selama panel
     * [ResumeUi.CheckingFolder] tampil; hanya membaca, jadi aman diulang kalau layar dibuat ulang di tengah jalan.
     */
    suspend fun runFolderSummary(u: ResumeUi.CheckingFolder) {
        val keep = Prefs.keepFolders(activity)
        val t0 = System.nanoTime()
        val sum = withContext(Dispatchers.IO) { folderSummary(u.req.old, u.ctx.info, keep, u.ctx.link) }
        Log.i("FolderSummary", "files=${sum.total} done=${sum.done} ms=${(System.nanoTime() - t0) / 1_000_000}")
        vm.offerDialog(PendingDialog.ResumeFolder(u.req.old, u.req.session, sum.name, sum.total, sum.done, sum.remaining, u.ctx)) // v0.36.166
        vm.resumeUi = null
    }

    /** Lanjutkan memakai setelan struktur dari catatan; kalau beda dari Opsi, Opsi diubah dan user diberi tahu (v0.35.24). */
    private fun applyKeepFromSession(keep: Boolean) {
        if (keep == Prefs.keepFolders(activity)) return
        Prefs.setKeepFolders(activity, keep)
        val label = activity.getString(if (keep) R.string.keep_on_label else R.string.keep_off_label)
        Toast.makeText(activity, activity.getString(R.string.resume_keep_changed, label), Toast.LENGTH_LONG).show()
    }

    private class FolderSummary(val name: String?, val total: Int, val done: Int, val remaining: Long)

    /** Isi folder [tree] dibanding rencana unduhan [info]: berapa file sudah utuh (nama dan ukuran sama). Blokir: thread IO. */
    private fun folderSummary(tree: Uri, info: ShareInfo, keep: Boolean, link: String): FolderSummary {
        val name = usableFolderName(tree) ?: return FolderSummary(null, 0, 0, 0L)
        return try {
            val clash = Prefs.nameClash(activity).resolved() // v0.36.126: ringkasan mengikuti setelan nama bentrok
            val sink = FolderSink(activity, tree, FolderSink.keyFor(link), clash = clash)
            val plan = ZipDownloader().plan(info, keep, reserveReport = false) // v0.36.163: tujuan folder, tanpa cadangan nama laporan
            // v0.35.41: satu query per folder; isi folder yang tidak terbaca jatuh ke FolderSink.has seperti sebelumnya
            val reader = DirReader(activity, tree)
            var fallback = 0
            val left = plan.filter {
                // v0.36.161: ukuran perkiraan (HLS/DASH) tidak dibandingkan (0 = tidak ada kecocokan ukuran); catatan basi memveto tebakan ukuran
                val r = reader.there(it.name, if (FolderLedger.estimated(it.file)) 0L else it.file.size, clash)
                val have = r ?: run {
                    fallback++
                    sink.alreadyThere(it.name, it.file)
                }
                !((have && !sink.ledgerStale(it.name, it.file)) || sink.ledgerDone(it.name, it.file)) // v0.36.159: catatan permanen ([FolderLedger]) juga bukti sudah ada
            }
            Log.i("FolderSummary", "reader queries=${reader.queries} fallback=$fallback")
            FolderSummary(name, plan.size, plan.size - left.size, left.sumOf { it.file.size })
        } catch (_: Exception) {
            FolderSummary(null, 0, 0, 0L)
        }
    }

    /**
     * v0.35.41: pembaca isi folder untuk ringkasan Lanjutkan: satu query per folder, bukan satu query per file seperti
     * [FolderSink.has] lewat DocumentFile (47 file = 9143 ms di HP user). Arti "ada" sama dengan [FolderSink.has]: nama
     * persis sama, bukan folder, ukuran persis sama, ukuran rencana > 0. Hanya dipakai ringkasan; jalur unduh tetap memakai
     * [FolderSink.has]. [has] mengembalikan null kalau isi folder tidak terbaca (pemanggil jatuh ke [FolderSink.has]).
     */
    private class DirReader(ctx: android.content.Context, private val tree: Uri) {
        private class Kid(val docId: String, val isDir: Boolean, val size: Long)

        private val resolver = ctx.contentResolver

        // sama dengan DocumentFile.fromTreeUri: Uri dokumen di dalam tree memakai id dokumennya, selain itu id tree
        private val rootId: String =
            if (DocumentsContract.isDocumentUri(ctx, tree)) DocumentsContract.getDocumentId(tree) else DocumentsContract.getTreeDocumentId(tree)
        private val cache = HashMap<String, Map<String, Kid>?>()

        /** Jumlah query isi folder yang dikirim (untuk log). */
        var queries = 0
            private set

        fun has(name: String, size: Long): Boolean? {
            if (size <= 0L) return false
            val parts = name.split('/').filter { it.isNotEmpty() }
            if (parts.isEmpty()) return false
            var dirId = rootId
            for (seg in parts.dropLast(1)) {
                val kids = children(dirId) ?: return null
                val d = kids[seg]
                if (d == null || !d.isDir) return false
                dirId = d.docId
            }
            val f = (children(dirId) ?: return null)[parts.last()] ?: return false
            return !f.isDir && f.size == size
        }

        /** Anak-anak folder induk file [name] (kosong kalau folder induknya tidak ada; null = tidak terbaca) dan nama terakhirnya. */
        private fun siblings(name: String): Pair<Map<String, Kid>, String>? {
            val parts = name.split('/').filter { it.isNotEmpty() }
            if (parts.isEmpty()) return emptyMap<String, Kid>() to ""
            var dirId = rootId
            for (seg in parts.dropLast(1)) {
                val kids = children(dirId) ?: return null
                val d = kids[seg]
                if (d == null || !d.isDir) return emptyMap<String, Kid>() to parts.last()
                dirId = d.docId
            }
            val kids = children(dirId) ?: return null
            return kids to parts.last()
        }

        /** v0.36.126: ada file bernama [name] dengan ukuran jelas beda dari [size] ([NameClash.isConflict])? Null kalau isi folder tak terbaca. */
        fun clashes(name: String, size: Long): Boolean? {
            val (kids, last) = siblings(name) ?: return null
            val f = kids[last] ?: return false
            return NameClash.isConflict(!f.isDir, f.size, size)
        }

        /**
         * v0.36.126: arti [FolderSink.alreadyThere] untuk ringkasan: sudah utuh ([has]), atau menurut [clash]: Lewati = namanya sudah
         * dipakai file berisi. v0.36.159: Ganti nama tidak lagi menebak dari ukuran `nama (N).ext`; buktinya [FolderLedger], dicek pemanggil lewat
         * [FolderSink.ledgerDone]. Null kalau isi folder tak terbaca.
         */
        fun there(name: String, size: Long, clash: NameClash): Boolean? {
            if (has(name, size) ?: return null) return true
            return when (clash) {
                NameClash.SKIP -> {
                    val (kids, last) = siblings(name) ?: return null
                    kids[last]?.let { !it.isDir && it.size != 0L } ?: false
                }
                else -> false
            }
        }

        private fun children(docId: String): Map<String, Kid>? {
            if (cache.containsKey(docId)) return cache[docId]
            queries++
            val out = HashMap<String, Kid>()
            val ok = try {
                val uri = DocumentsContract.buildChildDocumentsUriUsingTree(tree, docId)
                resolver.query(uri, COLS, null, null, null)?.use { c ->
                    while (c.moveToNext()) {
                        val id = c.getString(0) ?: continue
                        val n = c.getString(1) ?: continue
                        val dir = c.getString(2) == DocumentsContract.Document.MIME_TYPE_DIR
                        val sz = if (c.isNull(3)) -1L else c.getLong(3)
                        if (!out.containsKey(n)) out[n] = Kid(id, dir, sz)
                    }
                    true
                } ?: false
            } catch (_: Exception) {
                false
            }
            val result: Map<String, Kid>? = if (ok) out else null
            cache[docId] = result
            return result
        }

        private companion object {
            val COLS = arrayOf(
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE,
                DocumentsContract.Document.COLUMN_SIZE,
            )
        }
    }

    /** Dialog ringkasan: unduh ke folder dari catatan. */
    fun resumeFolderGo(d: PendingDialog.ResumeFolder) {
        vm.pendingDialog = null
        vm.retryInfo = null
        vm.resumeFolder = d.old
        vm.resumeCtx = d.ctx // v0.35.50: link dan file catatan dipakai startFolder sesudah pemilih
        vm.resumeBack = d // v0.35.54: Back dari pemilih folder (kalau terbuka) balik ke dialog ini
        askThenPick()
    }

    /**
     * Dialog ringkasan: pilih ulang file. Satu-satunya jalan Lanjutkan yang pindah ke Beranda (v0.35.50): file catatan
     * dicentang di sana, user menambah atau mengurangi, lalu Download (lewat alur biasa) dilanjutkan ke folder catatan
     * ([MainViewModel.reselect]). Beranda belum memuat link catatan: Cek dulu, sisanya di [onCheckChanged].
     */
    fun resumeFolderReselect(d: PendingDialog.ResumeFolder) {
        vm.pendingDialog = null
        val req = ResumeRequest(d.old, d.session)
        val c = vm.check.value
        vm.reselectFolder = d.folderName ?: d.session.zipName.ifEmpty { "-" }
        if (c.info != null && !c.loading && Sessions.sameLink(d.session.link, vm.currentLink)) {
            vm.selectOnly(d.session.paths)
            vm.reselect = req
            vm.tabRequest = TabRequest(HostTab.Beranda.ordinal)
            return
        }
        if (c.loading) {
            Toast.makeText(activity, R.string.resume_wait_check, Toast.LENGTH_SHORT).show()
            return
        }
        vm.pendingReselect = req
        vm.tabRequest = TabRequest(HostTab.Beranda.ordinal)
        vm.clipOffer = null
        vm.linkText = d.session.link
        DownloadHub.clearIdle()
        vm.check(d.session.link)
    }

    /** Dialog ringkasan: pilih folder lain (mis. folder dipindah); file utuh di sana tetap dilewati. */
    fun resumeFolderPickOther(d: PendingDialog.ResumeFolder) {
        vm.pendingDialog = null
        vm.retryInfo = null
        vm.forcePickFolder = true
        vm.resumeCtx = d.ctx // v0.35.50
        vm.resumeBack = d // v0.35.54
        askThenPick()
    }

    /** Batal di kartu "Menyiapkan unduhan": hentikan persiapan; yang belum masuk antrean tidak meninggalkan apa pun (v0.35.55). */
    fun prepareCancel() {
        val p = vm.preparing ?: return
        vm.endPrepare(p.id)
        p.job?.cancel()
    }

    /** Dialog zip hilang: pilih zip-nya lagi (mis. sudah dipindah atau diganti nama; dikenali lewat nama zip). */
    fun resumeGonePick() {
        vm.pendingDialog = null
        pickOldZip()
    }

    /** Dialog zip hilang: buang catatannya. */
    fun resumeGoneRemove(d: PendingDialog.ResumeGone) {
        vm.pendingDialog = null
        Sessions.removeSession(activity, d.session)
        vm.sessionsRev++
        Toast.makeText(activity, R.string.data_session_removed, Toast.LENGTH_SHORT).show()
    }

    /**
     * Rencana unduhan dari centangan sekarang. [forceKeep]: setelan struktur folder zip lama kalau diketahui dari
     * catatan (setelannya disimpan); kalau null, ditebak dari nama entry di zip lama dan user ditanya kalau beda.
     */
    private fun continueResume(old: Uri, forceKeep: Boolean? = null, ctx: ResumeCtx? = null) {
        // v0.35.50: ctx (ResumeJob) membawa file catatan sendiri; tanpa ctx = centangan Beranda seperti dulu
        val info = ctx?.info ?: vm.selectedInfo() ?: return
        if (forceKeep != null) applyKeepFromSession(forceKeep)
        activity.lifecycleScope.launch {
            val dl = ZipDownloader()
            val keep = Prefs.keepFolders(activity)
            val plan = dl.plan(info, keep, reserveReport = true)
            if (plan.isEmpty()) return@launch
            if (forceKeep != null) {
                resumeWithPlan(old, plan, ctx)
                return@launch
            }
            // nama entry di zip lama lebih cocok dengan setelan struktur folder yang berlawanan? Kasih tahu, user yang memilih
            val names = withContext(Dispatchers.IO) {
                try {
                    resolver.openInputStream(old)?.use { dl.peekEntryNames(it, 10) } ?: emptyList<String>()
                } catch (_: Exception) {
                    emptyList<String>()
                }
            }
            val other = dl.plan(info, !keep, reserveReport = true)
            val here = plan.map { it.name }.toSet()
            val there = other.map { it.name }.toSet()
            if (names.count { it in there } > names.count { it in here }) {
                vm.offerDialog(PendingDialog.Structure(old, plan, other, keep, ctx)) // v0.36.166
            } else {
                resumeWithPlan(old, plan, ctx)
            }
        }
    }

    /** Lanjutkan dari zip lama dengan rencana [plan] (nama entry sudah mengikuti setelan struktur folder yang dipilih). */
    private fun resumeWithPlan(old: Uri, plan: List<FailedFile>, ctx: ResumeCtx? = null) {
        vm.retryInfo = RetryPlan(old, plan, full = true)
        vm.resumeCtx = ctx // v0.35.50: link dan judul catatan dipakai startZip sesudah pemilih
        vm.pendingName = vm.redoName?.takeIf { vm.redoSource == old }?.let { redoZipName(it) } ?: retryZipName(old)
        askThenPick()
    }

    fun structureUseZip(d: PendingDialog.Structure) {
        vm.pendingDialog = null
        Prefs.setKeepFolders(activity, !d.keep)
        resumeWithPlan(d.old, d.other, d.ctx)
    }

    fun structureKeepNow(d: PendingDialog.Structure) {
        vm.pendingDialog = null
        resumeWithPlan(d.old, d.current, d.ctx)
    }

    // ---------- batal unduhan aktif (v0.35.26): satu pintu untuk zip dan folder ----------

    /**
     * Tombol Batal (di Antrean atau notifikasi): tanya dulu, jangan langsung membatalkan. Unduhan tetap berjalan selama
     * dialog terbuka. Dialog lain yang sedang menunggu keputusan tidak ditimpa.
     * v0.36.169 (audit #9): kalau ada dialog lain yang terbuka, permintaan Batal ikut antre ([MainViewModel.offerDialog]) dan tampil
     * sesudahnya, tidak lagi hilang diam-diam. Id yang sudah bukan item aktif saat gilirannya tiba diabaikan service.
     */
    fun askCancel(itemId: Long? = null) {
        // v0.35.71: tombol di kartu membawa id item-nya. v0.35.73: notifikasi juga membawa id item yang diwakilinya; id yang
        // sudah bukan item aktif (selesai sementara notifikasi belum diperbarui) diabaikan, jangan membatalkan item lain.
        // Tanpa id: item aktif pertama (Hub.primaryActive)
        val a = (if (itemId != null) DownloadHub.activeItems.value.values.firstOrNull { it.id == itemId } else DownloadHub.primaryActive())
            ?: return
        val d = vm.pendingDialog
        if (d is PendingDialog.CancelActive && d.itemId == a.id) return // dialog item yang sama sudah terbuka
        vm.offerDialog(PendingDialog.CancelActive(a.id, a.pending.toFolder, a.pending.label))
    }

    /** Pilihan di dialog Batal: [keep] true = simpan progres, false = hapus. Pelaksananya [DownloadService]. */
    fun cancelActive(d: PendingDialog.CancelActive, keep: Boolean) {
        vm.pendingDialog = null
        activity.startService(
            Intent(activity, DownloadService::class.java)
                .setAction(DownloadService.ACTION_CANCEL)
                .putExtra(DownloadService.EXTRA_ITEM, d.itemId)
                .putExtra(DownloadService.EXTRA_KEEP, keep),
        )
    }

    // ---------- antrean (v0.35.14) ----------

    /** Keluarkan satu unduhan yang masih menunggu dari antrean (yang sudah diambil service tidak terpengaruh). */
    fun removeQueued(id: Long) {
        DownloadHub.removeQueued(id)?.let { dropQueued(it) }
    }

    /** Keluarkan semua unduhan yang masih menunggu; yang sedang berjalan tetap jalan. */
    fun clearQueued() {
        DownloadHub.clearQueue().forEach { dropQueued(it) }
    }

    /**
     * Beres-beres item yang batal sebelum sempat jalan: zip kosong yang sudah dibuat pemilih lokasi dibuang bersama
     * catatannya. Folder pilihan user tidak pernah dihapus, catatan unduhan foldernya dibiarkan (bisa dilanjutkan).
     */
    private fun dropQueued(item: QueueItem) {
        val p = item.pending
        if (p.toFolder) return
        vm.viewModelScope.launch {
            withContext(Dispatchers.IO) {
                discardEmptyZip(p.uri)
                Sessions.remove(activity, p.uri.toString())
            }
            vm.sessionsRev++
        }
    }

    /**
     * Apakah unduhan yang sama sudah berjalan atau menunggu di antrean (v0.35.15)? Mode folder: folder yang sama, link
     * yang sama, dan (kalau [paths] diberikan) semua file baru sudah tercakup di sana. Mode zip: zip itu sendiri sedang
     * ditulis, atau dipakai sebagai zip lama yang digabung, oleh item aktif atau yang menunggu.
     */
    private fun inQueue(uri: Uri, link: String, folder: Boolean, paths: Set<String>? = null, keep: Boolean? = null): Boolean =
        inFlight().any { p ->
            if (folder) {
                p.toFolder && p.uri == uri && covers(p, link, keep, paths)
            } else {
                !p.toFolder && (p.uri == uri || p.merge?.source == uri)
            }
        }

    /** Pesanan yang sedang berjalan (kalau ada) lalu yang menunggu, urutan antrean (v0.35.25: satu tempat untuk semua penjaga). */
    private fun inFlight(): List<PendingDownload> = DownloadHub.inFlight()

    /**
     * Pesanan [p] sudah mencakup unduhan baru: link sama, struktur folder sama (kalau [keep] diberikan; struktur beda =
     * nama file beda, bukan duplikat, v0.35.23) dan semua file baru ([paths], kalau diberikan) ada di pesanan itu.
     */
    private fun covers(p: PendingDownload, link: String, keep: Boolean?, paths: Set<String>?): Boolean =
        Sessions.sameLink(p.link, link) &&
            (keep == null || p.keepFolders == keep) &&
            (paths == null || p.info.files.mapTo(HashSet()) { it.path }.containsAll(paths))

    /**
     * Download zip yang sama sudah berjalan atau menunggu (v0.35.16)? Dipanggil sebelum pemilih lokasi supaya tidak ada
     * zip kosong yang perlu dibuang. Mode zip saja: link sama dan semua file terpilih sudah tercakup oleh item zip
     * yang aktif atau menunggu. Mode folder dicek di [launch] karena tujuannya baru ketahuan setelah folder dipilih.
     */
    fun isZipDuplicate(): Boolean {
        if (Prefs.toFolder(activity)) return false
        val info = vm.selectedInfo() ?: return false
        val want = info.files.mapTo(HashSet()) { it.path }
        return zipDuplicateOf(vm.currentLink, want, Prefs.keepFolders(activity)) != null
    }

    /**
     * Item zip yang aktif atau menunggu dan sudah mencakup unduhan ini (v0.35.35): link sama, struktur folder sama
     * (kalau [keep] diberikan) dan semua [paths] ada di item itu. Kuncinya link + himpunan file, BUKAN alamat zip:
     * dua catatan untuk unduhan yang sama punya zip beda alamat tapi tetap satu unduhan. File beda dengan link sama
     * bukan duplikat. [paths] kosong tidak pernah dianggap duplikat (tidak ada yang bisa dibandingkan).
     */
    private fun zipDuplicateOf(link: String, paths: Set<String>, keep: Boolean?): PendingDownload? {
        if (paths.isEmpty()) return null
        return inFlight().firstOrNull { p -> !p.toFolder && covers(p, link, keep, paths) }
    }

    /** Toast duplikat yang menyebut nama unduhan dan keadaannya (sedang jalan atau menunggu), bukan sekadar "duplikat". */
    private fun toastZipDuplicate(p: PendingDownload) {
        val running = DownloadHub.activeItems.value.values.any { it.pending === p }
        val name = p.label.ifBlank { activity.getString(R.string.queue_unnamed) }
        val res = if (running) R.string.queue_dup_link_running else R.string.queue_dup_link_waiting
        Toast.makeText(activity, activity.getString(res, name), Toast.LENGTH_LONG).show()
    }

    /**
     * Sapu zip 0B yatim (v0.35.17): zip kosong dibuat saat Download ditekan dan baru ditulis saat gilirannya jalan.
     * Kalau proses mati sebelum itu (OOM, update APK, ditutup paksa) antrean hilang tapi zip kosongnya tertinggal,
     * terbaca "Terpotong" dan tidak bisa dilanjutkan. Sekali per proses, saat app dibuka: zip yang ukurannya pasti
     * 0B dan tidak sedang aktif atau antre dihapus bersama catatannya. Zip yang tidak terbaca ukurannya dibiarkan.
     */
    fun sweepEmptyZips() {
        if (swept) return
        swept = true
        vm.viewModelScope.launch {
            val removed = withContext(Dispatchers.IO) {
                var n = 0
                for (s in Sessions.load(activity)) {
                    if (s.folder) continue
                    val uri = Uri.parse(s.zipUri)
                    if (inQueue(uri, s.link, false)) continue
                    if (exactSizeOf(uri) != 0L) continue
                    val deleted = try {
                        DocumentsContract.deleteDocument(resolver, uri)
                    } catch (_: Exception) {
                        false
                    }
                    if (deleted) {
                        Sessions.remove(activity, s.zipUri)
                        n++
                    }
                }
                n
            }
            if (removed > 0) vm.sessionsRev++
        }
    }

    // ---------- mulai unduhan ----------

    private fun launch(
        uri: Uri,
        info: ShareInfo,
        wifiOnly: Boolean,
        retry: RetryPlan? = null,
        toFolder: Boolean = false,
        items: List<FailedFile>? = null,
        ctx: ResumeCtx? = null,
        convertMp4: Boolean = true,
        clash: NameClash? = null,
    ) {
        // v0.35.50: Lanjutkan dari ResumeJob memakai link catatan, bukan link Cek terakhir di Beranda
        val curLink = ctx?.link ?: vm.currentLink
        // v0.35.35: pintu terakhir mode zip (ketuk dua kali cepat, atau dua pintu sekaligus): link dan file sudah tercakup
        // item lain, jadi zip kosong yang baru dibuat pemilih dibuang. Coba ulang sebagian (retry bukan full) tidak dicek.
        if (!toFolder && (retry == null || retry.full)) {
            val dup = zipDuplicateOf(curLink, info.files.mapTo(HashSet()) { it.path }, Prefs.keepFolders(activity))
            if (dup != null) {
                vm.autoMerge = null
                discardEmptyZip(uri)
                toastZipDuplicate(dup)
                return
            }
        }
        // v0.35.15: Download yang sama ke folder yang sama tidak ditumpuk di antrean (zip: lokasi selalu baru, tidak dicek)
        if (toFolder && inQueue(uri, curLink, true, info.files.mapTo(HashSet()) { it.path }, Prefs.keepFolders(activity))) {
            Toast.makeText(activity, R.string.queue_duplicate, Toast.LENGTH_SHORT).show()
            return
        }
        try {
            resolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
            )
        } catch (_: Exception) {
            // tidak semua penyedia dokumen mendukung izin permanen; izin sementara sudah cukup
        }
        if (!toFolder) {
            recordSession(uri, info, retry, ctx)
        } else {
            Prefs.setLastFolder(activity, uri.toString())
            // coba ulang folder hanya membawa file yang gagal: daftar lengkapnya tidak ditimpa
            if (items == null) recordFolderSession(uri, info, ctx)
        }
        vm.sessionsRev++
        val finalName = vm.autoMerge?.takeIf { it.first == uri }?.second
        vm.autoMerge = null
        // v0.35.14 (Fase 5b): masuk antrean; service mengambilnya satu per satu. Lokasi simpan sudah dipilih di sini
        // coba ulang membawa bahan share lamanya sendiri: link dan judul diambil dari catatannya, bukan dari Cek terakhir
        val prev = if (retry != null && !retry.full) Sessions.find(activity, retry.source.toString(), null) else null
        val link = prev?.link ?: curLink
        val label = info.title.ifBlank { prev?.title.orEmpty().ifBlank { displayNameOf(uri).orEmpty() } }
        // v0.36.120: file link langsung masuk ke jalur paling lengang saat ini (sama seperti dari browser mini), bukan ke jalur
        // utama yang diwarisi dari catatan sesi. Dua HLS yang disambung lewat Lanjutkan jadi jalan bersamaan. TeraBox dan Drive
        // tetap satu jalur per sumber.
        var pendInfo = info
        var pendItems = items
        if (DirectLanes.allDirect(info.files)) {
            val lane = DirectLanes.pick(activity)
            pendInfo = info.copy(files = info.files.map { it.copy(source = lane) })
            pendItems = items?.map { FailedFile(it.name, it.file.copy(source = lane), it.reason) }
        }
        val pending = PendingDownload(
            pendInfo, uri, wifiOnly, Prefs.keepFolders(activity), retry, toFolder, pendItems, finalName,
            smallFirst = Prefs.smallFirst(activity), link = link, label = label, convertMp4 = convertMp4, nameClash = clash,
        )
        // v0.35.74 (5c-5b): "antre" hanya kalau jalur sumbernya sendiri sedang dipakai; sumber lain yang bebas langsung jalan
        val sid = pending.sourceId
        val laneBusy = DownloadHub.activeItems.value.containsKey(sid) || DownloadHub.queue.value.any { it.sourceId == sid }
        DownloadHub.enqueue(pending)
        if (retry != null) DownloadHub.dismissRetry(retry)
        if (laneBusy) {
            val waiting = DownloadHub.queue.value.count { it.sourceId == sid }
            Toast.makeText(activity, activity.getString(R.string.queue_added, waiting), Toast.LENGTH_SHORT).show()
        } else {
            DownloadHub.clearIdle() // tidak ada unduhan lain: kosongkan state hasil lama
        }
        ContextCompat.startForegroundService(activity, Intent(activity, DownloadService::class.java))
    }

    /** Catat daftar unduhan zip ini supaya "Lanjutkan dari zip lama" mengenalinya tanpa Cek dan memilih file lagi. */
    private fun recordSession(uri: Uri, info: ShareInfo, retry: RetryPlan?, ctx: ResumeCtx?) {
        // coba ulang biasa hanya membawa file yang gagal: daftar lengkapnya diwarisi dari catatan zip lama
        val prev = retry?.let { Sessions.find(activity, it.source.toString(), null) }
        val full = retry == null || retry.full
        val paths = if (full || prev == null) info.files.map { it.path } else prev.paths
        val link = if (full) (ctx?.link ?: vm.currentLink) else prev?.link ?: vm.currentLink
        val keep = if (full) Prefs.keepFolders(activity) else prev?.keepFolders ?: Prefs.keepFolders(activity)
        val title = when {
            retry == null -> info.title
            retry.full -> ctx?.title ?: vm.check.value.info?.title.orEmpty()
            else -> prev?.title.orEmpty()
        }
        runCatching {
            Sessions.add(
                activity,
                DlSession(uri.toString(), displayNameOf(uri).orEmpty(), link, title, paths, keep, System.currentTimeMillis()),
            )
        }
    }

    /** Catat unduhan mode folder supaya bisa dilanjutkan dari kartu Data (Cek link, centang file, unduh ke folder yang sama). */
    private fun recordFolderSession(tree: Uri, info: ShareInfo, ctx: ResumeCtx?) {
        runCatching {
            val name = DocumentFile.fromTreeUri(activity, tree)?.name.orEmpty()
            Sessions.add(
                activity,
                DlSession(
                    zipUri = tree.toString(),
                    zipName = name,
                    link = ctx?.link ?: vm.currentLink,
                    title = info.title,
                    paths = info.files.map { it.path },
                    keepFolders = Prefs.keepFolders(activity),
                    time = System.currentTimeMillis(),
                    folder = true,
                ),
            )
        }
    }

    // ---------- bantuan ----------

    /** Sisa ruang di penyimpanan tempat [uri] berada (bisa kartu SD), atau null kalau tidak bisa dicek. */
    private fun freeBytesAt(uri: Uri): Long? = try {
        resolver.openFileDescriptor(uri, "w")?.use { pfd ->
            val st = Os.fstatvfs(pfd.fileDescriptor)
            st.f_bavail * st.f_frsize
        }
    } catch (_: Exception) {
        null
    }

    /**
     * Sisa ruang di penyimpanan tempat folder [tree] berada. Folder tidak bisa ditanya langsung, jadi dibuat file
     * kecil sementara di dalamnya, ditanyakan, lalu dihapus. Null kalau tidak bisa (folder tidak bisa ditulis, dll.).
     */
    private fun freeBytesAtFolder(tree: Uri): Long? {
        var probe: DocumentFile? = null
        return try {
            probe = DocumentFile.fromTreeUri(activity, tree)?.createFile("application/octet-stream", ".dumulbungkus-probe")
            probe?.let { freeBytesAt(it.uri) }
        } catch (_: Exception) {
            null
        } finally {
            try {
                probe?.delete()
            } catch (_: Exception) {
                // file sementara tertinggal tidak masalah (kosong)
            }
        }
    }

    /** Pemilih lokasi sudah membuat file zip kosong; hapus kalau user batal. */
    private fun discardEmptyZip(uri: Uri) {
        try {
            DocumentsContract.deleteDocument(resolver, uri)
        } catch (_: Exception) {
            // gagal dihapus tidak masalah, file kosong saja
        }
    }

    /** Ukuran file [uri] dalam byte; 0 kalau tidak terbaca. */
    /** Ukuran berkas, atau null kalau tidak terbaca (beda dengan 0B yang pasti). Blokir: thread IO. */
    private fun exactSizeOf(uri: Uri): Long? = try {
        resolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)
            ?.use { if (it.moveToFirst() && !it.isNull(0)) it.getLong(0) else null }
    } catch (_: Exception) {
        null
    }

    private fun sizeOf(uri: Uri): Long = try {
        resolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)
            ?.use { if (it.moveToFirst() && !it.isNull(0)) it.getLong(0) else 0L } ?: 0L
    } catch (_: Exception) {
        0L
    }

    private fun displayNameOf(uri: Uri): String? = try {
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { if (it.moveToFirst()) it.getString(0) else null }
    } catch (_: Exception) {
        null
    }

    companion object {
        /** Penyapu zip 0B sudah jalan di proses ini (v0.35.17). */
        @Volatile
        private var swept = false

        /**
         * Nama share untuk nama zip. Kadang "title" dari TeraBox ternyata nama salah satu file (mis. "002.mp4" untuk
         * share berisi 184 file); kalau begitu pakai nama folder teratas, bukan nama file itu.
         */
        private fun shareName(info: ShareInfo): String {
            val t = info.title.trim('/').substringAfterLast('/')
            val titleIsAFile = t.isNotEmpty() && info.files.size > 1 && info.files.any { it.name == t }
            if (t.isNotEmpty() && !titleIsAFile) return t
            val tops = info.files
                .map { it.path.replace('\\', '/').trim('/') }
                .filter { it.contains('/') }
                .map { it.substringBefore('/') }
                .toSet()
            val allInFolders = info.files.all { it.path.replace('\\', '/').trim('/').contains('/') }
            return if (tops.size == 1 && allInFolders) tops.first() else ""
        }

        /** Nama usulan file zip di pemilih lokasi; [info] hasil Cek penuh (bukan hanya yang dicentang). */
        fun zipFileName(info: ShareInfo): String {
            val base = shareName(info)
                .replace(Regex("[\\\\/:*?\"<>|\\r\\n]+"), "_")
                .trim()
                .ifEmpty { info.files.firstOrNull()?.source ?: Sources.DEFAULT_ID }
            return "$base.zip"
        }
    }
}
