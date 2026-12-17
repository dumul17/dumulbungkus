package app.dumulbungkus.ui

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/*
 * v0.36.325 (bedah BerkasScreen batch 5): papan klip dan tempel dipindah verbatim dari BerkasScreen.kt ([ClipOp],
 * [ClipItem], [BerkasClip], [PasteResult], [copyManual], [moveByCopy], [pasteItems]). Satu-satunya ubahan: `private`
 * jadi `internal` untuk yang dipakai layar; [copyManual] dan [moveByCopy] tetap private.
 */

internal enum class ClipOp { COPY, CUT }

/** Satu item di papan klip: id dokumen, folder induknya (untuk pindah), nama, dan jenis. */
internal class ClipItem(val docId: String, val parentId: String, val name: String, val mime: String) {
    val isDir: Boolean get() = mime == DocumentsContract.Document.MIME_TYPE_DIR
}

/** Papan klip Berkas: hidup selama proses hidup (tidak hilang saat pindah folder atau tab); ikut folder utama yang sama. */
internal object BerkasClip {
    var op by mutableStateOf(ClipOp.COPY)
    var treeKey by mutableStateOf("")
    val items = mutableStateListOf<ClipItem>()
    var pasting by mutableStateOf(false)

    /** Tempel jalan di sini, bukan di komposisi: menggeser tab membuang layar ini, dan tempel yang besar tidak boleh ikut batal. */
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Naik tiap isi papan klip diganti: tempel yang selesai hanya boleh mengurangi papan klip yang sama dengan saat ia mulai. */
    var gen = 0

    fun set(op: ClipOp, treeKey: String, list: List<ClipItem>) {
        gen++
        this.op = op
        this.treeKey = treeKey
        items.clear()
        items.addAll(list)
    }

    fun clear() {
        items.clear()
        treeKey = ""
    }

    /** Buang hanya item yang sudah berhasil dipindah ([ids] = docId saat dimasukkan ke papan klip); yang gagal atau dilewati tetap. */
    fun drop(ids: Set<String>) {
        items.removeAll { it.docId in ids }
        if (items.isEmpty()) clear()
    }
}

/** [movedIds] = docId (di papan klip) item Potong yang benar-benar sudah pindah; item gagal dan dilewati tidak ada di sini. */
internal class PasteResult(val ok: Int, val failed: Int, val skipped: Int, val noPermission: Boolean, val movedIds: Set<String> = emptySet())

/**
 * Salin isi satu dokumen ke [destParent] lewat baca-tulis biasa (folder ikut isinya). Nama bentrok dibuat unik oleh penyedia,
 * jadi dokumen yang dibuat di sini selalu milik salinan ini. Hasil: Uri salinan, atau null kalau gagal. Gagal = tidak ada
 * sisa: file separuh dihapus, dan folder yang salah satu isinya gagal ditarik seluruhnya (semua atau tidak sama sekali). Jalankan di IO.
 */
private fun copyManual(ctx: Context, tree: Uri, srcId: String, name: String, mime: String, destParent: Uri): Uri? {
    val r = ctx.contentResolver
    if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
        val dir = DocumentsContract.createDocument(r, destParent, mime, name) ?: return null
        var ok = false
        try {
            val kids = listDir(ctx, tree, srcId)
            if (kids != null) {
                ok = true
                for (k in kids) {
                    if (copyManual(ctx, tree, k.docId, k.name, k.mime, dir) == null) {
                        ok = false // satu anak gagal: sisanya sia-sia, seluruh folder tujuan dibuang di bawah
                        break
                    }
                }
            }
        } finally {
            if (!ok) runCatching { DocumentsContract.deleteDocument(r, dir) } // juga kalau izin ditolak di tengah jalan
        }
        return if (ok) dir else null
    }
    val src = DocumentsContract.buildDocumentUriUsingTree(tree, srcId)
    val dst = DocumentsContract.createDocument(r, destParent, mime.ifEmpty { "application/octet-stream" }, name) ?: return null
    var done = false
    try {
        val input = r.openInputStream(src)
        val output = r.openOutputStream(dst, "w")
        if (input == null || output == null) {
            input?.close()
            output?.close()
        } else {
            input.use { i -> output.use { o -> i.copyTo(o, 256 * 1024) } }
            done = true
        }
    } catch (e: SecurityException) {
        throw e
    } catch (e: Exception) {
        // done tetap false
    } finally {
        if (!done) runCatching { DocumentsContract.deleteDocument(r, dst) } // jangan tinggalkan file separuh
    }
    return if (done) dst else null
}

/**
 * Potong tanpa pindah bawaan penyedia: salin lalu hapus asal. Asal gagal dihapus = salinan file ditarik lagi, jadi tidak ada
 * dobel waktu item dicoba lagi dari papan klip. Folder dibiarkan: isi asalnya bisa saja sudah sebagian terhapus, jadi salinannya
 * satu-satunya yang utuh. Jalankan di IO.
 */
private fun moveByCopy(ctx: Context, tree: Uri, item: ClipItem, src: Uri, dest: Uri): Boolean {
    val copy = copyManual(ctx, tree, item.docId, item.name, item.mime, dest) ?: return false
    var removed = false
    try {
        removed = DocumentsContract.deleteDocument(ctx.contentResolver, src)
    } finally {
        if (!removed && !item.isDir) runCatching { DocumentsContract.deleteDocument(ctx.contentResolver, copy) }
    }
    return removed
}

/**
 * Tempel [items] ke folder [destId]. Salin: coba salin bawaan penyedia (cepat), kalau gagal (termasuk nama sudah ada)
 * salin manual dengan nama unik "nama (1)". Potong: coba pindah bawaan penyedia, kalau gagal salin manual lalu hapus asal.
 * Potong ke folder asal sendiri dilewati. Berhenti di izin tulis yang ditolak. Hasilnya memuat [PasteResult.movedIds]:
 * hanya item itu yang boleh keluar dari papan klip. Jalankan di IO.
 */
internal fun pasteItems(ctx: Context, tree: Uri, destId: String, op: ClipOp, items: List<ClipItem>): PasteResult {
    val r = ctx.contentResolver
    val dest = DocumentsContract.buildDocumentUriUsingTree(tree, destId)
    var ok = 0
    var failed = 0
    var skipped = 0
    val movedIds = HashSet<String>()
    for ((idx, it) in items.withIndex()) {
        val src = DocumentsContract.buildDocumentUriUsingTree(tree, it.docId)
        try {
            if (op == ClipOp.CUT) {
                if (it.parentId == destId) {
                    skipped++
                    continue
                }
                val moved = if (it.parentId.isEmpty()) {
                    null
                } else {
                    try {
                        DocumentsContract.moveDocument(r, src, DocumentsContract.buildDocumentUriUsingTree(tree, it.parentId), dest)
                    } catch (e: SecurityException) {
                        throw e
                    } catch (e: Exception) {
                        null
                    }
                }
                if (moved != null || moveByCopy(ctx, tree, it, src, dest)) {
                    ok++
                    movedIds.add(it.docId)
                } else {
                    failed++
                }
            } else {
                val copied = try {
                    DocumentsContract.copyDocument(r, src, dest)
                } catch (e: SecurityException) {
                    throw e
                } catch (e: Exception) {
                    null
                }
                if (copied != null || copyManual(ctx, tree, it.docId, it.name, it.mime, dest) != null) ok++ else failed++
            }
        } catch (e: SecurityException) {
            return PasteResult(ok, failed + (items.size - idx), skipped, true, movedIds)
        } catch (e: Exception) {
            failed++
        }
    }
    return PasteResult(ok, failed, skipped, false, movedIds)
}
