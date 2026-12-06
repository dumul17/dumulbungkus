package app.dumulbungkus.ui

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Point
import android.net.Uri
import android.os.Bundle
import android.provider.DocumentsContract
import android.util.LruCache
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import app.dumulbungkus.PlayerActivity
import app.dumulbungkus.R
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Penjelajah berkas kecil (Fase 6, versi pertama): pilih satu folder (misalnya folder unduhan mode folder), telusuri
 * subfolder, urutkan (nama, ukuran, tanggal), saring per kategori (video, audio, foto, dokumen). Ketuk video atau
 * audio untuk memutarnya di app (file media lain yang tampil di folder itu ikut jadi daftar putar, mengikuti urutan
 * dan saringan yang aktif, dan subtitle pasangan di folder yang sama ikut terpasang); file lain dibuka lewat dialog
 * "Buka dengan". Menu titik tiga: Buka dengan dan Bagikan
 * untuk semua jenis file.
 *
 * Hanya melihat, memutar, dan membuka: tidak ada hapus atau ganti nama, supaya tidak mengganggu unduhan yang sedang
 * menulis `.part` di folder yang sama (kuncinya menunggu Fase 5). Berdiri sendiri: folder dan pengaturannya milik
 * layar ini (`BerkasStore`), tidak membaca `Prefs`, `FolderSink`, `DownloadHub`, atau catatan unduhan.
 */
class BerkasActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            DumulBungkusTheme {
                // tema ini hanya MaterialTheme (tanpa Surface), jadi warna teks bawaan hitam: bungkus dengan Surface
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background,
                    contentColor = MaterialTheme.colorScheme.onBackground,
                ) {
                    BerkasScreen(onClose = { finish() })
                }
            }
        }
    }

    companion object {
        fun open(ctx: Context) {
            ctx.startActivity(Intent(ctx, BerkasActivity::class.java))
        }
    }
}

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

/** Saring per kategori (folder selalu tampil supaya bisa masuk subfolder), lalu urutkan: folder dulu. */
private fun arrange(list: List<Entry>, cat: Cat, sort: Sort, desc: Boolean): List<Entry> {
    val shown = list.filter { it.isDir || cat == Cat.Semua || it.cat == cat }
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

/** Dialog "Buka dengan" selalu muncul, walau sudah ada app bawaan untuk jenis file ini. */
private fun openWith(ctx: Context, tree: Uri, e: Entry) {
    try {
        val uri = docUri(tree, e)
        val view = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, e.mime.ifEmpty { "*/*" })
            clipData = ClipData.newRawUri("", uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        ctx.startActivity(Intent.createChooser(view, null))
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

private val SUB_EXT = setOf("srt", "vtt", "ass", "ssa")

/**
 * Subtitle pasangan [media] di folder yang sama: nama sama, atau diawali nama video + titik (Film.id.srt).
 * Dicari di [all] (belum disaring kategori). Hasil "ext|uri", atau string kosong kalau tidak ada.
 */
private fun subFor(tree: Uri, media: Entry, all: List<Entry>): String {
    val base = media.name.substringBeforeLast('.')
    val found = all
        .filter { c ->
            !c.isDir && c.name.substringAfterLast('.', "").lowercase() in SUB_EXT &&
                c.name.substringBeforeLast('.').let { n -> n.equals(base, true) || n.startsWith("$base.", true) }
        }
        .minWithOrNull(
            compareBy<Entry>({ if (it.name.substringBeforeLast('.').equals(base, true)) 0 else 1 }, { it.name }),
        ) ?: return ""
    return found.name.substringAfterLast('.').lowercase() + "|" + docUri(tree, found)
}

/** Ketuk: folder dibuka, video/audio diputar di app (daftar putar = media yang tampil), sisanya lewat Buka dengan. */
private fun tap(ctx: Context, tree: Uri, e: Entry, shown: List<Entry>, all: List<Entry>, onEnter: (Entry) -> Unit) {
    when {
        e.isDir -> onEnter(e)
        e.isMedia -> {
            val media = shown.filter { it.isMedia }
            PlayerActivity.open(
                ctx,
                media.map { docUri(tree, it) },
                media.indexOf(e),
                media.map { subFor(tree, it, all) },
            )
        }
        e.isPart -> Toast.makeText(ctx, R.string.berkas_part, Toast.LENGTH_SHORT).show()
        else -> openWith(ctx, tree, e)
    }
}

/** Gambar mini dari penyedia dokumen (SAF), tanpa dependensi tambahan; cache memori kecil, gagal sekali tidak dicoba lagi. */
private object Thumbs {
    private val cache = object : LruCache<String, Bitmap>(16 * 1024) { // satuan KB
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount / 1024
    }
    private val failed = HashSet<String>()

    fun peek(key: String): Bitmap? = cache.get(key)

    fun load(ctx: Context, uri: Uri, key: String): Bitmap? {
        cache.get(key)?.let { return it }
        synchronized(failed) { if (key in failed) return null }
        val bmp = try {
            DocumentsContract.getDocumentThumbnail(ctx.contentResolver, uri, Point(256, 256), null)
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

/** Kotak 56 dp: gambar mini kalau ada, kalau tidak ikon jenis file (folder = cyan dan besar). */
@Composable
private fun Tile(e: Entry, thumb: ImageBitmap?) {
    Box(
        modifier = Modifier
            .size(56.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center,
    ) {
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
                modifier = Modifier.size(if (e.isDir) 36.dp else 30.dp),
            )
        }
    }
}

@Composable
private fun EntryRow(tree: Uri, e: Entry, onClick: () -> Unit, onOpenWith: () -> Unit, onShare: () -> Unit) {
    val ctx = LocalContext.current
    var menu by remember { mutableStateOf(false) }
    val key = docUri(tree, e).toString()
    val thumb by produceState<ImageBitmap?>(Thumbs.peek(key)?.asImageBitmap(), key) {
        if (value == null && e.canThumb) {
            value = withContext(Dispatchers.IO) { Thumbs.load(ctx, docUri(tree, e), key)?.asImageBitmap() }
        }
    }
    Row(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Tile(e, thumb)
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
            if (parts.isNotEmpty()) {
                Text(
                    text = parts.joinToString(" \u00B7 "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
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
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.berkas_menu_open)) },
                        onClick = {
                            menu = false
                            onOpenWith()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.berkas_menu_share)) },
                        onClick = {
                            menu = false
                            onShare()
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun BerkasScreen(onClose: () -> Unit) {
    val ctx = LocalContext.current
    var tree by remember { mutableStateOf(BerkasStore.load(ctx)) }
    val stack = remember { mutableStateListOf<Pair<String, String>>() } // (docId, nama) subfolder yang dibuka
    var rev by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(false) }
    var entries by remember { mutableStateOf<List<Entry>?>(emptyList()) } // null = folder gagal dibaca
    var cat by remember { mutableStateOf(Cat.Semua) }
    var sort by remember { mutableStateOf(BerkasStore.sort(ctx)) }
    var desc by remember { mutableStateOf(BerkasStore.desc(ctx)) }
    var sortMenu by remember { mutableStateOf(false) }

    val t = tree
    val rootId = t?.let { DocumentsContract.getTreeDocumentId(it) }
    val curId = if (t == null || rootId == null) null else (stack.lastOrNull()?.first ?: rootId)

    LaunchedEffect(t, curId, rev) {
        if (t == null || curId == null) return@LaunchedEffect
        loading = true
        entries = withContext(Dispatchers.IO) { listDir(ctx, t, curId) }
        loading = false
    }
    // daftar dibaca ulang tiap layar kembali terlihat (mis. setelah memutar, atau unduhan menambah file)
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { rev++ }
    BackHandler(enabled = stack.isNotEmpty()) { stack.removeAt(stack.lastIndex) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            try {
                ctx.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            } catch (_: Exception) {
            }
            BerkasStore.save(ctx, uri)
            stack.clear()
            tree = uri
        }
    }

    Column(modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = stringResource(R.string.berkas_title),
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = { picker.launch(null) }) {
                Text(stringResource(if (t == null) R.string.berkas_pick else R.string.berkas_change))
            }
            TextButton(onClick = onClose) { Text(stringResource(R.string.berkas_close)) }
        }
        if (t == null || rootId == null) {
            Text(text = stringResource(R.string.berkas_desc), style = MaterialTheme.typography.bodyMedium)
        } else {
            val rootName = rootId.substringAfterLast('/').substringAfterLast(':').ifEmpty { "/" }
            Text(
                text = (listOf(rootName) + stack.map { it.second }).joinToString(" / "),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Cat.values().forEach { c ->
                    FilterChip(
                        selected = cat == c,
                        onClick = { cat = c },
                        label = { Text(stringResource(c.label)) },
                    )
                }
            }
            Box {
                TextButton(onClick = { sortMenu = true }) {
                    Text(
                        stringResource(
                            R.string.berkas_sort_label,
                            stringResource(sort.label),
                            if (desc) "\u25BC" else "\u25B2",
                        ),
                    )
                }
                DropdownMenu(expanded = sortMenu, onDismissRequest = { sortMenu = false }) {
                    Sort.values().forEach { s ->
                        DropdownMenuItem(
                            text = { Text(stringResource(s.label)) },
                            onClick = {
                                sort = s
                                BerkasStore.saveSort(ctx, sort, desc)
                                sortMenu = false
                            },
                        )
                    }
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.berkas_sort_reverse)) },
                        onClick = {
                            desc = !desc
                            BerkasStore.saveSort(ctx, sort, desc)
                            sortMenu = false
                        },
                    )
                }
            }
            val raw = entries
            val shown = remember(raw, cat, sort, desc) { raw?.let { arrange(it, cat, sort, desc) } }
            when {
                shown == null -> Text(
                    text = stringResource(R.string.berkas_fail),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(top = 12.dp),
                )
                shown.isEmpty() -> Text(
                    text = stringResource(
                        when {
                            loading -> R.string.berkas_loading
                            cat != Cat.Semua && !raw.isNullOrEmpty() -> R.string.berkas_cat_empty
                            else -> R.string.berkas_empty
                        },
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(top = 12.dp),
                )
                else -> LazyColumn(modifier = Modifier.fillMaxWidth()) {
                    items(shown, key = { it.docId }) { e ->
                        EntryRow(
                            tree = t,
                            e = e,
                            onClick = { tap(ctx, t, e, shown, raw ?: shown) { d -> stack.add(d.docId to d.name) } },
                            onOpenWith = { openWith(ctx, t, e) },
                            onShare = { share(ctx, t, e) },
                        )
                    }
                }
            }
        }
    }
}
