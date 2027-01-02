package app.dumulbungkus.download

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import app.dumulbungkus.R
import app.dumulbungkus.core.ShareInfo
import app.dumulbungkus.extract.DirectLanes
import app.dumulbungkus.storage.DlSession
import app.dumulbungkus.storage.Prefs
import app.dumulbungkus.storage.SafPerms
import app.dumulbungkus.storage.Sessions

/**
 * v0.36.320 (bedah [DownloadFlow] batch 8): pintu terakhir sebelum antre (penjaga duplikat, izin SAF, catatan sesi,
 * pilihan jalur, rakit [PendingDownload]) dipindah verbatim dari [DownloadFlow]. Dipanggil hanya dari [BeginGate] lewat
 * lambda di [DownloadFlow]. Rakitan [PendingDownload] alur Beranda sekarang ada di sini (lihat `DownloadLauncherTest`).
 */
internal class SubmitFlow(
    private val ctx: Context,
    private val probe: TargetProbe,
    private val queue: QueueControl,
    private val retryState: RetryState,
    private val onNotice: (text: CharSequence, long: Boolean) -> Unit,
    private val onSessionsChanged: () -> Unit,
    private val onQueued: () -> Unit = {}, // v0.36.829: unduhan diterima antrean, host pindah ke tab Antrean
) {
    private fun say(res: Int, long: Boolean = false) = onNotice(ctx.getText(res), long)

    private fun say(text: String, long: Boolean = false) = onNotice(text, long)

    // ---------- mulai unduhan ----------

    fun launch(
        uri: Uri,
        info: ShareInfo,
        wifiOnly: Boolean,
        retry: RetryPlan? = null,
        toFolder: Boolean = false,
        items: List<FailedFile>? = null,
        ctx: ResumeCtx? = null,
        convertMp4: Boolean = true,
        clash: NameClash? = null,
        retryDone: RetryPlan? = null, // v0.36.344: kartu Unduh penuh ulang, bukan bahan gabungan
        checkIncognito: Boolean = false, // v0.36.653: ditangkap sebelum dialog, bukan dibaca ulang dari Cek
    ) {
        // v0.36.655: link hanya dari identitas beku unduhan ini (ctx/rencana), tidak pernah Cek Beranda sekarang
        val curLink = ctx?.link?.ifBlank { null } ?: retry?.link?.ifBlank { null } ?: retryDone?.link?.ifBlank { null } ?: ""
        // v0.35.35: pintu terakhir mode zip (ketuk dua kali cepat, atau dua pintu sekaligus): link dan file sudah tercakup
        // item lain, jadi zip kosong yang baru dibuat pemilih dibuang. Coba ulang sebagian (retry bukan full) tidak dicek.
        if (!toFolder && (retry == null || retry.full)) {
            val dup = queue.zipDuplicateOf(curLink, info.files.mapTo(HashSet()) { it.path }, Prefs.keepFolders(this.ctx))
            if (dup != null) {
                if (retryState.autoMerge?.first == uri) retryState.autoMerge = null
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
        // v0.36.629: lewat SafPerms supaya izin lama yang tidak dirujuk dilepas sebelum kuota Android penuh;
        // sumber gabungan + antrean yang berjalan tidak boleh ikut terlepas
        val keep = DownloadHub.keepUris(listOfNotNull(retry?.source?.toString()))
        SafPerms.take(
            this.ctx, uri,
            Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION, keep,
        )
        // v0.36.634/653/655: flag yang sampai sini sudah identitas beku unduhan ini (StartFlow/dialog), bukan
        // Cek Beranda sekarang. Lanjutkan catatan biasa membawa false; Lanjutkan zip lama dari centangan Grab
        // penyamaran membawa true lewat rencana+ctx beku, jadi sama-sama tidak menulis sesi/folder terakhir.
        val incognito = DownloadHub.submitIncognito(retry?.incognito, retryDone?.incognito, checkIncognito)
        val session = if (incognito) {
            null
        } else if (!toFolder) {
            zipSessionOf(uri, info, retry, ctx, curLink)
        } else {
            Prefs.setLastFolder(this.ctx, uri.toString())
            // coba ulang folder hanya membawa file yang gagal: daftar lengkapnya tidak ditimpa
            if (items == null) folderSessionOf(uri, info, curLink) else null
        }
        onSessionsChanged()
        val finalName = retryState.autoMerge?.takeIf { it.first == uri }?.second
        if (retryState.autoMerge?.first == uri) retryState.autoMerge = null
        // v0.35.14 (Fase 5b): masuk antrean; service mengambilnya satu per satu. Lokasi simpan sudah dipilih di sini
        // coba ulang membawa bahan share lamanya sendiri: link dan judul diambil dari catatannya, bukan dari Cek terakhir
        val prev = if (!incognito && retry != null && !retry.full) Sessions.find(this.ctx, retry.source.toString(), null) else null
        val link = prev?.link ?: retry?.link?.ifBlank { null } ?: retryDone?.link?.ifBlank { null } ?: curLink
        val label = info.title.ifBlank {
            prev?.title.orEmpty().ifBlank { retry?.title.orEmpty().ifBlank { probe.displayNameOf(uri).orEmpty() } }
        }
        // v0.36.120: file link langsung masuk ke jalur paling lengang saat ini (sama seperti dari browser mini), bukan ke jalur
        // utama yang diwarisi dari catatan sesi. Dua HLS yang disambung lewat Lanjutkan jadi jalan bersamaan. TeraBox dan Drive
        // tetap satu jalur per sumber.
        var pendInfo = info
        var pendItems = items
        if (DirectLanes.allDirect(info.files)) {
            val lane = DirectLanePick.pick(this.ctx, lanjutan = ctx?.lanjutan == true || retry != null)
            pendInfo = info.copy(files = info.files.map { it.copy(source = lane) })
            pendItems = items?.map { FailedFile(it.name, it.file.copy(source = lane), it.reason) }
        }
        // v0.36.634: [PendingDownload.merge] khusus zip. Coba ulang folder membawa [retry] hanya untuk tanda penyamaran dan
        // link; kalau ikut jadi merge, foldernya dianggap "zip lama" (label gabungan + toast gagal zip lama).
        val merge = retry?.takeIf { !toFolder }
        val pending = PendingDownload(
            pendInfo, uri, wifiOnly, Prefs.keepFolders(this.ctx), merge, toFolder, pendItems, finalName,
            smallFirst = Prefs.smallFirst(this.ctx), link = link, label = label, convertMp4 = convertMp4, nameClash = clash,
            ledger = !incognito, // v0.36.634: header memori + tanpa ledger/sesi/penanda persisten
        )
        // v0.36.185 (Fase 2b): catat sesi + masuk antrean + nyalakan service lewat satu pintu
        val res = DownloadLauncher.submit(this.ctx, pending, session, retryDone = retry ?: retryDone)
        val out = res.outcome
        if (out is DownloadLauncher.Outcome.Queued) {
            say(this.ctx.getString(R.string.queue_added, out.waiting))
        }
        if (out is DownloadLauncher.Outcome.Duplicate) {
            // v0.36.563 (H6): nama tujuan yang sama di folder yang sama sedang ditulis unduhan lain
            say(R.string.queue_duplicate)
            // v0.36.818: zip kosong baru dari pemilih dibuang, kecuali itu justru zip yang sedang dipakai antrean
            if (!toFolder && DownloadHub.busyZips().none { DownloadLauncher.zipKey(Uri.parse(it)) == DownloadLauncher.zipKey(uri) }) {
                probe.discardEmptyZip(uri)
            }
        }
        if (out !is DownloadLauncher.Outcome.Duplicate) onQueued()
        if (res.serviceDenied) {
            say("Buka DumulBungkus untuk memulai unduhan di antrean", long = true)
        }
    }

    /**
     * Catatan unduhan zip ini supaya "Lanjutkan dari zip lama" mengenalinya tanpa Cek dan memilih file lagi. Ditulis oleh
     * [DownloadLauncher.submit] (v0.36.185); null kalau menyusunnya gagal.
     */
    private fun zipSessionOf(uri: Uri, info: ShareInfo, retry: RetryPlan?, ctx: ResumeCtx?, frozenLink: String): DlSession? {
        // coba ulang biasa hanya membawa file yang gagal: daftar lengkapnya diwarisi dari catatan zip lama
        val prev = retry?.takeIf { !it.incognito }?.let { Sessions.find(this.ctx, it.source.toString(), null) }
        val full = retry == null || retry.full
        val paths = if (full || prev == null) info.files.map { it.path } else prev.paths
        // v0.36.655: link/judul sesi dari identitas beku unduhan ini, tidak pernah Cek Beranda saat dialog dijawab
        val link = if (full) frozenLink else prev?.link ?: retry?.link?.ifBlank { null } ?: frozenLink
        val keep = if (full) Prefs.keepFolders(this.ctx) else prev?.keepFolders ?: Prefs.keepFolders(this.ctx)
        val title = when {
            retry == null -> info.title
            retry.full -> ctx?.title ?: retry.title.ifBlank { info.title }
            else -> prev?.title.orEmpty()
        }
        return runCatching {
            DlSession(uri.toString(), probe.displayNameOf(uri).orEmpty(), link, title, paths, keep, System.currentTimeMillis())
        }.getOrNull()
    }

    /** Catatan unduhan mode folder supaya bisa dilanjutkan dari kartu Data (Cek link, centang file, unduh ke folder yang sama). */
    private fun folderSessionOf(tree: Uri, info: ShareInfo, frozenLink: String): DlSession? =
        runCatching {
            val name = DocumentFile.fromTreeUri(this.ctx, tree)?.name.orEmpty()
            DlSession(
                zipUri = tree.toString(),
                zipName = name,
                link = frozenLink,
                title = info.title,
                paths = info.files.map { it.path },
                keepFolders = Prefs.keepFolders(this.ctx),
                time = System.currentTimeMillis(),
                folder = true,
            )
        }.getOrNull()
}
