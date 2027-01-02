package app.dumulbungkus.download

import android.content.Context
import android.net.Uri
import android.util.Log
import app.dumulbungkus.R
import app.dumulbungkus.core.ShareInfo
import app.dumulbungkus.core.SubfolderLane
import app.dumulbungkus.storage.Prefs
import app.dumulbungkus.storage.ResumeRequest
import app.dumulbungkus.storage.Sessions
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * v0.36.315 (bedah [DownloadFlow] batch 5): Lanjutkan bagian folder + rencana dipindah verbatim dari [DownloadFlow]:
 * ringkasan folder ([runFolderSummary], [folderSummary]) dan dialognya, zip hilang, [continueResume]/[resumeWithPlan], dan dialog
 * struktur. Pintu publik `DownloadFlow.runFolderSummary`/`resumeFolder*`/`resumeGone*`/`structure*` tetap sebagai penerus,
 * jadi `ComposeHostActivity` dan `DownloadDialogs` tidak berubah. `prepareCancel` sengaja tetap di [DownloadFlow] (urusan
 * kartu persiapan, bukan Lanjutkan). [applyKeepFromSession] dan [continueResume] `internal` karena `onResumeChecked`,
 * `decideResume`, dan `resumeChoose` ada di luar kelas ini (sejak v0.36.316 di [ResumeFlow]).
 *
 * Urutan baca-kosongkan state sekali-pakai dan penetapan `resumeBack`/`forcePickFolder`/`resumeFolder` sebelum
 * [askThenPick] (Back dari pemilih membacanya) dipindah apa adanya. [redoZipName]/[retryZipName] masih milik [DownloadFlow]
 * dan masuk lewat lambda.
 */
internal class ResumeFolder(
    private val ctx: Context,
    private val probe: TargetProbe,
    private val dialogs: DialogSlot,
    private val retryState: RetryState,
    private val resumeState: ResumeState,
    private val checkState: CheckState,
    private val uiScope: CoroutineScope,
    private val askThenPick: () -> Unit,
    private val pickOldZip: () -> Unit,
    private val goHome: () -> Unit,
    private val onNotice: (text: CharSequence, long: Boolean) -> Unit,
    private val onSessionsChanged: () -> Unit,
    private val redoZipName: (String) -> String,
    private val retryZipName: (Uri) -> String,
) {
    private val resolver get() = ctx.contentResolver

    private fun say(res: Int, long: Boolean = false) = onNotice(ctx.getText(res), long)

    private fun say(text: String, long: Boolean = false) = onNotice(text, long)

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
    internal fun applyKeepFromSession(keep: Boolean) {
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
            sink.lane = SubfolderLane.dari(info.files.map { it.source })
            val plan = ZipDownloader().plan(info, keep, reserveReport = false) // v0.36.163: tujuan folder, tanpa cadangan nama laporan
            // v0.35.41: satu query per folder; isi folder yang tidak terbaca jatuh ke FolderSink.has seperti sebelumnya
            val reader = DirReader(ctx, tree, sink.lane)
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
        // v0.36.819: hasil Cek penyamaran tidak dipakai untuk catatan biasa; Cek ulang sebagai profil biasa
        if (c.info != null && !c.loading && !checkState.incognito && Sessions.sameLink(d.session.link, checkState.currentLink)) {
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
    internal fun continueResume(old: Uri, forceKeep: Boolean? = null, ctx: ResumeCtx? = null) {
        // v0.35.50: ctx (ResumeJob) membawa file catatan sendiri; tanpa ctx = centangan Beranda seperti dulu
        val info = ctx?.info ?: checkState.selectedInfo() ?: return
        // v0.36.655 (M3+M4): bekukan link+info+penyamaran satu kesatuan sebelum coroutine/dialog/pemilih.
        // Lanjutkan zip lama dari centangan Grab penyamaran tetap penyamaran (tanpa sesi/ledger), dan Cek lain
        // yang masuk selagi menunggu tidak mengganti link unduhan ini. ctx catatan biasa incognito=false.
        val frozen = ctx ?: ResumeCtx(checkState.currentLink, info, info.title, checkState.incognito)
        if (forceKeep != null) applyKeepFromSession(forceKeep)
        uiScope.launch {
            val dl = ZipDownloader()
            val keep = Prefs.keepFolders(this@ResumeFolder.ctx)
            val plan = dl.plan(info, keep, reserveReport = true)
            if (plan.isEmpty()) return@launch
            if (forceKeep != null) {
                resumeWithPlan(old, plan, frozen)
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
                dialogs.offer(PendingDialog.Structure(old, plan, other, keep, frozen)) // v0.36.166
            } else {
                resumeWithPlan(old, plan, frozen)
            }
        }
    }

    /** Lanjutkan dari zip lama dengan rencana [plan] (nama entry sudah mengikuti setelan struktur folder yang dipilih). */
    private fun resumeWithPlan(old: Uri, plan: List<FailedFile>, ctx: ResumeCtx? = null) {
        // v0.36.655: rencana membawa identitas beku yang sama (link/judul/penyamaran), bukan dibaca ulang dari Cek
        retryState.retryInfo = RetryPlan(
            old, plan, full = true,
            link = ctx?.link.orEmpty(), title = ctx?.title.orEmpty(), incognito = ctx?.incognito == true,
        )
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
}
