package app.dumulbungkus.download

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import androidx.documentfile.provider.DocumentFile
import app.dumulbungkus.core.RemoteFile
import app.dumulbungkus.core.ShareInfo
import app.dumulbungkus.core.SubfolderLane
import app.dumulbungkus.storage.Prefs
import app.dumulbungkus.storage.Sessions
import java.io.FileInputStream

/** Status satu file di folder tujuan (mode folder): utuh (ukuran sama), tinggal sebagian (.part), atau belum ada. */
enum class FileState { DONE, PART, NONE }

/** Isi zip dibanding yang dipilih: cocok semua, sebagian, zip belum selesai ditulis, atau isinya tidak terbaca. */
enum class ZipKind { COMPLETE, PARTIAL, UNFINISHED, UNREADABLE }

/** Hasil pemindaian yang ditampilkan sebagai chip di layar Unduh. */
sealed interface ScanUi {
    /** Tidak ada yang bisa dipindai (lokasi belum diketahui, atau tidak ada zip/folder untuk share ini). */
    object None : ScanUi

    /** Pemindaian masih jalan (hanya ditampilkan kalau lebih lama dari sebentar). */
    object Busy : ScanUi

    /** Mode zip: zip yang cocok sedang ditulis atau akan diganti unduhan di antrean (v0.35.30); isinya tidak dibaca. */
    object Writing : ScanUi

    /** Mode zip: [matched] dari [total] file terpilih ada di zip yang dikenal untuk link ini. */
    class Zip(val kind: ZipKind, val matched: Int, val total: Int) : ScanUi

    /**
     * Mode folder: dari [total] file terpilih, [done] utuh dan [part] sebagian. [states] (kunci: path file di share)
     * memuat semua file yang ukurannya diketahui; [started] = ada file yang utuh atau sebagian di folder itu.
     */
    class Folder(
        val done: Int,
        val part: Int,
        val total: Int,
        val states: Map<String, FileState>,
        val started: Boolean,
    ) : ScanUi
}

/** Hasil mentah pemindaian (belum dibandingkan dengan pilihan file), disimpan supaya centang tidak memicu baca ulang. */
sealed interface ScanRaw {
    object Empty : ScanRaw

    /** Zip yang cocok sedang dipakai unduhan lain (v0.35.30): tidak dibaca, supaya tidak menilai zip yang setengah jadi. */
    object ZipWriting : ScanRaw

    class ZipFound(val read: ZipRead) : ScanRaw

    class FolderFound(val states: Map<String, FileState>) : ScanRaw
}

/**
 * Pemindai v0.31.1: setelah Cek link, lihat zip (mode zip) atau folder tujuan (mode folder) yang sudah dikenal app
 * dan beri tahu apa yang sudah ada, tanpa mengubah apa pun di sana. Hanya lokasi yang diketahui app yang dipindai
 * (folder zip tersimpan, folder tujuan tersimpan, zip di catatan unduhan). Pencocokan hanya nama dan ukuran:
 * "utuh" berarti ukurannya sama, bukan isinya dijamin benar. Blokir: panggil dari thread IO.
 */
object ShareScan {

    /** Hanya dipakai untuk [ZipDownloader.plan] (nama file di tujuan); satu saja supaya tidak membuat klien HTTP tiap centang. */
    private val planner by lazy { ZipDownloader() }

    fun scan(
        ctx: Context,
        info: ShareInfo,
        link: String,
        zipName: String,
        toFolder: Boolean,
        keep: Boolean,
        askZip: Boolean,
        busyZips: Set<String> = emptySet(),
        incognito: Boolean = false,
    ): ScanRaw = try {
        // v0.36.660: chip penyamaran tidak menilai zip/folder artefak biasa (sejalan AutoZip tidak memakainya)
        if (incognito) ScanRaw.Empty
        else if (toFolder) scanFolder(ctx, info, keep) else scanZip(ctx, link, zipName, askZip, keep, busyZips, SubfolderLane.dari(info.files.map { it.source }))
    } catch (_: Exception) {
        ScanRaw.Empty
    }

    /** Bandingkan hasil mentah [raw] dengan file yang sedang dipilih ([sel]). Murah, tanpa baca file. */
    fun summarize(raw: ScanRaw, sel: ShareInfo, keep: Boolean): ScanUi = when (raw) {
        is ScanRaw.Empty -> ScanUi.None
        is ScanRaw.ZipWriting -> ScanUi.Writing
        is ScanRaw.ZipFound -> summarizeZip(raw.read, sel, keep)
        is ScanRaw.FolderFound -> {
            var done = 0
            var part = 0
            var known = 0
            for (f in sel.files) {
                val s = raw.states[f.path] ?: continue
                known++
                if (s == FileState.DONE) done++ else if (s == FileState.PART) part++
            }
            if (known == 0) {
                ScanUi.None
            } else {
                ScanUi.Folder(done, part, sel.files.size, raw.states, raw.states.values.any { it != FileState.NONE })
            }
        }
    }

    private fun summarizeZip(read: ZipRead, sel: ShareInfo, keep: Boolean): ScanUi {
        val plan = planner.plan(sel, keep, reserveReport = true)
        if (plan.isEmpty()) return ScanUi.None
        return when (read) {
            is ZipRead.Listing -> {
                val expected = plan.map { it.name to knownSize(it.file) }
                val n = ZipDirectory.matched(read, expected)
                ScanUi.Zip(if (n == plan.size) ZipKind.COMPLETE else ZipKind.PARTIAL, n, plan.size)
            }
            is ZipRead.Unfinished -> ScanUi.Zip(ZipKind.UNFINISHED, 0, plan.size)
            is ZipRead.Unreadable -> ScanUi.Zip(ZipKind.UNREADABLE, 0, plan.size)
            is ZipRead.NotZip -> ScanUi.None
        }
    }

    private fun knownSize(f: RemoteFile): Long = if (f.sizeUnknown || f.size <= 0L) -1L else f.size

    /**
     * Zip yang dipakai Download berikutnya: di mode folder zip tersimpan, zip bernama [zipName] di folder itu kalau
     * catatan unduhan menunjukkan link yang sama (aturan yang sama dengan memakai ulang zip lama). Kalau lokasi zip
     * ditanyakan tiap kali atau folder zip belum ada, zip terbaru di catatan unduhan untuk link ini yang masih ada.
     */
    private fun scanZip(ctx: Context, link: String, zipName: String, askZip: Boolean, keep: Boolean, busy: Set<String>, lane: String?): ScanRaw {
        val sessions = Sessions.load(ctx).filter { !it.folder }
        val treeStr = Prefs.zipFolder(ctx)
        if (!askZip && treeStr != null) {
            val dir = usableDir(ctx, Uri.parse(treeStr)) ?: return ScanRaw.Empty
            // v0.35.25: zip yang dinilai dipilih oleh ZipTargets, aturan yang sama dengan Download (DownloadFlow.prepareAutoZip)
            val m = ZipTargets.matchLane(dir, lane, zipName, sessions, link, keep) { f ->
                // 0B = zip kosong yang menunggu giliran; zip yang sedang dipakai unduhan lain tidak dibaca (v0.35.30)
                f.length() != 0L && (f.uri.toString() in busy || readZip(ctx, f.uri).let { it != null && it !is ZipRead.NotZip })
            }
            val usable = m.usable ?: return ScanRaw.Empty
            if (usable.uri.toString() in busy) return ScanRaw.ZipWriting
            return ScanRaw.ZipFound(readZip(ctx, usable.uri) ?: return ScanRaw.Empty)
        }
        for (s in sessions) {
            if (!Sessions.sameLink(s.link, link) || s.keepFolders != keep) continue
            if (s.zipUri in busy) return ScanRaw.ZipWriting
            val read = readZip(ctx, Uri.parse(s.zipUri)) ?: continue
            if (read !is ZipRead.NotZip) return ScanRaw.ZipFound(read)
        }
        return ScanRaw.Empty
    }

    private fun scanFolder(ctx: Context, info: ShareInfo, keep: Boolean): ScanRaw {
        val tree = Prefs.lastFolder(ctx)?.let { Uri.parse(it) } ?: return ScanRaw.Empty
        if (usableDir(ctx, tree) == null) return ScanRaw.Empty
        val lister = TreeLister(ctx, tree)
        val lane = SubfolderLane.dari(info.files.map { it.source })
        val states = HashMap<String, FileState>()
        for (p in planner.plan(info, keep, reserveReport = false)) {
            val f = p.file
            if (f.sizeUnknown || f.size <= 0L) continue // ukuran belum diketahui: tidak bisa dinilai
            var state = lister.stateOf(SubfolderLane.jalur(lane, p.name), f.size)
            if (lane != null && state != FileState.DONE) {
                val lama = lister.stateOf(p.name, f.size) // unduhan versi lama di root
                if (lama == FileState.DONE || state == FileState.NONE) state = lama
            }
            states[f.path] = state
        }
        return ScanRaw.FolderFound(states)
    }

    /** Folder [tree] kalau masih bisa dipakai (izin baca-tulis persisten, ada, bisa ditulis), selain itu null. Satu badan di [TargetProbe.usableDir]. */
    private fun usableDir(ctx: Context, tree: Uri): DocumentFile? = TargetProbe.usableDir(ctx, tree)

    /** Isi zip di [uri] lewat central directory; null kalau tidak terbuka (dihapus, izin hilang). */
    private fun readZip(ctx: Context, uri: Uri): ZipRead? = try {
        ctx.contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
            ZipDirectory.read(FileInputStream(pfd.fileDescriptor).channel)
        }
    } catch (_: Exception) {
        null
    }

    /**
     * Membaca isi folder tujuan satu kali per folder lewat satu query tiap folder (bukan satu query per file seperti
     * [DocumentFile]), karena share dengan ratusan file di SAF jadi terlalu lambat kalau dicek satu-satu.
     */
    private class TreeLister(private val ctx: Context, private val tree: Uri) {
        private class Entry(val docId: String, val isDir: Boolean, val size: Long)

        private val treeId: String = DocumentsContract.getTreeDocumentId(tree)
        private val cache = HashMap<String, Map<String, Entry>?>()

        fun stateOf(name: String, size: Long): FileState {
            val parts = ZipNames.safPath(name).split('/').filter { it.isNotEmpty() } // M13: nama di folder = bentuk SAF
            if (parts.isEmpty()) return FileState.NONE
            var dirId = treeId
            for (seg in parts.dropLast(1)) {
                val e = children(dirId)?.let { kids -> NamaPenyimpanan(tree.authority).cariFolder(kids, seg) { it.isDir } }
                if (e == null) return FileState.NONE
                dirId = e.docId
            }
            val kids = children(dirId) ?: return FileState.NONE
            val last = parts.last()
            // v0.36.803 (M2): file utuh dicari seperti FolderSink mencarinya
            val f = kids[last] ?: NamaPenyimpanan(tree.authority).cari(kids.entries.toList(), last) { it.key }?.value
            if (f != null && !f.isDir && f.size == size) return FileState.DONE
            // v0.36.662: sisa bentuk warisan ambigu (a.p.part) tidak menyalakan
            // chip Sebagian; pemiliknya belum terbukti jalur normal.
            val p = if (PartNames.planLegacyAmbiguous(last)) null else kids[last + PART]
            if (p != null && !p.isDir && p.size in 1L..size) return FileState.PART
            return FileState.NONE
        }

        private fun children(docId: String): Map<String, Entry>? {
            if (cache.containsKey(docId)) return cache[docId]
            val out = HashMap<String, Entry>()
            val ok = try {
                val uri = DocumentsContract.buildChildDocumentsUriUsingTree(tree, docId)
                ctx.contentResolver.query(uri, COLS, null, null, null)?.use { c ->
                    while (c.moveToNext()) {
                        val id = c.getString(0) ?: continue
                        val n = c.getString(1) ?: continue
                        val dir = c.getString(2) == DocumentsContract.Document.MIME_TYPE_DIR
                        val sz = if (c.isNull(3)) -1L else c.getLong(3)
                        if (!out.containsKey(n)) out[n] = Entry(id, dir, sz)
                    }
                    true
                } ?: false
            } catch (_: Exception) {
                false
            }
            val result: Map<String, Entry>? = if (ok) out else null
            cache[docId] = result
            return result
        }

        private companion object {
            const val PART = PartNames.PART
            val COLS = arrayOf(
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE,
                DocumentsContract.Document.COLUMN_SIZE,
            )
        }
    }
}
