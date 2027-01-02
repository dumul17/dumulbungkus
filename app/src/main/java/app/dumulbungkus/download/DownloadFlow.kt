package app.dumulbungkus.download

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.content.ContextCompat
import app.dumulbungkus.R
import app.dumulbungkus.storage.DlSession
import kotlinx.coroutines.CoroutineScope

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
    private val onQueued: () -> Unit = {},
) {

    /** Pesan singkat lewat [onNotice]; teks dari resource dibaca dengan `getText` (sama seperti `Toast.makeText(ctx, resId, ...)` dulu). */
    private fun say(res: Int, long: Boolean = false) = onNotice(ctx.getText(res), long)

    private fun say(text: String, long: Boolean = false) = onNotice(text, long)

    /** v0.36.211 (Fase 3, murnikan DownloadFlow, P1): probe SAF/ContentResolver pindah ke [TargetProbe]; alur ini tinggal memanggilnya. */
    private val probe = TargetProbe(ctx)

    private val oldZips = OldZipCleanup(ctx, probe, dialogs, workScope, onNotice, onSessionsChanged)

    private val queue = QueueControl(ctx, probe, dialogs, checkState, workScope, onNotice, onSessionsChanged)

    private val autoZip = AutoZipFlow(
        ctx, probe, prepare, retryState, resumeState, checkState, uiScope, onNotice,
        ::ignoreWhileChecking, ::startZipCaptured, ::retryZipName,
    )

    private val folderResume = ResumeFolder(
        ctx, probe, dialogs, retryState, resumeState, checkState, uiScope, askThenPick, pickOldZip, goHome,
        onNotice, onSessionsChanged, ::redoZipName, ::retryZipName,
    )

    private val submit = SubmitFlow(ctx, probe, queue, retryState, onNotice, onSessionsChanged, onQueued)

    private val gate = BeginGate(
        ctx, probe, dialogs, prepare, retryState, uiScope,
    ) { uri, info, wifiOnly, retry, toFolder, items, rctx, convertMp4, clash, retryDone, incognito ->
        submit.launch(uri, info, wifiOnly, retry, toFolder, items, rctx, convertMp4, clash, retryDone, incognito)
    }

    private val resume = ResumeFlow(
        ctx, probe, dialogs, resumeState, checkState, uiScope, queue, folderResume, pickOldZip, goHome, onNotice,
        ::ignoreWhileChecking,
    )

    private val start = StartFlow(
        ctx, probe, dialogs, prepare, retryState, resumeState, checkState, uiScope, onNotice,
        ::ignoreWhileChecking, gate, resume,
    )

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

    // ---------- mulai unduhan + coba ulang: lihat [StartFlow] (v0.36.318) ----------

    fun startZip(uri: Uri) = start.startZip(uri)

    /** v0.36.655 r2: jalan AutoZip membawa identitas tangkapannya sendiri, bukan membaca slot bersama. */
    private fun startZipCaptured(uri: Uri, mine: CapturedStart) = start.startZip(uri, mine)

    fun startFolderAt(saved: Uri?, pick: () -> Unit) = start.startFolderAt(saved, pick)

    fun startFolderRetry(plan: RetryPlan) = start.startFolderRetry(plan)

    fun redoZipName(name: String): String = start.redoZipName(name)

    fun redoFull(plan: RetryPlan) = start.redoFull(plan)

    fun retryZipName(source: Uri): String = start.retryZipName(source)

    fun startFolder(tree: Uri) = start.startFolder(tree)

    // ---------- zip di folder zip tersimpan: lihat [AutoZipFlow] (v0.36.313) ----------

    fun startZipAuto(pick: () -> Unit) = autoZip.startZipAuto(pick)

    fun startZipRetryAuto(fallback: () -> Unit) = autoZip.startZipRetryAuto(fallback)

    fun onZipFolderPicked(tree: Uri) = autoZip.onZipFolderPicked(tree)

    // ---------- gerbang dialog sebelum antre: lihat [BeginGate] (v0.36.314) ----------

    fun clashChoose(d: PendingDialog.Clash, choice: NameClash) = gate.clashChoose(d, choice)

    fun clashCancel(d: PendingDialog.Clash) = gate.clashCancel(d)

    fun rootChoose(d: PendingDialog.RootClash, skip: Boolean) = gate.rootChoose(d, skip)

    fun rootCancel(d: PendingDialog.RootClash) = gate.rootCancel(d)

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

    // ---------- Lanjutkan: pintu masuk + hasil Cek, lihat [ResumeFlow] (v0.36.316) ----------

    fun showResumeIntro() = resume.showResumeIntro()

    fun resumeIntroPick() = resume.resumeIntroPick()

    fun onOldZipPicked(old: Uri) = resume.onOldZipPicked(old)

    fun resumeFromSession(s: DlSession) = resume.resumeFromSession(s)

    fun resumeKnownGo(d: PendingDialog.ResumeKnown) = resume.resumeKnownGo(d)
    fun resumeKnownReselect(d: PendingDialog.ResumeKnown) = resume.resumeKnownReselect(d)
    fun continueResumeZip(old: Uri, session: DlSession) = resume.continueResumeZip(old, session)

    fun resumeChoose(d: PendingDialog.ResumeChoice, which: Int) = resume.resumeChoose(d, which)

    fun resumeCancel() = resume.resumeCancel()

    fun resumeRetry(u: ResumeUi.Failed) = resume.resumeRetry(u)

    fun resumeViaHome(u: ResumeUi.Failed) = resume.resumeViaHome(u)

    fun onCheckChanged(c: CheckUi) = resume.onCheckChanged(c)

    fun onResumeChecked(u: ResumeUi.Checked) = resume.onResumeChecked(u)

    /** Dialog yang hanya punya tombol batal atau OK: kosongkan saja. */
    fun dismissDialog() {
        dialogs.current = null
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
}
