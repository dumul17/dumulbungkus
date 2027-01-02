package app.dumulbungkus.download

import android.content.Context
import android.content.Intent
import android.net.Uri
import app.dumulbungkus.R
import app.dumulbungkus.storage.DlSession
import app.dumulbungkus.storage.Prefs
import app.dumulbungkus.storage.ResumeRequest
import app.dumulbungkus.storage.SafPerms
import app.dumulbungkus.storage.Sessions
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * v0.36.316 (bedah [DownloadFlow] batch 6): pintu masuk Lanjutkan (zip lama, catatan unduhan, pilihan daftar file) dan
 * penanganan hasil Cek dipindah verbatim dari [DownloadFlow]. Pintu publik di [DownloadFlow] tetap sebagai penerus, jadi
 * pemanggil di layar tidak berubah. [startAutoResume] `internal` karena `redoFull` masih di [DownloadFlow];
 * `dismissDialog` sengaja tetap di sana (dipakai semua dialog, bukan urusan Lanjutkan).
 */
internal class ResumeFlow(
    private val ctx: Context,
    private val probe: TargetProbe,
    private val dialogs: DialogSlot,
    private val resumeState: ResumeState,
    private val checkState: CheckState,
    private val uiScope: CoroutineScope,
    private val queue: QueueControl,
    private val folderResume: ResumeFolder,
    private val pickOldZip: () -> Unit,
    private val goHome: () -> Unit,
    private val onNotice: (text: CharSequence, long: Boolean) -> Unit,
    private val ignoreWhileChecking: () -> Boolean,
) {
    private fun say(res: Int, long: Boolean = false) = onNotice(ctx.getText(res), long)

    private fun say(text: String, long: Boolean = false) = onNotice(text, long)

    // ---------- lanjutkan dari zip lama (6c) ----------

    /** Tombol Lanjutkan dari zip lama: jelaskan dulu; pemilih zip dibuka dari dialognya. */
    fun showResumeIntro() {
        if (DownloadHub.isRunning) return
        dialogs.offer(PendingDialog.ResumeIntro) // v0.36.661: antre, tidak menimpa dialog lain
    }

    fun resumeIntroPick() {
        dialogs.current = null
        pickOldZip()
    }

    /** Zip lama sudah dipilih: simpan izinnya, pastikan benar zip, lalu tentukan daftar file yang dilanjutkan. */
    fun onOldZipPicked(old: Uri) {
        // v0.36.629: SafPerms (kuota izin persisten); penyedia yang menolak tulis dicoba baca saja seperti dulu
        val keep = DownloadHub.keepUris()
        if (!SafPerms.take(ctx, old, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION, keep)) {
            SafPerms.take(ctx, old, Intent.FLAG_GRANT_READ_URI_PERMISSION, keep)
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
                dialogs.offer(PendingDialog.ResumeGone(s)) // v0.36.661: hasil async, tidak menimpa dialog lain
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
            if (hasSelection) folderResume.continueResume(old) else dialogs.offer(PendingDialog.UnknownZip) // v0.36.661
            return
        }
        if (!hasSelection) {
            dialogs.offer(PendingDialog.ResumeKnown(old, session)) // v0.36.661
            return
        }
        val both = if (Sessions.sameLink(session.link, checkState.currentLink)) checkState.unionCount(session.paths) else null
        // v0.36.655: bekukan centangan sekarang; Grab/Cek lain selagi dialog menggantung tidak mengganti identitasnya
        val frozen = checkState.selectedInfo()?.let {
            ResumeCtx(checkState.currentLink, it, it.title, checkState.incognito, lanjutan = true)
        }
        dialogs.offer(PendingDialog.ResumeChoice(old, session, checkState.selectedCount, both, frozen)) // v0.36.661
    }

    fun resumeKnownGo(d: PendingDialog.ResumeKnown) {
        dialogs.current = null
        startAutoResume(d.old, d.session)
    }

    /**
     * Dialog zip dikenal: pilih ulang file (v0.36.816, paritas mode folder yang sudah
     * punya Pilih ulang). File catatan dicentang di Beranda, user menambah/mengurangi,
     * lalu Download melanjutkan ke zip lama ini ([continueResumeZip]).
     */
    fun resumeKnownReselect(d: PendingDialog.ResumeKnown) {
        dialogs.current = null
        val req = ResumeRequest(d.old, d.session)
        val c = checkState.check.value
        resumeState.reselectFolder = d.session.zipName.ifEmpty { "-" }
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

    /** Download sesudah Pilih ulang zip: rencana dari centangan sekarang, struktur mengikuti zip lama. */
    fun continueResumeZip(old: Uri, session: DlSession) {
        // selagi memilih ulang, zip ini bisa sudah masuk antrean lewat pintu lain
        if (queue.inQueue(old, session.link, false)) {
            say(R.string.queue_duplicate)
            return
        }
        val info = checkState.selectedInfo() ?: return
        val frozen = ResumeCtx(checkState.currentLink, info, info.title, checkState.incognito, lanjutan = true)
        folderResume.continueResume(old, session.keepFolders, frozen)
    }

    /** [which]: 0 = daftar lama, 1 = centangan sekarang, 2 = gabungan. */
    fun resumeChoose(d: PendingDialog.ResumeChoice, which: Int) {
        dialogs.current = null
        when (which) {
            0 -> startAutoResume(d.old, d.session)
            1 -> folderResume.continueResume(d.old, ctx = d.ctx)
            else -> {
                // v0.36.655: gabungan dari info beku dialog, bukan pohon Cek yang mungkin sudah link lain
                val frozen = d.ctx
                val union = frozen?.let {
                    ResumeCtx(it.link, DownloadHub.unionInfo(it.info, d.session.paths), it.title, it.incognito, lanjutan = true)
                }
                folderResume.continueResume(d.old, d.session.keepFolders, union)
            }
        }
    }

    /**
     * Pakai daftar dari catatan. v0.35.50 (ResumeJob): Cek link catatan dikerjakan [MainViewModel.startResumeJob] lepas
     * dari Cek dan centangan Beranda (tidak pindah tab, pilihan user di Beranda tidak ditimpa); panel proses tampil di
     * tab mana pun ([ResumePanelHost]) dan kelanjutannya digerakkan layar induk lewat [onResumeChecked].
     */
    internal fun startAutoResume(old: Uri, session: DlSession) {
        if (resumeState.resumeUi != null) return
        val c = checkState.check.value
        // hasil Cek Beranda untuk link yang sama sudah ada: dipakai langsung, tanpa Cek ulang
        // v0.36.655: hasil Cek Grab penyamaran tidak dipakai ulang untuk Lanjutkan catatan biasa (header memori
        // penyamaran tidak boleh masuk pesanan tercatat); Cek ulang link catatan sebagai profil biasa
        val known = c.info?.takeIf { !c.loading && !checkState.incognito && Sessions.sameLink(session.link, checkState.currentLink) }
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
                    // v0.36.655 r2: Grab penyamaran link sama yang masuk selagi verifikasi web menunggu
                    // tidak boleh jadi bahan Lanjutkan catatan biasa; Cek ulang sebagai profil biasa
                    if (Sessions.sameLink(req.session.link, checkState.currentLink)) {
                        resumeState.startResumeJob(req, c.info.takeIf { !checkState.incognito })
                    }
                }
                c.error != null && !c.needsWeb && !c.loading -> resumeState.pendingResume = null // Cek gagal: pesannya sudah tampil
            }
        }
        val re = resumeState.pendingReselect ?: return
        when {
            c.info != null && !c.loading -> {
                resumeState.pendingReselect = null
                if (!checkState.incognito && Sessions.sameLink(re.session.link, checkState.currentLink)) {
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
}
