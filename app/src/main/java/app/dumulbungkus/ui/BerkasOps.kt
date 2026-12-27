package app.dumulbungkus.ui

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.TransactionTooLargeException
import android.provider.DocumentsContract
import android.webkit.MimeTypeMap
import android.widget.Toast
import app.dumulbungkus.R
import app.dumulbungkus.download.SafFinal

/*
 * v0.36.323 (bedah BerkasScreen batch 3): operasi SAF dan buka/bagikan dipindah verbatim dari BerkasScreen.kt
 * ([docUri], [OpResult], [deleteEntry], [renameEntry], [under], [pruneNested], [BatchResult], [deleteMany],
 * [createEntry], [openWith], [openDefault], [share], [shareMany]). Satu-satunya ubahan: `private` jadi `internal` untuk semua itu;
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

private fun parentUri(tree: Uri, e: Entry): Uri? =
    e.parentId.takeIf { it.isNotEmpty() }?.let { DocumentsContract.buildDocumentUriUsingTree(tree, it) }

private fun entryMime(e: Entry): String? = e.mime.takeIf { !e.isDir && it.isNotEmpty() }

/** Nama aktual dari penyedia (bisa beda dari yang diminta karena alias/sanitasi), fallback nama diminta. */
private fun actualEntryName(ctx: Context, uri: Uri, fallback: String): String = runCatching {
    ctx.contentResolver.query(uri, arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)?.use { c ->
        if (c.moveToFirst()) c.getString(0)?.takeIf { it.isNotEmpty() } else null
    }
}.getOrNull() ?: fallback

/** Hapus permanen satu file atau folder (folder beserta isinya, oleh penyedia). Jalankan di IO. */
internal fun deleteEntry(ctx: Context, tree: Uri, e: Entry): OpResult = try {
    val uri = docUri(tree, e)
    // v0.36.666 (O1): kumpulkan pohonnya sebelum hapus; folder yang dihapus
    // mengumumkan anak-anaknya satu-satu, bukan foldernya saja.
    val gone = ArrayList<SafFinal.Pending>()
    collectRemoved(ctx, tree, uri, parentUri(tree, e), e.name, e.mime, gone)
    if (DocumentsContract.deleteDocument(ctx.contentResolver, uri)) {
        gone.forEach { it.fire(ctx) }
        OpResult.OK
    } else OpResult.FAILED
} catch (ex: SecurityException) {
    OpResult.NO_PERMISSION
} catch (ex: Exception) {
    OpResult.FAILED
}

/** Ganti nama; pada sukses mengembalikan id dokumen baru (id berbasis jalur ikut berubah, bisa null). Jalankan di IO. */
internal fun renameEntry(ctx: Context, tree: Uri, e: Entry, newName: String): Pair<OpResult, String?> = try {
    val uri = docUri(tree, e)
    // v0.36.666 (O1): rename folder mengumpulkan pohon nama lama sebelum rename,
    // lalu mengumumkan pohon nama baru satu-satu; file biasa cukup publish.
    val gone = ArrayList<SafFinal.Pending>()
    if (e.isDir) collectRemoved(ctx, tree, uri, parentUri(tree, e), e.name, e.mime, gone)
    val u = DocumentsContract.renameDocument(ctx.contentResolver, uri, newName)
    if (u == null) {
        OpResult.FAILED to null
    } else {
        if (e.isDir) {
            gone.forEach { it.fire(ctx) }
            announceTree(ctx, tree, u, parentUri(tree, e), newName, e.mime)
        } else {
            SafFinal.publish(ctx, u, parentUri(tree, e), actualEntryName(ctx, u, newName), entryMime(e), e.name)
        }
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
    val created = DocumentsContract.createDocument(ctx.contentResolver, parent, mime, name)
    if (created != null) {
        // v0.36.666 (O1): buat manual diumumkan sesudah dokumen benar-benar ada
        SafFinal.publish(ctx, created, parent, actualEntryName(ctx, created, name), if (folder) null else mime, null)
        OpResult.OK
    } else OpResult.FAILED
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

internal fun share(ctx: Context, tree: Uri, e: Entry): Boolean = try {
    val uri = docUri(tree, e)
    val send = Intent(Intent.ACTION_SEND).apply {
        type = e.mime.ifEmpty { "*/*" }
        putExtra(Intent.EXTRA_STREAM, uri)
        clipData = ClipData.newRawUri("", uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    ctx.startActivity(Intent.createChooser(send, null))
    true
} catch (ex: Exception) {
    GlassToast.makeText(ctx, R.string.berkas_no_app, Toast.LENGTH_SHORT).show()
    false
}

/** Batas file dalam satu intent bagikan; URI masuk EXTRA_STREAM dan ClipData, jadi pilihan ratusan bisa melewati batas binder. */
internal const val MAX_SHARE_FILES = 200

/**
 * File yang bisa ikut dibagikan dari pilihan: folder dan `.part` tidak, duplikat docId sekali saja, urut nama
 * (lalu jalur induk dan docId supaya seri tetap deterministik). Anak folder terpilih tetap ikut.
 */
internal fun shareableEntries(sel: Collection<Entry>): List<Entry> =
    sel.filter { !it.isDir && !it.isPart }.distinctBy { it.docId }
        .sortedWith(compareBy<Entry> { it.name.lowercase() }.thenBy { it.parentPath.lowercase() }.thenBy { it.docId })

private fun cleanMime(mime: String): String? {
    val m = mime.substringBefore(';').trim().lowercase()
    val slash = m.indexOf('/')
    if (slash <= 0 || slash == m.lastIndex || m == "*/*") return null
    return m
}

/** MIME bersama untuk ACTION_SEND_MULTIPLE: sama persis, sekeluarga jadi `keluarga/*`, campuran/aneh jadi `*/*`. */
internal fun commonShareMime(mimes: Collection<String>): String {
    val clean = mimes.map { cleanMime(it) }
    if (clean.isEmpty() || clean.any { it == null }) return "*/*"
    val distinct = clean.filterNotNull().distinct()
    if (distinct.size == 1) return distinct.single()
    val families = distinct.map { it.substringBefore('/') }.distinct()
    return if (families.size == 1 && families.single() != "*") families.single() + "/*" else "*/*"
}

/**
 * v0.36.637: bagikan banyak file terpilih sekaligus. Satu file tetap jalur [share] lama persis; banyak file memakai
 * ACTION_SEND_MULTIPLE, semua URI masuk EXTRA_STREAM dan ClipData supaya izin baca menjangkau semuanya, bukan cuma yang pertama.
 */
internal fun shareMany(ctx: Context, tree: Uri, sel: Collection<Entry>): Boolean {
    val entries = shareableEntries(sel)
    if (entries.isEmpty()) return false
    if (entries.size > MAX_SHARE_FILES) {
        GlassToast.makeText(ctx, ctx.getString(R.string.berkas_share_too_many, MAX_SHARE_FILES), Toast.LENGTH_LONG).show()
        return false
    }
    if (sel.any { it.isDir }) {
        GlassToast.makeText(ctx, R.string.berkas_share_files_only, Toast.LENGTH_SHORT).show()
    }
    if (entries.size == 1) return share(ctx, tree, entries.single())
    return try {
        val uris = ArrayList(entries.map { docUri(tree, it) })
        val common = commonShareMime(entries.map { it.mime })
        val send = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
            type = common
            putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
            if ('*' in common) {
                val actual = entries.mapNotNull { cleanMime(it.mime) }.distinct()
                if (actual.isNotEmpty()) putExtra(Intent.EXTRA_MIME_TYPES, actual.toTypedArray())
            }
            clipData = ClipData.newRawUri("", uris.first()).apply {
                for (uri in uris.drop(1)) addItem(ClipData.Item(uri))
            }
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        ctx.startActivity(Intent.createChooser(send, null))
        true
    } catch (ex: TransactionTooLargeException) {
        GlassToast.makeText(ctx, ctx.getString(R.string.berkas_share_too_many, MAX_SHARE_FILES), Toast.LENGTH_LONG).show()
        false
    } catch (ex: Exception) {
        GlassToast.makeText(ctx, R.string.berkas_no_app, Toast.LENGTH_SHORT).show()
        false
    }
}
