package app.dumulbungkus.download

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import android.system.Os
import androidx.documentfile.provider.DocumentFile
import app.dumulbungkus.core.FreeName
import app.dumulbungkus.core.ShareInfo
import app.dumulbungkus.core.SubfolderLane
import app.dumulbungkus.storage.Prefs
import java.io.FileInputStream
import java.io.IOException
import java.util.UUID

/**
 * v0.36.211 (Fase 3, murnikan ikatan Android [DownloadFlow], P1): probe tujuan unduhan lewat Storage Access Framework dan
 * ContentResolver (ruang kosong, ukuran, nama, bentrok nama, apakah zip, izin folder) pindah verbatim dari [DownloadFlow].
 * Hanya butuh [Context], tidak tahu Activity, [MainViewModel], dialog, atau Toast; semuanya blokir, panggil dari thread IO.
 * Satu-satunya perubahan teks di badan fungsi: `activity` jadi `ctx`, dan `private` jadi `internal`. [DownloadFlow.folderSummary]
 * sengaja belum ikut (dipisah di patch tersendiri). [DirReader] (dulu nested private di [DownloadFlow], dipakai [TargetProbe.clashingNames]
 * dan `folderSummary`) ikut pindah ke bawah sebagai kelas `internal`, isi verbatim kecuali indentasi.
 */
internal class TargetProbe(private val ctx: Context) {

    private val resolver get() = ctx.contentResolver

    /** Folder zip [tree] kalau masih bisa dipakai (izin baca-tulis persisten, ada, bisa ditulis), selain itu null. Blokir: thread IO. */
    internal fun usableZipDir(tree: Uri): DocumentFile? = usableDir(ctx, tree)

    companion object {
        /**
         * v0.36.664 (refactor jalur kembar batch 2): satu badan "folder masih bisa dipakai" untuk folder zip,
         * folder tujuan, dan pindai chip (ShareScan) yang dulu tiga salinan persis.
         */
        internal fun usableDir(ctx: Context, tree: Uri): DocumentFile? = try {
            val granted = ctx.contentResolver.persistedUriPermissions
                .any { it.uri == tree && it.isReadPermission && it.isWritePermission }
            val dir = if (granted) DocumentFile.fromTreeUri(ctx, tree) else null
            dir?.takeIf { it.exists() && it.canWrite() }
        } catch (_: Exception) {
            null
        }

        internal fun zipBernomor(isi: List<String>, name: String): String {
            val used = isi.mapTo(HashSet()) { it.lowercase() }
            return FreeName.bebas(
                FreeName.kandidatStem(name.removeSuffix(".zip"), "zip", mulai = 1, termasukAsli = false),
            ) { it.lowercase() in used }!!
        }

        internal fun zipBebas(isi: List<String>, name: String): String =
            if (isi.none { it.equals(name, ignoreCase = true) }) name else zipBernomor(isi, name)
    }

    /**
     * Zip [uri] sudah memuat semua file [plan] (nama dan, kalau diketahui, ukuran), tidak ada laporan `_gagal.txt`, dan
     * isinya terbukti utuh. v0.36.562 (low7): dulu cukup nama+ukuran central directory, jadi entry korup berukuran cocok
     * dinyatakan "sudah lengkap" dan tidak pernah diunduh ulang. Sekarang sesudah daftar cocok, seluruh isi dibaca dan
     * CRC tiap entry diperiksa ([Integrity.zipOk]) — ongkos baca lokal sekali, jauh lebih murah daripada unduh ulang.
     * Blokir: thread IO.
     */
    internal fun isCompleteZip(uri: Uri, plan: List<FailedFile>): Boolean = try {
        resolver.openFileDescriptor(uri, "r")?.use { pfd ->
            val ch = FileInputStream(pfd.fileDescriptor).channel
            val r = ZipDirectory.read(ch)
            r is ZipRead.Listing && !r.entries.containsKey(ZipDirectory.REPORT_NAME) &&
                ZipDirectory.matched(r, plan.map { it.name to when { it.file.kind.sizeIsEstimate -> -2L; it.file.sizeUnknown || it.file.size <= 0L -> -1L; else -> it.file.size } }) == plan.size &&
                Integrity.zipOk(ch)
        } ?: false
    } catch (_: Exception) {
        false
    }

    /**
     * v0.36.581: zip hasil unduhan/gabungan terbukti bisa dibuka dan berisi sebelum dinyatakan sukses dan
     * sebelum zip lama diganti/dihapus. Bukan zip, entry rencana hilang, atau entry HLS/DASH 0 byte =
     * tidak terbukti. [plan] boleh sebagian (coba ulang): entry lain di zip lama tidak dituntut.
     * v0.36.814: metadata SIZE penyedia tidak lagi jadi gerbang pertama — dokumen SAF yang baru
     * dibuat ulang di path sama bisa melaporkan 0/null sesudah byte tertulis, lalu zip yang sebenarnya
     * utuh dibuang dan user membayar kuota lagi. Bukti diambil dari byte zip sendiri
     * ([ZipFreshProof]); descriptor dibuka ulang sebentar karena penyedia bisa terlambat
     * memperlihatkan penutup zip sesudah stream tulis ditutup. Null = terbukti, selain itu alasan.
     * Blokir: thread IO.
     */
    internal fun verifyFreshZip(uri: Uri, plan: List<FailedFile>): String? {
        val expected = plan.map {
            it.name to when {
                it.file.kind.sizeIsEstimate -> -2L
                it.file.sizeUnknown || it.file.size <= 0L -> -1L
                else -> it.file.size
            }
        }
        return ZipFreshProof.retry(sleep = { Thread.sleep(200L) }) {
            try {
                val pfd = resolver.openFileDescriptor(uri, "r")
                if (pfd == null) {
                    "descriptor zip hasil kosong"
                } else {
                    pfd.use {
                        val ch = FileInputStream(it.fileDescriptor).channel
                        val read = ZipDirectory.read(ch)
                        if (read is ZipRead.Listing) {
                            ZipFreshProof.reason(read, expected) { Integrity.zipOk(ch) }
                        } else {
                            // v0.36.815: ukuran channel descriptor bisa basi (zip 1 KB utuh
                            // dinilai daftar isi tidak terbaca di HP); buktikan lewat aliran
                            // berurutan yang tidak butuh ukuran/posisi sebelum menyerah.
                            val stream = resolver.openInputStream(uri)
                            if (stream == null) {
                                ZipFreshProof.reason(read, expected) { false }
                            } else {
                                stream.use { ZipFreshProof.streamReason(it, expected) }
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                "zip hasil tidak terbaca (${e.javaClass.simpleName})"
            }
        }
    }

    /** Dua Uri menunjuk dokumen yang sama walau representasinya beda (tree vs document Uri dari pemilih). */
    internal fun sameDocument(a: Uri, b: Uri): Boolean {
        if (a == b) return true
        if (a.authority != b.authority) return false
        val da = runCatching { DocumentsContract.getDocumentId(a) }.getOrNull() ?: return false
        val db = runCatching { DocumentsContract.getDocumentId(b) }.getOrNull() ?: return false
        return da == db
    }

    /** "x.zip" jadi "x (1).zip", "x (2).zip", ... sampai belum dipakai di [dir]. */
    internal fun uniqueZipName(dir: DocumentFile, name: String): String = zipBernomor(namaZip(dir), name)

    /** [name] apa adanya kalau belum dipakai di [dir] (beda huruf dianggap dipakai), selain itu dinomori. */
    internal fun freeZipName(dir: DocumentFile, name: String): String = zipBebas(namaZip(dir), name)

    // v0.36.799 (M5): daftar gagal dibaca = persiapan gagal, bukan "semua nama bebas"
    private fun namaZip(dir: DocumentFile): List<String> =
        SafFinal.namaAnak(ctx, dir.uri) ?: throw IOException("daftar folder zip gagal dibaca")

    /** Nama folder [tree] kalau masih bisa dipakai (izin baca-tulis persisten, ada, bisa ditulis), selain itu null. Blokir: thread IO. */
    internal fun usableFolderName(tree: Uri): String? = usableDir(ctx, tree)?.let { it.name.orEmpty() }

    /**
     * Byte yang masih akan ditulis unduhan aktif (sisanya) dan yang menunggu di antrean, pada volume yang sama dengan
     * tujuan baru [target] (v0.35.21). Volume dikenali dari id sistem berkas zip; tujuan folder atau yang tidak terbaca
     * dihitung ikut (lebih baik peringatan berlebih daripada ruang habis di tengah jalan). Blokir: thread IO.
     */
    internal fun reservedBytes(target: Uri, toFolder: Boolean): Long {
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
    internal fun volumeOf(uri: Uri): Long? = try {
        resolver.openFileDescriptor(uri, "r")?.use { Os.fstatvfs(it.fileDescriptor).f_fsid }
    } catch (_: Exception) {
        null
    }

    /**
     * Berapa file terpilih yang sudah utuh di folder [tree] dengan nama menurut struktur yang berlawanan dengan
     * setelan sekarang, padahal nama menurut setelan sekarang belum ada (v0.35.24). File itu akan diunduh lagi dengan
     * nama baru. Blokir: thread IO.
     */
    internal fun otherStructureCount(tree: Uri, info: ShareInfo): Int = try {
        val keep = Prefs.keepFolders(ctx)
        val sink = FolderSink(ctx, tree)
        sink.lane = SubfolderLane.dari(info.files.map { it.source })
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
    internal fun remainingBytes(tree: Uri, info: ShareInfo, link: String, incognito: Boolean = false): Long? = try {
        // v0.36.126: yang dihitung sudah ada mengikuti setelan nama bentrok (Lewati / Ganti nama menganggap lebih banyak file selesai)
        val sink = FolderSink(ctx, tree, FolderSink.keyFor(link), clash = NameClashSetting.chosen(ctx).resolved(), ledger = !incognito) // v0.36.660: file lama tidak mengurangi kebutuhan penyamaran
        sink.lane = SubfolderLane.dari(info.files.map { it.source })
        ZipDownloader().plan(info, Prefs.keepFolders(ctx), reserveReport = false)
            .filter { !sink.alreadyThere(it.name, it.file) }
            .sumOf { it.file.size } + 64L * 1024
    } catch (_: Exception) {
        null
    }

    /** Nama file rencana unduhan yang sudah ada di folder [tree] dengan ukuran jelas beda. Isi folder tak terbaca = kosong. Blokir: thread IO. */
    internal fun clashingNames(tree: Uri, info: ShareInfo, items: List<FailedFile>?): List<String> = try {
        val plan = items ?: ZipDownloader().plan(info, Prefs.keepFolders(ctx), reserveReport = false)
        val lane = SubfolderLane.dari(info.files.map { it.source })
        val reader = DirReader(ctx, tree, lane)
        val sink = FolderSink(ctx, tree)
        sink.lane = lane
        plan.filter { !it.file.kind.sizeIsEstimate } // ukuran HLS/DASH hanya perkiraan
            .filter { reader.clashes(it.name, it.file.size) ?: sink.clashes(it.name, it.file.size) }
            .map { it.name }
    } catch (_: Exception) {
        emptyList()
    }

    /**
     * v0.36.807 (M3): file rencana yang belum ada di subfolder lane, tapi namanya dipakai file berukuran jelas beda di
     * folder utama [tree]. Tanpa lane atau folder tak terbaca = kosong. Blokir: thread IO.
     */
    internal fun rootClashes(tree: Uri, info: ShareInfo, items: List<FailedFile>?): List<FailedFile> = try {
        val sub = SubfolderLane.dari(info.files.map { it.source })
        if (sub == null) {
            emptyList()
        } else {
            val diLane = DirReader(ctx, tree, sub)
            val diRoot = DirReader(ctx, tree)
            (items ?: ZipDownloader().plan(info, Prefs.keepFolders(ctx), reserveReport = false))
                .filter { !it.file.kind.sizeIsEstimate }
                .filter { diLane.taken(it.name) == false && diRoot.clashes(it.name, it.file.size) == true }
        }
    } catch (_: Exception) {
        emptyList()
    }

    /** Zip bisa dibuka dan diawali tanda zip (PK). Blokir: panggil dari thread IO. */
    internal fun looksLikeZip(uri: Uri): Boolean = try {
        resolver.openInputStream(uri)?.use {
            val head = ByteArray(4)
            it.read(head) == 4 && head[0] == 0x50.toByte() && head[1] == 0x4B.toByte()
        } ?: false
    } catch (_: Exception) {
        false
    }

    /** Sisa ruang di penyimpanan tempat [uri] berada (bisa kartu SD), atau null kalau tidak bisa dicek. */
    internal fun freeBytesAt(uri: Uri): Long? = try {
        // v0.36.736 (M3): "r" cukup untuk fstatvfs; "w" memotong berkas lama jadi 0 byte
        resolver.openFileDescriptor(uri, "r")?.use { pfd ->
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
    internal fun freeBytesAtFolder(tree: Uri): Long? {
        var probe: DocumentFile? = null
        return try {
            probe = DocumentFile.fromTreeUri(ctx, tree)?.createFile("application/octet-stream", ".dumulbungkus-probe-" + UUID.randomUUID())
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

    /**
     * Pemilih lokasi sudah membuat file zip kosong; hapus kalau user batal/duplikat.
     * v0.36.630: hanya yang terbukti 0 byte; berkas lama berisi atau ukurannya tidak terbaca tidak pernah ikut terhapus.
     * Penghapusan diumumkan supaya app lain tidak menyimpan entri hantu/ukuran basi.
     */
    internal fun discardEmptyZip(uri: Uri) {
        if (!SafFinal.discardableEmpty(exactSizeOf(uri))) return
        val deleted = try {
            DocumentsContract.deleteDocument(resolver, uri)
        } catch (_: Exception) {
            false
        }
        if (deleted) SafFinal.removed(ctx, uri, mime = "application/zip") else SafFinal.publish(ctx, uri, null, null, "application/zip", null)
    }

    /** Ukuran file [uri] dalam byte; 0 kalau tidak terbaca. */
    /** Ukuran berkas, atau null kalau tidak terbaca (beda dengan 0B yang pasti). Blokir: thread IO. */
    internal fun exactSizeOf(uri: Uri): Long? = try {
        resolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)
            ?.use { if (it.moveToFirst() && !it.isNull(0)) it.getLong(0) else null }
    } catch (_: Exception) {
        null
    }

    internal fun sizeOf(uri: Uri): Long = try {
        resolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)
            ?.use { if (it.moveToFirst() && !it.isNull(0)) it.getLong(0) else 0L } ?: 0L
    } catch (_: Exception) {
        0L
    }

    internal fun displayNameOf(uri: Uri): String? = try {
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { if (it.moveToFirst()) it.getString(0) else null }
    } catch (_: Exception) {
        null
    }
}

/**
 * v0.35.41: pembaca isi folder untuk ringkasan Lanjutkan: satu query per folder, bukan satu query per file seperti
 * [FolderSink.has] lewat DocumentFile (47 file = 9143 ms di HP user). Arti "ada" sama dengan [FolderSink.has]: nama
 * persis sama, bukan folder, ukuran persis sama, ukuran rencana > 0. Hanya dipakai ringkasan; jalur unduh tetap memakai
 * [FolderSink.has]. [has] mengembalikan null kalau isi folder tidak terbaca (pemanggil jatuh ke [FolderSink.has]).
 */
internal class DirReader(ctx: android.content.Context, private val tree: Uri, private val lane: String? = null) {
    private class Kid(val docId: String, val isDir: Boolean, val size: Long)

    private val resolver = ctx.contentResolver

    // sama dengan DocumentFile.fromTreeUri: Uri dokumen di dalam tree memakai id dokumennya, selain itu id tree
    private val rootId: String =
        if (DocumentsContract.isDocumentUri(ctx, tree)) DocumentsContract.getDocumentId(tree) else DocumentsContract.getTreeDocumentId(tree)
    private val cache = HashMap<String, Map<String, Kid>?>()
    private val nama = NamaPenyimpanan(tree.authority)

    /** Jumlah query isi folder yang dikirim (untuk log). */
    var queries = 0
        private set

    fun has(name: String, size: Long): Boolean? {
        val diLane = hasAt(SubfolderLane.jalur(lane, name), size) ?: return null
        return if (diLane || lane == null) diLane else hasAt(name, size) // file versi lama di root
    }

    private fun hasAt(name: String, size: Long): Boolean? {
        if (size <= 0L) return false
        val parts = ZipNames.safPath(name).split('/').filter { it.isNotEmpty() } // M13: nama di folder = bentuk SAF
        if (parts.isEmpty()) return false
        var dirId = rootId
        for (seg in parts.dropLast(1)) {
            val kids = children(dirId) ?: return null
            val d = nama.cariFolder(kids, seg) { it.isDir }
            if (d == null) return false
            dirId = d.docId
        }
        val f = cari(children(dirId) ?: return null, parts.last()) ?: return false
        return !f.isDir && f.size == size
    }

    /** Anak-anak folder induk file [name] (kosong kalau folder induknya tidak ada; null = tidak terbaca) dan nama terakhirnya. */
    private fun siblings(name: String): Pair<Map<String, Kid>, String>? {
        val parts = ZipNames.safPath(SubfolderLane.jalur(lane, name)).split('/').filter { it.isNotEmpty() } // M13: nama di folder = bentuk SAF
        if (parts.isEmpty()) return emptyMap<String, Kid>() to ""
        var dirId = rootId
        for (seg in parts.dropLast(1)) {
            val kids = children(dirId) ?: return null
            val d = nama.cariFolder(kids, seg) { it.isDir }
            if (d == null) return emptyMap<String, Kid>() to parts.last()
            dirId = d.docId
        }
        val kids = children(dirId) ?: return null
        return kids to parts.last()
    }

    /** v0.36.126: ada file bernama [name] dengan ukuran jelas beda dari [size] ([NameClash.isConflict])? Null kalau isi folder tak terbaca. */
    fun clashes(name: String, size: Long): Boolean? {
        val (kids, last) = siblings(name) ?: return null
        val f = cari(kids, last) ?: return false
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
                cari(kids, last)?.let { !it.isDir && it.size != 0L } ?: false
            }
            else -> false
        }
    }

    /** v0.36.807 (M3): nama [name] sudah dipakai (file atau folder) di tempat tujuannya? Null kalau tak terbaca. */
    fun taken(name: String): Boolean? {
        val (kids, last) = siblings(name) ?: return null
        return cari(kids, last) != null
    }

    private fun cari(kids: Map<String, Kid>, name: String): Kid? =
        nama.cari(kids.entries.toList(), name) { it.key }?.value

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
