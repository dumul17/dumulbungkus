package app.dumulbungkus.ui

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.webkit.MimeTypeMap
import android.widget.Toast
import app.dumulbungkus.R

/*
 * v0.36.323 (bedah BerkasScreen batch 3): operasi SAF dan buka/bagikan dipindah verbatim dari BerkasScreen.kt
 * ([docUri], [OpResult], [deleteEntry], [renameEntry], [under], [pruneNested], [BatchResult], [deleteMany],
 * [createEntry], [openWith], [openDefault], [share]). Satu-satunya ubahan: `private` jadi `internal` untuk semua itu;
 * [viewIntent] dan [pathOf] tetap private (hanya dipakai di sini).
 */

internal fun docUri(tree: Uri, e: Entry): Uri = DocumentsContract.buildDocumentUriUsingTree(tree, e.docId)

private fun viewIntent(tree: Uri, e: Entry): Intent {
    val uri = docUri(tree, e)
    return Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(uri, e.mime.ifEmpty { "*/*" })
        clipData = ClipData.newRawUri("", uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
}

/** Dialog "Buka dengan" selalu muncul, walau sudah ada app bawaan untuk jenis file ini. */
internal enum class OpResult { OK, NO_PERMISSION, FAILED }

/** Hapus permanen satu file atau folder (folder beserta isinya, oleh penyedia). Jalankan di IO. */
internal fun deleteEntry(ctx: Context, tree: Uri, e: Entry): OpResult = try {
    if (DocumentsContract.deleteDocument(ctx.contentResolver, docUri(tree, e))) OpResult.OK else OpResult.FAILED
} catch (ex: SecurityException) {
    OpResult.NO_PERMISSION
} catch (ex: Exception) {
    OpResult.FAILED
}

/** Ganti nama; pada sukses mengembalikan id dokumen baru (id berbasis jalur ikut berubah, bisa null). Jalankan di IO. */
internal fun renameEntry(ctx: Context, tree: Uri, e: Entry, newName: String): Pair<OpResult, String?> = try {
    val u = DocumentsContract.renameDocument(ctx.contentResolver, docUri(tree, e), newName)
    if (u == null) {
        OpResult.FAILED to null
    } else {
        OpResult.OK to runCatching { DocumentsContract.getDocumentId(u) }.getOrNull()
    }
} catch (ex: SecurityException) {
    OpResult.NO_PERMISSION to null
} catch (ex: Exception) {
    OpResult.FAILED to null
}

/** Jalur lengkap satu entri relatif terhadap folder yang dicari (sama dengan [Entry.parentPath] milik anak-anaknya). */
private fun pathOf(e: Entry): String = if (e.parentPath.isEmpty()) e.name else e.parentPath + " / " + e.name

/** [e] berada di dalam folder [dir] (di tingkat mana pun); hanya bermakna untuk hasil daftar rekursif. */
internal fun under(e: Entry, dir: Entry): Boolean {
    val d = pathOf(dir)
    return e.parentPath == d || e.parentPath.startsWith("$d / ")
}

/** Buang dari pilihan item yang berada di dalam folder yang ikut terpilih: folder terhapus beserta isinya, jadi menghapus anaknya lagi pasti gagal. */
internal fun pruneNested(sel: Collection<Entry>): List<Entry> {
    val dirs = sel.filter { it.isDir }
    if (dirs.isEmpty()) return sel.toList()
    return sel.filter { e -> dirs.none { d -> under(e, d) } }
}

internal class BatchResult(val ok: Int, val failed: Int, val noPermission: Boolean, val okIds: Set<String>)

/** Hapus banyak item satu per satu; berhenti di izin tulis yang ditolak (sisanya pasti gagal juga). `.part` tidak pernah disentuh. Jalankan di IO. */
internal fun deleteMany(ctx: Context, tree: Uri, list: List<Entry>): BatchResult {
    val okIds = HashSet<String>()
    var failed = 0
    for (e in list) {
        if (e.isPart) {
            failed++
            continue
        }
        when (deleteEntry(ctx, tree, e)) {
            OpResult.OK -> okIds.add(e.docId)
            OpResult.FAILED -> failed++
            OpResult.NO_PERMISSION -> return BatchResult(okIds.size, list.size - okIds.size, true, okIds)
        }
    }
    return BatchResult(okIds.size, failed, false, okIds)
}

/** Buat folder atau file kosong di [parentId]. Nama bentrok dibuat unik oleh penyedia, jadi pemanggil memeriksanya dulu. Jalankan di IO. */
internal fun createEntry(ctx: Context, tree: Uri, parentId: String, name: String, folder: Boolean): OpResult = try {
    val parent = DocumentsContract.buildDocumentUriUsingTree(tree, parentId)
    val mime = if (folder) {
        DocumentsContract.Document.MIME_TYPE_DIR
    } else {
        MimeTypeMap.getSingleton().getMimeTypeFromExtension(name.substringAfterLast('.', "").lowercase()) ?: "application/octet-stream"
    }
    if (DocumentsContract.createDocument(ctx.contentResolver, parent, mime, name) != null) OpResult.OK else OpResult.FAILED
} catch (ex: SecurityException) {
    OpResult.NO_PERMISSION
} catch (ex: Exception) {
    OpResult.FAILED
}

internal fun openWith(ctx: Context, tree: Uri, e: Entry) {
    try {
        ctx.startActivity(Intent.createChooser(viewIntent(tree, e), null))
    } catch (ex: Exception) {
        GlassToast.makeText(ctx, R.string.berkas_no_app, Toast.LENGTH_SHORT).show()
    }
}

/** Buka langsung di app bawaan untuk jenis file ini (tanpa dialog); tidak ada app yang cocok = toast. */
internal fun openDefault(ctx: Context, tree: Uri, e: Entry) {
    try {
        ctx.startActivity(viewIntent(tree, e))
    } catch (ex: Exception) {
        GlassToast.makeText(ctx, R.string.berkas_no_app, Toast.LENGTH_SHORT).show()
    }
}

internal fun share(ctx: Context, tree: Uri, e: Entry) {
    try {
        val uri = docUri(tree, e)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = e.mime.ifEmpty { "*/*" }
            putExtra(Intent.EXTRA_STREAM, uri)
            clipData = ClipData.newRawUri("", uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        ctx.startActivity(Intent.createChooser(send, null))
    } catch (ex: Exception) {
        GlassToast.makeText(ctx, R.string.berkas_no_app, Toast.LENGTH_SHORT).show()
    }
}
