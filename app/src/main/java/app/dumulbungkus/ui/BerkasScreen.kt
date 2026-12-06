package app.dumulbungkus.ui

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Point
import android.net.Uri
import android.provider.DocumentsContract
import android.util.LruCache
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import app.dumulbungkus.R
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/*
 * Tab Berkas (Fase 6, versi pertama; sebelumnya Activity sendiri): pilih satu folder (misalnya folder tujuan mode
 * folder), telusuri subfolder, cari nama (sampai ke subfolder), saring per kategori (video, audio, foto, dokumen), urutkan, tampilan grid 3
 * kolom dengan gambar mini atau daftar. Ketuk video atau audio untuk memunculkan lembar aksi (Buka, Buka dengan,
 * Bagikan); app tidak punya pemutar sendiri, jadi media dibuka lewat pemutar luar. File lain dibuka lewat dialog
 * "Buka dengan". Tahan lama (grid) atau menu titik tiga (daftar): Buka dengan dan Bagikan untuk semua jenis file.
 *
 * Hanya melihat dan membuka: tidak ada hapus atau ganti nama, supaya tidak mengganggu unduhan yang sedang
 * menulis `.part` di folder yang sama (kuncinya menunggu Fase 5). Berdiri sendiri: folder dan pengaturannya milik
 * layar ini (`BerkasStore`), tidak membaca `Prefs`, `FolderSink`, `DownloadHub`, atau catatan unduhan.
 */

/** Posisi penelusuran dan saringan bertahan selama proses hidup: halaman tab dibuang dari komposisi saat digeser. */
private object BerkasNav {
    val stack = mutableStateListOf<Pair<String, String>>() // (docId, nama) subfolder yang dibuka
    var cat by mutableStateOf(Cat.Semua)
    var query by mutableStateOf("")

    fun reset() {
        stack.clear()
        cat = Cat.Semua
        query = ""
    }
}

private class SortOpt(val sort: Sort, val desc: Boolean, @StringRes val label: Int)

private val SORT_OPTS = listOf(
    SortOpt(Sort.Tanggal, true, R.string.berkas_sort_date_desc),
    SortOpt(Sort.Tanggal, false, R.string.berkas_sort_date_asc),
    SortOpt(Sort.Nama, false, R.string.berkas_sort_name_asc),
    SortOpt(Sort.Nama, true, R.string.berkas_sort_name_desc),
    SortOpt(Sort.Ukuran, true, R.string.berkas_sort_size_desc),
    SortOpt(Sort.Ukuran, false, R.string.berkas_sort_size_asc),
)

private enum class Cat(@StringRes val label: Int) {
    Semua(R.string.berkas_cat_all),
    Video(R.string.berkas_cat_video),
    Audio(R.string.berkas_cat_audio),
    Foto(R.string.berkas_cat_photo),
    Dokumen(R.string.berkas_cat_doc),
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
                    ),
                )
            }
        }
        return out
    } catch (e: Exception) {
        return null
    }
}

private const val MIN_SEARCH = 2 // huruf minimal sebelum pencarian ke subfolder mulai
private const val MAX_HITS = 300 // batas hasil (RAM sempit): lebih dari ini pencarian berhenti dan ditandai dibatasi
private const val MAX_DIRS = 3000 // batas folder yang dibaca per pencarian

/**
 * Cari [q] pada nama file dan folder di [startId] dan semua subfolder di bawahnya (lebar dulu, satu query SAF per
 * folder). Hasil diisi [Entry.parentPath] (jalur folder induk). Hasil sementara dikirim lewat [onProgress] kira-kira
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
            if (e.name.contains(q, ignoreCase = true)) {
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
 * Ketuk: folder dibuka, video/audio memunculkan lembar aksi lewat [onMedia] (pemutarnya app luar), `.part` ditolak
 * dengan toast, sisanya langsung lewat Buka dengan.
 */
private fun tap(ctx: Context, tree: Uri, e: Entry, onEnter: (Entry) -> Unit, onMedia: (Entry) -> Unit) {
    when {
        e.isDir -> onEnter(e)
        e.isMedia -> onMedia(e)
        e.isPart -> Toast.makeText(ctx, R.string.berkas_part, Toast.LENGTH_SHORT).show()
        else -> openWith(ctx, tree, e)
    }
}

/** Gambar mini dari penyedia dokumen (SAF), tanpa dependensi tambahan; cache memori kecil, gagal sekali tidak dicoba lagi. */
private object Thumbs {
    private val cache = object : LruCache<String, Bitmap>(24 * 1024) { // satuan KB
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount / 1024
    }
    private val failed = HashSet<String>()

    fun peek(key: String): Bitmap? = cache.get(key)

    fun load(ctx: Context, uri: Uri, key: String): Bitmap? {
        cache.get(key)?.let { return it }
        synchronized(failed) { if (key in failed) return null }
        val bmp = try {
            DocumentsContract.getDocumentThumbnail(ctx.contentResolver, uri, Point(320, 320), null)
        } catch (e: Exception) {
            null
        }
        if (bmp != null) cache.put(key, bmp) else synchronized(failed) { failed.add(key) }
        return bmp
    }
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
    val key = docUri(tree, e).toString()
    val thumb by produceState<ImageBitmap?>(Thumbs.peek(key)?.asImageBitmap(), key) {
        if (value == null && e.canThumb) {
            value = withContext(Dispatchers.IO) { Thumbs.load(ctx, docUri(tree, e), key)?.asImageBitmap() }
        }
    }
    return thumb
}

/** Isi kotak gambar: gambar mini, atau ikon jenis file (folder besar dan cyan); video/audio diberi lencana putar. */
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
    if (e.isPart) parts.add("\u2022")
    if (e.parentPath.isNotEmpty()) parts.add(e.parentPath)
    return parts.joinToString(" \u00b7 ")
}

/** Menu Buka dengan dan Bagikan untuk file (bukan folder, bukan `.part`). */
@Composable
private fun EntryMenu(expanded: Boolean, onDismiss: () -> Unit, onOpenWith: () -> Unit, onShare: () -> Unit) {
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        DropdownMenuItem(
            text = { Text(stringResource(R.string.berkas_menu_open)) },
            onClick = {
                onDismiss()
                onOpenWith()
            },
        )
        DropdownMenuItem(
            text = { Text(stringResource(R.string.berkas_menu_share)) },
            onClick = {
                onDismiss()
                onShare()
            },
        )
    }
}

/** Satu sel grid: kotak persegi + nama + ukuran. Tahan lama membuka menu. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun GridCell(tree: Uri, e: Entry, onClick: () -> Unit, onOpenWith: () -> Unit, onShare: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    val thumb = rememberThumb(tree, e)
    val hasMenu = !e.isDir && !e.isPart
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(onClick = onClick, onLongClick = { if (hasMenu) menu = true }),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant),
        ) {
            TileContent(e, thumb, iconSize = if (e.isDir) 56 else 40, badge = 30)
            if (hasMenu) EntryMenu(menu, { menu = false }, onOpenWith, onShare)
        }
        Text(
            text = e.name,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onBackground,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 6.dp),
        )
        val sub = if (e.isPart) stringResource(R.string.berkas_part_tag) else subtitleOf(e)
        if (sub.isNotEmpty()) {
            Text(
                text = sub,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
        }
    }
}

/** Satu baris daftar: kotak 56 dp + nama + ukuran dan tanggal + menu titik tiga. */
@Composable
private fun ListRow(tree: Uri, e: Entry, onClick: () -> Unit, onOpenWith: () -> Unit, onShare: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    val thumb = rememberThumb(tree, e)
    Row(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(56.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant),
        ) {
            TileContent(e, thumb, iconSize = if (e.isDir) 36 else 30, badge = 22)
        }
        Column(modifier = Modifier.weight(1f).padding(horizontal = 12.dp, vertical = 6.dp)) {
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
            if (parts.isNotEmpty()) {
                Text(
                    text = parts.joinToString(" \u00B7 "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (!e.isDir && !e.isPart) {
            Box {
                IconButton(onClick = { menu = true }) {
                    Icon(
                        painterResource(R.drawable.ic_more_vert),
                        stringResource(R.string.berkas_more),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                EntryMenu(menu, { menu = false }, onOpenWith, onShare)
            }
        }
    }
}

/** Satu baris aksi di lembar bawah. */
@Composable
private fun SheetRow(@StringRes label: Int, onClick: () -> Unit) {
    Text(
        text = stringResource(label),
        style = MaterialTheme.typography.bodyLarge,
        color = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 24.dp, vertical = 16.dp),
    )
}

/** Lembar aksi untuk video/audio: judul = nama file; Buka (app bawaan), Buka dengan (pilih app), Bagikan. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MediaSheet(e: Entry, onDismiss: () -> Unit, onOpen: () -> Unit, onOpenWith: () -> Unit, onShare: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = MaterialTheme.colorScheme.surface) {
        Column(modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(bottom = 16.dp)) {
            Text(
                text = e.name,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
            )
            SheetRow(R.string.berkas_sheet_open) {
                onDismiss()
                onOpen()
            }
            SheetRow(R.string.berkas_menu_open) {
                onDismiss()
                onOpenWith()
            }
            SheetRow(R.string.berkas_menu_share) {
                onDismiss()
                onShare()
            }
        }
    }
}

/** Tombol bulat panjang (gaya chip) untuk baris aksi di atas daftar. */
@Composable
private fun Pill(onClick: () -> Unit, content: @Composable RowScope.() -> Unit) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(20.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        content = content,
    )
}

@Composable
internal fun BerkasScreen(modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val stack = BerkasNav.stack
    var tree by remember { mutableStateOf(BerkasStore.load(ctx)) }
    var rev by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(false) }
    var entries by remember { mutableStateOf<List<Entry>?>(emptyList()) } // null = folder gagal dibaca
    var sort by remember { mutableStateOf(BerkasStore.sort(ctx)) }
    var desc by remember { mutableStateOf(BerkasStore.desc(ctx)) }
    var grid by remember { mutableStateOf(BerkasStore.grid(ctx)) }
    var sortMenu by remember { mutableStateOf(false) }
    var sheet by remember { mutableStateOf<Entry?>(null) } // video/audio yang lembar aksinya sedang terbuka
    // pencarian ke subfolder: aktif kalau kata cari minimal MIN_SEARCH huruf; hasilnya menggantikan isi folder
    var hits by remember { mutableStateOf<List<Entry>>(emptyList()) }
    var searching by remember { mutableStateOf(false) }
    var hitsCapped by remember { mutableStateOf(false) }
    val q = BerkasNav.query.trim()
    val deep = q.length >= MIN_SEARCH

    val t = tree
    val rootId = t?.let { DocumentsContract.getTreeDocumentId(it) }
    val curId = if (t == null || rootId == null) null else (stack.lastOrNull()?.first ?: rootId)

    LaunchedEffect(t, curId, rev) {
        if (t == null || curId == null) return@LaunchedEffect
        loading = true
        entries = withContext(Dispatchers.IO) { listDir(ctx, t, curId) }
        loading = false
    }
    LaunchedEffect(t, curId, q) {
        hits = emptyList()
        hitsCapped = false
        if (t == null || curId == null || q.length < MIN_SEARCH) {
            searching = false
            return@LaunchedEffect
        }
        delay(350L) // tunggu jeda ketik; kata cari berubah = pencarian lama dibatalkan
        searching = true
        // kalau dibatalkan, baris di bawah tidak jalan; pencarian berikutnya yang mengatur `searching`
        hitsCapped = withContext(Dispatchers.IO) { searchTree(ctx, t, curId, q) { hits = it } }
        searching = false
    }
    // daftar dibaca ulang tiap layar kembali terlihat (mis. setelah Buka dengan, atau unduhan menambah file)
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { rev++ }
    BackHandler(enabled = stack.isNotEmpty()) { stack.removeAt(stack.lastIndex) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            try {
                ctx.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            } catch (_: Exception) {
            }
            BerkasStore.save(ctx, uri)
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
            val shown = remember(raw, BerkasNav.cat, sort, desc, BerkasNav.query) {
                // mode cari ke subfolder: nama sudah disaring oleh searchTree
                raw?.let { arrange(it, BerkasNav.cat, sort, desc, if (deep) "" else BerkasNav.query) }
            }
            val counts = remember(raw) {
                Cat.values().map { c -> raw?.count { !it.isDir && (c == Cat.Semua || it.cat == c) } ?: 0 }
            }
            val current = SORT_OPTS.firstOrNull { it.sort == sort && it.desc == desc } ?: SORT_OPTS[0]
            val onEnter: (Entry) -> Unit = { d ->
                stack.add(d.docId to d.name)
                BerkasNav.query = ""
            }
            val onMedia: (Entry) -> Unit = { m -> sheet = m }

            Column(modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
                // nama folder hanya tampil di dalam subfolder (di folder utama sudah jelas); ketuk = naik satu tingkat
                if (stack.isNotEmpty()) {
                    Text(
                        text = "\u2039 " + stack.last().second,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { stack.removeAt(stack.lastIndex) }
                            .padding(vertical = 8.dp),
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = if (stack.isEmpty()) 8.dp else 0.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CompactField(
                        value = BerkasNav.query,
                        onValueChange = { BerkasNav.query = it },
                        placeholder = stringResource(R.string.berkas_search),
                        modifier = Modifier.weight(1f),
                        trailingIcon = {
                            if (BerkasNav.query.isNotEmpty()) {
                                IconButton(onClick = { BerkasNav.query = "" }, modifier = Modifier.size(36.dp)) {
                                    Icon(
                                        painter = painterResource(R.drawable.ic_close),
                                        contentDescription = stringResource(R.string.berkas_search_clear),
                                        modifier = Modifier.size(20.dp),
                                    )
                                }
                            }
                        },
                    )
                    IconButton(onClick = { picker.launch(null) }) {
                        Icon(painterResource(R.drawable.ic_folder_open), stringResource(R.string.berkas_change))
                    }
                }
                ScrollableTabRow(
                    selectedTabIndex = BerkasNav.cat.ordinal,
                    containerColor = Color.Transparent,
                    edgePadding = 0.dp,
                ) {
                    Cat.values().forEachIndexed { i, c ->
                        Tab(
                            selected = BerkasNav.cat == c,
                            onClick = { BerkasNav.cat = c },
                            text = {
                                Row {
                                    Text(stringResource(c.label))
                                    Spacer(Modifier.width(4.dp))
                                    Text(counts[i].toString(), color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            },
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = stringResource(R.string.berkas_count, shown?.size ?: 0) + when {
                            deep && searching -> " …"
                            deep && hitsCapped -> " " + stringResource(R.string.berkas_search_capped)
                            else -> ""
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    Box {
                        Pill(onClick = { sortMenu = true }) {
                            Icon(painterResource(R.drawable.ic_sort), null, Modifier.size(20.dp))
                            Text(stringResource(current.label), style = MaterialTheme.typography.labelLarge)
                        }
                        DropdownMenu(expanded = sortMenu, onDismissRequest = { sortMenu = false }) {
                            SORT_OPTS.forEach { o ->
                                DropdownMenuItem(
                                    text = { Text(stringResource(o.label)) },
                                    onClick = {
                                        sort = o.sort
                                        desc = o.desc
                                        BerkasStore.saveSort(ctx, sort, desc)
                                        sortMenu = false
                                    },
                                )
                            }
                        }
                    }
                    Pill(onClick = {
                        grid = !grid
                        BerkasStore.saveGrid(ctx, grid)
                    }) {
                        Icon(
                            painterResource(if (grid) R.drawable.ic_view_list else R.drawable.ic_grid_view),
                            stringResource(if (grid) R.string.berkas_view_list else R.string.berkas_view_grid),
                            Modifier.size(20.dp),
                        )
                    }
                }
                when {
                    shown == null -> Text(
                        text = stringResource(R.string.berkas_fail),
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(top = 12.dp),
                    )
                    shown.isEmpty() -> Text(
                        text = stringResource(
                            when {
                                deep && searching -> R.string.berkas_searching
                                deep && raw.isNullOrEmpty() -> R.string.berkas_search_none
                                loading -> R.string.berkas_loading
                                !raw.isNullOrEmpty() -> R.string.berkas_cat_empty
                                else -> R.string.berkas_empty
                            },
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(top = 12.dp),
                    )
                    grid -> LazyVerticalGrid(
                        columns = GridCells.Fixed(3),
                        modifier = Modifier.fillMaxWidth().weight(1f),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                        contentPadding = PaddingValues(bottom = 16.dp),
                    ) {
                        items(shown, key = { it.docId }) { e ->
                            GridCell(
                                tree = t,
                                e = e,
                                onClick = { tap(ctx, t, e, onEnter, onMedia) },
                                onOpenWith = { openWith(ctx, t, e) },
                                onShare = { share(ctx, t, e) },
                            )
                        }
                    }
                    else -> LazyColumn(modifier = Modifier.fillMaxWidth().weight(1f)) {
                        items(shown, key = { it.docId }) { e ->
                            ListRow(
                                tree = t,
                                e = e,
                                onClick = { tap(ctx, t, e, onEnter, onMedia) },
                                onOpenWith = { openWith(ctx, t, e) },
                                onShare = { share(ctx, t, e) },
                            )
                        }
                    }
                }
            }
            sheet?.let { m ->
                MediaSheet(
                    e = m,
                    onDismiss = { sheet = null },
                    onOpen = { openDefault(ctx, t, m) },
                    onOpenWith = { openWith(ctx, t, m) },
                    onShare = { share(ctx, t, m) },
                )
            }
        }
    }
}
