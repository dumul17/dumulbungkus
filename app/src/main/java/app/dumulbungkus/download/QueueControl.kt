package app.dumulbungkus.download

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import app.dumulbungkus.R
import app.dumulbungkus.storage.Prefs
import app.dumulbungkus.storage.Sessions
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * v0.36.311 (bedah [DownloadFlow] batch 2): batal unduhan aktif, urusan antrean, dan penjaga duplikat dipindah verbatim
 * dari [DownloadFlow]. Pintu publik `DownloadFlow.askCancel`/`cancelActive`/`removeQueued`/`clearQueued`/`isZipDuplicate`/
 * `sweepEmptyZips` tetap sebagai penerus, jadi pemanggil (`ComposeHostActivity`, `DownloadDialogs`) tidak berubah.
 * [inQueue]/[zipDuplicateOf]/[toastZipDuplicate] jadi `internal` karena [DownloadFlow.launch] dan Lanjutkan masih memakainya.
 */
internal class QueueControl(
    private val ctx: Context,
    private val probe: TargetProbe,
    private val dialogs: DialogSlot,
    private val checkState: CheckState,
    private val workScope: CoroutineScope,
    private val onNotice: (text: CharSequence, long: Boolean) -> Unit,
    private val onSessionsChanged: () -> Unit,
) {
    private val resolver get() = ctx.contentResolver

    private fun say(text: String, long: Boolean = false) = onNotice(text, long)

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
                if (p.ledger && p.merge?.incognito != true) Sessions.remove(ctx, p.uri.toString()) // v0.36.634
            }
            onSessionsChanged()
        }
    }

    /**
     * Apakah unduhan yang sama sudah berjalan atau menunggu di antrean (v0.35.15)? Mode folder: folder yang sama, link
     * yang sama, dan (kalau [paths] diberikan) semua file baru sudah tercakup di sana. Mode zip: zip itu sendiri sedang
     * ditulis, atau dipakai sebagai zip lama yang digabung, oleh item aktif atau yang menunggu.
     */
    internal fun inQueue(uri: Uri, link: String, folder: Boolean, paths: Set<String>? = null, keep: Boolean? = null): Boolean =
        QueueDedup.inQueue(inFlight(), ::flightOf, Sessions::sameLink, if (folder) uri else DownloadLauncher.zipKey(uri), link, folder, paths, keep) // v0.36.213 (P3): keputusan murni di [QueueDedup]

    /** Pesanan yang sedang berjalan (kalau ada) lalu yang menunggu, urutan antrean (v0.35.25: satu tempat untuk semua penjaga). */
    private fun inFlight(): List<PendingDownload> = DownloadHub.inFlight()

    /** Tampilan ringkas [p] untuk keputusan dedup murni ([QueueDedup]); himpunan file baru dihitung kalau diminta (v0.36.213, P3). */
    private fun flightOf(p: PendingDownload) =
        QueueDedup.Flight(
            p.toFolder, if (p.toFolder) p.uri else DownloadLauncher.zipKey(p.uri), p.merge?.source?.let(DownloadLauncher::zipKey), p.link, p.keepFolders, { p.info.files.mapTo(HashSet()) { it.path } }) { p.targetNames(Prefs.autoMp4(ctx)) }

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
    internal fun zipDuplicateOf(link: String, paths: Set<String>, keep: Boolean?): PendingDownload? =
        QueueDedup.zipDuplicateOf(inFlight(), ::flightOf, Sessions::sameLink, link, paths, keep) // v0.36.213 (P3): keputusan murni di [QueueDedup]

    /** Toast duplikat yang menyebut nama unduhan dan keadaannya (sedang jalan atau menunggu), bukan sekadar "duplikat". */
    internal fun toastZipDuplicate(p: PendingDownload) {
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
                        SafFinal.removed(ctx, uri, mime = "application/zip") // v0.36.630: zip 0B yatim hilang diumumkan
                        Sessions.remove(ctx, s.zipUri)
                        n++
                    }
                }
                n
            }
            if (removed > 0) onSessionsChanged()
        }
    }

    companion object {
        /** Penyapu zip 0B sudah jalan di proses ini (v0.35.17). */
        @Volatile
        private var swept = false
    }
}
