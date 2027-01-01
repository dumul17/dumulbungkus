package app.dumulbungkus.ui

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/*
 * v0.36.322 (bedah BerkasScreen batch 2): listing SAF dan penataan daftar dipindah verbatim dari BerkasScreen.kt
 * ([listDir], [searchTree], [arrange], [natural]). Satu-satunya ubahan: `private` jadi `internal` untuk yang dipakai
 * layar ([listDir], [MIN_SEARCH], [searchTree], [arrange]); [MAX_HITS], [MAX_DIRS], [natural] tetap private.
 */

/** Isi satu folder lewat satu query SAF (jauh lebih cepat dari DocumentFile.listFiles); null = gagal dibaca. */
internal fun listDir(ctx: Context, tree: Uri, parentId: String): List<Entry>? {
    try {
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, parentId)
        val cols = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED,
            DocumentsContract.Document.COLUMN_FLAGS,
        )
        val out = ArrayList<Entry>()
        val cursor = ctx.contentResolver.query(children, cols, null, null, null) ?: return null
        cursor.use { c ->
            while (c.moveToNext()) {
                out.add(
                    Entry(
                        c.getString(0),
                        c.getString(1) ?: "?",
                        c.getString(2) ?: "",
                        if (c.isNull(3)) -1L else c.getLong(3),
                        if (c.isNull(4)) 0L else c.getLong(4),
                        if (c.isNull(5)) 0 else c.getInt(5),
                    ).also { it.parentId = parentId },
                )
            }
        }
        return out
    } catch (e: Exception) {
        return null
    }
}

internal const val MIN_SEARCH = 2 // huruf minimal sebelum pencarian ke subfolder mulai
private const val MAX_HITS = 2000 // batas hasil (RAM sempit): lebih dari ini pemindaian berhenti dan ditandai dibatasi
private const val MAX_DIRS = 3000 // batas folder yang dibaca per pencarian

/**
 * Cari [q] pada nama file dan folder di [startId] dan semua subfolder di bawahnya (lebar dulu, satu query SAF per
 * folder). [q] kosong = semua file (folder tidak ikut daftar, hanya dimasuki): dipakai saklar Subfolder. Hasil diisi [Entry.parentPath] (jalur folder induk). Hasil sementara dikirim lewat [onProgress] kira-kira
 * tiap 0,4 detik. Mengembalikan true
 * kalau berhenti karena batas ([MAX_HITS] atau [MAX_DIRS]). Batal kalau coroutine dibatalkan.
 */
internal suspend fun searchTree(
    ctx: Context,
    tree: Uri,
    startId: String,
    q: String,
    onProgress: (List<Entry>) -> Unit,
): Boolean = walkTree(startId, q, { listDir(ctx, tree, it) }, onProgress)

/** Badan [searchTree] dengan pembaca folder [list] terpisah supaya bisa dites tanpa SAF. */
internal suspend fun walkTree(
    startId: String,
    q: String,
    list: (String) -> List<Entry>?,
    onProgress: (List<Entry>) -> Unit,
): Boolean {
    val hits = ArrayList<Entry>()
    val queue = ArrayDeque<Pair<String, String>>() // (docId folder, jalur relatif)
    queue.addLast(startId to "")
    // v0.36.809 (M13): folder yang sama (penyedia yang bersiklus atau menaruhnya di dua induk) cukup sekali
    val visited = hashSetOf(startId)
    var dirs = 0
    var capped = false
    var lastPush = 0L
    while (queue.isNotEmpty() && !capped) {
        currentCoroutineContext().ensureActive()
        val (id, path) = queue.removeFirst()
        dirs++
        if (dirs > MAX_DIRS) {
            capped = true
            break
        }
        val children = list(id) ?: continue
        for (e in children) {
            if (e.isDir && !visited.add(e.docId)) continue
            if (e.isDir) queue.addLast(e.docId to (if (path.isEmpty()) e.name else "$path / ${e.name}"))
            if ((q.isNotEmpty() || !e.isDir) && e.name.contains(q, ignoreCase = true)) {
                e.parentPath = path
                hits.add(e)
                if (hits.size >= MAX_HITS) {
                    capped = true
                    break
                }
            }
        }
        val now = System.currentTimeMillis()
        if (now - lastPush >= 400L) {
            lastPush = now
            currentCoroutineContext().ensureActive()
            onProgress(ArrayList(hits))
        }
    }
    currentCoroutineContext().ensureActive()
    onProgress(ArrayList(hits))
    return capped
}

/** Saring nama dan kategori (folder selalu lolos kategori supaya bisa masuk subfolder), lalu urutkan: folder dulu. */
internal fun arrange(list: List<Entry>, cat: Cat, sort: Sort, desc: Boolean, query: String): List<Entry> {
    val q = query.trim()
    val shown = list.filter {
        (q.isEmpty() || it.name.contains(q, ignoreCase = true)) && (it.isDir || cat == Cat.Semua || it.cat == cat)
    }
    return shown.sortedWith { a, b ->
        if (a.isDir != b.isDir) {
            if (a.isDir) -1 else 1
        } else {
            var c = when (sort) {
                Sort.Nama -> natural(a.name, b.name)
                Sort.Ukuran -> a.size.compareTo(b.size)
                Sort.Tanggal -> a.modified.compareTo(b.modified)
            }
            if (desc) c = -c
            if (c != 0) c else natural(a.name, b.name)
        }
    }
}

/** Urutan nama yang memperlakukan angka sebagai angka (episode 2 sebelum episode 10). */
private fun natural(a: String, b: String): Int {
    var i = 0
    var j = 0
    while (i < a.length && j < b.length) {
        val ca = a[i]
        val cb = b[j]
        if (ca.isDigit() && cb.isDigit()) {
            var ei = i
            while (ei < a.length && a[ei].isDigit()) ei++
            var ej = j
            while (ej < b.length && b[ej].isDigit()) ej++
            val na = a.substring(i, ei).trimStart('0')
            val nb = b.substring(j, ej).trimStart('0')
            if (na.length != nb.length) return na.length - nb.length
            val c = na.compareTo(nb)
            if (c != 0) return c
            i = ei
            j = ej
        } else {
            val c = ca.lowercaseChar().compareTo(cb.lowercaseChar())
            if (c != 0) return c
            i++
            j++
        }
    }
    return (a.length - i) - (b.length - j)
}
