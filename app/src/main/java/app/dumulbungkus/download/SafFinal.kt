package app.dumulbungkus.download

import android.content.Context
import android.database.Cursor
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import android.util.Log
import androidx.documentfile.provider.DocumentFile
import app.dumulbungkus.core.FreeName

/**
 * v0.36.582: umumkan berkas SAF yang baru final (sesudah stream ditutup dan rename selesai).
 *
 * Dokumen SAF lahir 0 byte lalu diisi; tanpa pemberitahuan ini penyedia/MediaStore bisa
 * memegang catatan ukuran 0 beberapa menit, jadi app lain menampilkan berkas utuh sebagai
 * 0 B/rusak sampai pemindaian berkala. Gagal mengumumkan tidak menggagalkan unduhan yang
 * sudah sukses, tapi dicatat di log supaya tidak hilang diam-diam.
 */
internal object SafFinal {

    private const val TAG = "SafFinal"
    private const val EXTERNAL = "com.android.externalstorage.documents"

    /** v0.36.584: nama sementara selagi berkas ditulis; di-rename ke [finalName] sesudah ditutup. */
    fun partName(finalName: String, private: Boolean = false): String = PartNames.partName(finalName, private) // v0.36.681: penyamaran .ppart satu pintu

    /** v0.36.630: hanya berkas yang terbukti tepat 0 byte boleh dibuang sebagai sisa pemilih/batal/duplikat. */
    internal fun discardableEmpty(size: Long?): Boolean = size == 0L

    /** v0.36.743: hanya ukuran terbukti 0 yang boleh ditulis; gagal/null/bukan nol = jangan. */
    internal fun ukuranPasti(query: () -> Cursor?): Long? = runCatching {
        query()?.use { if (it.moveToFirst() && !it.isNull(0)) it.getLong(0) else null }
    }.getOrNull()

    internal fun terbuktiKosong(query: () -> Cursor?) = discardableEmpty(ukuranPasti(query))

    // v0.36.745: berkas baru hanya ditulis bila terbukti kosong
    internal fun terbuktiKosongUri(ctx: Context, uri: Uri): Boolean =
        terbuktiKosong { ctx.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null) }

    /** Ukuran sesudah stream ditutup: beda dari yang ditulis = belum utuh; tidak terbaca tidak dijadikan bukti gagal. */
    internal fun writtenSizeOk(expected: Long, actual: Long?): Boolean = actual == null || actual == expected

    /** Nama final bebas yang nama `.part`-nya juga bebas, supaya sisa lama tidak ditimpa penyedia. */
    internal fun freeFinalName(name: String, taken: Set<String>): String {
        // v0.36.662: nama final berbentuk sisa unduhan disaring dulu (satu
        // pintu PartNames), sama seperti rencana folder ZipNames.
        val name = PartNames.safeFinalLeaf(name)
        val used = taken.mapTo(HashSet()) { it.lowercase() }
        return FreeName.bebas(FreeName.kandidat(name)) { PartNames.dipakai(it, used) }!!
    }

    /** Rencana pengumuman murni: path scan (null = tidak aman/tidak bisa diturunkan) dan mime final. */
    internal data class Plan(val scanPath: String?, val mime: String?)

    internal fun plan(authority: String?, documentId: String?, displayName: String?, mime: String?, primaryRoot: String, providerMime: String? = null): Plan =
        // v0.36.583: mime eksplisit pemanggil menang, lalu ekstensi nama final yang dikenal, baru mime penyedia
        // (penyedia sering menjawab application/octet-stream untuk .ts/.m4a yang dibuat sebagai octet-stream).
        Plan(scanPath(authority, documentId, primaryRoot), mime?.takeIf { it.isNotBlank() } ?: mimeOf(displayName) ?: providerMime?.takeIf { it.isNotBlank() })

    /**
     * Path hanya diturunkan dari document id penyimpanan eksternal yang bentuknya dikenal:
     * `primary:<relatif>`, `home:<relatif>` (root Documents di penyimpanan utama), atau `<volume>:<relatif>`. Segmen `..`/kosong ditolak, volume
     * selain primary harus pola id volume (huruf/angka/`-`/`_`), jadi URI penyedia lain
     * tidak pernah ditebak jadi path.
     */
    internal fun scanPath(authority: String?, documentId: String?, primaryRoot: String): String? {
        if (authority != EXTERNAL || documentId.isNullOrBlank()) return null
        val colon = documentId.indexOf(':')
        if (colon <= 0) return null
        val volume = documentId.substring(0, colon)
        val relative = documentId.substring(colon + 1)
        if (relative.isBlank() || relative.startsWith('/')) return null
        val parts = relative.split('/')
        if (parts.any { it.isEmpty() || it == "." || it == ".." }) return null
        val root = when {
            volume.equals("primary", ignoreCase = true) -> primaryRoot.trimEnd('/').ifEmpty { return null }
            volume.equals("home", ignoreCase = true) -> (primaryRoot.trimEnd('/').ifEmpty { return null }) + "/Documents"
            volume.matches(Regex("[A-Za-z0-9_-]+")) -> "/storage/$volume"
            else -> return null
        }
        return root + "/" + parts.joinToString("/")
    }

    internal fun mimeOf(displayName: String?): String? =
        when (displayName?.substringAfterLast('.', "")?.lowercase()) {
            "zip" -> "application/zip"
            "mp4" -> "video/mp4"
            "ts" -> "video/mp2t"
            "m4a" -> "audio/mp4"
            "mp3" -> "audio/mpeg"
            "mkv" -> "video/x-matroska"
            "webm" -> "video/webm"
            "mhtml" -> "multipart/related"
            else -> null
        }

    /**
     * Umumkan [uri] final: notifyChange dokumennya dan daftar anak folder induknya (bila
     * [parentUri] dikenal), lalu scan MediaStore bila path-nya bisa diturunkan aman.
     * Panggil hanya sesudah close + rename final, tidak untuk `.part`/gagal.
     */
    /** Path nama lama di folder yang sama dengan [scanPath], untuk membersihkan entri hantu sesudah rename. */
    internal fun oldPath(scanPath: String?, oldDisplayName: String?): String? {
        val path = scanPath ?: return null
        val old = oldDisplayName?.takeIf { it.isNotBlank() && '/' !in it && it != "." && it != ".." } ?: return null
        val dir = path.substringBeforeLast('/', "")
        if (dir.isEmpty()) return null
        val oldPath = "$dir/$old"
        return oldPath.takeIf { it != path }
    }

    /**
     * v0.36.666 (batch refactor 3, O1): satu pintu pengumuman mutasi SAF.
     * [publish] untuk berkas/folder yang sesudah mutasi ada (final, rename, buat, pindah masuk);
     * [oldDisplayName] wajib disebut eksplisit (null = memang tidak ada nama lama) supaya
     * entri hantu nama `.part`/nama sebelum rename tidak tertinggal karena pemanggil lupa.
     * [removed] untuk yang sesudah mutasi hilang. Panggil hanya sesudah mutasi terbukti
     * sukses (close + rename/hapus selesai), tidak untuk `.part` yang masih ditulis.
     */
    fun publish(
        ctx: Context,
        uri: Uri,
        parentUri: Uri?,
        displayName: String?,
        mime: String?,
        oldDisplayName: String?,
    ) = announce(ctx, uri, parentUri, displayName, mime, oldDisplayName, removed = false)

    fun removed(
        ctx: Context,
        uri: Uri,
        parentUri: Uri? = null,
        displayName: String? = null,
        mime: String? = null,
    ) = announce(ctx, uri, parentUri, displayName, mime, oldDisplayName = null, removed = true)

    /** Pengumuman ditunda sampai seluruh operasi terbukti sukses (salin/pindah Berkas). */
    class Pending(
        val uri: Uri,
        val parent: Uri?,
        val name: String?,
        val mime: String? = null,
        val oldName: String? = null,
        val removed: Boolean = false,
    ) {
        fun fire(ctx: Context) =
            if (removed) removed(ctx, uri, parent, name, mime)
            else publish(ctx, uri, parent, name, mime, oldName)
    }

    /** Nama aktual dari penyedia (bisa beda dari yang diminta karena alias/sanitasi), fallback nama diminta. */
    fun actualName(ctx: Context, uri: Uri, fallback: String): String = runCatching {
        ctx.contentResolver.query(uri, arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0)?.takeIf { it.isNotEmpty() } else null
        }
    }.getOrNull() ?: fallback

    /**
     * v0.36.769: nama anak folder [dir]; null = gagal dibaca, bukan folder kosong. Query langsung karena
     * `DocumentFile.listFiles()` menelan galatnya jadi daftar kosong.
     */
    fun namaAnak(ctx: Context, dir: Uri): List<String>? = runCatching {
        val kids = DocumentsContract.buildChildDocumentsUriUsingTree(dir, DocumentsContract.getDocumentId(dir))
        ctx.contentResolver.query(kids, arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)?.use { c ->
            val nama = ArrayList<String?>()
            while (c.moveToNext()) nama.add(c.getString(0))
            namaUtuh(nama)
        }
    }.getOrNull()

    /** v0.36.820: satu anak tanpa nama = daftar tidak terbaca (null), supaya folder berisi tidak dikira kosong. */
    internal fun namaUtuh(nama: List<String?>): List<String>? =
        nama.filterNotNull().takeIf { it.size == nama.size }

    /** Rename ke [finalName] hanya sah kalau daftar terbaca dan namanya belum dipakai ([NamaPenyimpanan]). */
    internal fun finalBebas(nama: List<String>?, finalName: String, authority: String?): Boolean =
        nama != null && !NamaPenyimpanan(authority).terpakai(nama, finalName)

    fun finalBebasDi(ctx: Context, dir: Uri, finalName: String): Boolean =
        finalBebas(namaAnak(ctx, dir), finalName, dir.authority)

    /**
     * v0.36.798: [finalName] bebas sesudah satu berkas lama bernama [oldName] minggir/dihapus?
     * Hanya satu kemunculan [oldName] yang dikeluarkan dari daftar: kembaran persis/beda huruf yang
     * masih tinggal tetap menghalangi, dan daftar gagal dibaca tetap berarti belum terbukti bebas.
     */
    internal fun finalBebasSesudahMinggir(nama: List<String>?, finalName: String, oldName: String, authority: String?): Boolean {
        if (nama == null) return false
        val sisa = nama.toMutableList()
        sisa.remove(oldName)
        return !NamaPenyimpanan(authority).terpakai(sisa, finalName)
    }

    fun finalBebasSesudahMinggirDi(ctx: Context, dir: Uri, finalName: String, oldName: String): Boolean =
        finalBebasSesudahMinggir(namaAnak(ctx, dir), finalName, oldName, dir.authority)

    /**
     * v0.36.673 (batch refactor 10, O2): terbitkan `.part` yang sudah ditutup
     * dan lolos periksa pemanggil: rename ke [finalName], baca nama aktual
     * penyedia, umumkan dengan [partActual] sebagai nama lama. Null = rename
     * ditolak penyedia (`.part` utuh, pemanggil yang memutuskan buang/simpan);
     * pengecualian rename diteruskan apa adanya seperti salinan lama.
     */
    fun publishPart(
        ctx: Context,
        partUri: Uri,
        parentUri: Uri?,
        finalName: String,
        mime: String?,
        partActual: String?,
        bacaAktual: (Uri) -> String? = { actualName(ctx, it, finalName) },
    ): Pair<Uri, String>? {
        // v0.36.769: tanpa induk (zip lama, baru saja dihapus pemanggil) tidak ada yang bisa didaftar
        if (parentUri != null && !finalBebasDi(ctx, parentUri, finalName)) return null
        val done = DocumentsContract.renameDocument(ctx.contentResolver, partUri, finalName) ?: return null
        val actual = bacaAktual(done) ?: finalName
        publish(ctx, done, parentUri, actual, mime, partActual)
        return done to actual
    }

    /** Seperti [publishPart] tapi pengumumannya ditunda ke [pending] (salin/pindah Berkas). */
    fun pendingPart(
        ctx: Context,
        partUri: Uri,
        parentUri: Uri?,
        finalName: String,
        mime: String?,
        partActual: String?,
        pending: MutableList<Pending>,
    ): Uri? {
        if (parentUri != null && !finalBebasDi(ctx, parentUri, finalName)) return null
        val done = DocumentsContract.renameDocument(ctx.contentResolver, partUri, finalName) ?: return null
        pending.add(Pending(done, parentUri, actualName(ctx, done, finalName), mime, oldName = partActual))
        return done
    }

    /**
     * Rename `.part` DocumentFile ke [finalName] saja, tanpa mengumumkan:
     * pemanggil yang mengumumkan sesudah urusannya sendiri beres (hapus sumber
     * remux, catat ledger, rollback bentrok FolderSink). Null = rename gagal, atau nama sudah dipakai di [dir] /
     * daftarnya tidak terbaca.
     */
    fun renamePart(ctx: Context, dir: DocumentFile, doc: DocumentFile, finalName: String): String? =
        if (finalBebasDi(ctx, dir.uri, finalName) && doc.renameTo(finalName)) doc.name?.takeIf { it.isNotEmpty() } ?: finalName else null

    private fun announce(
        ctx: Context,
        uri: Uri,
        parentUri: Uri? = null,
        displayName: String? = null,
        mime: String? = null,
        oldDisplayName: String? = null,
        removed: Boolean = false,
    ) {
        try {
            val resolver = ctx.contentResolver
            resolver.notifyChange(uri, null)
            if (parentUri != null && DocumentsContract.isDocumentUri(ctx, parentUri)) {
                val children = DocumentsContract.buildChildDocumentsUri(
                    parentUri.authority,
                    DocumentsContract.getDocumentId(parentUri),
                )
                resolver.notifyChange(children, null)
            }
            val documentId = if (DocumentsContract.isDocumentUri(ctx, uri)) {
                DocumentsContract.getDocumentId(uri)
            } else {
                null
            }
            val plan = plan(
                uri.authority,
                documentId,
                displayName,
                mime,
                Environment.getExternalStorageDirectory().absolutePath,
                providerMime = if (removed) null else runCatching { resolver.getType(uri) }.getOrNull(),
            )
            val path = plan.scanPath ?: return
            val old = oldPath(path, oldDisplayName)
            val paths = if (old == null) arrayOf(path) else arrayOf(path, old)
            val mimes = if (old == null) arrayOf(plan.mime) else arrayOf(plan.mime, mimeOf(oldDisplayName))
            MediaScannerConnection.scanFile(ctx, paths, mimes) { scanned, scannedUri ->
                // v0.36.583: berkas yang memang dihapus/diganti nama tidak terindeks lagi itu normal, bukan peringatan.
                if (scannedUri == null && !removed && scanned != old) Log.w(TAG, "scan MediaStore tidak mengindeks: $scanned")
            }
        } catch (e: Exception) {
            Log.w(TAG, "gagal mengumumkan berkas final $displayName: ${e.message}")
        }
    }
}
