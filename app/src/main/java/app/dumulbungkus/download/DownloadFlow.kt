package app.dumulbungkus.download

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.documentfile.provider.DocumentFile
import app.dumulbungkus.R
import app.dumulbungkus.extract.DirectLanes
import app.dumulbungkus.extract.ShareInfo
import app.dumulbungkus.storage.DlSession
import app.dumulbungkus.storage.Prefs
import app.dumulbungkus.storage.ResumeRequest
import app.dumulbungkus.storage.Sessions
import app.dumulbungkus.ui.CheckUi
import app.dumulbungkus.ui.PendingDialog
import app.dumulbungkus.ui.ResumeCtx
import app.dumulbungkus.ui.ResumeJob
import app.dumulbungkus.ui.ResumeUi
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

    private val oldZips = OldZipCleanup(ctx, probe, dialogs, workScope, onNotice, onSessionsChanged)

    private val queue = QueueControl(ctx, probe, dialogs, checkState, workScope, onNotice, onSessionsChanged)

    private val autoZip = AutoZipFlow(
        ctx, probe, prepare, retryState, resumeState, checkState, uiScope, onNotice,
        ::ignoreWhileChecking, ::startZip, ::retryZipName,
    )

    private val folderResume = ResumeFolder(
        ctx, probe, dialogs, retryState, resumeState, checkState, uiScope, askThenPick, pickOldZip, goHome,
        onNotice, onSessionsChanged, ::redoZipName, ::retryZipName,
    )

    private val gate = BeginGate(
        ctx, probe, dialogs, prepare, retryState, uiScope,
    ) { uri, info, wifiOnly, retry, toFolder, items, rctx, convertMp4, clash ->
        launch(uri, info, wifiOnly, retry, toFolder, items, rctx, convertMp4, clash)
    }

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
                    gate.begin(uri, info, merge, ctx = ctx)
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

    // ---------- zip di folder zip tersimpan: lihat [AutoZipFlow] (v0.36.313) ----------

    fun startZipAuto(pick: () -> Unit) = autoZip.startZipAuto(pick)

    fun startZipRetryAuto(fallback: () -> Unit) = autoZip.startZipRetryAuto(fallback)

    fun onZipFolderPicked(tree: Uri) = autoZip.onZipFolderPicked(tree)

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
            gate.begin(plan.source, info, toFolder = true, items = plan.failed)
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
                    gate.begin(tree, info, toFolder = true, ctx = ctx)
                    return@launch
                }
                val needed = withContext(Dispatchers.IO) { probe.remainingBytes(tree, info, ctx?.link ?: checkState.currentLink) }?.plus(reserve) ?: total
                if (free >= needed) {
                    gate.begin(tree, info, toFolder = true, ctx = ctx)
                } else {
                    dialogs.offer(PendingDialog.Space(tree, info, null, needed, free, toFolder = true, ctx = ctx)) // v0.36.166
                }
            } finally {
                prepare.end(pid)
            }
        }
    }

    // ---------- gerbang dialog sebelum antre: lihat [BeginGate] (v0.36.314) ----------

    fun clashChoose(d: PendingDialog.Clash, choice: NameClash) = gate.clashChoose(d, choice)

    fun clashCancel(d: PendingDialog.Clash) = gate.clashCancel(d)

    fun spaceContinue(d: PendingDialog.Space) = gate.spaceContinue(d)

    fun spaceCancel(d: PendingDialog.Space) = gate.spaceCancel(d)

    fun wifiChoose(d: PendingDialog.Wifi, wifiOnly: Boolean) = gate.wifiChoose(d, wifiOnly)

    fun mp4Choose(d: PendingDialog.Mp4, convert: Boolean) = gate.mp4Choose(d, convert)

    fun mp4Cancel(d: PendingDialog.Mp4) = gate.mp4Cancel(d)

    fun wifiCancel(d: PendingDialog.Wifi) = gate.wifiCancel(d)

    // ---------- zip lama setelah coba ulang ----------

    /** Zip lama setelah coba ulang; aturannya ada di [OldZipCleanup] (dipindah v0.36.310). */
    fun onFinished(r: ResultItem) = oldZips.onFinished(r)

    fun oldZipDelete(d: PendingDialog.OldZip) = oldZips.delete(d)

    fun oldZipAlways(d: PendingDialog.OldZip) = oldZips.always(d)

    fun oldZipKeep() = oldZips.keep()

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
        if (queue.inQueue(old, s.link, s.folder)) {
            say(R.string.queue_duplicate)
            return
        }
        // v0.35.35: catatan lain untuk link dan file yang sama sudah jalan atau antre (alamat zipnya beda): satu unduhan saja
        if (!s.folder) {
            queue.zipDuplicateOf(s.link, s.paths.toHashSet(), s.keepFolders)?.let {
                queue.toastZipDuplicate(it)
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
            if (hasSelection) folderResume.continueResume(old) else dialogs.current = PendingDialog.UnknownZip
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
            1 -> folderResume.continueResume(d.old)
            else -> {
                checkState.selectOnly(d.session.paths, add = true)
                folderResume.continueResume(d.old, d.session.keepFolders)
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
            folderResume.applyKeepFromSession(session.keepFolders)
            if (Prefs.keepFolders(this.ctx) != keepBefore) checkState.rescan()
            resumeState.resumeUi = ResumeUi.CheckingFolder(u.req, ctx)
        } else {
            resumeState.resumeUi = null
            folderResume.continueResume(u.req.old, session.keepFolders, ctx)
        }
    }

    // ---------- Lanjutkan bagian folder + rencana: lihat [ResumeFolder] (v0.36.315) ----------

    suspend fun runFolderSummary(u: ResumeUi.CheckingFolder) = folderResume.runFolderSummary(u)

    fun resumeFolderGo(d: PendingDialog.ResumeFolder) = folderResume.resumeFolderGo(d)

    fun resumeFolderReselect(d: PendingDialog.ResumeFolder) = folderResume.resumeFolderReselect(d)

    fun resumeFolderPickOther(d: PendingDialog.ResumeFolder) = folderResume.resumeFolderPickOther(d)

    fun resumeGonePick() = folderResume.resumeGonePick()

    fun resumeGoneRemove(d: PendingDialog.ResumeGone) = folderResume.resumeGoneRemove(d)

    fun structureUseZip(d: PendingDialog.Structure) = folderResume.structureUseZip(d)

    fun structureKeepNow(d: PendingDialog.Structure) = folderResume.structureKeepNow(d)

    /** Batal di kartu "Menyiapkan unduhan": hentikan persiapan; yang belum masuk antrean tidak meninggalkan apa pun (v0.35.55). */
    fun prepareCancel() {
        val p = prepare.current ?: return
        prepare.end(p.id)
        p.job?.cancel()
    }

    // ---------- batal unduhan aktif, antrean, penjaga duplikat: lihat [QueueControl] (v0.36.311) ----------

    fun askCancel(itemId: Long? = null) = queue.askCancel(itemId)

    fun cancelActive(d: PendingDialog.CancelActive, keep: Boolean) = queue.cancelActive(d, keep)

    fun removeQueued(id: Long) = queue.removeQueued(id)

    fun clearQueued() = queue.clearQueued()

    fun isZipDuplicate(): Boolean = queue.isZipDuplicate()

    fun sweepEmptyZips() = queue.sweepEmptyZips()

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
            val dup = queue.zipDuplicateOf(curLink, info.files.mapTo(HashSet()) { it.path }, Prefs.keepFolders(this.ctx))
            if (dup != null) {
                retryState.autoMerge = null
                probe.discardEmptyZip(uri)
                queue.toastZipDuplicate(dup)
                return
            }
        }
        // v0.35.15: Download yang sama ke folder yang sama tidak ditumpuk di antrean (zip: lokasi selalu baru, tidak dicek)
        if (toFolder && queue.inQueue(uri, curLink, true, info.files.mapTo(HashSet()) { it.path }, Prefs.keepFolders(this.ctx))) {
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
}
