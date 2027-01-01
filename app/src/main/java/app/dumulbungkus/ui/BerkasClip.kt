package app.dumulbungkus.ui

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.dumulbungkus.R
import app.dumulbungkus.core.FreeName
import app.dumulbungkus.download.PartNames
import app.dumulbungkus.download.SafFinal
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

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

    /** Buang hanya item yang sudah berhasil ditempel ([ids] = docId saat dimasukkan ke papan klip); yang gagal atau dilewati tetap. */
    fun drop(ids: Set<String>) {
        items.removeAll { it.docId in ids }
        if (items.isEmpty()) clear()
    }
}

/** [doneIds] = docId (di papan klip) item yang benar-benar sudah ditempel, Salin maupun Potong; item gagal dan dilewati tidak ada di sini. */
internal class PasteResult(val ok: Int, val failed: Int, val skipped: Int, val noPermission: Boolean, val doneIds: Set<String> = emptySet(), val sisaAsal: Int = 0)

/** v0.36.585: nama bebas di folder tujuan; bentrok jadi "nama (1).ext", "nama (2).ext", dst (tanpa ekstensi: di ekor). */
internal fun freePasteName(name: String, usedLower: Set<String>): String {
    if (!PartNames.dipakai(name, usedLower)) return name
    return FreeName.bebas(
        FreeName.kandidat(name, mulai = 1, termasukAsli = false),
        maksCek = 999,
    ) { PartNames.dipakai(it, usedLower) } ?: FreeName.numbered(name, 1000)
}

// v0.36.666 (O1): pengumuman ditunda memakai SafFinal.Pending satu pintu, mime ikut dibawa
// (dulu mime salin/pindah dibuang di announceTree/PendingAnnounce lama).

/** Nama (huruf kecil) yang sudah ada di [destParent]; null = daftar gagal dibaca, bukan folder kosong. */
private fun usedNames(ctx: Context, destParent: Uri): Set<String>? = try {
    val kids = DocumentsContract.buildChildDocumentsUriUsingTree(destParent, DocumentsContract.getDocumentId(destParent))
    ctx.contentResolver.query(kids, arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)?.use { c ->
        val used = HashSet<String>()
        while (c.moveToNext()) c.getString(0)?.let { used.add(it.lowercase()) }
        used
    }
} catch (e: SecurityException) {
    throw e
} catch (e: Exception) {
    null
}

/**
 * v0.36.768: salin/pindah bawaan penyedia hanya untuk nama yang terbukti bebas. Gagal-saat-nama-ada itu perilaku
 * penyedia, bukan jaminan API: penyedia yang menimpa akan menghapus file lama.
 */
internal fun bolehBawaan(name: String, usedLower: Set<String>?): Boolean =
    usedLower != null && !PartNames.dipakai(name, usedLower)

/** Umumkan hasil bawaan penyedia; folder ikut isinya satu-satu supaya file media di dalamnya terindeks. */
internal fun announceTree(ctx: Context, tree: Uri, uri: Uri, parent: Uri?, name: String, mime: String) {
    SafFinal.publish(ctx, uri, parent, SafFinal.actualName(ctx, uri, name), mime.takeIf { it != DocumentsContract.Document.MIME_TYPE_DIR }, null)
    if (mime != DocumentsContract.Document.MIME_TYPE_DIR) return
    val id = runCatching { DocumentsContract.getDocumentId(uri) }.getOrNull() ?: return
    for (k in listDir(ctx, tree, id).orEmpty()) {
        announceTree(ctx, tree, DocumentsContract.buildDocumentUriUsingTree(tree, k.docId), uri, k.name, k.mime)
    }
}

/** v0.36.585: kumpulkan pohon asal sebelum pindah/hapus, supaya entri lama anak folder ikut dibersihkan dari indeks. */
internal fun collectRemoved(ctx: Context, tree: Uri, uri: Uri, parent: Uri?, name: String, mime: String, out: MutableList<SafFinal.Pending>) {
    out.add(SafFinal.Pending(uri, parent, name, mime.takeIf { it != DocumentsContract.Document.MIME_TYPE_DIR }, removed = true))
    if (mime != DocumentsContract.Document.MIME_TYPE_DIR) return
    val id = runCatching { DocumentsContract.getDocumentId(uri) }.getOrNull() ?: return
    for (k in listDir(ctx, tree, id).orEmpty()) {
        collectRemoved(ctx, tree, DocumentsContract.buildDocumentUriUsingTree(tree, k.docId), uri, k.name, k.mime, out)
    }
}

/** Ukuran dokumen dari penyedia; null = tidak dilaporkan/tidak terbaca, bukan bukti nol. */
private fun documentSize(ctx: Context, uri: Uri): Long? = runCatching {
    ctx.contentResolver.query(uri, arrayOf(DocumentsContract.Document.COLUMN_SIZE), null, null, null)?.use { c ->
        if (c.moveToFirst() && !c.isNull(0)) c.getLong(0).takeIf { it >= 0L } else null
    }
}.getOrNull()

/**
 * v0.36.805 (#2): ukuran asal yang bisa dipakai membuktikan salinan utuh: kolom SIZE, kalau kosong ukuran deskriptor
 * berkasnya. null = tidak ada bukti (mis. penyedia mengalirkan lewat pipa).
 */
private fun ukuranAsal(ctx: Context, uri: Uri): Long? = documentSize(ctx, uri)
    ?: runCatching { ctx.contentResolver.openFileDescriptor(uri, "r")?.use { it.statSize.takeIf { n -> n >= 0L } } }.getOrNull()

/** v0.36.805 (#2): tiap berkas di bawah asal punya ukuran; daftar folder gagal dibaca = belum terbukti. */
private fun semuaBerukuran(ctx: Context, tree: Uri, docId: String, mime: String): Boolean {
    if (mime != DocumentsContract.Document.MIME_TYPE_DIR) {
        return ukuranAsal(ctx, DocumentsContract.buildDocumentUriUsingTree(tree, docId)) != null
    }
    val kids = listDir(ctx, tree, docId) ?: return false
    return kids.all { semuaBerukuran(ctx, tree, it.docId, it.mime) }
}

/**
 * Salin isi satu dokumen ke [destParent] lewat baca-tulis biasa (folder ikut isinya). v0.36.585: file ditulis sebagai
 * ".part" octet-stream lalu di-rename ke nama final bebas sesudah stream ditutup (pelajaran 584: dokumen final tidak
 * lahir 0 byte yang diindeks MediaStore), pengumumannya ditunda ke [pending]. Hasil: Uri salinan, atau null kalau
 * gagal. Gagal = tidak ada sisa: file separuh dihapus, dan folder yang salah satu isinya gagal ditarik seluruhnya
 * (semua atau tidak sama sekali). v0.36.684: byte yang terbaca wajib sama dengan ukuran asal yang diketahui dan
 * ukuran tujuan sesudah ditutup wajib sama dengan byte itu, sebelum rename/announce; Potong karena itu tidak
 * menghapus asal di atas salinan yang terpotong diam-diam. Jalankan di IO.
 */
private fun copyManual(
    ctx: Context,
    tree: Uri,
    srcId: String,
    name: String,
    mime: String,
    destParent: Uri,
    pending: MutableList<SafFinal.Pending>,
): Uri? {
    val r = ctx.contentResolver
    if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
        val dirName = freePasteName(name, usedNames(ctx, destParent) ?: return null)
        val dir = DocumentsContract.createDocument(r, destParent, mime, dirName) ?: return null
        val isi = listDir(ctx, tree, DocumentsContract.getDocumentId(dir))
        if (isi == null || isi.isNotEmpty()) return null // folder lama: jangan tulis, jangan hapus
        var ok = false
        val mine = ArrayList<SafFinal.Pending>()
        try {
            val kids = listDir(ctx, tree, srcId)
            if (kids != null) {
                ok = true
                for (k in kids) {
                    if (copyManual(ctx, tree, k.docId, k.name, k.mime, dir, mine) == null) {
                        ok = false // satu anak gagal: sisanya sia-sia, seluruh folder tujuan dibuang di bawah
                        break
                    }
                }
            }
        } finally {
            if (!ok) runCatching { DocumentsContract.deleteDocument(r, dir) } // juga kalau izin ditolak di tengah jalan
        }
        if (!ok) return null
        pending.add(SafFinal.Pending(dir, destParent, SafFinal.actualName(ctx, dir, dirName)))
        pending.addAll(mine)
        return dir
    }
    val src = DocumentsContract.buildDocumentUriUsingTree(tree, srcId)
    val srcSize = ukuranAsal(ctx, src)
    val finalName = freePasteName(name, usedNames(ctx, destParent) ?: return null)
    val dst = DocumentsContract.createDocument(r, destParent, "application/octet-stream", SafFinal.partName(finalName)) ?: return null
    if (!SafFinal.terbuktiKosongUri(ctx, dst)) return null // bukan terbukti kosong: jangan tulis, jangan hapus
    var done: Uri? = null
    try {
        val input = r.openInputStream(src)
        val output = r.openOutputStream(dst, "w")
        if (input == null || output == null) {
            input?.close()
            output?.close()
        } else {
            val copied = input.use { i -> output.use { o -> i.copyTo(o, 256 * 1024) } }
            if (srcSize != null && copied != srcSize) throw IOException("salinan terpotong")
            if (!SafFinal.writtenSizeOk(copied, documentSize(ctx, dst))) throw IOException("ukuran salinan tidak cocok")
            val partActual = SafFinal.actualName(ctx, dst, SafFinal.partName(finalName))
            done = SafFinal.pendingPart(ctx, dst, destParent, finalName, mime, partActual, pending)
        }
    } catch (e: SecurityException) {
        throw e
    } catch (e: Exception) {
        // done tetap null
    } finally {
        if (done == null) runCatching { DocumentsContract.deleteDocument(r, dst) } // jangan tinggalkan file separuh/.part
    }
    return done
}

/**
 * Potong tanpa pindah bawaan penyedia: salin lalu hapus asal. Asal gagal dihapus = salinan file ditarik lagi, jadi tidak ada
 * dobel waktu item dicoba lagi dari papan klip. Folder dibiarkan: isi asalnya bisa saja sudah sebagian terhapus, jadi salinannya
 * satu-satunya yang utuh. v0.36.805 (#2): ada berkas asal tanpa ukuran = salinan tidak bisa dibuktikan utuh, jadi asal
 * tidak dihapus (dua-duanya disimpan). Jalankan di IO.
 */
private enum class Pindah { SELESAI, SISA_ASAL, GAGAL }

private fun moveByCopy(ctx: Context, tree: Uri, item: ClipItem, src: Uri, dest: Uri): Pindah {
    val pending = ArrayList<SafFinal.Pending>()
    val copy = copyManual(ctx, tree, item.docId, item.name, item.mime, dest, pending) ?: return Pindah.GAGAL
    if (!semuaBerukuran(ctx, tree, item.docId, item.mime)) {
        pending.forEach { it.fire(ctx) }
        return Pindah.SISA_ASAL
    }
    val gone = ArrayList<SafFinal.Pending>()
    val srcParent = item.parentId.takeIf { it.isNotEmpty() }
        ?.let { DocumentsContract.buildDocumentUriUsingTree(tree, it) }
    collectRemoved(ctx, tree, src, srcParent, item.name, item.mime, gone)
    var removed = false
    try {
        removed = DocumentsContract.deleteDocument(ctx.contentResolver, src)
    } catch (e: SecurityException) {
        if (!item.isDir) throw e // file: salinan ditarik di finally, lalu lapor izin ditolak
        removed = false
    } catch (_: Exception) {
        removed = false // v0.36.732 (M10): exception sesudah hapus sebagian sama dengan return false
    } finally {
        if (!removed && !item.isDir) runCatching { DocumentsContract.deleteDocument(ctx.contentResolver, copy) }
    }
    if (removed || item.isDir) {
        // v0.36.585: umumkan hanya sesudah tujuan final dan asal benar-benar hilang; folder yang asalnya gagal
        // dihapus salinannya tetap satu-satunya yang utuh, jadi tetap diumumkan.
        pending.forEach { it.fire(ctx) }
        if (removed) gone.forEach { it.fire(ctx) }
    }
    // v0.36.732: folder yang salinannya dipertahankan keluar papan klip supaya
    // tempel ulang tidak dobel, tapi dilaporkan sisa asal, bukan dipindahkan
    return when {
        removed -> Pindah.SELESAI
        item.isDir -> Pindah.SISA_ASAL
        else -> Pindah.GAGAL
    }
}

/**
 * Tempel [items] ke folder [destId]. Salin: nama bebas dicoba salin bawaan penyedia (cepat); nama sudah ada atau bawaan
 * gagal = salin manual dengan nama unik "nama (1)". Potong: sama, dengan pindah bawaan, lalu salin manual dan hapus asal.
 * Potong ke folder asal sendiri dilewati. Berhenti di izin tulis yang ditolak. Hasilnya memuat [PasteResult.doneIds]:
 * hanya item itu yang boleh keluar dari papan klip. Jalankan di IO.
 */
internal fun pasteItems(ctx: Context, tree: Uri, destId: String, op: ClipOp, items: List<ClipItem>): PasteResult {
    val r = ctx.contentResolver
    val dest = DocumentsContract.buildDocumentUriUsingTree(tree, destId)
    var ok = 0
    var failed = 0
    var skipped = 0
    var sisa = 0
    val doneIds = HashSet<String>()
    for ((idx, it) in items.withIndex()) {
        val src = DocumentsContract.buildDocumentUriUsingTree(tree, it.docId)
        try {
            if (op == ClipOp.CUT) {
                if (it.parentId == destId) {
                    skipped++
                    continue
                }
                val gone = ArrayList<SafFinal.Pending>()
                if (it.parentId.isNotEmpty()) {
                    collectRemoved(
                        ctx, tree, src,
                        DocumentsContract.buildDocumentUriUsingTree(tree, it.parentId),
                        it.name, it.mime, gone,
                    )
                }
                val moved = if (it.parentId.isEmpty() || !bolehBawaan(it.name, usedNames(ctx, dest))) {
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
                if (moved != null) {
                    // v0.36.585: pindah bawaan penyedia diumumkan di tujuan, pohon nama lama di asal dibersihkan.
                    announceTree(ctx, tree, moved, dest, it.name, it.mime)
                    gone.forEach { g -> g.fire(ctx) }
                    ok++
                    doneIds.add(it.docId)
                } else if (moveByCopy(ctx, tree, it, src, dest).also { hasil -> if (hasil == Pindah.SISA_ASAL) sisa++ } != Pindah.GAGAL) {
                    ok++
                    doneIds.add(it.docId)
                } else {
                    failed++
                }
            } else {
                val copied = try {
                    if (bolehBawaan(it.name, usedNames(ctx, dest))) DocumentsContract.copyDocument(r, src, dest) else null
                } catch (e: SecurityException) {
                    throw e
                } catch (e: Exception) {
                    null
                }
                if (copied != null) {
                    announceTree(ctx, tree, copied, dest, it.name, it.mime) // v0.36.585
                    ok++
                    doneIds.add(it.docId)
                } else {
                    val pending = ArrayList<SafFinal.Pending>()
                    if (copyManual(ctx, tree, it.docId, it.name, it.mime, dest, pending) != null) {
                        pending.forEach { p -> p.fire(ctx) }
                        ok++
                        doneIds.add(it.docId)
                    } else {
                        failed++
                    }
                }
            }
        } catch (e: SecurityException) {
            return PasteResult(ok, failed + (items.size - idx), skipped, true, doneIds, sisa)
        } catch (e: Exception) {
            failed++
        }
    }
    return PasteResult(ok, failed, skipped, false, doneIds, sisa)
}

/**
 * Tempel papan klip ke [dest] (folder yang sedang terbuka; [stack] = tumpukan subfolder yang dibuka, untuk menolak tempel folder ke
 * dalam dirinya). v0.36.336 (bedah BerkasScreen batch 13): dipindah dari layar; [onFinished] dipanggil di thread utama sesudah
 * tempel selesai (layar memakainya untuk membaca ulang daftar, tadinya `rev++` di tempat yang sama).
 */
internal fun launchPaste(ctx: Context, t: Uri, dest: String, stack: List<Pair<String, String>>, onFinished: () -> Unit) {
    val items = BerkasClip.items.toList()
    if (BerkasClip.pasting || items.isEmpty()) return
    // folder tidak boleh ditempel ke dirinya sendiri atau ke dalam isinya (folder terbuka = dia atau salah satu induk di tumpukan)
    if (items.any { it.isDir && (it.docId == dest || stack.any { s -> s.first == it.docId }) }) {
        GlassToast.makeText(ctx, R.string.berkas_paste_into_self, Toast.LENGTH_LONG).show()
        return
    }
    val op = BerkasClip.op
    val gen = BerkasClip.gen
    val app = ctx.applicationContext
    val tr: Uri = t
    BerkasClip.pasting = true
    BerkasClip.scope.launch {
        val res = try {
            pasteItems(app, tr, dest, op, items)
        } catch (e: Exception) {
            PasteResult(0, items.size, 0, false)
        }
        withContext(Dispatchers.Main) {
            BerkasClip.pasting = false
            // v0.36.688: yang sudah ditempel keluar dari papan klip, Salin maupun Potong (sekali tempel langsung
            // bersih); yang gagal atau dilewati tetap di sana untuk dicoba lagi.
            // Papan klip yang diganti selagi menempel (gen berubah) tidak disentuh.
            if (gen == BerkasClip.gen) BerkasClip.drop(res.doneIds)
            val kept = res.failed > 0
            onFinished()
            val denied = res.ok == 0 && res.noPermission
            val msg = when {
                res.sisaAsal > 0 -> app.getString(R.string.berkas_paste_sisa_asal)
                denied -> app.getString(R.string.berkas_no_write)
                res.ok == 0 && res.failed == 0 && res.skipped > 0 -> app.getString(R.string.berkas_paste_same)
                res.ok == 0 -> app.getString(if (kept) R.string.berkas_paste_fail_kept else R.string.berkas_paste_fail)
                res.failed == 0 ->
                    app.getString(if (op == ClipOp.CUT) R.string.berkas_moved_many else R.string.berkas_copied_many, res.ok)
                else -> app.getString(if (kept) R.string.berkas_paste_some_kept else R.string.berkas_paste_some, res.ok, res.failed)
            }
            GlassToast.makeText(app, msg, if (denied) Toast.LENGTH_LONG else Toast.LENGTH_SHORT).show()
        }
    }
}
