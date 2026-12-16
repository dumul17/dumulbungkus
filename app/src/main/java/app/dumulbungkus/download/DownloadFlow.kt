package app.dumulbungkus.download

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.documentfile.provider.DocumentFile
import app.dumulbungkus.R
import app.dumulbungkus.extract.DirectLanes
import app.dumulbungkus.extract.ShareInfo
import app.dumulbungkus.media.MediaKind
import app.dumulbungkus.storage.DlSession
import app.dumulbungkus.storage.Prefs
import app.dumulbungkus.storage.ResumeRequest
import app.dumulbungkus.storage.Sessions
import app.dumulbungkus.ui.CheckUi
import app.dumulbungkus.ui.PendingDialog
import app.dumulbungkus.ui.ResumeCtx
import app.dumulbungkus.ui.ResumeJob
import app.dumulbungkus.ui.ResumeUi
import app.dumulbungkus.ui.formatSize
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Alur memulai unduhan untuk layar Compose: izin notifikasi, cek ruang kosong, dialog Wi-Fi, mencatat sesi, lalu
 * menyerahkan pesanan ke [DownloadService]. Dialog yang menunggu keputusan disimpan di [DialogSlot.current]
 * (selamat dari recreate Activity); tampilannya ada di [app.dumulbungkus.ui.PendingDialogHost].
 *
 * Coba ulang (zip dan folder) dan penawaran hapus zip lama ada di sini (langkah 6b), juga Lanjutkan dari zip lama
 * (langkah 6c). [askThenPick]: izin notifikasi lalu pemilih lokasi zip baru; [pickOldZip]: buka pemilih zip lama.
 * Keduanya butuh launcher Activity, jadi disediakan [app.dumulbungkus.ui.ComposeHostActivity].
 * [goHome]: pindah ke tab Beranda (v0.36.187, Fase 2a); navigasi tab urusan host, jadi alur ini tidak tahu tab sama sekali.
 * [onNotice]: pesan singkat ke user (v0.36.214, Fase 3 P4); cara menampilkannya (Toast) urusan host, alur ini cuma memilih teks dan
 * panjangnya ([long] = tampil lama).
 * [uiScope]: scope kerja alur ini (v0.36.215, Fase 3 P5); host menyuntik `lifecycleScope`-nya, jadi hidup-matinya tetap mengikuti Activity
 * persis seperti dulu, tapi alur tidak lagi mengambilnya dari Activity. Kerja yang harus selamat dari recreate jalan di [workScope].
 * [ctx]: konteks Android untuk resource, Prefs/Sessions, dan service (v0.36.216, Fase 3 P6); host menyuntik Activity-nya,
 * tapi alur ini cuma butuh `Context`, bukan Activity.
 * [dialogs]: pintu dialog keputusan (v0.36.217, P7); host menyuntik [MainViewModel.dialogSlot], jadi alur tidak menyentuh `vm.pendingDialog` lagi.
 * [prepare]: pintu kartu "Menyiapkan unduhan" (v0.36.218, P8a); host menyuntik [MainViewModel.prepareSlot], jadi alur tidak menyentuh `vm.preparing`/`beginPrepare` lagi.
 * [retryState]: pintu state coba ulang/gabung zip (v0.36.219, P8b); host menyuntik [MainViewModel.retryState], jadi alur tidak menyentuh `vm.retryInfo`/`autoMerge`/`redoSource`/`redoName`/`pendingName` lagi.
 * [resumeState]: pintu state dan pekerjaan Lanjutkan (v0.36.220, P8c); host menyuntik [MainViewModel.resumeState], jadi alur tidak menyentuh `vm.resumeCtx`/`resumeUi`/`pendingResume` dkk lagi.
 * [checkState]: pintu hasil Cek/link Beranda (v0.36.221, P8d); host menyuntik [MainViewModel.checkState], jadi alur tidak menyentuh `vm.check`/`tree`/`currentLink`/`selectedInfo()`/`selectOnly()` dkk lagi.
 * [workScope]: scope kerja yang harus selamat dari recreate (v0.36.222, P8e); host menyuntik `viewModelScope`-nya, jadi alur tidak menyentuh `vm.viewModelScope` lagi.
 * [onSessionsChanged]: dipanggil tiap catatan unduhan berubah (v0.36.222, P8e); host menaikkan `sessionsRev` supaya kartu Data di Lainnya membaca ulang. Dengan ini alur tidak memegang [MainViewModel] sama sekali.
 */
class DownloadFlow(
    private val ctx: Context,
    private val askThenPick: () -> Unit,
    private val pickOldZip: () -> Unit,
    private val goHome: () -> Unit,
    private val onNotice: (text: CharSequence, long: Boolean) -> Unit,
    private val uiScope: CoroutineScope,
    private val dialogs: DialogSlot,
    private val prepare: PrepareSlot,
    private val retryState: RetryState,
    private val resumeState: ResumeState,
    private val checkState: CheckState,
    private val workScope: CoroutineScope,
    private val onSessionsChanged: () -> Unit,
) {

    private val resolver get() = ctx.contentResolver

    /** Pesan singkat lewat [onNotice]; teks dari resource dibaca dengan `getText` (sama seperti `Toast.makeText(ctx, resId, ...)` dulu). */
    private fun say(res: Int, long: Boolean = false) = onNotice(ctx.getText(res), long)

    private fun say(text: String, long: Boolean = false) = onNotice(text, long)

    /** v0.36.211 (Fase 3, murnikan DownloadFlow, P1): probe SAF/ContentResolver pindah ke [TargetProbe]; alur ini tinggal memanggilnya. */
    private val probe = TargetProbe(ctx)

    /**
     * v0.35.37: ringkasan folder untuk dialog "Lanjutkan unduhan folder" sedang dihitung (2-3 detik di share besar).
     * Selama itu Lanjutkan dan Download lain diabaikan dengan toast, supaya tidak ada dua alur membuka dialog.
     */
    private fun ignoreWhileChecking(): Boolean {
        val u = resumeState.resumeUi ?: return false
        // v0.35.50: sama untuk seluruh tahap panel proses Lanjutkan (Cek link, ukuran, folder, gagal)
        val msg = if (u is ResumeUi.CheckingFolder) R.string.resume_checking_folder else R.string.resume_busy
        say(msg)
        return true
    }

    fun needsNotificationPermission(): Boolean =
        Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED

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
        retryState.redoName = null
        retryState.redoSource = null
        val merge = if (redo) null else retry
        val info = if (retry != null) {
            ShareInfo(title = if (redo) (ctx?.title ?: checkState.check.value.info?.title.orEmpty()) else "", files = retry.failed.map { it.file })
        } else {
            checkState.selectedInfo() ?: return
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
                    begin(uri, info, merge, ctx = ctx)
                } else {
                    dialogs.offer(PendingDialog.Space(uri, info, merge, needed, free, ctx = ctx)) // v0.36.166: hasil async, tidak menimpa dialog lain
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
        val info = checkState.selectedInfo() ?: return
        val tree = Prefs.zipFolder(ctx)?.let { Uri.parse(it) }
        if (tree == null) {
            pick()
            return
        }
        val name = retryState.pendingName
        val link = checkState.currentLink
        uiScope.launch {
            // v0.35.57: kartu persiapan tanpa Batal (job null): zip kosong dibuat di tengah tahap ini, jadi tidak aman dibatalkan
            val pid = prepare.begin(info.title, R.string.prepare_stage_target, null)
            try {
                val dir = withContext(Dispatchers.IO) { probe.usableZipDir(tree) }
                if (dir == null) {
                    if (Prefs.zipFolder(ctx) == tree.toString()) Prefs.setZipFolder(ctx, null)
                    say(R.string.folder_saved_gone, long = true)
                    pick()
                    return@launch
                }
                val keep = Prefs.keepFolders(ctx)
                prepare.stage(pid, R.string.prepare_stage_zip)
                when (val t = withContext(Dispatchers.IO) { prepareAutoZip(dir, name, link, info, keep) }) {
                    is AutoZip.Complete ->
                        say(ctx.getString(R.string.zip_exists_complete, t.count), long = true)
                    AutoZip.Failed ->
                        say(R.string.zip_create_fail, long = true)
                    AutoZip.Busy ->
                        say(R.string.zip_target_busy, long = true)
                    is AutoZip.Ready -> {
                        say(ctx.getString(R.string.zip_folder_use, dir.name.orEmpty()))
                        if (t.structureDiffers) say(R.string.zip_structure_differs, long = true)
                        if (t.old != null && t.finalName != null) {
                            retryState.retryInfo = RetryPlan(t.old, ZipDownloader().plan(info, keep, reserveReport = true), full = true)
                            retryState.autoMerge = t.uri to t.finalName
                        }
                        startZip(t.uri) // kartunya diambil alih startZip (id baru), jadi finally di bawah tidak menutupnya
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
        uiScope.launch {
            // v0.35.57: kartu persiapan tanpa Batal (zip kosong dibuat di tengah tahap ini)
            val label = resumeState.resumeCtx?.title ?: checkState.check.value.info?.title.orEmpty()
            val pid = prepare.begin(label, R.string.prepare_stage_target, null)
            try {
                val dir = withContext(Dispatchers.IO) { probe.usableZipDir(tree) }
                if (dir == null) {
                    if (Prefs.zipFolder(ctx) == tree.toString()) Prefs.setZipFolder(ctx, null)
                    say(R.string.folder_saved_gone, long = true)
                    fallback()
                    return@launch
                }
                prepare.stage(pid, R.string.prepare_stage_zip)
                val fresh = withContext(Dispatchers.IO) {
                    try {
                        val use = if (dir.findFile(name) == null) name else probe.uniqueZipName(dir, name)
                        dir.createFile("application/zip", use)?.uri
                    } catch (_: Exception) {
                        null
                    }
                }
                if (fresh == null) {
                    retryState.retryInfo = null
                    resumeState.resumeCtx = null
                    say(R.string.zip_create_fail, long = true)
                    return@launch
                }
                say(ctx.getString(R.string.zip_folder_use, dir.name.orEmpty()))
                startZip(fresh)
            } finally {
                prepare.end(pid)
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
    private fun prepareAutoZip(dir: DocumentFile, name: String, link: String, info: ShareInfo, keep: Boolean): AutoZip = try {
        // v0.35.25: pilihan zip lama ada di satu tempat ([ZipTargets]), dipakai juga oleh chip di Beranda ([ShareScan])
        val m = ZipTargets.match(dir, name, Sessions.load(ctx).filter { !it.folder }, link, keep) { probe.looksLikeZip(it.uri) }
        val usable = m.usable
        // v0.35.30: zip itu sedang ditulis atau akan diganti oleh unduhan lain: dipakai ulang sekarang berarti sumber
        // gabungan hilang saat giliran ini tiba. Aturan yang sama dengan chip Beranda (ShareScan)
        if (usable != null && usable.uri.toString() in DownloadHub.busyZips()) {
            AutoZip.Busy
        } else if (usable != null) {
            val plan = ZipDownloader().plan(info, keep, reserveReport = true)
            if (probe.isCompleteZip(usable.uri, plan)) {
                AutoZip.Complete(plan.size)
            } else {
                dir.createFile("application/zip", retryZipName(usable.uri))
                    ?.let { AutoZip.Ready(it.uri, old = usable.uri, finalName = usable.name) } ?: AutoZip.Failed
            }
        } else if (m.candidates.isEmpty()) {
            dir.createFile("application/zip", name)?.let { AutoZip.Ready(it.uri) } ?: AutoZip.Failed
        } else {
            // nama sudah dipakai tapi link beda, tidak dikenal, atau struktur foldernya beda: zip lama tidak disentuh
            dir.createFile("application/zip", probe.uniqueZipName(dir, name))
                ?.let { AutoZip.Ready(it.uri, structureDiffers = m.structureDiffers) } ?: AutoZip.Failed
        }
    } catch (_: Exception) {
        AutoZip.Failed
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
        val s = Sessions.find(ctx, plan.source.toString(), null)
        if (s == null) {
            say(R.string.redo_no_session, long = true)
            return
        }
        retryState.redoName = s.zipName
        retryState.redoSource = plan.source
        startAutoResume(plan.source, s)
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
        val info = ctx?.info ?: checkState.selectedInfo() ?: return
        uiScope.launch {
            val pid = prepare.begin(info.title, R.string.prepare_stage_space, coroutineContext[Job])
            try {
                val reserve = withContext(Dispatchers.IO) { probe.reservedBytes(tree, toFolder = true) } // v0.35.21
                val total = info.files.sumOf { it.size } + 64L * 1024 + reserve
                prepare.stage(pid, R.string.prepare_stage_folder)
                // v0.35.24: isi folder ternyata memakai struktur yang berlawanan dengan setelan sekarang: beri tahu (mode zip punya toast serupa)
                val other = withContext(Dispatchers.IO) { probe.otherStructureCount(tree, info) }
                if (other > 0) say(this@DownloadFlow.ctx.getString(R.string.folder_structure_differs, other), long = true)
                val free = withContext(Dispatchers.IO) { probe.freeBytesAtFolder(tree) }
                if (free == null || free >= total) {
                    begin(tree, info, toFolder = true, ctx = ctx)
                    return@launch
                }
                val needed = withContext(Dispatchers.IO) { probe.remainingBytes(tree, info, ctx?.link ?: checkState.currentLink) }?.plus(reserve) ?: total
                if (free >= needed) {
                    begin(tree, info, toFolder = true, ctx = ctx)
                } else {
                    dialogs.offer(PendingDialog.Space(tree, info, null, needed, free, toFolder = true, ctx = ctx)) // v0.36.166
                }
            } finally {
                prepare.end(pid)
            }
        }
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
        if (toFolder && !mp4Asked && Prefs.autoMp4(this.ctx) && !Prefs.mp4Informed(this.ctx) &&
            (items?.map { it.file } ?: info.files).any { it.kind == MediaKind.HLS && it.name.endsWith(".ts", ignoreCase = true) }
        ) {
            dialogs.current = PendingDialog.Mp4(uri, info, retry, toFolder, items, ctx)
            return
        }
        // v0.36.126: setelan nama bentrok = Tanya: periksa folder dulu, tanya hanya kalau ada file yang bentrok. Urutan dialog:
        // ruang, MP4, nama bentrok, Wi-Fi; jawabannya ikut sampai unduhan masuk antrean
        if (toFolder && !clashAsked && NameClashSetting.chosen(this.ctx) == NameClash.ASK) {
            askClash(uri, info, retry, items, ctx, convertMp4)
            return
        }
        val wifiOnly = Prefs.wifiOnly(this.ctx)
        if (!wifiOnly || !NetworkCheck.notOnWifi(this.ctx)) {
            launch(uri, info, wifiOnly, retry, toFolder, items, ctx, convertMp4, clash)
            return
        }
        dialogs.current = PendingDialog.Wifi(uri, info, retry, toFolder, items, ctx, convertMp4, clash)
    }

    /**
     * v0.36.126: baca isi folder tujuan (kartu persiapan tampil), lalu tanya kalau ada file yang bentrok. Tidak ada yang bentrok =
     * lanjut tanpa dialog, dengan perilaku Otomatis (tidak ada yang perlu diputuskan).
     */
    private fun askClash(uri: Uri, info: ShareInfo, retry: RetryPlan?, items: List<FailedFile>?, ctx: ResumeCtx?, convertMp4: Boolean) {
        uiScope.launch {
            val pid = prepare.begin(info.title, R.string.prepare_stage_folder, coroutineContext[Job])
            val clashing = try {
                withContext(Dispatchers.IO) { probe.clashingNames(uri, info, items) }
            } catch (e: CancellationException) {
                retryState.autoMerge = null
                throw e
            } finally {
                prepare.end(pid)
            }
            if (clashing.isEmpty()) {
                begin(uri, info, retry, true, items, ctx, convertMp4, mp4Asked = true, clash = NameClash.AUTO, clashAsked = true)
            } else {
                dialogs.offer(PendingDialog.Clash(uri, info, retry, items, ctx, convertMp4, clashing.size, clashing.take(3))) // v0.36.156: tidak menimpa dialog lain
            }
        }
    }

    /** Jawaban dialog nama bentrok: [choice] berlaku untuk unduhan ini saja (setelan Opsi tidak berubah). */
    fun clashChoose(d: PendingDialog.Clash, choice: NameClash) {
        dialogs.current = null
        begin(d.uri, d.info, d.retry, true, d.items, d.ctx, d.convertMp4, mp4Asked = true, clash = choice, clashAsked = true)
    }

    /** Batal dari dialog nama bentrok (mode folder: folder pilihan user tidak pernah dihapus). */
    fun clashCancel(d: PendingDialog.Clash) {
        dialogs.current = null
        retryState.autoMerge = null
    }

    // ---------- keputusan dari dialog ----------

    fun spaceContinue(d: PendingDialog.Space) {
        dialogs.current = null
        begin(d.uri, d.info, d.retry, d.toFolder, ctx = d.ctx)
    }

    fun spaceCancel(d: PendingDialog.Space) {
        dialogs.current = null
        retryState.autoMerge = null
        // folder pilihan user jangan pernah dihapus; hanya zip kosong buatan pemilih lokasi yang dibuang
        if (!d.toFolder) probe.discardEmptyZip(d.uri)
    }

    /** [wifiOnly] true = tunggu Wi-Fi; false = pakai data seluler untuk unduhan ini saja. */
    fun wifiChoose(d: PendingDialog.Wifi, wifiOnly: Boolean) {
        dialogs.current = null
        launch(d.uri, d.info, wifiOnly, d.retry, d.toFolder, d.items, d.ctx, d.convertMp4, d.clash)
    }

    /** [convert] true = Lanjut dan diingat (tidak ditanya lagi); false = unduhan ini saja tanpa ubah ke MP4. */
    fun mp4Choose(d: PendingDialog.Mp4, convert: Boolean) {
        dialogs.current = null
        if (convert) Prefs.setMp4Informed(ctx, true)
        begin(d.uri, d.info, d.retry, d.toFolder, d.items, d.ctx, convertMp4 = convert, mp4Asked = true)
    }

    /** Batal dari dialog MP4 (hanya mode folder, folder pilihan user tidak pernah dihapus). */
    fun mp4Cancel(d: PendingDialog.Mp4) {
        dialogs.current = null
        retryState.autoMerge = null
    }

    fun wifiCancel(d: PendingDialog.Wifi) {
        dialogs.current = null
        retryState.autoMerge = null
        // folder pilihan user jangan pernah dihapus; hanya zip kosong buatan pemilih lokasi yang dibuang
        if (!d.toFolder) probe.discardEmptyZip(d.uri)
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
        workScope.launch {
            val oldSize = withContext(Dispatchers.IO) { probe.sizeOf(old) }
            val freshSize = withContext(Dispatchers.IO) { fresh?.let { probe.sizeOf(it) } ?: 0L }
            val safe = fresh != null && freshSize > 0 && freshSize + 64L * 1024 >= oldSize
            if (finalName != null && fresh != null && safe && allOk) {
                // zip lama di folder zip tersimpan: diganti zip lengkap yang namanya dikembalikan ke nama asli
                replaceOldZip(old, fresh, finalName)
                return@launch
            }
            if (Prefs.autoDeleteOldZip(ctx) && safe) {
                deleteOldZip(old)
            } else {
                // nama dan ukuran supaya jelas apa yang dihapus
                val name = withContext(Dispatchers.IO) { probe.displayNameOf(old) } ?: ctx.getString(R.string.old_zip_unnamed)
                val label = if (oldSize > 0) "$name (${formatSize(oldSize)})" else name
                dialogs.offer(PendingDialog.OldZip(old, label)) // v0.36.156: dialog lain yang terbuka selama pengecekan ukuran tidak ditimpa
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
            say(R.string.old_zip_fail, long = true)
            return
        }
        Sessions.remove(ctx, old.toString())
        val renamed = withContext(Dispatchers.IO) {
            try {
                DocumentsContract.renameDocument(resolver, fresh, finalName)
            } catch (_: Exception) {
                null
            }
        }
        if (renamed != null) {
            // catatan zip gabungan pindah ke Uri dan nama barunya supaya Lanjutkan tetap mengenalinya
            val rec = Sessions.load(ctx).firstOrNull { !it.folder && it.zipUri == fresh.toString() }
            if (rec != null) {
                Sessions.remove(ctx, fresh.toString())
                Sessions.add(ctx, rec.copy(zipUri = renamed.toString(), zipName = finalName))
            }
        }
        onSessionsChanged()
        say(if (renamed != null) R.string.zip_replaced else R.string.zip_rename_fail, long = true)
    }

    fun oldZipDelete(d: PendingDialog.OldZip) {
        dialogs.current = null
        deleteOldZip(d.old)
    }

    /** Hapus sekarang dan nyalakan opsi hapus zip lama otomatis (sama dengan checkbox di Opsi). */
    fun oldZipAlways(d: PendingDialog.OldZip) {
        dialogs.current = null
        Prefs.setAutoDeleteOldZip(ctx, true)
        deleteOldZip(d.old)
    }

    fun oldZipKeep() {
        dialogs.current = null
    }

    private fun deleteOldZip(old: Uri) {
        val ok = try {
            DocumentsContract.deleteDocument(resolver, old)
        } catch (_: Exception) {
            false
        }
        if (ok) {
            Sessions.remove(ctx, old.toString())
            onSessionsChanged()
        }
        say(if (ok) R.string.old_zip_deleted else R.string.old_zip_fail, long = true)
    }

    // ---------- lanjutkan dari zip lama (6c) ----------

    /** Tombol Lanjutkan dari zip lama: jelaskan dulu; pemilih zip dibuka dari dialognya. */
    fun showResumeIntro() {
        if (DownloadHub.isRunning) return
        dialogs.current = PendingDialog.ResumeIntro
    }

    fun resumeIntroPick() {
        dialogs.current = null
        pickOldZip()
    }

    /** Dialog yang hanya punya tombol batal atau OK: kosongkan saja. */
    fun dismissDialog() {
        dialogs.current = null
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
        uiScope.launch {
            // jangan sampai file bukan-zip dianggap zip lama lalu ditawarkan untuk dihapus
            val isZip = withContext(Dispatchers.IO) { probe.looksLikeZip(old) }
            if (!isZip) {
                say(R.string.resume_zip_not_zip, long = true)
                return@launch
            }
            val name = withContext(Dispatchers.IO) { probe.displayNameOf(old) }
            decideResume(old, name)
        }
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
            say(R.string.queue_duplicate)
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
        uiScope.launch {
            val ok = withContext(Dispatchers.IO) { probe.looksLikeZip(old) }
            if (!ok) {
                dialogs.current = PendingDialog.ResumeGone(s)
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
        val session = Sessions.find(ctx, old.toString(), name)
        val hasSelection = checkState.selectedInfo() != null
        if (session == null) {
            if (hasSelection) continueResume(old) else dialogs.current = PendingDialog.UnknownZip
            return
        }
        if (!hasSelection) {
            dialogs.current = PendingDialog.ResumeKnown(old, session)
            return
        }
        val both = if (Sessions.sameLink(session.link, checkState.currentLink)) checkState.unionCount(session.paths) else null
        dialogs.current = PendingDialog.ResumeChoice(old, session, checkState.tree.value.selectedCount, both)
    }

    fun resumeKnownGo(d: PendingDialog.ResumeKnown) {
        dialogs.current = null
        startAutoResume(d.old, d.session)
    }

    /** [which]: 0 = daftar lama, 1 = centangan sekarang, 2 = gabungan. */
    fun resumeChoose(d: PendingDialog.ResumeChoice, which: Int) {
        dialogs.current = null
        when (which) {
            0 -> startAutoResume(d.old, d.session)
            1 -> continueResume(d.old)
            else -> {
                checkState.selectOnly(d.session.paths, add = true)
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
        if (resumeState.resumeUi != null) return
        val c = checkState.check.value
        // hasil Cek Beranda untuk link yang sama sudah ada: dipakai langsung, tanpa Cek ulang
        val known = c.info?.takeIf { !c.loading && Sessions.sameLink(session.link, checkState.currentLink) }
        resumeState.startResumeJob(ResumeRequest(old, session), known)
    }

    /** Batal di panel proses: hentikan Cek-nya. */
    fun resumeCancel() {
        resumeState.cancelResumeJob()
    }

    /** Panel gagal, Coba lagi: Cek link catatan diulang. */
    fun resumeRetry(u: ResumeUi.Failed) {
        resumeState.startResumeJob(u.req, null)
    }

    /**
     * Panel gagal, Buka di Beranda: jalan lama (Cek di Beranda, jadi spinner, galat, dan halaman web verifikasi kelihatan
     * di sana); begitu hasil Cek ada, Lanjutkan diteruskan lewat panel proses yang sama ([onCheckChanged]).
     */
    fun resumeViaHome(u: ResumeUi.Failed) {
        resumeState.resumeUi = null
        if (checkState.check.value.loading) {
            say(R.string.resume_wait_check)
            return
        }
        resumeState.pendingResume = u.req
        goHome() // Cek (spinner, galat, verifikasi web) kelihatan di Beranda
        checkState.clipOffer = null
        checkState.linkText = u.req.session.link
        DownloadHub.clearIdle() // hapus pesan unduhan lama (slot yang berjalan tidak disentuh)
        checkState.check(u.req.session.link)
    }

    /**
     * Dipanggil layar tiap hasil Cek Beranda berubah: Cek lewat Beranda yang menunggu ([resumeViaHome]) diteruskan ke
     * panel proses, dan Pilih ulang yang menunggu Cek link-nya mencentang file catatan lalu memasang spanduknya.
     */
    fun onCheckChanged(c: CheckUi) {
        val req = resumeState.pendingResume
        if (req != null) {
            when {
                c.info != null && !c.loading -> {
                    resumeState.pendingResume = null
                    if (Sessions.sameLink(req.session.link, checkState.currentLink)) resumeState.startResumeJob(req, c.info)
                }
                c.error != null && !c.needsWeb && !c.loading -> resumeState.pendingResume = null // Cek gagal: pesannya sudah tampil
            }
        }
        val re = resumeState.pendingReselect ?: return
        when {
            c.info != null && !c.loading -> {
                resumeState.pendingReselect = null
                if (Sessions.sameLink(re.session.link, checkState.currentLink)) {
                    checkState.selectOnly(re.session.paths)
                    resumeState.reselect = re
                }
            }
            c.error != null && !c.needsWeb && !c.loading -> resumeState.pendingReselect = null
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
            resumeState.resumeUi = null
            say(R.string.resume_none_match, long = true)
            return
        }
        if (sel.hit < sel.wanted) {
            say(this.ctx.getString(R.string.resume_some_missing, sel.wanted - sel.hit), long = true)
        }
        if (session.folder) {
            // setelan struktur folder mengikuti catatan (v0.35.24); berubah = chip Beranda dihitung ulang (v0.35.37)
            val keepBefore = Prefs.keepFolders(this.ctx)
            applyKeepFromSession(session.keepFolders)
            if (Prefs.keepFolders(this.ctx) != keepBefore) checkState.rescan()
            resumeState.resumeUi = ResumeUi.CheckingFolder(u.req, ctx)
        } else {
            resumeState.resumeUi = null
            continueResume(u.req.old, session.keepFolders, ctx)
        }
    }

    /**
     * Lanjutkan mode folder: ringkasan dulu (berapa file sudah utuh di folder, berapa yang akan diunduh, atau folder tidak
     * bisa dipakai) supaya user tahu sebelum apa pun diunduh. Dijalankan efek layar induk selama panel
     * [ResumeUi.CheckingFolder] tampil; hanya membaca, jadi aman diulang kalau layar dibuat ulang di tengah jalan.
     */
    suspend fun runFolderSummary(u: ResumeUi.CheckingFolder) {
        val keep = Prefs.keepFolders(ctx)
        val t0 = System.nanoTime()
        val sum = withContext(Dispatchers.IO) { folderSummary(u.req.old, u.ctx.info, keep, u.ctx.link) }
        Log.i("FolderSummary", "files=${sum.total} done=${sum.done} ms=${(System.nanoTime() - t0) / 1_000_000}")
        dialogs.offer(PendingDialog.ResumeFolder(u.req.old, u.req.session, sum.name, sum.total, sum.done, sum.remaining, u.ctx)) // v0.36.166
        resumeState.resumeUi = null
    }

    /** Lanjutkan memakai setelan struktur dari catatan; kalau beda dari Opsi, Opsi diubah dan user diberi tahu (v0.35.24). */
    private fun applyKeepFromSession(keep: Boolean) {
        if (keep == Prefs.keepFolders(ctx)) return
        Prefs.setKeepFolders(ctx, keep)
        val label = ctx.getString(if (keep) R.string.keep_on_label else R.string.keep_off_label)
        say(ctx.getString(R.string.resume_keep_changed, label), long = true)
    }

    private class FolderSummary(val name: String?, val total: Int, val done: Int, val remaining: Long)

    /** Isi folder [tree] dibanding rencana unduhan [info]: berapa file sudah utuh (nama dan ukuran sama). Blokir: thread IO. */
    private fun folderSummary(tree: Uri, info: ShareInfo, keep: Boolean, link: String): FolderSummary {
        val name = probe.usableFolderName(tree) ?: return FolderSummary(null, 0, 0, 0L)
        return try {
            val clash = NameClashSetting.chosen(ctx).resolved() // v0.36.126: ringkasan mengikuti setelan nama bentrok
            val sink = FolderSink(ctx, tree, FolderSink.keyFor(link), clash = clash)
            val plan = ZipDownloader().plan(info, keep, reserveReport = false) // v0.36.163: tujuan folder, tanpa cadangan nama laporan
            // v0.35.41: satu query per folder; isi folder yang tidak terbaca jatuh ke FolderSink.has seperti sebelumnya
            val reader = DirReader(ctx, tree)
            // v0.36.212 (P2): keputusan per file pindah ke [FolderSummaries.tally] (murni, bisa dites); di sini tinggal merangkai pembacanya
            val t = FolderSummaries.tally(
                plan,
                there = { n, s -> reader.there(n, s, clash) },
                alreadyThere = { sink.alreadyThere(it.name, it.file) },
                ledgerStale = { sink.ledgerStale(it.name, it.file) },
                ledgerDone = { sink.ledgerDone(it.name, it.file) },
            )
            Log.i("FolderSummary", "reader queries=${reader.queries} fallback=${t.fallback}")
            FolderSummary(name, t.total, t.done, t.remaining)
        } catch (_: Exception) {
            FolderSummary(null, 0, 0, 0L)
        }
    }

    /** Dialog ringkasan: unduh ke folder dari catatan. */
    fun resumeFolderGo(d: PendingDialog.ResumeFolder) {
        dialogs.current = null
        retryState.retryInfo = null
        resumeState.resumeFolder = d.old
        resumeState.resumeCtx = d.ctx // v0.35.50: link dan file catatan dipakai startFolder sesudah pemilih
        resumeState.resumeBack = d // v0.35.54: Back dari pemilih folder (kalau terbuka) balik ke dialog ini
        askThenPick()
    }

    /**
     * Dialog ringkasan: pilih ulang file. Satu-satunya jalan Lanjutkan yang pindah ke Beranda (v0.35.50): file catatan
     * dicentang di sana, user menambah atau mengurangi, lalu Download (lewat alur biasa) dilanjutkan ke folder catatan
     * ([MainViewModel.reselect]). Beranda belum memuat link catatan: Cek dulu, sisanya di [onCheckChanged].
     */
    fun resumeFolderReselect(d: PendingDialog.ResumeFolder) {
        dialogs.current = null
        val req = ResumeRequest(d.old, d.session)
        val c = checkState.check.value
        resumeState.reselectFolder = d.folderName ?: d.session.zipName.ifEmpty { "-" }
        if (c.info != null && !c.loading && Sessions.sameLink(d.session.link, checkState.currentLink)) {
            checkState.selectOnly(d.session.paths)
            resumeState.reselect = req
            goHome()
            return
        }
        if (c.loading) {
            say(R.string.resume_wait_check)
            return
        }
        resumeState.pendingReselect = req
        goHome()
        checkState.clipOffer = null
        checkState.linkText = d.session.link
        DownloadHub.clearIdle()
        checkState.check(d.session.link)
    }

    /** Dialog ringkasan: pilih folder lain (mis. folder dipindah); file utuh di sana tetap dilewati. */
    fun resumeFolderPickOther(d: PendingDialog.ResumeFolder) {
        dialogs.current = null
        retryState.retryInfo = null
        resumeState.forcePickFolder = true
        resumeState.resumeCtx = d.ctx // v0.35.50
        resumeState.resumeBack = d // v0.35.54
        askThenPick()
    }

    /** Batal di kartu "Menyiapkan unduhan": hentikan persiapan; yang belum masuk antrean tidak meninggalkan apa pun (v0.35.55). */
    fun prepareCancel() {
        val p = prepare.current ?: return
        prepare.end(p.id)
        p.job?.cancel()
    }

    /** Dialog zip hilang: pilih zip-nya lagi (mis. sudah dipindah atau diganti nama; dikenali lewat nama zip). */
    fun resumeGonePick() {
        dialogs.current = null
        pickOldZip()
    }

    /** Dialog zip hilang: buang catatannya. */
    fun resumeGoneRemove(d: PendingDialog.ResumeGone) {
        dialogs.current = null
        Sessions.removeSession(ctx, d.session)
        onSessionsChanged()
        say(R.string.data_session_removed)
    }

    /**
     * Rencana unduhan dari centangan sekarang. [forceKeep]: setelan struktur folder zip lama kalau diketahui dari
     * catatan (setelannya disimpan); kalau null, ditebak dari nama entry di zip lama dan user ditanya kalau beda.
     */
    private fun continueResume(old: Uri, forceKeep: Boolean? = null, ctx: ResumeCtx? = null) {
        // v0.35.50: ctx (ResumeJob) membawa file catatan sendiri; tanpa ctx = centangan Beranda seperti dulu
        val info = ctx?.info ?: checkState.selectedInfo() ?: return
        if (forceKeep != null) applyKeepFromSession(forceKeep)
        uiScope.launch {
            val dl = ZipDownloader()
            val keep = Prefs.keepFolders(this@DownloadFlow.ctx)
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
                dialogs.offer(PendingDialog.Structure(old, plan, other, keep, ctx)) // v0.36.166
            } else {
                resumeWithPlan(old, plan, ctx)
            }
        }
    }

    /** Lanjutkan dari zip lama dengan rencana [plan] (nama entry sudah mengikuti setelan struktur folder yang dipilih). */
    private fun resumeWithPlan(old: Uri, plan: List<FailedFile>, ctx: ResumeCtx? = null) {
        retryState.retryInfo = RetryPlan(old, plan, full = true)
        resumeState.resumeCtx = ctx // v0.35.50: link dan judul catatan dipakai startZip sesudah pemilih
        retryState.pendingName = retryState.redoName?.takeIf { retryState.redoSource == old }?.let { redoZipName(it) } ?: retryZipName(old)
        askThenPick()
    }

    fun structureUseZip(d: PendingDialog.Structure) {
        dialogs.current = null
        Prefs.setKeepFolders(ctx, !d.keep)
        resumeWithPlan(d.old, d.other, d.ctx)
    }

    fun structureKeepNow(d: PendingDialog.Structure) {
        dialogs.current = null
        resumeWithPlan(d.old, d.current, d.ctx)
    }

    // ---------- batal unduhan aktif (v0.35.26): satu pintu untuk zip dan folder ----------

    /**
     * Tombol Batal (di Antrean atau notifikasi): tanya dulu, jangan langsung membatalkan. Unduhan tetap berjalan selama
     * dialog terbuka. Dialog lain yang sedang menunggu keputusan tidak ditimpa.
     * v0.36.169 (audit #9): kalau ada dialog lain yang terbuka, permintaan Batal ikut antre ([DialogSlot.offer]) dan tampil
     * sesudahnya, tidak lagi hilang diam-diam. Id yang sudah bukan item aktif saat gilirannya tiba diabaikan service.
     */
    fun askCancel(itemId: Long? = null) {
        // v0.35.71: tombol di kartu membawa id item-nya. v0.35.73: notifikasi juga membawa id item yang diwakilinya; id yang
        // sudah bukan item aktif (selesai sementara notifikasi belum diperbarui) diabaikan, jangan membatalkan item lain.
        // Tanpa id: item aktif pertama (Hub.primaryActive)
        val a = (if (itemId != null) DownloadHub.activeItems.value.values.firstOrNull { it.id == itemId } else DownloadHub.primaryActive())
            ?: return
        val d = dialogs.current
        if (d is PendingDialog.CancelActive && d.itemId == a.id) return // dialog item yang sama sudah terbuka
        dialogs.offer(PendingDialog.CancelActive(a.id, a.pending.toFolder, a.pending.label))
    }

    /** Pilihan di dialog Batal: [keep] true = simpan progres, false = hapus. Pelaksananya [DownloadService]. */
    fun cancelActive(d: PendingDialog.CancelActive, keep: Boolean) {
        dialogs.current = null
        ctx.startService(
            Intent(ctx, DownloadService::class.java)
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
        workScope.launch {
            withContext(Dispatchers.IO) {
                probe.discardEmptyZip(p.uri)
                Sessions.remove(ctx, p.uri.toString())
            }
            onSessionsChanged()
        }
    }

    /**
     * Apakah unduhan yang sama sudah berjalan atau menunggu di antrean (v0.35.15)? Mode folder: folder yang sama, link
     * yang sama, dan (kalau [paths] diberikan) semua file baru sudah tercakup di sana. Mode zip: zip itu sendiri sedang
     * ditulis, atau dipakai sebagai zip lama yang digabung, oleh item aktif atau yang menunggu.
     */
    private fun inQueue(uri: Uri, link: String, folder: Boolean, paths: Set<String>? = null, keep: Boolean? = null): Boolean =
        QueueDedup.inQueue(inFlight(), ::flightOf, Sessions::sameLink, uri, link, folder, paths, keep) // v0.36.213 (P3): keputusan murni di [QueueDedup]

    /** Pesanan yang sedang berjalan (kalau ada) lalu yang menunggu, urutan antrean (v0.35.25: satu tempat untuk semua penjaga). */
    private fun inFlight(): List<PendingDownload> = DownloadHub.inFlight()

    /** Tampilan ringkas [p] untuk keputusan dedup murni ([QueueDedup]); himpunan file baru dihitung kalau diminta (v0.36.213, P3). */
    private fun flightOf(p: PendingDownload) =
        QueueDedup.Flight(p.toFolder, p.uri, p.merge?.source, p.link, p.keepFolders) { p.info.files.mapTo(HashSet()) { it.path } }

    /**
     * Download zip yang sama sudah berjalan atau menunggu (v0.35.16)? Dipanggil sebelum pemilih lokasi supaya tidak ada
     * zip kosong yang perlu dibuang. Mode zip saja: link sama dan semua file terpilih sudah tercakup oleh item zip
     * yang aktif atau menunggu. Mode folder dicek di [launch] karena tujuannya baru ketahuan setelah folder dipilih.
     */
    fun isZipDuplicate(): Boolean {
        if (Prefs.toFolder(ctx)) return false
        val info = checkState.selectedInfo() ?: return false
        val want = info.files.mapTo(HashSet()) { it.path }
        return zipDuplicateOf(checkState.currentLink, want, Prefs.keepFolders(ctx)) != null
    }

    /**
     * Item zip yang aktif atau menunggu dan sudah mencakup unduhan ini (v0.35.35): link sama, struktur folder sama
     * (kalau [keep] diberikan) dan semua [paths] ada di item itu. Kuncinya link + himpunan file, BUKAN alamat zip:
     * dua catatan untuk unduhan yang sama punya zip beda alamat tapi tetap satu unduhan. File beda dengan link sama
     * bukan duplikat. [paths] kosong tidak pernah dianggap duplikat (tidak ada yang bisa dibandingkan).
     */
    private fun zipDuplicateOf(link: String, paths: Set<String>, keep: Boolean?): PendingDownload? =
        QueueDedup.zipDuplicateOf(inFlight(), ::flightOf, Sessions::sameLink, link, paths, keep) // v0.36.213 (P3): keputusan murni di [QueueDedup]

    /** Toast duplikat yang menyebut nama unduhan dan keadaannya (sedang jalan atau menunggu), bukan sekadar "duplikat". */
    private fun toastZipDuplicate(p: PendingDownload) {
        val running = DownloadHub.activeItems.value.values.any { it.pending === p }
        val name = p.label.ifBlank { ctx.getString(R.string.queue_unnamed) }
        val res = if (running) R.string.queue_dup_link_running else R.string.queue_dup_link_waiting
        say(ctx.getString(res, name), long = true)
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
        workScope.launch {
            val removed = withContext(Dispatchers.IO) {
                var n = 0
                for (s in Sessions.load(ctx)) {
                    if (s.folder) continue
                    val uri = Uri.parse(s.zipUri)
                    if (inQueue(uri, s.link, false)) continue
                    if (probe.exactSizeOf(uri) != 0L) continue
                    val deleted = try {
                        DocumentsContract.deleteDocument(resolver, uri)
                    } catch (_: Exception) {
                        false
                    }
                    if (deleted) {
                        Sessions.remove(ctx, s.zipUri)
                        n++
                    }
                }
                n
            }
            if (removed > 0) onSessionsChanged()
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
        val curLink = ctx?.link ?: checkState.currentLink
        // v0.35.35: pintu terakhir mode zip (ketuk dua kali cepat, atau dua pintu sekaligus): link dan file sudah tercakup
        // item lain, jadi zip kosong yang baru dibuat pemilih dibuang. Coba ulang sebagian (retry bukan full) tidak dicek.
        if (!toFolder && (retry == null || retry.full)) {
            val dup = zipDuplicateOf(curLink, info.files.mapTo(HashSet()) { it.path }, Prefs.keepFolders(this.ctx))
            if (dup != null) {
                retryState.autoMerge = null
                probe.discardEmptyZip(uri)
                toastZipDuplicate(dup)
                return
            }
        }
        // v0.35.15: Download yang sama ke folder yang sama tidak ditumpuk di antrean (zip: lokasi selalu baru, tidak dicek)
        if (toFolder && inQueue(uri, curLink, true, info.files.mapTo(HashSet()) { it.path }, Prefs.keepFolders(this.ctx))) {
            say(R.string.queue_duplicate)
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
        val session = if (!toFolder) {
            zipSessionOf(uri, info, retry, ctx)
        } else {
            Prefs.setLastFolder(this.ctx, uri.toString())
            // coba ulang folder hanya membawa file yang gagal: daftar lengkapnya tidak ditimpa
            if (items == null) folderSessionOf(uri, info, ctx) else null
        }
        onSessionsChanged()
        val finalName = retryState.autoMerge?.takeIf { it.first == uri }?.second
        retryState.autoMerge = null
        // v0.35.14 (Fase 5b): masuk antrean; service mengambilnya satu per satu. Lokasi simpan sudah dipilih di sini
        // coba ulang membawa bahan share lamanya sendiri: link dan judul diambil dari catatannya, bukan dari Cek terakhir
        val prev = if (retry != null && !retry.full) Sessions.find(this.ctx, retry.source.toString(), null) else null
        val link = prev?.link ?: curLink
        val label = info.title.ifBlank { prev?.title.orEmpty().ifBlank { probe.displayNameOf(uri).orEmpty() } }
        // v0.36.120: file link langsung masuk ke jalur paling lengang saat ini (sama seperti dari browser mini), bukan ke jalur
        // utama yang diwarisi dari catatan sesi. Dua HLS yang disambung lewat Lanjutkan jadi jalan bersamaan. TeraBox dan Drive
        // tetap satu jalur per sumber.
        var pendInfo = info
        var pendItems = items
        if (DirectLanes.allDirect(info.files)) {
            val lane = DirectLanes.pick(this.ctx)
            pendInfo = info.copy(files = info.files.map { it.copy(source = lane) })
            pendItems = items?.map { FailedFile(it.name, it.file.copy(source = lane), it.reason) }
        }
        val pending = PendingDownload(
            pendInfo, uri, wifiOnly, Prefs.keepFolders(this.ctx), retry, toFolder, pendItems, finalName,
            smallFirst = Prefs.smallFirst(this.ctx), link = link, label = label, convertMp4 = convertMp4, nameClash = clash,
        )
        // v0.36.185 (Fase 2b): catat sesi + masuk antrean + nyalakan service lewat satu pintu
        val res = DownloadLauncher.submit(this.ctx, pending, session, retryDone = retry)
        val out = res.outcome
        if (out is DownloadLauncher.Outcome.Queued) {
            say(this.ctx.getString(R.string.queue_added, out.waiting))
        }
        if (res.serviceDenied) {
            say("Buka DumulBungkus untuk memulai unduhan di antrean", long = true)
        }
    }

    /**
     * Catatan unduhan zip ini supaya "Lanjutkan dari zip lama" mengenalinya tanpa Cek dan memilih file lagi. Ditulis oleh
     * [DownloadLauncher.submit] (v0.36.185); null kalau menyusunnya gagal.
     */
    private fun zipSessionOf(uri: Uri, info: ShareInfo, retry: RetryPlan?, ctx: ResumeCtx?): DlSession? {
        // coba ulang biasa hanya membawa file yang gagal: daftar lengkapnya diwarisi dari catatan zip lama
        val prev = retry?.let { Sessions.find(this.ctx, it.source.toString(), null) }
        val full = retry == null || retry.full
        val paths = if (full || prev == null) info.files.map { it.path } else prev.paths
        val link = if (full) (ctx?.link ?: checkState.currentLink) else prev?.link ?: checkState.currentLink
        val keep = if (full) Prefs.keepFolders(this.ctx) else prev?.keepFolders ?: Prefs.keepFolders(this.ctx)
        val title = when {
            retry == null -> info.title
            retry.full -> ctx?.title ?: checkState.check.value.info?.title.orEmpty()
            else -> prev?.title.orEmpty()
        }
        return runCatching {
            DlSession(uri.toString(), probe.displayNameOf(uri).orEmpty(), link, title, paths, keep, System.currentTimeMillis())
        }.getOrNull()
    }

    /** Catatan unduhan mode folder supaya bisa dilanjutkan dari kartu Data (Cek link, centang file, unduh ke folder yang sama). */
    private fun folderSessionOf(tree: Uri, info: ShareInfo, ctx: ResumeCtx?): DlSession? =
        runCatching {
            val name = DocumentFile.fromTreeUri(this.ctx, tree)?.name.orEmpty()
            DlSession(
                zipUri = tree.toString(),
                zipName = name,
                link = ctx?.link ?: checkState.currentLink,
                title = info.title,
                paths = info.files.map { it.path },
                keepFolders = Prefs.keepFolders(this.ctx),
                time = System.currentTimeMillis(),
                folder = true,
            )
        }.getOrNull()

    // ---------- bantuan ----------

    companion object {
        /** Penyapu zip 0B sudah jalan di proses ini (v0.35.17). */
        @Volatile
        private var swept = false
    }
}
