package app.dumulbungkus.ui

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Point
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.DocumentsContract
import android.util.Log
import android.util.LruCache
import android.webkit.MimeTypeMap
import java.io.DataInputStream
import java.io.FileInputStream
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.dumulbungkus.storage.DlSession
import app.dumulbungkus.download.DownloadHub
import app.dumulbungkus.download.PartIdentity
import app.dumulbungkus.storage.Prefs
import app.dumulbungkus.R
import app.dumulbungkus.storage.Sessions
import app.dumulbungkus.media.AudioExtract
import app.dumulbungkus.media.TsRemux
import app.dumulbungkus.extract.Sources
import app.dumulbungkus.download.ZipDirectory
import app.dumulbungkus.download.ZipProgress
import app.dumulbungkus.download.ZipRead
import app.dumulbungkus.ui.formatSize
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/*
 * Tab Berkas (Fase 6, versi pertama; sebelumnya Activity sendiri): pilih satu folder (misalnya folder tujuan mode
 * folder), telusuri subfolder, cari nama (sampai ke subfolder), saring per kategori (video, audio, foto, dokumen), urutkan, tampilan grid 3
 * kolom dengan gambar mini atau daftar. Bilah atas ala ZArchiver: panah naik, judul folder + jalur induk (ketuk untuk
 * melompat), ikon cari, ikon jenis tampilan (popup: Daftar, Grid, saklar Subfolder, urutan Nama/Ukuran/Tanggal + Menurun),
 * dan menu titik tiga (Pilih-Banyak, Ganti folder); mode cari menampilkan kolom dan chip kategori. Saklar Subfolder
 * (global, diingat) = daftar datar semua file di folder ini dan semua subfolder. Ketuk video, audio, atau foto memunculkan lembar aksi singkat (Buka, Buka dengan); app tidak punya pemutar
 * atau penampil sendiri, jadi dibuka lewat app luar. File lain dibuka lewat dialog "Buka dengan". Tahan lama pada file:
 * lembar aksi lengkap (Buka, Buka dengan, Informasi, Bagikan, Ganti nama, Hapus); pada folder: Ganti nama dan Hapus.
 *
 * Hapus dan ganti nama satu per satu (v0.35.0), dengan konfirmasi untuk hapus. Pilih-Banyak (v0.35.2, ⋮): centang beberapa
 * file/folder lalu hapus sekaligus (satu konfirmasi, hasil "N terhapus, M gagal"; ganti nama tetap satu per satu). File `.part` tidak ikut Pilih-Banyak
 * supaya tidak mengganggu unduhan yang menulis di folder yang sama; satu `.part` yang tidak sedang ditulis bisa dihapus dengan tahan lama + konfirmasi.
 *
 * v0.35.107: (1) ketuk gambar mini = tandai (masuk mode Pilih-Banyak), ketuk teks nama = buka seperti biasa; (2) video
 * punya gambar mini (satu frame lewat MediaMetadataRetriever kalau penyedia dokumen tidak memberi); (3) Buat folder/file
 * (⋮ → Buat baru), Salin dan Potong (bilah Pilih-Banyak atau lembar aksi), Tempel (bilah Tempel di atas daftar, tujuannya
 * folder yang sedang terbuka). Papan klip ([BerkasClip]) hidup selama proses hidup, tidak ikut hilang saat pindah folder.
 *
 * Penanda zip dan Lanjutkan (v0.35.4): zip yang kelihatan di layar dibaca ujungnya ([ZipDirectory], maksimal ±64 KB untuk
 * penutupnya, hasilnya di-cache) lalu diberi penanda Utuh, Belum lengkap (x dari y file), Terpotong, atau Tidak bisa dicek;
 * jumlah file dibandingkan dengan catatan unduhan. Ketuk `.part`, atau zip yang terpotong atau belum lengkap, membuka lembar
 * aksi dengan baris Lanjutkan unduhan kalau ada catatan yang cocok; barisnya memanggil [BerkasScreen]'s `onResumeSession`
 * (alur Lanjutkan yang sama dengan Lainnya dan Antrean).
 * Sifat berdiri sendiri berubah di sini: folder dan pengaturan penelusuran tetap milik layar ini (`BerkasStore`), dan
 * tidak membaca `Prefs`, `FolderSink`, atau `DownloadHub`, tapi catatan unduhan ([Sessions]) dibaca (baca saja), dan
 * status "ada unduhan berjalan" masuk lewat parameter `busy`.
 */

/** Posisi penelusuran dan saringan bertahan selama proses hidup: halaman tab dibuang dari komposisi saat digeser. */
private object BerkasNav {
    val stack = mutableStateListOf<Pair<String, String>>() // (docId, nama) subfolder yang dibuka
    var cat by mutableStateOf(Cat.Semua)
    var query by mutableStateOf("")
    var searchOn by mutableStateOf(false)

    fun closeSearch() {
        searchOn = false
        cat = Cat.Semua
        query = ""
    }

    fun reset() {
        stack.clear()
        closeSearch()
    }
}

private enum class Cat(@StringRes val label: Int, val color: Color) {
    Semua(R.string.berkas_cat_all, Color(0xFF3FB950)),
    Video(R.string.berkas_cat_video, Color(0xFFB388FF)),
    Audio(R.string.berkas_cat_audio, Color(0xFFFF8A65)),
    Foto(R.string.berkas_cat_photo, Color(0xFF4DB6AC)),
    Dokumen(R.string.berkas_cat_doc, Color(0xFFFFD54F)),
}

private enum class Sort(@StringRes val label: Int) {
    Nama(R.string.berkas_sort_name),
    Ukuran(R.string.berkas_sort_size),
    Tanggal(R.string.berkas_sort_date),
}

/** Folder dan urutan yang dipilih untuk penjelajah ini (terpisah dari pengaturan unduhan di `Prefs`). */
private object BerkasStore {
    private const val FILE = "berkas_prefs"
    private const val KEY_FOLDER = "folder"
    private const val KEY_SORT = "sort"
    private const val KEY_DESC = "desc"

    private fun sp(ctx: Context) = ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun load(ctx: Context): Uri? = sp(ctx).getString(KEY_FOLDER, null)?.let { Uri.parse(it) }

    fun save(ctx: Context, uri: Uri) {
        sp(ctx).edit().putString(KEY_FOLDER, uri.toString()).apply()
    }

    fun sort(ctx: Context): Sort = Sort.values().getOrElse(sp(ctx).getInt(KEY_SORT, 0)) { Sort.Nama }

    fun desc(ctx: Context): Boolean = sp(ctx).getBoolean(KEY_DESC, false)

    fun grid(ctx: Context): Boolean = sp(ctx).getBoolean("grid", true)

    fun flat(ctx: Context): Boolean = sp(ctx).getBoolean("flat", false)

    fun saveFlat(ctx: Context, flat: Boolean) {
        sp(ctx).edit().putBoolean("flat", flat).apply()
    }

    fun saveGrid(ctx: Context, grid: Boolean) {
        sp(ctx).edit().putBoolean("grid", grid).apply()
    }

    fun saveSort(ctx: Context, sort: Sort, desc: Boolean) {
        sp(ctx).edit().putInt(KEY_SORT, sort.ordinal).putBoolean(KEY_DESC, desc).apply()
    }
}

private val VIDEO_EXT = setOf("mp4", "mkv", "webm", "avi", "mov", "m4v", "3gp", "ts", "flv", "wmv", "mpg", "mpeg")
private val AUDIO_EXT = setOf("mp3", "m4a", "aac", "flac", "ogg", "opus", "wav", "wma", "amr", "mid")
private val IMAGE_EXT = setOf("jpg", "jpeg", "png", "gif", "webp", "heic", "heif", "bmp", "avif")
private val DOC_EXT = setOf(
    "pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "odt", "ods", "odp", "rtf",
    "txt", "md", "csv", "epub", "html", "htm", "json", "xml", "log",
)

private fun isDocMime(m: String): Boolean =
    m.startsWith("text/") || m == "application/pdf" || m == "application/msword" || m == "application/rtf" ||
        m == "application/epub+zip" || m.startsWith("application/vnd.ms-") ||
        m.startsWith("application/vnd.openxmlformats") || m.startsWith("application/vnd.oasis")

private class Entry(
    val docId: String,
    val name: String,
    val mime: String,
    val size: Long,
    val modified: Long,
    val flags: Int,
) {
    /** Hanya hasil cari rekursif: jalur folder induk relatif terhadap folder yang dicari (kosong = folder itu sendiri). */
    var parentPath: String = ""

    /** Id dokumen folder induk (diisi [listDir]); dipakai Potong (pindah) dan Salin. */
    var parentId: String = ""

    val canThumb: Boolean get() = !isDir && (flags and DocumentsContract.Document.FLAG_SUPPORTS_THUMBNAIL) != 0
    val isDir: Boolean get() = mime == DocumentsContract.Document.MIME_TYPE_DIR
    val isPart: Boolean get() = !isDir && name.endsWith(".part", ignoreCase = true)
    val cat: Cat
        get() {
            if (isDir) return Cat.Semua
            val ext = name.substringAfterLast('.', "").lowercase()
            return when {
                mime.startsWith("video/") || ext in VIDEO_EXT -> Cat.Video
                mime.startsWith("audio/") || ext in AUDIO_EXT -> Cat.Audio
                mime.startsWith("image/") || ext in IMAGE_EXT -> Cat.Foto
                isDocMime(mime) || ext in DOC_EXT -> Cat.Dokumen
                else -> Cat.Semua
            }
        }
    val isMedia: Boolean get() = !isDir && !isPart && (cat == Cat.Video || cat == Cat.Audio)
    val isVideo: Boolean get() = !isDir && !isPart && cat == Cat.Video
    val isZip: Boolean get() = !isDir && !isPart && name.endsWith(".zip", ignoreCase = true)

    /** v0.36.9: video MPEG-TS (hasil unduhan HLS) yang bisa diubah ke MP4. */
    val isTs: Boolean get() = !isDir && !isPart && name.endsWith(".ts", ignoreCase = true)

    /** v0.36.132: video yang suaranya bisa diambil jadi `.m4a` ([AudioExtract]). */
    val canExtractAudio: Boolean get() = !isDir && !isPart && AudioExtract.canExtract(name)

    /** Ketuk membuka lembar aksi singkat (video, audio, foto), bukan dialog Buka dengan. */
    val opensSheet: Boolean get() = !isDir && !isPart && (cat == Cat.Video || cat == Cat.Audio || cat == Cat.Foto)

    /** Penyedia tidak melarang hapus/ganti nama (flags 0 = tidak diketahui, dicoba saja). */
    val canDelete: Boolean get() = flags == 0 || (flags and DocumentsContract.Document.FLAG_SUPPORTS_DELETE) != 0
    val canRename: Boolean get() = flags == 0 || (flags and DocumentsContract.Document.FLAG_SUPPORTS_RENAME) != 0
}

/** Isi satu folder lewat satu query SAF (jauh lebih cepat dari DocumentFile.listFiles); null = gagal dibaca. */
private fun listDir(ctx: Context, tree: Uri, parentId: String): List<Entry>? {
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

private const val MIN_SEARCH = 2 // huruf minimal sebelum pencarian ke subfolder mulai
private const val MAX_HITS = 2000 // batas hasil (RAM sempit): lebih dari ini pemindaian berhenti dan ditandai dibatasi
private const val MAX_DIRS = 3000 // batas folder yang dibaca per pencarian

/**
 * Cari [q] pada nama file dan folder di [startId] dan semua subfolder di bawahnya (lebar dulu, satu query SAF per
 * folder). [q] kosong = semua file (folder tidak ikut daftar, hanya dimasuki): dipakai saklar Subfolder. Hasil diisi [Entry.parentPath] (jalur folder induk). Hasil sementara dikirim lewat [onProgress] kira-kira
 * tiap 0,4 detik. Mengembalikan true
 * kalau berhenti karena batas ([MAX_HITS] atau [MAX_DIRS]). Batal kalau coroutine dibatalkan.
 */
private suspend fun searchTree(
    ctx: Context,
    tree: Uri,
    startId: String,
    q: String,
    onProgress: (List<Entry>) -> Unit,
): Boolean {
    val hits = ArrayList<Entry>()
    val queue = ArrayDeque<Pair<String, String>>() // (docId folder, jalur relatif)
    queue.addLast(startId to "")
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
        val list = listDir(ctx, tree, id) ?: continue
        for (e in list) {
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
private fun arrange(list: List<Entry>, cat: Cat, sort: Sort, desc: Boolean, query: String): List<Entry> {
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

private fun sizeText(b: Long): String = when {
    b < 0L -> ""
    b < 1024L -> "$b B"
    b < 1024L * 1024 -> String.format("%.0f KB", b / 1024.0)
    b < 1024L * 1024 * 1024 -> String.format("%.1f MB", b / (1024.0 * 1024))
    else -> String.format("%.2f GB", b / (1024.0 * 1024 * 1024))
}

private fun docUri(tree: Uri, e: Entry): Uri = DocumentsContract.buildDocumentUriUsingTree(tree, e.docId)

private fun viewIntent(tree: Uri, e: Entry): Intent {
    val uri = docUri(tree, e)
    return Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(uri, e.mime.ifEmpty { "*/*" })
        clipData = ClipData.newRawUri("", uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
}

/** Dialog "Buka dengan" selalu muncul, walau sudah ada app bawaan untuk jenis file ini. */
private enum class OpResult { OK, NO_PERMISSION, FAILED }

/** Hapus permanen satu file atau folder (folder beserta isinya, oleh penyedia). Jalankan di IO. */
private fun deleteEntry(ctx: Context, tree: Uri, e: Entry): OpResult = try {
    if (DocumentsContract.deleteDocument(ctx.contentResolver, docUri(tree, e))) OpResult.OK else OpResult.FAILED
} catch (ex: SecurityException) {
    OpResult.NO_PERMISSION
} catch (ex: Exception) {
    OpResult.FAILED
}

/** Ganti nama; pada sukses mengembalikan id dokumen baru (id berbasis jalur ikut berubah, bisa null). Jalankan di IO. */
private fun renameEntry(ctx: Context, tree: Uri, e: Entry, newName: String): Pair<OpResult, String?> = try {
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
private fun under(e: Entry, dir: Entry): Boolean {
    val d = pathOf(dir)
    return e.parentPath == d || e.parentPath.startsWith("$d / ")
}

/** Buang dari pilihan item yang berada di dalam folder yang ikut terpilih: folder terhapus beserta isinya, jadi menghapus anaknya lagi pasti gagal. */
private fun pruneNested(sel: Collection<Entry>): List<Entry> {
    val dirs = sel.filter { it.isDir }
    if (dirs.isEmpty()) return sel.toList()
    return sel.filter { e -> dirs.none { d -> under(e, d) } }
}

private class BatchResult(val ok: Int, val failed: Int, val noPermission: Boolean, val okIds: Set<String>)

/** Hapus banyak item satu per satu; berhenti di izin tulis yang ditolak (sisanya pasti gagal juga). `.part` tidak pernah disentuh. Jalankan di IO. */
private fun deleteMany(ctx: Context, tree: Uri, list: List<Entry>): BatchResult {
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

private enum class ClipOp { COPY, CUT }

/**
 * v0.36.9: pengubahan `.ts` ke `.mp4` yang sedang jalan (satu saja). Hidup di sini, bukan di komposisi: menggeser tab membuang
 * layar Berkas, dan pengubahan yang besar tidak boleh ikut batal.
 */
private object BerkasRemux {
    var name by mutableStateOf<String?>(null)
    var audio by mutableStateOf(false) // v0.36.132: pekerjaan yang jalan = ekstrak audio (judul dialog beda), bukan ubah ke MP4
    var pct by mutableIntStateOf(0)
    var job: Job? = null
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
}

private class RemuxOutcome(val ok: Boolean, val cancelled: Boolean = false, val error: String = "")

/** Nama `base.mp4` kalau bebas di folder [parent], kalau tidak `base (2).mp4`, `base (3).mp4`, dst. */
private fun freeMp4Name(ctx: Context, parent: Uri, base: String, ext: String = "mp4"): String {
    val used = HashSet<String>()
    try {
        val kids = DocumentsContract.buildChildDocumentsUriUsingTree(parent, DocumentsContract.getDocumentId(parent))
        ctx.contentResolver.query(kids, arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)?.use { c ->
            while (c.moveToNext()) c.getString(0)?.let { used.add(it.lowercase()) }
        }
    } catch (_: Exception) {
    }
    var n = "$base.$ext"
    var i = 2
    while (n.lowercase() in used && i < 1000) n = "$base ($i).$ext".also { i++ }
    return n
}

/** Ubah [e] (`.ts`) jadi `.mp4` di folder yang sama; `.ts` asli tidak disentuh. Hasil setengah jadi dihapus. Jalankan di IO. */
private fun remuxEntry(ctx: Context, tree: Uri, e: Entry, job: Job?, onPct: (Int) -> Unit): RemuxOutcome {
    if (e.parentId.isEmpty()) return RemuxOutcome(false, error = ctx.getString(R.string.berkas_remux_no_parent))
    val parent = DocumentsContract.buildDocumentUriUsingTree(tree, e.parentId)
    // v0.36.64: tidak mengandalkan penyedia dokumen untuk nama kembar (sebagian menimpa): pilih nama bebas sendiri
    val outName = freeMp4Name(ctx, parent, e.name.substringBeforeLast('.'))
    val dst = try {
        DocumentsContract.createDocument(ctx.contentResolver, parent, "video/mp4", outName)
    } catch (ex: SecurityException) {
        return RemuxOutcome(false, error = ctx.getString(R.string.berkas_no_write))
    } catch (ex: Exception) {
        null
    } ?: return RemuxOutcome(false, error = ctx.getString(R.string.berkas_remux_fail, ctx.getString(R.string.berkas_remux_no_target)))
    val dropDst = {
        try {
            DocumentsContract.deleteDocument(ctx.contentResolver, dst)
        } catch (_: Exception) {
        }
    }
    return try {
        TsRemux.remux(ctx, docUri(tree, e), dst, e.size, onPct) { job?.isActive == false }
        RemuxOutcome(true)
    } catch (c: TsRemux.Cancelled) {
        dropDst()
        RemuxOutcome(false, cancelled = true)
    } catch (f: TsRemux.Fail) {
        dropDst()
        RemuxOutcome(false, error = ctx.getString(R.string.berkas_remux_fail, f.message.orEmpty()))
    } catch (ex: Exception) {
        dropDst()
        RemuxOutcome(false, error = ctx.getString(R.string.berkas_remux_fail, ex.message.orEmpty()))
    }
}

/** v0.36.132: ambil suara [e] jadi `.m4a` di folder yang sama; file asli tidak disentuh. Hasil setengah jadi dihapus. Jalankan di IO. */
private fun audioEntry(ctx: Context, tree: Uri, e: Entry, job: Job?, onPct: (Int) -> Unit): RemuxOutcome {
    if (e.parentId.isEmpty()) return RemuxOutcome(false, error = ctx.getString(R.string.berkas_remux_no_parent))
    val parent = DocumentsContract.buildDocumentUriUsingTree(tree, e.parentId)
    val outName = freeMp4Name(ctx, parent, e.name.substringBeforeLast('.'), "m4a")
    val dst = try {
        DocumentsContract.createDocument(ctx.contentResolver, parent, "audio/mp4", outName)
    } catch (ex: SecurityException) {
        return RemuxOutcome(false, error = ctx.getString(R.string.berkas_no_write))
    } catch (ex: Exception) {
        null
    } ?: return RemuxOutcome(false, error = ctx.getString(R.string.berkas_audio_fail, ctx.getString(R.string.berkas_remux_no_target)))
    val dropDst = {
        try {
            DocumentsContract.deleteDocument(ctx.contentResolver, dst)
        } catch (_: Exception) {
        }
    }
    return try {
        AudioExtract.extract(ctx, docUri(tree, e), dst, onPct) { job?.isActive == false }
        RemuxOutcome(true)
    } catch (c: AudioExtract.Cancelled) {
        dropDst()
        RemuxOutcome(false, cancelled = true)
    } catch (f: AudioExtract.Fail) {
        dropDst()
        RemuxOutcome(false, error = ctx.getString(R.string.berkas_audio_fail, f.message.orEmpty()))
    } catch (ex: Exception) {
        dropDst()
        RemuxOutcome(false, error = ctx.getString(R.string.berkas_audio_fail, ex.message.orEmpty()))
    }
}

/** Satu item di papan klip: id dokumen, folder induknya (untuk pindah), nama, dan jenis. */
private class ClipItem(val docId: String, val parentId: String, val name: String, val mime: String) {
    val isDir: Boolean get() = mime == DocumentsContract.Document.MIME_TYPE_DIR
}

/** Papan klip Berkas: hidup selama proses hidup (tidak hilang saat pindah folder atau tab); ikut folder utama yang sama. */
private object BerkasClip {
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
private class PasteResult(val ok: Int, val failed: Int, val skipped: Int, val noPermission: Boolean, val movedIds: Set<String> = emptySet())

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
private fun pasteItems(ctx: Context, tree: Uri, destId: String, op: ClipOp, items: List<ClipItem>): PasteResult {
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

/** Buat folder atau file kosong di [parentId]. Nama bentrok dibuat unik oleh penyedia, jadi pemanggil memeriksanya dulu. Jalankan di IO. */
private fun createEntry(ctx: Context, tree: Uri, parentId: String, name: String, folder: Boolean): OpResult = try {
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

private fun openWith(ctx: Context, tree: Uri, e: Entry) {
    try {
        ctx.startActivity(Intent.createChooser(viewIntent(tree, e), null))
    } catch (ex: Exception) {
        Toast.makeText(ctx, R.string.berkas_no_app, Toast.LENGTH_SHORT).show()
    }
}

/** Buka langsung di app bawaan untuk jenis file ini (tanpa dialog); tidak ada app yang cocok = toast. */
private fun openDefault(ctx: Context, tree: Uri, e: Entry) {
    try {
        ctx.startActivity(viewIntent(tree, e))
    } catch (ex: Exception) {
        Toast.makeText(ctx, R.string.berkas_no_app, Toast.LENGTH_SHORT).show()
    }
}

private fun share(ctx: Context, tree: Uri, e: Entry) {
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
        Toast.makeText(ctx, R.string.berkas_no_app, Toast.LENGTH_SHORT).show()
    }
}

/**
 * Ketuk: folder dibuka, video/audio/foto memunculkan lembar aksi lewat [onMedia] (pemutarnya app luar). [resume] = catatan
 * unduhan yang cocok dengan `.part` atau zip yang belum utuh: lembar aksi dengan Lanjutkan unduhan; `.part` tanpa catatan
 * ditolak dengan toast, sisanya langsung lewat Buka dengan.
 */
private fun tap(
    ctx: Context,
    tree: Uri,
    e: Entry,
    resume: DlSession?,
    busy: Boolean,
    active: () -> List<ZipProgress>,
    onEnter: (Entry) -> Unit,
    onMedia: (Entry, DlSession?) -> Unit,
    onPart: (Entry) -> Unit,
) {
    when {
        e.isDir -> onEnter(e)
        e.opensSheet -> onMedia(e, null)
        e.isPart -> if (resume != null) onMedia(e, resume) else onPart(e)
        e.isZip && resume != null -> onMedia(e, resume) // zip terpotong atau belum lengkap yang dikenal catatan: Lanjutkan + Buka dengan
        else -> openWith(ctx, tree, e)
    }
}

/** Progres jalur yang sedang menulis `.part` ini (nama cocok), atau null kalau tidak ada yang menulisnya (v0.35.72). */
private fun writingNow(e: Entry, active: List<ZipProgress>): ZipProgress? {
    if (!e.isPart) return null
    val base = e.name.dropLast(".part".length)
    return active.firstOrNull { base.equals(it.name.substringAfterLast('/'), ignoreCase = true) }
}

/**
 * Toast untuk `.part` yang tidak bisa dilanjutkan dari sini. Sedang diunduh (nama cocok dengan file aktif) = bilang begitu
 * dengan persennya; ada unduhan lain berjalan = tunggu dulu (Download memang terkunci); selain itu petunjuk lama.
 */
private fun partToast(ctx: Context, e: Entry, busy: Boolean, active: ZipProgress?) {
    val msg = when {
        active != null ->
            ctx.getString(R.string.berkas_part_active, active.filePercent)
        busy -> ctx.getString(R.string.berkas_part_wait)
        else -> ctx.getString(R.string.berkas_part)
    }
    Toast.makeText(ctx, msg, Toast.LENGTH_SHORT).show()
}

/** Gambar mini dari penyedia dokumen (SAF), tanpa dependensi tambahan; cache memori kecil, gagal sekali tidak dicoba lagi. */
private object Thumbs {
    private val cache = object : LruCache<String, Bitmap>(24 * 1024) { // satuan KB
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount / 1024
    }
    private val failed = HashSet<String>()

    // v0.35.107: membuka video itu berat; paling banyak dua frame diambil bersamaan, sisanya antre
    private val videoGate = java.util.concurrent.Semaphore(2)

    fun peek(key: String): Bitmap? = cache.get(key)

    fun load(ctx: Context, uri: Uri, key: String, video: Boolean = false): Bitmap? {
        cache.get(key)?.let { return it }
        synchronized(failed) { if (key in failed) return null }
        var bmp: Bitmap? = try {
            DocumentsContract.getDocumentThumbnail(ctx.contentResolver, uri, Point(320, 320), null)
        } catch (e: Exception) {
            null
        }
        // video: kebanyakan penyedia (termasuk penyimpanan internal) tidak memberi gambar mini, jadi ambil satu frame sendiri
        if (bmp == null && video) bmp = videoFrame(ctx, uri)
        if (bmp != null) cache.put(key, bmp) else synchronized(failed) { failed.add(key) }
        return bmp
    }

    /** Satu frame dari video (sekitar 10% dari durasi, paling jauh detik ke-3: menghindari frame hitam di awal), dikecilkan ke 320 px. */
    private fun videoFrame(ctx: Context, uri: Uri): Bitmap? {
        videoGate.acquireUninterruptibly()
        val mmr = MediaMetadataRetriever()
        return try {
            mmr.setDataSource(ctx, uri)
            val ms = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            val atUs = if (ms > 0L) minOf(ms * 100L, 3_000_000L) else 0L
            val f = mmr.getFrameAtTime(atUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC) ?: mmr.getFrameAtTime()
            f?.let { shrink(it, 320) }
        } catch (e: Exception) {
            null
        } finally {
            runCatching { mmr.release() }
            videoGate.release()
        }
    }

    private fun shrink(b: Bitmap, max: Int): Bitmap {
        val m = maxOf(b.width, b.height)
        if (m <= max) return b
        val k = max.toFloat() / m
        val out = Bitmap.createScaledBitmap(b, (b.width * k).toInt().coerceAtLeast(1), (b.height * k).toInt().coerceAtLeast(1), true)
        if (out !== b) b.recycle()
        return out
    }
}

/** Keadaan satu zip untuk penanda di Berkas. */
private enum class Mark { OK, INCOMPLETE, TRUNCATED, UNCHECKED, SISA, SISA_PART }

/** [done] dari [total] file dari catatan (keduanya 0 kalau tidak ada catatan atau jumlahnya tidak bisa dihitung). */
private class ZipMark(val kind: Mark, val done: Int, val total: Int)

private const val BERKAS_MAX_CEN = 4L * 1024 * 1024 // daftar entry zip lebih besar dari ini = tidak bisa dicek (hemat RAM)

/** Catatan unduhan zip untuk [e]: lewat alamat, lalu id dokumen yang sama, lalu nama zip (yang terbaru). Catatan folder tidak ikut. */
private fun recFor(tree: Uri, e: Entry, sessions: List<DlSession>): DlSession? {
    val zips = sessions.filter { !it.folder }
    if (zips.isEmpty()) return null
    val uri = docUri(tree, e).toString()
    return zips.firstOrNull { it.zipUri == uri }
        ?: zips.firstOrNull { s ->
            try {
                val u = Uri.parse(s.zipUri)
                u.authority == tree.authority && DocumentsContract.getDocumentId(u) == e.docId
            } catch (_: Exception) {
                false
            }
        }
        ?: zips.firstOrNull { it.zipName.isNotEmpty() && it.zipName == e.name }
}

/** Warna label dan chip Sisa (kuning, sama dengan kategori Dokumen supaya beda dari Utuh dan Belum lengkap). */
private val SISA_COLOR = Cyber.Warn

/**
 * v0.35.46: catatan untuk [e] hanya lewat alamat atau id dokumen yang sama. Tidak ikut tebakan lewat nama zip seperti
 * [recFor], karena keputusan Sisa berujung menghapus file.
 */
private fun recStrict(tree: Uri, e: Entry, sessions: List<DlSession>): DlSession? {
    val zips = sessions.filter { !it.folder }
    val uri = docUri(tree, e).toString()
    return zips.firstOrNull { it.zipUri == uri }
        ?: zips.firstOrNull { s ->
            try {
                val u = Uri.parse(s.zipUri)
                u.authority == tree.authority && DocumentsContract.getDocumentId(u) == e.docId
            } catch (_: Exception) {
                false
            }
        }
}

/** Zip [e] (catatan [rec]) yang sisa: sudah ada zip utuh [holder] untuk link dan file yang sama. */
private class SisaHit(val e: Entry, val rec: DlSession, val holder: Entry)

private class SisaItem(val e: Entry, val rec: DlSession, val ok: Boolean)

/**
 * v0.35.46 (4.15): zip di [list] yang sisa. Zip Z sisa kalau ada zip W lain di folder yang sama, berlabel Utuh, dengan
 * link yang sama, pilihan struktur folder yang sama, dan daftar file yang mencakup semua file Z, dan W "menang" atas Z:
 * daftar W lebih besar, atau sama tetapi Z tidak Utuh, atau sama dan W lebih baru. Urutan itu tegas, jadi paling sedikit
 * satu zip utuh selalu tersisa. Yang tidak dinilai (sedang dipakai unduhan, catatan tidak pasti, zip belum bisa dicek)
 * tidak pernah ikut: bukan calon sisa dan bukan pemegang. Ukuran file bukan dasarnya.
 */
private suspend fun findSisa(
    ctx: Context,
    tree: Uri,
    list: List<Entry>,
    sessions: List<DlSession>,
    busyZips: Set<String>,
): List<SisaHit> {
    val pairs = list.filter { it.isZip }.mapNotNull { e -> recStrict(tree, e, sessions)?.let { e to it } }
    // dua zip yang memetakan ke catatan yang sama = ambigu, tidak dinilai
    val dupe = pairs.groupingBy { it.second.zipUri }.eachCount().filterValues { it > 1 }.keys
    val items = ArrayList<SisaItem>()
    for ((e, rec) in pairs) {
        if (rec.zipUri in dupe || rec.zipUri in busyZips || rec.paths.isEmpty()) continue
        val m = withContext(Dispatchers.IO) {
            ZipMarks.gate.withPermit { ZipMarks.load(ctx, tree, e, rec, zipKey(tree, e, rec), false) }
        } ?: continue
        items.add(SisaItem(e, rec, m.kind == Mark.OK && m.total > 0 && m.total == rec.paths.size))
    }
    val hits = ArrayList<SisaHit>()
    for (z in items) {
        val zp = z.rec.paths.toSet()
        var best: SisaItem? = null
        for (w in items) {
            if (w === z || !w.ok) continue
            if (!Sessions.sameLink(w.rec.link, z.rec.link) || w.rec.keepFolders != z.rec.keepFolders) continue
            val wp = w.rec.paths.toSet()
            if (!wp.containsAll(zp)) continue
            val menang = wp.size > zp.size || !z.ok || w.rec.time > z.rec.time ||
                (w.rec.time == z.rec.time && w.rec.zipUri > z.rec.zipUri)
            if (!menang) continue
            if (best == null || w.rec.time > best.rec.time) best = w
        }
        if (best != null) hits.add(SisaHit(z.e, z.rec, best.e))
    }
    return hits
}

/** v0.35.51: `.part` [e] yang sisa: isinya sama persis dengan awal file jadi di folder yang sama. */
private class PartSisa(val e: Entry)

/** Hasil banding `.part` dengan file jadinya; kunci memuat ukuran dan tanggal ubah keduanya. Dikosongkan tarik-ke-bawah. */
private val partPrefixCache = LruCache<String, Boolean>(128)

/** Nama file jadi yang mungkin untuk `.part` [e]: nama tanpa `.part`, dan untuk yang disisihkan juga tanpa `(lama)`. */
private fun finalNamesFor(e: Entry): List<String> {
    val base = e.name.dropLast(".part".length)
    return listOf(base, ASIDE_NAME.replace(base) { it.groupValues[2] }).distinct()
}

/** True hanya kalau [part] tidak kosong dan tiap byte-nya sama dengan awal [full]; ragu atau gagal baca = false. */
private suspend fun isPrefixOf(ctx: Context, tree: Uri, part: Entry, full: Entry): Boolean {
    return try {
        val x = ctx.contentResolver.openInputStream(docUri(tree, part)) ?: return false
        x.use {
            val y = ctx.contentResolver.openInputStream(docUri(tree, full)) ?: return false
            y.use {
                val other = DataInputStream(y)
                val p = ByteArray(64 * 1024)
                val q = ByteArray(64 * 1024)
                var total = 0L
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val n = x.read(p)
                    if (n < 0) break
                    other.readFully(q, 0, n) // file jadi lebih pendek = galat = bukan sisa
                    for (k in 0 until n) if (p[k] != q[k]) return false
                    total += n
                }
                total > 0L
            }
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        false
    }
}

/**
 * v0.35.51: `.part` di [list] yang sisa. Dasarnya isi file, bukan nama atau ukuran saja: `.part` tanpa file jadi, atau
 * yang isinya beda, adalah bahan Lanjutkan dan tidak pernah ikut. Selama ada unduhan mode folder yang jalan atau antre
 * ([folderBusy]) tidak ada `.part` yang dinilai, karena yang sedang ditulis bisa saja masih sama dengan file lama.
 */
private suspend fun findSisaPart(
    ctx: Context,
    tree: Uri,
    list: List<Entry>,
    folderBusy: Boolean,
    useCache: Boolean,
): List<PartSisa> {
    if (folderBusy) return emptyList()
    val files = list.filter { !it.isDir && !it.isPart }.associateBy { it.name }
    val hits = ArrayList<PartSisa>()
    for (e in list) {
        if (!e.isPart) continue
        for (name in finalNamesFor(e)) {
            val full = files[name] ?: continue
            val key = "${docUri(tree, e)}|${e.size}|${e.modified}|${full.docId}|${full.size}|${full.modified}"
            val same = (if (useCache) partPrefixCache.get(key) else null)
                ?: withContext(Dispatchers.IO) { isPrefixOf(ctx, tree, e, full) }.also { partPrefixCache.put(key, it) }
            if (same) {
                hits.add(PartSisa(e))
                break
            }
        }
    }
    return hits
}

/** Buang identitas ([PartIdentity]) `.part` [e] yang baru dihapus. */
private fun forgetPartIdentity(ctx: Context, tree: Uri, e: Entry, sessions: List<DlSession>) {
    for (s in sessions) {
        if (!s.folder) continue
        val id = treeIdOf(s, tree) ?: continue
        val prefix = if (id.endsWith("/") || id.endsWith(":")) id else "$id/"
        if (!e.docId.startsWith(prefix)) continue
        PartIdentity.remove(ctx, "${s.zipUri}|${e.docId.removePrefix(prefix).removeSuffix(".part")}")
    }
}

/** Baris chip "Sisa (N)" di atas daftar; Hapus sisa muncul kalau filter menyala (yang akan dihapus terlihat dulu). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SisaBar(count: Int, on: Boolean, onToggle: () -> Unit, onDelete: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FilterChip(
            selected = on,
            onClick = onToggle,
            label = { Text(stringResource(R.string.berkas_sisa_chip, count)) },
            colors = FilterChipDefaults.filterChipColors(
                labelColor = SISA_COLOR,
                selectedContainerColor = SISA_COLOR.copy(alpha = 0.25f),
                selectedLabelColor = SISA_COLOR,
            ),
        )
        if (on) TextButton(onClick = onDelete) { Text(stringResource(R.string.berkas_sisa_delete)) }
    }
}

/** Id dokumen tree folder tujuan catatan [s] (hanya kalau penyedianya sama dengan [tree] Berkas). */
private fun treeIdOf(s: DlSession, tree: Uri): String? = try {
    val u = Uri.parse(s.zipUri)
    if (u.authority != tree.authority) null else DocumentsContract.getTreeDocumentId(u)
} catch (_: Exception) {
    null
}

/**
 * v0.35.44: catatan untuk `.part` [e] yang identitasnya tercatat ([PartIdentity], ditulis FolderSink). Identitas menyebut
 * link dan path file di share, jadi catatan yang dipilih pasti link dan filenya yang sama: tidak ada tebakan dan tidak
 * ada dialog. Kunci identitas = Uri folder tujuan catatan + nama file relatif ke folder itu. Tidak ada identitas, atau
 * tidak ada catatan yang link dan path-nya cocok = null (lanjut ke [partCandidates]).
 * v0.35.48: daftar catatan bisa tertimpa unduhan lain dari link yang sama. Kalau folder dan link-nya masih cocok,
 * catatan itu dipakai dengan daftar = path dari identitas saja (catatan tersimpan tidak diubah di sini). `.part` yang
 * sudah disisihkan `(lama)` tidak ikut: unduhan memakai nama normal, jadi akan mulai dari 0.
 */
private fun partRecById(ctx: Context, tree: Uri, e: Entry, sessions: List<DlSession>): DlSession? {
    for (s in sessions) {
        if (!s.folder) continue
        val id = treeIdOf(s, tree) ?: continue
        val prefix = if (id.endsWith("/") || id.endsWith(":")) id else "$id/"
        if (!e.docId.startsWith(prefix)) continue
        val rel = e.docId.removePrefix(prefix).removeSuffix(".part")
        val rec = PartIdentity.get(ctx, "${s.zipUri}|$rel") ?: continue
        if (rec.link != Sources.keyOf(s.link)) continue
        if (s.paths.any { it == rec.path }) return s
        if (ASIDE_NAME.containsMatchIn(rel.substringAfterLast('/'))) continue
        // struktur folder mengikuti nama `.part`, bukan catatan yang tertimpa
        return s.copy(paths = listOf(rec.path), keepFolders = rel.contains('/'))
    }
    return null
}

/** Nama hasil penyisihan FolderSink: `x (lama).ext` atau `x (lama 2).ext`. */
private val ASIDE_NAME = Regex(""" \(lama( \d+)?\)(\.[^.]*)?$""")

/**
 * v0.35.44: kandidat catatan untuk `.part` tanpa identitas (dari versi lama atau data app terhapus): catatan mana pun
 * (zip atau folder) yang daftar filenya memuat nama berkas ini, satu per link (yang terbaru). User yang memilih sambil
 * melihat judul dan link; app tidak menebak (menggantikan pilihan otomatis v0.35.36 yang bisa salah share).
 */
private fun partCandidates(ctx: Context, tree: Uri, e: Entry, sessions: List<DlSession>): List<DlSession> {
    val base = e.name.dropLast(".part".length)
    val seen = HashSet<String>()
    val out = ArrayList<DlSession>()
    for (s in sessions) {
        if (s.replacedBy.isNotEmpty()) continue // zip yang sudah digantikan gabungan bukan bahan Lanjutkan (v0.35.45)
        if (s.paths.none { it.substringAfterLast('/') == base }) continue
        val key = Sources.keyOf(s.link).ifEmpty { s.link }
        if (!seen.add(key)) continue
        out.add(folderRecFor(ctx, tree, e, s))
    }
    return out
}

/**
 * Catatan folder yang menunjuk folder tujuan `.part` [e]: catatan folder yang foldernya memuat `.part` itu dipakai
 * apa adanya; selain itu catatan folder buatan (tidak disimpan) yang menunjuk folder tersimpan kalau `.part` ada di
 * dalamnya, kalau tidak folder akar Berkas. Folder itu sudah berizin (dipilih user), jadi tidak ada tree subfolder
 * baru. Lanjutkan lewat jalur biasa: Cek link, ringkasan folder, lalu `FolderSink` meneruskan dari byte terakhir
 * kalau identitas (atau, tanpa identitas, nama dan ukuran) cocok.
 */
private fun folderRecFor(ctx: Context, tree: Uri, e: Entry, s: DlSession): DlSession {
    if (s.folder) {
        val id = treeIdOf(s, tree)
        if (id != null) {
            val prefix = if (id.endsWith("/") || id.endsWith(":")) id else "$id/"
            if (e.docId.startsWith(prefix)) return s
        }
    }
    var dest: Uri = tree
    Prefs.lastFolder(ctx)?.let { saved ->
        try {
            val u = Uri.parse(saved)
            if (u.authority == tree.authority) {
                val id = DocumentsContract.getTreeDocumentId(u)
                val prefix = if (id.endsWith("/") || id.endsWith(":")) id else "$id/"
                if (e.docId.startsWith(prefix)) dest = u
            }
        } catch (_: Exception) {
            // folder tersimpan tidak terbaca: pakai akar Berkas
        }
    }
    val name = try {
        DocumentsContract.getTreeDocumentId(dest).substringAfterLast('/').substringAfterLast(':')
    } catch (_: Exception) {
        ""
    }
    return s.copy(zipUri = dest.toString(), zipName = name, folder = true)
}

/** Zip dianggap baru kalau tanggal ubahnya kurang dari ini; hanya zip baru yang dibaca ulang bertahap (v0.35.38). */
private const val ZIP_BARU_MS = 15L * 60 * 1000

/** Jeda antar bacaan ulang label zip baru: 2, 4, 9 detik (kumulatif 2, 6, 15). */
private val ZIP_BACA_ULANG_MS = longArrayOf(2_000L, 4_000L, 9_000L)

private fun zipKey(tree: Uri, e: Entry, rec: DlSession?): String =
    docUri(tree, e).toString() + "|" + e.size + "|" + e.modified + "|" + (rec?.paths?.size ?: -1) + "|" + (rec?.time ?: 0L)

/** Cache hasil cek zip (di memori); kunci memuat ukuran, tanggal ubah, dan catatan, jadi zip yang berubah dicek ulang. */
private object ZipMarks {
    private val cache = LruCache<String, ZipMark>(256)

    /**
     * v0.35.49: naik tiap Berkas ditarik ke bawah. Jadi kunci `produceState` di [rememberZipMark], supaya zip yang
     * bacaan ulang bertahapnya sudah habis (label kosong karena ukuran fd basi, 4.17) dibaca lagi tanpa menunggu atau
     * menutup app.
     */
    val gen = mutableIntStateOf(0)

    /** Kosongkan cache label (hasil Utuh/Belum lengkap) dan minta semua label dibaca ulang. */
    fun clear() {
        cache.evictAll()
        gen.intValue++
    }

    // paling banyak dua zip dibaca bersamaan (daftar entry dimuat ke memori)
    val gate = Semaphore(2)

    fun peek(key: String): ZipMark? = cache.get(key)

    /**
     * [busy] = ada unduhan berjalan saat dibaca. Zip yang sedang ditulis belum punya penutup, jadi hasil Terpotong atau
     * Tidak bisa dicek yang dibaca selagi sibuk hanya foto sesaat: tidak disimpan di cache (v0.35.28), supaya zip yang
     * kemudian selesai dengan utuh tidak terus berlabel Terpotong.
     */
    fun load(ctx: Context, tree: Uri, e: Entry, rec: DlSession?, key: String, busy: Boolean): ZipMark? {
        cache.get(key)?.let { return it }
        val m = checkZip(ctx, tree, e, rec) ?: return null // tidak terbuka: tanpa penanda, dicoba lagi lain kali
        // v0.35.34: Terpotong dan Tidak bisa dicek tidak pernah di-cache (membacanya murah: hanya ujung file), supaya
        // satu bacaan keliru tidak menempel; hasil lain tetap di-cache
        val sementara = m.kind == Mark.TRUNCATED || m.kind == Mark.UNCHECKED
        if (sementara) Log.i("ZipMarks", "baca ${e.name} size=${e.size} kind=${m.kind} busy=$busy rec=${rec != null}")
        if (!sementara) cache.put(key, m)
        return m
    }
}

/**
 * Cek satu zip: hanya membaca ujung file ([ZipDirectory]). Utuh = penutup terbaca, tanpa `_gagal.txt`, dan (kalau ada
 * catatan) jumlah entry tidak kurang dari jumlah file di catatan. Belum lengkap = zip selesai ditulis tapi ada laporan
 * gagal atau entry-nya kurang dari catatan. Tanpa catatan jumlahnya tidak ada pembandingnya: hanya Utuh, atau Belum
 * lengkap (tanpa angka) kalau ada laporan gagal. Jalankan di IO.
 */
private fun checkZip(ctx: Context, tree: Uri, e: Entry, rec: DlSession?): ZipMark? = try {
    ctx.contentResolver.openFileDescriptor(docUri(tree, e), "r")?.use { pfd ->
        val ch = FileInputStream(pfd.fileDescriptor).channel
        // v0.35.40 (4.17): ukuran yang dilihat fd harus sama dengan ukuran di daftar. Kalau beda, salah satunya basi
        // (mis. zip lama bernama sama baru diganti), jadi zip tidak dinilai dulu: tanpa label, bukan label Terpotong yang keliru
        val seen = ch.size()
        if (seen != e.size) {
            Log.i("ZipMarks", "ukuran beda ${e.name} fd=$seen daftar=${e.size}: belum dinilai")
            return@use null
        }
        when (val r = ZipDirectory.read(ch, BERKAS_MAX_CEN)) {
            is ZipRead.Unfinished -> {
                diagUnfinished(ch, e)
                ZipMark(Mark.TRUNCATED, 0, 0)
            }
            is ZipRead.Unreadable, is ZipRead.NotZip -> ZipMark(Mark.UNCHECKED, 0, 0)
            is ZipRead.Listing -> {
                val hasReport = r.entries.containsKey(ZipDirectory.REPORT_NAME)
                val have = r.entries.size - (if (hasReport) 1 else 0)
                if (rec == null) {
                    if (hasReport) ZipMark(Mark.INCOMPLETE, 0, 0) else ZipMark(Mark.OK, 0, 0)
                } else {
                    val total = rec.paths.size
                    if (!hasReport && have >= total) {
                        ZipMark(Mark.OK, total, total)
                    } else {
                        val failed = if (hasReport) ZipDirectory.failedCount(ch, r) else 0
                        val done = when {
                            !hasReport -> have
                            failed > 0 -> total - failed
                            else -> minOf(have, total - 1) // ada laporan tapi jumlah gagalnya tidak terbaca
                        }
                        ZipMark(Mark.INCOMPLETE, done.coerceIn(0, maxOf(total - 1, 0)), total)
                    }
                }
            }
        }
    }
} catch (_: Exception) {
    null
}

/**
 * v0.35.39 (hanya log, 4.17): zip yang ujungnya benar di disk tapi terbaca Terpotong oleh app. Mencatat ukuran dan 22 byte
 * ujung yang dilihat app lewat fd-nya, serta berkas zip yang masih terbuka di proses ini (fd bocor?).
 */
private fun diagUnfinished(ch: java.nio.channels.FileChannel, e: Entry) {
    try {
        val size = ch.size()
        val n = minOf(22L, size).toInt()
        val b = java.nio.ByteBuffer.allocate(n)
        ch.position(size - n)
        while (b.hasRemaining() && ch.read(b) >= 0) { /* isi buffer */ }
        val hex = b.array().joinToString(" ") { "%02x".format(it) }
        val fds = java.io.File("/proc/self/fd").listFiles()?.mapNotNull { f ->
            try { android.system.Os.readlink(f.path) } catch (_: Exception) { null }
        }?.filter { it.endsWith(".zip") || it.contains("DumulTera") } ?: emptyList()
        Log.i("ZipMarks", "unfinished ${e.name} chSize=$size listSize=${e.size} tail=$hex fdZip=$fds")
    } catch (x: Exception) {
        Log.i("ZipMarks", "unfinished diag gagal: $x")
    }
}

/**
 * Penanda untuk satu zip yang kelihatan di layar (null untuk bukan zip atau belum selesai dicek). Saat ada unduhan
 * berjalan [busy], zip yang sedang ditulis memang belum bertutup, jadi "Terpotong" disembunyikan.
 */
@Composable
private fun rememberZipMark(tree: Uri, e: Entry, rec: DlSession?, busy: Boolean): ZipMark? {
    val ctx = LocalContext.current
    val key = zipKey(tree, e, rec)
    val gen = ZipMarks.gen.intValue // v0.35.49: tarik-ke-bawah menaikkan ini, zip dibaca ulang
    // `busy` ikut jadi kunci: begitu unduhan selesai (busy jadi false) zip dibaca ulang, bukan memakai foto saat ditulis
    val mark by produceState<ZipMark?>(ZipMarks.peek(key), key, busy, gen) {
        value = ZipMarks.peek(key)
        if (value == null) {
            value = withContext(Dispatchers.IO) { ZipMarks.gate.withPermit { ZipMarks.load(ctx, tree, e, rec, key, busy) } }
            // v0.35.38: zip yang baru selesai kadang masih terbaca tanpa penutup (daftar berkas basi); baca ulang
            // bertahap (2, 6, 15 detik sesudah bacaan pertama) selama hasilnya masih Terpotong/Tidak bisa dicek
            if (!busy && (e.size == 0L || System.currentTimeMillis() - e.modified < ZIP_BARU_MS)) {
                for (jeda in ZIP_BACA_ULANG_MS) {
                    val sekarang = value
                    if (sekarang != null && sekarang.kind != Mark.TRUNCATED && sekarang.kind != Mark.UNCHECKED) break
                    delay(jeda)
                    val baru = withContext(Dispatchers.IO) { ZipMarks.gate.withPermit { ZipMarks.load(ctx, tree, e, rec, key, busy) } }
                    if (baru != null) value = baru
                }
            }
        }
    }
    return mark?.takeUnless { busy && it.kind == Mark.TRUNCATED }
}

/** Baris keterangan kecil di bawah nama; untuk file `.part` diberi ikon "belum utuh" di depannya. */
@Composable
private fun MetaLine(text: String, part: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (part) {
            Icon(
                painter = painterResource(R.drawable.ic_incomplete_circle),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(14.dp),
            )
            Spacer(Modifier.width(4.dp))
        }
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** Satu baris penanda zip di bawah nama: Utuh (hijau), Belum lengkap dan Terpotong (merah), Tidak bisa dicek (redup). */
@Composable
private fun ZipMarkText(m: ZipMark) {
    val text = when (m.kind) {
        Mark.OK -> stringResource(R.string.berkas_mark_ok)
        Mark.INCOMPLETE ->
            if (m.total > 0) stringResource(R.string.berkas_mark_incomplete, m.done, m.total) else stringResource(R.string.berkas_mark_incomplete_plain)
        Mark.TRUNCATED -> stringResource(R.string.berkas_mark_truncated)
        Mark.UNCHECKED -> stringResource(R.string.berkas_mark_unchecked)
        Mark.SISA -> stringResource(R.string.berkas_mark_sisa)
        Mark.SISA_PART -> stringResource(R.string.berkas_mark_sisa_part)
    }
    val color = when (m.kind) {
        Mark.OK -> MaterialTheme.colorScheme.primary
        Mark.INCOMPLETE, Mark.TRUNCATED -> MaterialTheme.colorScheme.error
        Mark.UNCHECKED -> MaterialTheme.colorScheme.onSurfaceVariant
        Mark.SISA, Mark.SISA_PART -> SISA_COLOR
    }
    Text(text = text, style = MaterialTheme.typography.bodySmall, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

private fun iconFor(e: Entry): Int = when {
    e.isDir -> R.drawable.ic_folder
    e.cat == Cat.Video -> R.drawable.ic_videocam
    e.cat == Cat.Audio -> R.drawable.ic_audiotrack
    e.cat == Cat.Foto -> R.drawable.ic_image
    e.cat == Cat.Dokumen -> R.drawable.ic_description
    else -> R.drawable.ic_insert_drive_file
}

/** Gambar mini (kalau ada) dari penyedia dokumen untuk satu entri; null selama belum dimuat atau tidak tersedia. */
@Composable
private fun rememberThumb(tree: Uri, e: Entry): ImageBitmap? {
    val ctx = LocalContext.current
    // v0.36.65: kunci memuat ukuran dan tanggal ubah: file baru yang bernama/berjalur sama tidak lagi memakai gambar mini file lama
    val key = docUri(tree, e).toString() + "|" + e.size + "|" + e.modified
    val thumb by produceState<ImageBitmap?>(Thumbs.peek(key)?.asImageBitmap(), key) {
        if (value == null && (e.canThumb || e.isVideo)) {
            value = withContext(Dispatchers.IO) { Thumbs.load(ctx, docUri(tree, e), key, e.isVideo)?.asImageBitmap() }
        }
    }
    return thumb
}

/** Isi kotak gambar: gambar mini, atau ikon jenis file (folder besar dan hijau); video/audio diberi lencana putar. */
@Composable
private fun TileContent(e: Entry, thumb: ImageBitmap?, iconSize: Int, badge: Int) {
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        if (thumb != null) {
            Image(
                bitmap = thumb,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Icon(
                painter = painterResource(iconFor(e)),
                contentDescription = null,
                tint = if (e.isDir) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(iconSize.dp),
            )
        }
        if (e.isMedia) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(6.dp)
                    .size(badge.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_play_arrow),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.size((badge * 2 / 3).dp),
                )
            }
        }
    }
}

private fun subtitleOf(e: Entry): String {
    val parts = ArrayList<String>()
    if (!e.isDir && e.size >= 0L) parts.add(sizeText(e.size))
    if (e.parentPath.isNotEmpty()) parts.add(e.parentPath)
    return parts.joinToString(" \u00b7 ")
}

/** Satu sel grid: kotak persegi + nama + ukuran. Tahan lama membuka lembar aksi lengkap. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun GridCell(
    tree: Uri,
    e: Entry,
    onClick: () -> Unit,
    onMark: () -> Unit,
    onLongClick: () -> Unit,
    selecting: Boolean = false,
    checked: Boolean = false,
    mark: ZipMark? = null,
) {
    val thumb = rememberThumb(tree, e)
    Column(modifier = Modifier.fillMaxWidth()) {
        // gambar mini = tandai (v0.35.107); teks di bawahnya = buka seperti sebelumnya
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(RoundedCornerShape(12.dp))
                .background(if (checked) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant)
                .combinedClickable(onClick = onMark, onLongClick = onLongClick),
        ) {
            TileContent(e, thumb, iconSize = if (e.isDir) 56 else 40, badge = 30)
            if (selecting) {
                Checkbox(checked = checked, onCheckedChange = null, modifier = Modifier.align(Alignment.TopStart).padding(4.dp))
            }
        }
        Column(modifier = Modifier.fillMaxWidth().combinedClickable(onClick = onClick, onLongClick = onLongClick)) {
            Text(
                text = e.name,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 6.dp),
            )
            val sub = if (e.isPart) stringResource(R.string.berkas_part_tag) else subtitleOf(e)
            if (sub.isNotEmpty()) MetaLine(sub, e.isPart)
            if (mark != null) ZipMarkText(mark)
        }
    }
}

/** Satu baris daftar: kotak 56 dp + nama + ukuran dan tanggal. Tahan lama membuka lembar aksi lengkap. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ListRow(
    tree: Uri,
    e: Entry,
    onClick: () -> Unit,
    onMark: () -> Unit,
    onLongClick: () -> Unit,
    selecting: Boolean = false,
    checked: Boolean = false,
    mark: ZipMark? = null,
) {
    val thumb = rememberThumb(tree, e)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(if (checked) MaterialTheme.colorScheme.primary.copy(alpha = 0.12f) else Color.Transparent)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (selecting) {
            Box(modifier = Modifier.clickable(onClick = onMark)) { Checkbox(checked = checked, onCheckedChange = null) }
            Spacer(Modifier.width(8.dp))
        }
        // gambar mini = tandai (v0.35.107); teks di sebelahnya = buka seperti sebelumnya
        Box(
            modifier = Modifier
                .size(56.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .combinedClickable(onClick = onMark, onLongClick = onLongClick),
        ) {
            TileContent(e, thumb, iconSize = if (e.isDir) 36 else 30, badge = 22)
        }
        Column(
            modifier = Modifier
                .weight(1f)
                .combinedClickable(onClick = onClick, onLongClick = onLongClick)
                .padding(horizontal = 12.dp, vertical = 6.dp),
        ) {
            Text(
                text = e.name,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            val parts = ArrayList<String>()
            if (!e.isDir && e.size >= 0L) parts.add(sizeText(e.size))
            if (e.modified > 0L) parts.add(DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(e.modified)))
            if (e.isPart) parts.add(stringResource(R.string.berkas_part_tag))
            if (e.parentPath.isNotEmpty()) parts.add(e.parentPath)
            if (parts.isNotEmpty()) MetaLine(parts.joinToString(" \u00B7 "), e.isPart)
            if (mark != null) ZipMarkText(mark)
        }
    }
}

/** Baris ".." di daftar: naik satu tingkat (seperti ZArchiver). */
@Composable
private fun UpRow(onClick: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(56.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center,
        ) {
            Icon(painterResource(R.drawable.ic_folder), null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(36.dp))
        }
        Text("..", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(horizontal = 12.dp))
    }
}

/** Sel ".." di grid. */
@Composable
private fun UpCell(onClick: () -> Unit) {
    Column(modifier = Modifier.fillMaxWidth().clickable(onClick = onClick)) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center,
        ) {
            Icon(painterResource(R.drawable.ic_folder), null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(56.dp))
        }
        Text("..", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 6.dp))
    }
}

/**
 * Lembar aksi: [full] = false untuk ketuk video/audio (Buka, Buka dengan); true untuk tahan lama (ditambah Informasi, Bagikan).
 * [resume] = catatan unduhan yang cocok dengan `.part` atau zip yang belum utuh: menambah baris Lanjutkan unduhan.
 */
private class SheetReq(val e: Entry, val full: Boolean, val resume: DlSession? = null)

/** v0.35.44: `.part` tanpa identitas dan kandidat catatan asalnya (satu per link) yang harus dipilih user. */
private class PartPick(val e: Entry, val cands: List<DlSession>)

/** Satu baris aksi di lembar bawah: ikon + teks. */
@Composable
private fun SheetRow(@DrawableRes icon: Int, @StringRes label: Int, onClick: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 24.dp, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(icon), null, tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(24.dp))
        Spacer(Modifier.width(24.dp))
        Text(stringResource(label), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
    }
}

/** Lembar bawah berjudul nama file; yang singkat untuk ketuk media, yang lengkap untuk tahan lama. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FileSheet(
    req: SheetReq,
    onDismiss: () -> Unit,
    onOpen: () -> Unit,
    onOpenWith: () -> Unit,
    onInfo: () -> Unit,
    onVerify: () -> Unit,
    onShare: () -> Unit,
    onCopy: () -> Unit,
    onCut: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
    onResume: () -> Unit,
    onRemux: () -> Unit,
    onAudio: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = MaterialTheme.colorScheme.surface) {
        Column(modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(bottom = 16.dp)) {
            Text(
                text = req.e.name,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
            )
            if (req.resume != null && req.e.isPart) {
                // v0.35.36: link asal terlihat sebelum Lanjutkan jalan, supaya `.part` tidak nyasar diam-diam
                Text(
                    text = stringResource(R.string.berkas_part_from, req.resume.title.ifEmpty { req.resume.link }),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 24.dp).padding(bottom = 8.dp),
                )
            }
            HorizontalDivider()
            if (req.resume != null) {
                SheetRow(R.drawable.ic_download, R.string.berkas_resume) {
                    onDismiss()
                    onResume()
                }
            }
            if (!req.e.isDir && !req.e.isPart) {
                // zip yang belum utuh di lembar singkat: Lanjutkan unduhan + Buka dengan (tanpa Buka langsung)
                if (req.resume == null || req.full) {
                    SheetRow(R.drawable.ic_open_in_new, R.string.berkas_sheet_open) {
                        onDismiss()
                        onOpen()
                    }
                }
                SheetRow(R.drawable.ic_apps, R.string.berkas_menu_open) {
                    onDismiss()
                    onOpenWith()
                }
            }
            if (req.full) {
                if (req.e.isTs) {
                    SheetRow(R.drawable.ic_videocam, R.string.berkas_remux) {
                        onDismiss()
                        onRemux()
                    }
                }
                if (req.e.canExtractAudio) {
                    SheetRow(R.drawable.ic_audiotrack, R.string.berkas_audio_extract) {
                        onDismiss()
                        onAudio()
                    }
                }
                if (!req.e.isDir) {
                    SheetRow(R.drawable.ic_info, R.string.berkas_menu_info) {
                        onDismiss()
                        onInfo()
                    }
                    if (!req.e.isPart) {
                        // v0.36.123: sisa .part belum utuh, hash-nya tidak ada pembandingnya
                        SheetRow(R.drawable.ic_shield, R.string.berkas_verify) {
                            onDismiss()
                            onVerify()
                        }
                    }
                    SheetRow(R.drawable.ic_share, R.string.berkas_menu_share) {
                        onDismiss()
                        onShare()
                    }
                }
                SheetRow(R.drawable.ic_content_copy, R.string.berkas_copy) {
                    onDismiss()
                    onCopy()
                }
                if (req.e.canDelete) {
                    SheetRow(R.drawable.ic_content_cut, R.string.berkas_cut) {
                        onDismiss()
                        onCut()
                    }
                }
                if (req.e.canRename) {
                    SheetRow(R.drawable.ic_edit, R.string.berkas_rename) {
                        onDismiss()
                        onRename()
                    }
                }
                if (req.e.canDelete) {
                    SheetRow(R.drawable.ic_delete, R.string.berkas_delete) {
                        onDismiss()
                        onDelete()
                    }
                }
            }
        }
    }
}

/** Dialog nama baru (terisi nama lama). Simpan aktif kalau nama tidak kosong, berubah, dan tanpa garis miring. */
@Composable
private fun RenameDialog(e: Entry, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var name by remember(e.docId) { mutableStateOf(e.name) }
    val ok = name.isNotBlank() && name.trim() != e.name && '/' !in name
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.berkas_rename_title)) },
        text = {
            CompactField(
                value = name,
                onValueChange = { name = it },
                placeholder = stringResource(R.string.berkas_rename_hint),
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            TextButton(enabled = ok, onClick = { onConfirm(name.trim()) }) { Text(stringResource(R.string.berkas_rename_ok)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.btn_cancel)) } },
    )
}

@Composable
private fun InfoLine(@StringRes label: Int, value: String) {
    Column(modifier = Modifier.padding(bottom = 10.dp)) {
        Text(stringResource(label), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodyMedium)
    }
}

/** Informasi satu file: jenis, ukuran, tanggal ubah, lokasi. [where] = jalur folder induk. */
@Composable
private fun InfoDialog(e: Entry, where: String, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.berkas_close)) } },
        title = { Text(e.name, style = MaterialTheme.typography.titleMedium, maxLines = 3, overflow = TextOverflow.Ellipsis) },
        text = {
            Column {
                InfoLine(R.string.berkas_info_type, e.mime.ifEmpty { "?" })
                if (e.size >= 0L) InfoLine(R.string.berkas_info_size, sizeText(e.size) + " (" + e.size + " B)")
                if (e.modified > 0L) {
                    InfoLine(
                        R.string.berkas_info_date,
                        DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(e.modified)),
                    )
                }
                InfoLine(R.string.berkas_info_where, where)
            }
        },
    )
}

/** Jalur panjang dipotong dari depan: "\u2026" + ujung jalur. */
private fun shortPath(p: String, max: Int = 34): String = if (p.length <= max) p else "\u2026" + p.takeLast(max - 1)

/**
 * Bilah atas: panah naik (hanya di dalam subfolder), judul folder + jalur induk (ketuk = lompat ke folder induk),
 * ikon cari, ikon jenis tampilan (popup tampilan + urutan), dan menu titik tiga (Ganti folder). [parents] = nama dari folder utama
 * sampai induk langsung folder yang terbuka (kosong = sedang di folder utama).
 */
@Composable
private fun BerkasBar(
    title: String,
    parents: List<String>,
    grid: Boolean,
    flat: Boolean,
    sort: Sort,
    desc: Boolean,
    onUp: () -> Unit,
    onJump: (Int) -> Unit,
    onSearch: () -> Unit,
    onGrid: (Boolean) -> Unit,
    onFlat: () -> Unit,
    onSort: (Sort) -> Unit,
    onDesc: () -> Unit,
    onChangeFolder: () -> Unit,
    onSelect: () -> Unit,
    canCreate: Boolean,
    onCreate: () -> Unit,
) {
    var jump by remember { mutableStateOf(false) }
    var view by remember { mutableStateOf(false) }
    var more by remember { mutableStateOf(false) }
    val canUp = parents.isNotEmpty()
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (canUp) {
            IconButton(onClick = onUp) { Icon(painterResource(R.drawable.ic_arrow_back), stringResource(R.string.berkas_back)) }
        } else {
            Spacer(Modifier.width(12.dp))
        }
        Column(modifier = Modifier.weight(1f).padding(vertical = 4.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (canUp) {
                Box {
                    Row(
                        modifier = Modifier.clickable { jump = true },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = shortPath(parents.joinToString(" / ")),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        Icon(
                            painterResource(R.drawable.ic_arrow_drop_down),
                            stringResource(R.string.berkas_parents),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    DropdownMenu(expanded = jump, onDismissRequest = { jump = false }) {
                        parents.forEachIndexed { i, n ->
                            DropdownMenuItem(
                                text = { Text(n, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                onClick = {
                                    jump = false
                                    onJump(i)
                                },
                            )
                        }
                    }
                }
            }
        }
        IconButton(onClick = onSearch) { Icon(painterResource(R.drawable.ic_search), stringResource(R.string.berkas_search_open)) }
        Box {
            IconButton(onClick = { view = true }) {
                Icon(
                    painterResource(if (grid) R.drawable.ic_grid_view else R.drawable.ic_view_list),
                    stringResource(R.string.berkas_view_title),
                )
            }
            // menutup hanya lewat ketuk di luar popup; pilihan langsung tersimpan oleh pemanggil
            DropdownMenu(expanded = view, onDismissRequest = { view = false }) {
                ViewPanel(grid = grid, flat = flat, sort = sort, desc = desc, onGrid = onGrid, onFlat = onFlat, onSort = onSort, onDesc = onDesc)
            }
        }
        Box {
            IconButton(onClick = { more = true }) {
                Icon(painterResource(R.drawable.ic_more_vert), stringResource(R.string.berkas_menu_more))
            }
            DropdownMenu(expanded = more, onDismissRequest = { more = false }) {
                if (canCreate) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.berkas_create)) },
                        onClick = {
                            more = false
                            onCreate()
                        },
                    )
                }
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.berkas_select)) },
                    onClick = {
                        more = false
                        onSelect()
                    },
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.berkas_change)) },
                    onClick = {
                        more = false
                        onChangeFolder()
                    },
                )
            }
        }
    }
}

/** Popup ikon tampilan ala ZArchiver: bagian Jenis tampilan (Daftar, Grid, saklar Subfolder) dan bagian Urutan. */
@Composable
private fun ViewPanel(
    grid: Boolean,
    flat: Boolean,
    sort: Sort,
    desc: Boolean,
    onGrid: (Boolean) -> Unit,
    onFlat: () -> Unit,
    onSort: (Sort) -> Unit,
    onDesc: () -> Unit,
) {
    Column(modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)) {
        PanelTitle(R.string.berkas_view_title)
        Row {
            OptCell(R.drawable.ic_view_list, R.string.berkas_opt_list, !grid) { onGrid(false) }
            OptCell(R.drawable.ic_grid_view, R.string.berkas_opt_grid, grid) { onGrid(true) }
            OptCell(R.drawable.ic_folder, R.string.berkas_subfolder, flat, onFlat)
        }
        PanelTitle(R.string.berkas_sort_title)
        Row {
            Sort.values().forEach { o -> OptCell(null, o.label, sort == o) { onSort(o) } }
            OptCell(null, R.string.berkas_sort_desc, desc, onDesc)
        }
    }
}

@Composable
private fun PanelTitle(@StringRes label: Int) {
    Text(
        text = stringResource(label),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 8.dp, top = 8.dp, bottom = 4.dp),
    )
}

/** Satu pilihan di popup: ikon (opsional) di atas, label di bawah, garis bawah berwarna kalau aktif. */
@Composable
private fun OptCell(@DrawableRes icon: Int?, @StringRes label: Int, on: Boolean, onClick: () -> Unit) {
    val tint = if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
    Column(
        modifier = Modifier.width(64.dp).clip(RoundedCornerShape(8.dp)).clickable(onClick = onClick).padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (icon != null) {
            Icon(painterResource(icon), null, tint = tint, modifier = Modifier.size(24.dp))
            Spacer(Modifier.size(2.dp))
        }
        Text(
            text = stringResource(label),
            style = MaterialTheme.typography.labelMedium,
            color = tint,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.size(4.dp))
        Box(modifier = Modifier.size(28.dp, 3.dp).background(if (on) tint else Color.Transparent))
    }
}

/** Bilah atas mode Pilih-Banyak: keluar (X), jumlah dipilih, Pilih semua / Kosongkan, Hapus. */
@Composable
private fun SelectBar(
    count: Int,
    allPicked: Boolean,
    onExit: () -> Unit,
    onAll: () -> Unit,
    onCopy: () -> Unit,
    onCut: () -> Unit,
    onDelete: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onExit) { Icon(painterResource(R.drawable.ic_close), stringResource(R.string.berkas_select_exit)) }
        Text(
            text = stringResource(R.string.berkas_selected, count),
            style = MaterialTheme.typography.titleMedium,
            maxLines = 1,
            modifier = Modifier.weight(1f),
        )
        TextButton(onClick = onAll) { Text(stringResource(if (allPicked) R.string.berkas_select_none else R.string.berkas_select_all)) }
        IconButton(onClick = onCopy, enabled = count > 0) { Icon(painterResource(R.drawable.ic_content_copy), stringResource(R.string.berkas_copy)) }
        IconButton(onClick = onCut, enabled = count > 0) { Icon(painterResource(R.drawable.ic_content_cut), stringResource(R.string.berkas_cut)) }
        IconButton(onClick = onDelete, enabled = count > 0) { Icon(painterResource(R.drawable.ic_delete), stringResource(R.string.berkas_delete)) }
    }
}

/** Bilah Tempel: muncul di atas daftar selama papan klip berisi (Salin atau Potong); tujuannya folder yang sedang terbuka. */
@Composable
private fun PasteBar(cut: Boolean, count: Int, canPaste: Boolean, onPaste: () -> Unit, onClear: () -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
    ) {
        Row(modifier = Modifier.padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = stringResource(if (cut) R.string.berkas_clip_cut else R.string.berkas_clip_copy, count),
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onPaste, enabled = canPaste) { Text(stringResource(R.string.berkas_paste)) }
            IconButton(onClick = onClear) { Icon(painterResource(R.drawable.ic_close), stringResource(R.string.berkas_clip_clear)) }
        }
    }
}

/** Dialog Buat baru: pilih Folder atau File, lalu nama. */
@Composable
private fun CreateDialog(onDismiss: () -> Unit, onConfirm: (name: String, folder: Boolean) -> Unit) {
    var folder by remember { mutableStateOf(true) }
    var name by remember { mutableStateOf("") }
    val ok = name.isNotBlank() && '/' !in name
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.berkas_create_title)) },
        text = {
            Column {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(bottom = 12.dp)) {
                    FilterChip(selected = folder, onClick = { folder = true }, label = { Text(stringResource(R.string.berkas_create_folder)) })
                    FilterChip(selected = !folder, onClick = { folder = false }, label = { Text(stringResource(R.string.berkas_create_file)) })
                }
                CompactField(
                    value = name,
                    onValueChange = { name = it },
                    placeholder = stringResource(R.string.berkas_create_hint),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(enabled = ok, onClick = { onConfirm(name.trim(), folder) }) { Text(stringResource(R.string.berkas_create_ok)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.btn_cancel)) } },
    )
}

/** Mode cari: kolom penelusuran dengan X (menutup mode cari) dan baris chip kategori berwarna di bawahnya. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SearchBar(query: String, cat: Cat, onQuery: (String) -> Unit, onCat: (Cat) -> Unit, onClose: () -> Unit) {
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(Unit) {
        // fokus baru bisa diminta setelah kolom terpasang: ulangi sebentar (pola yang sama dengan kolom cari lama)
        repeat(20) {
            try {
                focus.requestFocus()
                keyboard?.show()
                return@LaunchedEffect
            } catch (_: Exception) {
                delay(50L)
            }
        }
    }
    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
        CompactField(
            value = query,
            onValueChange = onQuery,
            placeholder = stringResource(R.string.berkas_search),
            modifier = Modifier.fillMaxWidth().focusRequester(focus),
            trailingIcon = {
                IconButton(onClick = onClose, modifier = Modifier.size(36.dp)) {
                    Icon(
                        painter = painterResource(R.drawable.ic_close),
                        contentDescription = stringResource(R.string.berkas_search_close),
                        modifier = Modifier.size(20.dp),
                    )
                }
            },
        )
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Cat.values().forEach { c ->
                FilterChip(
                    selected = cat == c,
                    onClick = { onCat(c) },
                    label = { Text(stringResource(c.label)) },
                    colors = FilterChipDefaults.filterChipColors(
                        labelColor = c.color,
                        selectedContainerColor = c.color.copy(alpha = 0.25f),
                        selectedLabelColor = c.color,
                    ),
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BerkasScreen(
    busy: Boolean = false, // ada unduhan berjalan (v0.35.31: zip yang tidak dipakai unduhan itu tetap dinilai dan boleh dilanjutkan; yang dipakai ada di DownloadHub.busyZips)
    active: () -> List<ZipProgress> = { emptyList() }, // file yang sedang diunduh di tiap jalur (dibaca saat diketuk, bukan tiap progres), untuk toast .part
    onResumeSession: (DlSession) -> Unit = {},
    sessionsRev: Int = 0, // v0.35.32: naik tiap catatan atau zip diubah aplikasi (mis. ganti nama zip gabungan): daftar dibaca ulang
    modifier: Modifier = Modifier,
) {
    val ctx = LocalContext.current
    val stack = BerkasNav.stack
    var tree by remember { mutableStateOf(BerkasStore.load(ctx)) }
    var rev by remember { mutableIntStateOf(0) }
    // v0.35.31: zip yang sedang ditulis atau akan diganti unduhan aktif/antre (daftar yang sama dengan penjaga Download dan chip
    // Beranda). Hanya zip ini yang dianggap sibuk; zip lain tetap dinilai (label) dan boleh dilanjutkan
    val activeItems by DownloadHub.activeItems.collectAsStateWithLifecycle()
    val queuedItems by DownloadHub.queue.collectAsStateWithLifecycle()
    val busyZips = remember(activeItems, queuedItems) { DownloadHub.busyZips() }
    var loading by remember { mutableStateOf(false) }
    var pulled by remember { mutableStateOf(false) } // v0.35.49: bacaan ulang ini dipicu tarik-ke-bawah (spinner tarik tampil sampai daftar selesai dibaca)
    var entries by remember { mutableStateOf<List<Entry>?>(emptyList()) } // null = folder gagal dibaca
    var sessions by remember { mutableStateOf<List<DlSession>>(emptyList()) } // catatan unduhan (baca saja), dimuat bersama daftar
    var sort by remember { mutableStateOf(BerkasStore.sort(ctx)) }
    var desc by remember { mutableStateOf(BerkasStore.desc(ctx)) }
    var grid by remember { mutableStateOf(BerkasStore.grid(ctx)) }
    var flat by remember { mutableStateOf(BerkasStore.flat(ctx)) } // saklar Subfolder (global, diingat)
    var sheet by remember { mutableStateOf<SheetReq?>(null) } // lembar aksi yang sedang terbuka
    var partPick by remember { mutableStateOf<PartPick?>(null) } // v0.35.44: dialog pilih link untuk `.part` tanpa identitas
    var info by remember { mutableStateOf<Entry?>(null) } // file yang informasinya sedang tampil
    var verifying by remember { mutableStateOf<Entry?>(null) } // v0.36.123: file yang sedang diverifikasi (CRC zip + SHA-256)
    var confirmDel by remember { mutableStateOf<Entry?>(null) } // item yang menunggu konfirmasi hapus
    var partDel by remember { mutableStateOf<Entry?>(null) } // `.part` yang menunggu konfirmasi hapus (tahan lama)
    var renaming by remember { mutableStateOf<Entry?>(null) } // item yang sedang diganti namanya
    var selecting by remember { mutableStateOf(false) } // mode Pilih-Banyak
    val picked = remember { mutableStateMapOf<String, Entry>() } // docId -> item yang dicentang
    var confirmMany by remember { mutableStateOf(false) } // konfirmasi hapus banyak
    var creating by remember { mutableStateOf(false) } // dialog Buat baru
    var sisa by remember { mutableStateOf<List<SisaHit>>(emptyList()) } // v0.35.46: zip sisa di folder yang terbuka
    var sisaOnly by remember { mutableStateOf(false) } // filter chip Sisa
    var confirmSisa by remember { mutableStateOf(false) } // konfirmasi Hapus sisa
    val exitSelect: () -> Unit = {
        selecting = false
        picked.clear()
    }
    val scope = rememberCoroutineScope()
    // daftar rekursif (searchTree): aktif kalau saklar Subfolder menyala, atau di mode cari dengan kata cari minimal
    // MIN_SEARCH huruf; hasilnya menggantikan isi folder. Saklar menyala + kata cari kosong = semua file.
    var hits by remember { mutableStateOf<List<Entry>>(emptyList()) }
    var searching by remember { mutableStateOf(false) }
    var hitsCapped by remember { mutableStateOf(false) }
    val q = BerkasNav.query.trim()
    val scanQ = if (BerkasNav.searchOn && q.length >= MIN_SEARCH) q else ""
    val deep = flat || scanQ.isNotEmpty()

    val t = tree
    val rootId = t?.let { DocumentsContract.getTreeDocumentId(it) }
    val curId = if (t == null || rootId == null) null else (stack.lastOrNull()?.first ?: rootId)

    LaunchedEffect(t, curId, rev) {
        if (t == null || curId == null) return@LaunchedEffect
        loading = true
        entries = withContext(Dispatchers.IO) { listDir(ctx, t, curId) }
        sessions = withContext(Dispatchers.IO) { Sessions.load(ctx) }
        loading = false
        pulled = false
    }
    // v0.35.46: zip sisa dihitung ulang tiap daftar, catatan, atau zip yang dipakai unduhan berubah
    LaunchedEffect(entries, sessions, busyZips, t) {
        val list = entries
        sisa = if (t == null || list == null) emptyList() else findSisa(ctx, t, list, sessions, busyZips)
    }
    // v0.35.51: `.part` sisa dihitung terpisah (membaca isi file, bisa lama untuk file besar)
    val folderBusy = remember(activeItems, queuedItems) { DownloadHub.inFlight().any { it.toFolder } }
    var partFound by remember { mutableStateOf<List<PartSisa>>(emptyList()) }
    LaunchedEffect(entries, folderBusy, t) {
        val list = entries
        partFound = if (t == null || list == null) emptyList() else findSisaPart(ctx, t, list, folderBusy, true)
    }
    // hasil folder sebelumnya atau sebelum unduhan mulai tidak ikut terhitung
    val sisaPart = remember(partFound, entries, folderBusy) {
        val here = entries.orEmpty().mapTo(HashSet()) { it.docId }
        if (folderBusy) emptyList() else partFound.filter { it.e.docId in here }
    }
    val sisaCount = sisa.size + sisaPart.size
    val sisaIds = remember(sisa, sisaPart) { (sisa.map { it.e.docId } + sisaPart.map { it.e.docId }).toSet() }
    val sisaOn = sisaOnly && sisaCount > 0
    LaunchedEffect(t, curId, scanQ, deep) {
        hits = emptyList()
        hitsCapped = false
        if (t == null || curId == null || !deep) {
            searching = false
            return@LaunchedEffect
        }
        if (scanQ.isNotEmpty()) delay(350L) // tunggu jeda ketik; kata cari berubah = pencarian lama dibatalkan
        searching = true
        // kalau dibatalkan, baris di bawah tidak jalan; pencarian berikutnya yang mengatur `searching`
        hitsCapped = withContext(Dispatchers.IO) { searchTree(ctx, t, curId, scanQ) { hits = it } }
        searching = false
    }
    // daftar dibaca ulang tiap layar kembali terlihat (mis. setelah Buka dengan, atau unduhan menambah file)
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { rev++ }
    // Unduhan baru selesai (busy true -> false): muat ulang daftar supaya ukuran dan tanggal ubah zip tidak basi (v0.35.28)
    var wasBusy by remember { mutableStateOf(busy) }
    LaunchedEffect(busy) {
        if (wasBusy && !busy) rev++
        wasBusy = busy
    }
    // v0.35.32: ganti nama zip gabungan terjadi sesudah bacaan ulang saat unduhan selesai; tanpa ini nama sementaranya tampil basi
    var seenSessionsRev by remember { mutableIntStateOf(sessionsRev) }
    LaunchedEffect(sessionsRev) {
        if (sessionsRev != seenSessionsRev) {
            seenSessionsRev = sessionsRev
            rev++
        }
    }
    BackHandler(enabled = stack.isNotEmpty()) { stack.removeAt(stack.lastIndex) }
    BackHandler(enabled = BerkasNav.searchOn) { BerkasNav.closeSearch() } // didaftarkan belakangan: menang atas naik folder
    BackHandler(enabled = selecting) { exitSelect() } // paling akhir: Kembali keluar dari mode pilih lebih dulu
    // pindah folder atau ganti folder utama = pilihan lama tidak berlaku
    LaunchedEffect(t, curId) {
        selecting = false
        picked.clear()
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            try {
                // baca + tulis (hapus dan ganti nama); kalau penyedia menolak tulis, simpan baca saja
                ctx.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                )
            } catch (_: Exception) {
                try {
                    ctx.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                } catch (_: Exception) {
                }
            }
            BerkasStore.save(ctx, uri)
            if (BerkasClip.treeKey != uri.toString()) BerkasClip.clear() // id dokumen papan klip hanya berlaku di folder utama yang sama
            BerkasNav.reset()
            tree = uri
        }
    }

    Surface(
        modifier = modifier.fillMaxSize(),
        color = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onBackground,
    ) {
        if (t == null || rootId == null) {
            Column(
                modifier = Modifier.fillMaxSize().padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_folder_open),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(56.dp),
                )
                Text(
                    text = stringResource(R.string.berkas_desc),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(vertical = 16.dp),
                )
                Button(onClick = { picker.launch(null) }) { Text(stringResource(R.string.berkas_pick)) }
            }
        } else {
            val raw = if (deep) hits else entries
            val shownAll = remember(raw, BerkasNav.cat, sort, desc, BerkasNav.query, scanQ) {
                // kata cari yang dipakai searchTree sudah menyaring nama; kata cari lain (0-1 huruf) disaring di sini
                raw?.let { arrange(it, BerkasNav.cat, sort, desc, if (scanQ.isNotEmpty()) "" else BerkasNav.query) }
            }
            val shown = if (sisaOn && !deep) shownAll?.filter { it.docId in sisaIds } else shownAll
            val rootName = rootId.substringAfterLast(':').substringAfterLast('/').ifEmpty { rootId }
            val names = listOf(rootName) + stack.map { it.second } // folder utama sampai folder yang terbuka
            val showUp = stack.isNotEmpty() && !deep
            val goUp: () -> Unit = { if (stack.isNotEmpty()) stack.removeAt(stack.lastIndex) }
            val onEnter: (Entry) -> Unit = { d ->
                stack.add(d.docId to d.name)
                BerkasNav.closeSearch()
            }
            // catatan untuk Lanjutkan unduhan: `.part` di dalam folder tujuan sebuah catatan, atau zip yang terpotong atau
            // belum lengkap (hasil cek sudah ada) dan dikenal catatan; tidak ada catatan atau ada unduhan berjalan = null
            val resumeOf: (Entry) -> DlSession? = { m ->
                if (m.isPart) {
                    // v0.35.15: `.part` lain boleh masuk antrean saat ada unduhan; yang sedang ditulis unduhan aktif tidak
                    val writing = writingNow(m, active())
                    if (writing != null) null else partRecById(ctx, t, m, sessions)
                } else if (m.isZip) {
                    recFor(t, m, sessions)?.takeIf { r ->
                        val k = ZipMarks.peek(zipKey(t, m, r))?.kind
                        r.replacedBy.isEmpty() && m.docId !in sisaIds && r.zipUri !in busyZips && (k == Mark.INCOMPLETE || k == Mark.TRUNCATED)
                    }
                } else {
                    null
                }
            }
            val onMedia: (Entry, DlSession?) -> Unit = { m, r -> sheet = SheetReq(m, false, r) }
            // v0.35.44: `.part` yang identitasnya tidak dikenal: tanya link asalnya (tidak menebak); tanpa kandidat = toast
            val onPartNoRec: (Entry) -> Unit = { m ->
                val writing = writingNow(m, active())
                val cands = if (writing != null) emptyList() else partCandidates(ctx, t, m, sessions)
                if (cands.isEmpty()) partToast(ctx, m, busy, writing) else partPick = PartPick(m, cands)
            }
            // tahan lama pada `.part`: konfirmasi hapus (satu-satunya jalan untuk sisa yang catatannya sudah hilang, mis. HLS yatim);
            // yang sedang ditulis unduhan aktif tidak boleh dihapus
            val onMenu: (Entry) -> Unit = { m ->
                if (!m.isPart) {
                    sheet = SheetReq(m, true, resumeOf(m))
                } else {
                    val writing = writingNow(m, active())
                    if (writing != null) partToast(ctx, m, busy, writing) else partDel = m
                }
            }
            // mode Pilih-Banyak: ketuk (atau tahan) = centang atau batal centang; `.part` tidak bisa dipilih
            val toggle: (Entry) -> Unit = { m ->
                if (m.isPart) {
                    partToast(ctx, m, busy, writingNow(m, active()))
                } else if (picked.containsKey(m.docId)) {
                    picked.remove(m.docId)
                } else {
                    picked[m.docId] = m
                }
            }
            val selectable = shown?.filter { !it.isPart }.orEmpty()
            val allPicked = selectable.isNotEmpty() && selectable.all { picked.containsKey(it.docId) }
            // v0.35.107: ketuk gambar mini = tandai (masuk mode Pilih-Banyak kalau belum); `.part` tetap tidak bisa dipilih
            val onMarkEntry: (Entry) -> Unit = { m ->
                if (!m.isPart) selecting = true
                toggle(m)
            }
            // Salin / Potong: isi papan klip (tanpa `.part`, tanpa zip yang sedang dipakai unduhan, tanpa item di dalam folder yang ikut terpilih)
            val startClip: (List<Entry>, ClipOp) -> Unit = { list, op ->
                val usable = pruneNested(list).filter { m ->
                    !m.isPart && !(m.isZip && recFor(t, m, sessions)?.zipUri?.let { u -> u in busyZips } == true)
                }
                if (usable.isEmpty()) {
                    Toast.makeText(ctx, R.string.berkas_clip_busy, Toast.LENGTH_SHORT).show()
                } else {
                    BerkasClip.set(op, t.toString(), usable.map { ClipItem(it.docId, it.parentId.ifEmpty { curId.orEmpty() }, it.name, it.mime) })
                    val msg = if (op == ClipOp.CUT) R.string.berkas_clip_cut_done else R.string.berkas_clip_copy_done
                    Toast.makeText(ctx, ctx.getString(msg, usable.size), Toast.LENGTH_SHORT).show()
                }
            }
            // v0.36.9: .ts -> .mp4 (satu per satu; jalan di BerkasRemux.scope supaya tidak ikut batal saat pindah tab)
            val startRemux: (Entry) -> Unit = start@{ m ->
                if (BerkasRemux.name != null) {
                    Toast.makeText(ctx, R.string.berkas_remux_busy, Toast.LENGTH_SHORT).show()
                    return@start
                }
                val app = ctx.applicationContext
                val tr: Uri = t
                BerkasRemux.name = m.name
                BerkasRemux.pct = 0
                BerkasRemux.audio = false
                val job = BerkasRemux.scope.launch {
                    val res = try {
                        remuxEntry(app, tr, m, kotlin.coroutines.coroutineContext[Job]) { BerkasRemux.pct = it }
                    } catch (ex: Exception) {
                        RemuxOutcome(false, error = app.getString(R.string.berkas_remux_fail, ex.message.orEmpty()))
                    }
                    withContext(Dispatchers.Main) {
                        BerkasRemux.name = null
                        BerkasRemux.job = null
                        rev++
                        val msg = when {
                            res.ok -> app.getString(R.string.berkas_remux_done)
                            res.cancelled -> app.getString(R.string.berkas_remux_cancelled)
                            else -> res.error
                        }
                        Toast.makeText(app, msg, if (res.ok || res.cancelled) Toast.LENGTH_SHORT else Toast.LENGTH_LONG).show()
                    }
                }
                BerkasRemux.job = job
            }
            // v0.36.132: ambil suara jadi .m4a; memakai tempat dan dialog progres yang sama dengan pengubahan ke MP4 (satu pekerjaan saja)
            val startAudio: (Entry) -> Unit = start@{ m ->
                if (BerkasRemux.name != null) {
                    Toast.makeText(ctx, R.string.berkas_remux_busy, Toast.LENGTH_SHORT).show()
                    return@start
                }
                val app = ctx.applicationContext
                val tr: Uri = t
                BerkasRemux.name = m.name
                BerkasRemux.pct = 0
                BerkasRemux.audio = true
                val job = BerkasRemux.scope.launch {
                    val res = try {
                        audioEntry(app, tr, m, kotlin.coroutines.coroutineContext[Job]) { BerkasRemux.pct = it }
                    } catch (ex: Exception) {
                        RemuxOutcome(false, error = app.getString(R.string.berkas_audio_fail, ex.message.orEmpty()))
                    }
                    withContext(Dispatchers.Main) {
                        BerkasRemux.name = null
                        BerkasRemux.job = null
                        rev++
                        val msg = when {
                            res.ok -> app.getString(R.string.berkas_audio_done)
                            res.cancelled -> app.getString(R.string.berkas_remux_cancelled)
                            else -> res.error
                        }
                        Toast.makeText(app, msg, if (res.ok || res.cancelled) Toast.LENGTH_SHORT else Toast.LENGTH_LONG).show()
                    }
                }
                BerkasRemux.job = job
            }
            val clipOn = BerkasClip.items.isNotEmpty() && BerkasClip.treeKey == t.toString()
            val doPaste: () -> Unit = paste@{
                val dest = curId ?: return@paste
                val items = BerkasClip.items.toList()
                if (BerkasClip.pasting || items.isEmpty()) return@paste
                // folder tidak boleh ditempel ke dirinya sendiri atau ke dalam isinya (folder terbuka = dia atau salah satu induk di tumpukan)
                if (items.any { it.isDir && (it.docId == dest || stack.any { s -> s.first == it.docId }) }) {
                    Toast.makeText(ctx, R.string.berkas_paste_into_self, Toast.LENGTH_LONG).show()
                    return@paste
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
                        // yang sudah pindah keluar dari papan klip; yang gagal atau dilewati tetap di sana untuk dicoba lagi.
                        // Papan klip yang diganti selagi menempel (gen berubah) tidak disentuh.
                        if (op == ClipOp.CUT && gen == BerkasClip.gen) BerkasClip.drop(res.movedIds)
                        val kept = op == ClipOp.CUT && res.failed > 0
                        rev++
                        val denied = res.ok == 0 && res.noPermission
                        val msg = when {
                            denied -> app.getString(R.string.berkas_no_write)
                            res.ok == 0 && res.failed == 0 && res.skipped > 0 -> app.getString(R.string.berkas_paste_same)
                            res.ok == 0 -> app.getString(if (kept) R.string.berkas_paste_fail_kept else R.string.berkas_paste_fail)
                            res.failed == 0 ->
                                app.getString(if (op == ClipOp.CUT) R.string.berkas_moved_many else R.string.berkas_copied_many, res.ok)
                            else -> app.getString(if (kept) R.string.berkas_paste_some_kept else R.string.berkas_paste_some, res.ok, res.failed)
                        }
                        Toast.makeText(app, msg, if (denied) Toast.LENGTH_LONG else Toast.LENGTH_SHORT).show()
                    }
                }
            }

            Column(modifier = Modifier.fillMaxSize()) {
                if (selecting) {
                    SelectBar(
                        count = picked.size,
                        allPicked = allPicked,
                        onExit = exitSelect,
                        onAll = {
                            if (allPicked) {
                                picked.clear()
                            } else {
                                selectable.forEach { picked[it.docId] = it }
                            }
                        },
                        onCopy = {
                            startClip(picked.values.toList(), ClipOp.COPY)
                            exitSelect()
                        },
                        onCut = {
                            startClip(picked.values.toList(), ClipOp.CUT)
                            exitSelect()
                        },
                        onDelete = { if (picked.isNotEmpty()) confirmMany = true },
                    )
                } else if (BerkasNav.searchOn) {
                    SearchBar(
                        query = BerkasNav.query,
                        cat = BerkasNav.cat,
                        onQuery = { BerkasNav.query = it },
                        onCat = { BerkasNav.cat = it },
                        onClose = { BerkasNav.closeSearch() },
                    )
                } else {
                    BerkasBar(
                        title = names.last(),
                        parents = names.dropLast(1),
                        grid = grid,
                        flat = flat,
                        sort = sort,
                        desc = desc,
                        onUp = goUp,
                        onJump = { n -> while (stack.size > n) stack.removeAt(stack.lastIndex) },
                        onSearch = { BerkasNav.searchOn = true },
                        onGrid = { g ->
                            grid = g
                            BerkasStore.saveGrid(ctx, g)
                        },
                        onFlat = {
                            flat = !flat
                            BerkasStore.saveFlat(ctx, flat)
                        },
                        onSort = { o ->
                            sort = o
                            BerkasStore.saveSort(ctx, sort, desc)
                        },
                        onDesc = {
                            desc = !desc
                            BerkasStore.saveSort(ctx, sort, desc)
                        },
                        onChangeFolder = { picker.launch(null) },
                        onSelect = { selecting = true },
                        canCreate = !deep && curId != null,
                        onCreate = { creating = true },
                    )
                }
                if (sisaCount > 0 && !selecting && !BerkasNav.searchOn && !deep) {
                    SisaBar(
                        count = sisaCount,
                        on = sisaOn,
                        onToggle = { sisaOnly = !sisaOnly },
                        onDelete = { confirmSisa = true },
                    )
                }
                if (clipOn && !selecting) {
                    PasteBar(
                        cut = BerkasClip.op == ClipOp.CUT,
                        count = BerkasClip.items.size,
                        canPaste = !deep && !BerkasClip.pasting,
                        onPaste = doPaste,
                        onClear = { BerkasClip.clear() },
                    )
                }
                // v0.35.49: tarik ke bawah = kosongkan cache label zip dan baca ulang daftar (isi di bawah tidak digeser/di-indent)
                PullToRefreshBox(
                    isRefreshing = pulled,
                    onRefresh = {
                        Log.i("ZipMarks", "tarik-ke-bawah: cache label dikosongkan, daftar dibaca ulang")
                        pulled = true
                        ZipMarks.clear()
                        partPrefixCache.evictAll()
                        rev++
                    },
                    modifier = Modifier.fillMaxWidth().weight(1f),
                ) {
                Column(modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
                    if (deep) {
                        Text(
                            text = stringResource(R.string.berkas_count, shown?.size ?: 0) + when {
                                searching -> " \u2026"
                                hitsCapped -> " " + stringResource(R.string.berkas_search_capped)
                                else -> ""
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 6.dp),
                        )
                    }
                    when {
                        shown == null -> Text(
                            text = stringResource(R.string.berkas_fail),
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(top = 12.dp),
                        )
                        shown.isEmpty() -> Column {
                            if (showUp) UpRow(goUp)
                            EmptyState(
                                showIcon = !(loading || (deep && searching)),
                                text = stringResource(
                                    when {
                                        deep && searching -> R.string.berkas_searching
                                        deep && raw.isNullOrEmpty() ->
                                            if (scanQ.isEmpty()) R.string.berkas_flat_none else R.string.berkas_search_none
                                        loading -> R.string.berkas_loading
                                        !raw.isNullOrEmpty() -> R.string.berkas_cat_empty
                                        else -> R.string.berkas_empty
                                    },
                                ),
                            )
                        }
                        grid -> LazyVerticalGrid(
                            columns = GridCells.Fixed(gridColumns()),
                            modifier = Modifier.fillMaxWidth().weight(1f),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp),
                            contentPadding = PaddingValues(top = 8.dp, bottom = 16.dp),
                        ) {
                            if (showUp && !selecting) item(key = "..") { UpCell(goUp) }
                            items(shown, key = { it.docId }) { e ->
                                val mark = if (e.isZip) {
                                    val m0 = recFor(t, e, sessions).let { r -> rememberZipMark(t, e, r, r != null && r.zipUri in busyZips) }
                                    if (e.docId in sisaIds) ZipMark(Mark.SISA, 0, 0) else m0
                                } else if (e.isPart && e.docId in sisaIds) {
                                    ZipMark(Mark.SISA_PART, 0, 0)
                                } else {
                                    null
                                }
                                GridCell(
                                    tree = t,
                                    e = e,
                                    onClick = { if (selecting) toggle(e) else tap(ctx, t, e, resumeOf(e), busy, active, onEnter, onMedia, onPartNoRec) },
                                    onMark = { onMarkEntry(e) },
                                    onLongClick = { if (selecting) toggle(e) else onMenu(e) },
                                    selecting = selecting,
                                    checked = picked.containsKey(e.docId),
                                    mark = mark,
                                )
                            }
                        }
                        else -> LazyColumn(modifier = Modifier.fillMaxWidth().weight(1f)) {
                            if (showUp && !selecting) item(key = "..") { UpRow(goUp) }
                            items(shown, key = { it.docId }) { e ->
                                val mark = if (e.isZip) {
                                    val m0 = recFor(t, e, sessions).let { r -> rememberZipMark(t, e, r, r != null && r.zipUri in busyZips) }
                                    if (e.docId in sisaIds) ZipMark(Mark.SISA, 0, 0) else m0
                                } else if (e.isPart && e.docId in sisaIds) {
                                    ZipMark(Mark.SISA_PART, 0, 0)
                                } else {
                                    null
                                }
                                ListRow(
                                    tree = t,
                                    e = e,
                                    onClick = { if (selecting) toggle(e) else tap(ctx, t, e, resumeOf(e), busy, active, onEnter, onMedia, onPartNoRec) },
                                    onMark = { onMarkEntry(e) },
                                    onLongClick = { if (selecting) toggle(e) else onMenu(e) },
                                    selecting = selecting,
                                    checked = picked.containsKey(e.docId),
                                    mark = mark,
                                )
                            }
                        }
                    }
                }
                }
            }
            sheet?.let { r ->
                FileSheet(
                    req = r,
                    onDismiss = { sheet = null },
                    onOpen = { openDefault(ctx, t, r.e) },
                    onOpenWith = { openWith(ctx, t, r.e) },
                    onInfo = { info = r.e },
                    onVerify = { verifying = r.e },
                    onShare = { share(ctx, t, r.e) },
                    onCopy = { startClip(listOf(r.e), ClipOp.COPY) },
                    onCut = { startClip(listOf(r.e), ClipOp.CUT) },
                    onRename = { renaming = r.e },
                    onDelete = { confirmDel = r.e },
                    onResume = { r.resume?.let(onResumeSession) },
                    onRemux = { startRemux(r.e) },
                    onAudio = { startAudio(r.e) },
                )
            }
            partPick?.let { pk ->
                AlertDialog(
                    onDismissRequest = { partPick = null },
                    title = { Text(stringResource(R.string.berkas_part_pick_title)) },
                    text = {
                        Column {
                            Text(
                                text = stringResource(R.string.berkas_part_pick_msg, pk.e.name),
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.padding(bottom = 8.dp),
                            )
                            pk.cands.forEach { c ->
                                TextButton(
                                    onClick = {
                                        partPick = null
                                        sheet = SheetReq(pk.e, false, c)
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Column(modifier = Modifier.fillMaxWidth()) {
                                        Text(c.title.ifEmpty { c.link }, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                        Text(
                                            text = c.link,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                        }
                    },
                    confirmButton = {},
                    dismissButton = { TextButton(onClick = { partPick = null }) { Text(stringResource(R.string.btn_cancel)) } },
                )
            }
            confirmDel?.let { e ->
                AlertDialog(
                    onDismissRequest = { confirmDel = null },
                    title = { Text(stringResource(R.string.berkas_delete_title)) },
                    text = {
                        Text(stringResource(if (e.isDir) R.string.berkas_delete_folder_msg else R.string.berkas_delete_msg, e.name))
                    },
                    confirmButton = {
                        TextButton(
                            onClick = {
                                confirmDel = null
                                scope.launch {
                                    when (withContext(Dispatchers.IO) { deleteEntry(ctx, t, e) }) {
                                        OpResult.OK -> {
                                            hits = hits.filter { it.docId != e.docId }
                                            rev++
                                            Toast.makeText(ctx, R.string.berkas_deleted, Toast.LENGTH_SHORT).show()
                                        }
                                        OpResult.NO_PERMISSION ->
                                            Toast.makeText(ctx, R.string.berkas_no_write, Toast.LENGTH_LONG).show()
                                        OpResult.FAILED ->
                                            Toast.makeText(ctx, R.string.berkas_delete_fail, Toast.LENGTH_SHORT).show()
                                    }
                                }
                            },
                        ) { Text(stringResource(R.string.berkas_delete)) }
                    },
                    dismissButton = { TextButton(onClick = { confirmDel = null }) { Text(stringResource(R.string.btn_cancel)) } },
                )
            }
            partDel?.let { e ->
                AlertDialog(
                    onDismissRequest = { partDel = null },
                    title = { Text(stringResource(R.string.berkas_part_del_title)) },
                    text = { Text(stringResource(R.string.berkas_part_del_msg, e.name, formatSize(e.size.coerceAtLeast(0L)))) },
                    confirmButton = {
                        TextButton(
                            onClick = {
                                partDel = null
                                scope.launch {
                                    // dicek lagi: unduhan bisa saja mulai menulis `.part` ini selagi dialog terbuka
                                    val writing = writingNow(e, active())
                                    if (writing != null) {
                                        partToast(ctx, e, busy, writing)
                                        return@launch
                                    }
                                    val res = withContext(Dispatchers.IO) {
                                        deleteEntry(ctx, t, e).also { r0 ->
                                            if (r0 == OpResult.OK) forgetPartIdentity(ctx, t, e, Sessions.load(ctx))
                                        }
                                    }
                                    when (res) {
                                        OpResult.OK -> {
                                            hits = hits.filter { it.docId != e.docId }
                                            rev++
                                            Toast.makeText(ctx, R.string.berkas_deleted, Toast.LENGTH_SHORT).show()
                                        }
                                        OpResult.NO_PERMISSION ->
                                            Toast.makeText(ctx, R.string.berkas_no_write, Toast.LENGTH_LONG).show()
                                        OpResult.FAILED ->
                                            Toast.makeText(ctx, R.string.berkas_delete_fail, Toast.LENGTH_SHORT).show()
                                    }
                                }
                            },
                        ) { Text(stringResource(R.string.berkas_delete)) }
                    },
                    dismissButton = { TextButton(onClick = { partDel = null }) { Text(stringResource(R.string.btn_cancel)) } },
                )
            }
            if (confirmSisa) {
                val nama = sisa.map { it.e.name } + sisaPart.map { it.e.name }
                val totalSisa = sisa.sumOf { it.e.size.coerceAtLeast(0L) } + sisaPart.sumOf { it.e.size.coerceAtLeast(0L) }
                val daftar = nama.take(8).joinToString("\n") { "\u2022 $it" } + if (nama.size > 8) "\n\u2026" else ""
                AlertDialog(
                    onDismissRequest = { confirmSisa = false },
                    title = { Text(stringResource(R.string.berkas_sisa_title, nama.size)) },
                    text = { Text(stringResource(R.string.berkas_sisa_msg, formatSize(totalSisa), daftar)) },
                    confirmButton = {
                        TextButton(
                            onClick = {
                                confirmSisa = false
                                scope.launch {
                                    // dihitung ulang dari catatan dan zip saat ini: yang dihapus hanya yang masih sisa sekarang
                                    val fresh = findSisa(
                                        ctx,
                                        t,
                                        entries.orEmpty(),
                                        withContext(Dispatchers.IO) { Sessions.load(ctx) },
                                        DownloadHub.busyZips(),
                                    )
                                    // `.part` dibandingkan ulang byte demi byte dari daftar folder yang baru dibaca
                                    val freshPart = findSisaPart(
                                        ctx,
                                        t,
                                        withContext(Dispatchers.IO) { curId?.let { listDir(ctx, t, it) } }.orEmpty(),
                                        DownloadHub.inFlight().any { it.toFolder },
                                        false,
                                    )
                                    var ok = 0
                                    var failed = 0
                                    var denied = false
                                    for (h in fresh) {
                                        if (denied) {
                                            failed++
                                        } else {
                                            val res = withContext(Dispatchers.IO) {
                                                deleteEntry(ctx, t, h.e).also { r0 ->
                                                    if (r0 == OpResult.OK) Sessions.removeSession(ctx, h.rec)
                                                }
                                            }
                                            when (res) {
                                                OpResult.OK -> ok++
                                                OpResult.NO_PERMISSION -> {
                                                    denied = true
                                                    failed++
                                                }
                                                OpResult.FAILED -> failed++
                                            }
                                        }
                                    }
                                    for (h in freshPart) {
                                        // unduhan folder yang mulai di tengah penghapusan: `.part` tidak disentuh lagi
                                        if (denied || DownloadHub.inFlight().any { it.toFolder }) {
                                            failed++
                                            continue
                                        }
                                        val res = withContext(Dispatchers.IO) {
                                            deleteEntry(ctx, t, h.e).also { r0 ->
                                                if (r0 == OpResult.OK) forgetPartIdentity(ctx, t, h.e, Sessions.load(ctx))
                                            }
                                        }
                                        when (res) {
                                            OpResult.OK -> ok++
                                            OpResult.NO_PERMISSION -> {
                                                denied = true
                                                failed++
                                            }
                                            OpResult.FAILED -> failed++
                                        }
                                    }
                                    sisaOnly = false
                                    rev++
                                    val msg = when {
                                        fresh.isEmpty() && freshPart.isEmpty() -> ctx.getString(R.string.berkas_sisa_none)
                                        denied && ok == 0 -> ctx.getString(R.string.berkas_no_write)
                                        ok == 0 -> ctx.getString(R.string.berkas_delete_fail)
                                        failed == 0 -> ctx.getString(R.string.berkas_deleted_many, ok)
                                        else -> ctx.getString(R.string.berkas_deleted_some, ok, failed)
                                    }
                                    Toast.makeText(ctx, msg, if (denied && ok == 0) Toast.LENGTH_LONG else Toast.LENGTH_SHORT).show()
                                }
                            },
                        ) { Text(stringResource(R.string.berkas_sisa_delete)) }
                    },
                    dismissButton = { TextButton(onClick = { confirmSisa = false }) { Text(stringResource(R.string.btn_cancel)) } },
                )
            }
            renaming?.let { e ->
                RenameDialog(
                    e = e,
                    onDismiss = { renaming = null },
                    onConfirm = { n ->
                        renaming = null
                        when {
                            n.endsWith(".part", ignoreCase = true) ->
                                Toast.makeText(ctx, R.string.berkas_name_part, Toast.LENGTH_SHORT).show()
                            e.parentPath.isEmpty() && entries?.any { it.docId != e.docId && it.name.equals(n, ignoreCase = true) } == true ->
                                Toast.makeText(ctx, R.string.berkas_name_exists, Toast.LENGTH_SHORT).show()
                            else -> scope.launch {
                                val (res, newId) = withContext(Dispatchers.IO) { renameEntry(ctx, t, e, n) }
                                when (res) {
                                    OpResult.OK -> {
                                        hits = if (newId != null) {
                                            hits.map {
                                                if (it.docId == e.docId) {
                                                    Entry(newId, n, e.mime, e.size, e.modified, e.flags).also { x ->
                                                        x.parentPath = e.parentPath
                                                        x.parentId = e.parentId
                                                    }
                                                } else {
                                                    it
                                                }
                                            }
                                        } else {
                                            hits.filter { it.docId != e.docId }
                                        }
                                        rev++
                                    }
                                    OpResult.NO_PERMISSION ->
                                        Toast.makeText(ctx, R.string.berkas_no_write, Toast.LENGTH_LONG).show()
                                    OpResult.FAILED ->
                                        Toast.makeText(ctx, R.string.berkas_rename_fail, Toast.LENGTH_SHORT).show()
                                }
                            }
                        }
                    },
                )
            }
            if (confirmMany) {
                val list = pruneNested(picked.values)
                val dirCount = list.count { it.isDir }
                AlertDialog(
                    onDismissRequest = { confirmMany = false },
                    title = { Text(stringResource(R.string.berkas_delete_title)) },
                    text = {
                        Text(
                            if (dirCount > 0) {
                                stringResource(R.string.berkas_delete_many_dirs_msg, list.size, dirCount)
                            } else {
                                stringResource(R.string.berkas_delete_many_msg, list.size)
                            },
                        )
                    },
                    confirmButton = {
                        TextButton(
                            onClick = {
                                confirmMany = false
                                scope.launch {
                                    val r = withContext(Dispatchers.IO) { deleteMany(ctx, t, list) }
                                    val goneDirs = list.filter { it.isDir && it.docId in r.okIds }
                                    hits = hits.filter { h -> h.docId !in r.okIds && goneDirs.none { d -> under(h, d) } }
                                    exitSelect()
                                    rev++
                                    val denied = r.ok == 0 && r.noPermission
                                    val msg = when {
                                        denied -> ctx.getString(R.string.berkas_no_write)
                                        r.ok == 0 -> ctx.getString(R.string.berkas_delete_fail)
                                        r.failed == 0 -> ctx.getString(R.string.berkas_deleted_many, r.ok)
                                        else -> ctx.getString(R.string.berkas_deleted_some, r.ok, r.failed)
                                    }
                                    Toast.makeText(ctx, msg, if (denied) Toast.LENGTH_LONG else Toast.LENGTH_SHORT).show()
                                }
                            },
                        ) { Text(stringResource(R.string.berkas_delete)) }
                    },
                    dismissButton = { TextButton(onClick = { confirmMany = false }) { Text(stringResource(R.string.btn_cancel)) } },
                )
            }
            if (creating) {
                CreateDialog(
                    onDismiss = { creating = false },
                    onConfirm = { n, folder ->
                        creating = false
                        val parent = curId
                        when {
                            parent == null -> {}
                            n.endsWith(".part", ignoreCase = true) ->
                                Toast.makeText(ctx, R.string.berkas_name_part, Toast.LENGTH_SHORT).show()
                            entries?.any { it.name.equals(n, ignoreCase = true) } == true ->
                                Toast.makeText(ctx, R.string.berkas_name_exists, Toast.LENGTH_SHORT).show()
                            else -> scope.launch {
                                when (withContext(Dispatchers.IO) { createEntry(ctx, t, parent, n, folder) }) {
                                    OpResult.OK -> {
                                        rev++
                                        Toast.makeText(ctx, R.string.berkas_created, Toast.LENGTH_SHORT).show()
                                    }
                                    OpResult.NO_PERMISSION ->
                                        Toast.makeText(ctx, R.string.berkas_no_write, Toast.LENGTH_LONG).show()
                                    OpResult.FAILED ->
                                        Toast.makeText(ctx, R.string.berkas_create_fail, Toast.LENGTH_SHORT).show()
                                }
                            }
                        }
                    },
                )
            }
            BerkasRemux.name?.let { n ->
                AlertDialog(
                    onDismissRequest = {},
                    title = { Text(stringResource(if (BerkasRemux.audio) R.string.berkas_audio_title else R.string.berkas_remux_title)) },
                    text = {
                        Column {
                            Text(n, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                            LinearProgressIndicator(
                                progress = { BerkasRemux.pct / 100f },
                                modifier = Modifier.fillMaxWidth().padding(top = 16.dp),
                            )
                            Text(
                                text = "${BerkasRemux.pct}%",
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(top = 8.dp),
                            )
                            Text(
                                text = stringResource(if (BerkasRemux.audio) R.string.berkas_audio_note else R.string.berkas_remux_note),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(top = 8.dp),
                            )
                        }
                    },
                    confirmButton = { TextButton(onClick = { BerkasRemux.job?.cancel() }) { Text(stringResource(R.string.btn_cancel)) } },
                )
            }
            if (BerkasClip.pasting) {
                AlertDialog(
                    onDismissRequest = {},
                    confirmButton = {},
                    text = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(modifier = Modifier.size(28.dp), strokeWidth = 3.dp)
                            Spacer(Modifier.width(16.dp))
                            Text(stringResource(R.string.berkas_pasting))
                        }
                    },
                )
            }
            info?.let { e ->
                InfoDialog(
                    e = e,
                    where = (names + listOfNotNull(e.parentPath.ifEmpty { null })).joinToString(" / "),
                    onDismiss = { info = null },
                )
            }
            verifying?.let { e ->
                VerifyDialog(
                    uri = docUri(t, e),
                    name = e.name,
                    size = e.size,
                    isZip = e.isZip,
                    onDismiss = { verifying = null },
                )
            }
        }
    }
}
