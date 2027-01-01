package app.dumulbungkus.ui

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import app.dumulbungkus.R
import app.dumulbungkus.download.PartNames
import app.dumulbungkus.media.AudioExtract

/*
 * v0.36.321 (bedah BerkasScreen batch 1): model dan state tab Berkas dipindah verbatim dari BerkasScreen.kt, satu-satunya
 * ubahan `private` jadi `internal` (prasyarat batch berikutnya). Urutan [Sort] jangan diubah: disimpan sebagai ordinal.
 */

/** Posisi penelusuran dan saringan bertahan selama proses hidup: halaman tab dibuang dari komposisi saat digeser. */
internal object BerkasNav {
    val stack = mutableStateListOf<Pair<String, String>>() // (docId, nama) subfolder yang dibuka
    var stackTree: String? = null // tree pemilik stack; beda tree = stack lama tidak berlaku
    var cat by mutableStateOf(Cat.Semua)
    var query by mutableStateOf("")
    var searchOn by mutableStateOf(false)

    /** v0.36.795: permintaan lompat ke file tujuan dari kartu Antrean/Riwayat. */
    // v0.36.801 (M10): [lane] null = berkas zip (jalurnya pasti); [sorotLain] nama cadangan (zip sesudah ganti nama)
    class Tujuan(val tree: Uri, val segmen: List<String>, val sorot: String, val lane: String? = null, val sorotLain: String = "")
    var tujuan by mutableStateOf<Tujuan?>(null)
    var tujuanRev by mutableIntStateOf(0)
    var tujuanSelesaiRev = 0

    fun bukaTujuan(t: Tujuan) {
        tujuan = t
        tujuanRev++
    }

    fun closeSearch() {
        searchOn = false
        cat = Cat.Semua
        query = ""
    }

    fun reset() {
        stack.clear()
        stackTree = null
        closeSearch()
    }
}

/** v0.36.801 (M10): folder yang dicoba berurutan: tujuan asli, tanpa lane (file lama di root), lane datar, lalu root. */
internal fun jalurTujuan(lane: String?, segmen: List<String>): List<List<String>> {
    if (lane == null) return listOf(segmen)
    val induk = if (lane.isNotEmpty() && segmen.firstOrNull() == lane) segmen.drop(1) else segmen
    return listOf(segmen, induk, listOfNotNull(lane.ifEmpty { null }), emptyList()).distinct()
}

/** Folder yang dibuka ([jejak], isinya [isi]) dan docId yang disorot; [sorot] null = filenya tidak ketemu. */
internal class Lompatan(val jejak: List<Pair<String, String>>, val isi: List<Entry>, val sorot: String?)

/**
 * v0.36.801 (M10): cari [nama] (atau sisa unduhannya) di tiap [jalur] yang foldernya ada. Tidak ketemu di mana pun =
 * berhenti di folder terdalam jalur pertama, tanpa sorot. null = folder akar pun tidak terbaca.
 */
internal fun cariTujuan(akar: String, jalur: List<List<String>>, nama: List<String>, daftar: (String) -> List<Entry>?): Lompatan? {
    val cache = HashMap<String, List<Entry>?>()
    fun baca(id: String) = cache.getOrPut(id) { daftar(id) }
    val kandidat = nama.filter { it.isNotEmpty() }.flatMap { listOf(it, "$it.part", "$it.ppart") }
    var cadangan: Lompatan? = null
    for (segmen in jalur) {
        var isi = baca(akar) ?: return null
        val jejak = ArrayList<Pair<String, String>>()
        for (seg in segmen) {
            val dir = isi.firstOrNull { it.isDir && it.name == seg }
                ?: isi.firstOrNull { it.isDir && it.name.equals(seg, ignoreCase = true) }
                ?: break
            isi = baca(dir.docId) ?: break
            jejak.add(dir.docId to dir.name)
        }
        if (cadangan == null) cadangan = Lompatan(jejak, isi, null)
        if (jejak.size < segmen.size) continue
        val kena = kandidat.firstNotNullOfOrNull { n -> isi.firstOrNull { it.name == n } }
            ?: kandidat.firstNotNullOfOrNull { n -> isi.firstOrNull { it.name.equals(n, ignoreCase = true) } }
        if (kena != null) return Lompatan(jejak, isi, kena.docId)
    }
    return cadangan
}

/** Path [docId] relatif terhadap [rootId]; null = di luar. [longgar] = beda huruf dianggap sama (penyimpanan bersama). */
internal fun relDiDalam(docId: String, rootId: String, longgar: Boolean): String? {
    if (docId.equals(rootId, ignoreCase = longgar)) return null
    val awal = if (rootId.endsWith(":")) rootId else "$rootId/"
    return if (docId.startsWith(awal, ignoreCase = longgar)) docId.substring(awal.length) else null
}

internal enum class Cat(@StringRes val label: Int, val color: Color) {
    Semua(R.string.berkas_cat_all, Cyber.Green),
    Video(R.string.berkas_cat_video, Color(0xFFB388FF)),
    Audio(R.string.berkas_cat_audio, Color(0xFFFF8A65)),
    Foto(R.string.berkas_cat_photo, Color(0xFF4DB6AC)),
    Dokumen(R.string.berkas_cat_doc, Color(0xFFFFD54F)),
}

internal enum class Sort(@StringRes val label: Int) {
    Nama(R.string.berkas_sort_name),
    Ukuran(R.string.berkas_sort_size),
    Tanggal(R.string.berkas_sort_date),
}

/** Folder dan urutan yang dipilih untuk penjelajah ini (terpisah dari pengaturan unduhan di `Prefs`). */
internal object BerkasStore {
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

internal class Entry(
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
    val isPart: Boolean get() = !isDir && PartNames.isPart(name)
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
