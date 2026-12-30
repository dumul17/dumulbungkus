package app.dumulbungkus.core

import java.net.URLDecoder
import java.net.URLEncoder

/**
 * Penanda "ini playlist HLS" pada alamat file: fragment `#hls` (tidak pernah sampai ke server, dibuang `HlsLoader.load` dan
 * `SniffHeaders.keyOf`, jadi kunci link dan header titipan tidak berubah). Dipasang `DirectExtractor` di [RemoteFile.dlink], dibaca
 * `DirectExtractor.resolveDownload` untuk memilih [DownloadSource.hls]. Link yang disimpan di riwayat boleh memuatnya.
 */
object HlsMark {
    private const val TAG = "hls"

    /** v0.36.765: [name] (nama file tanpa ekstensi) ikut di penanda, jadi Lanjutkan/Coba ulang memberi nama yang sama. */
    fun mark(url: String, name: String = ""): String =
        url.substringBefore('#') + "#" + TAG + (if (name.isEmpty()) "" else "=" + URLEncoder.encode(name, "UTF-8"))

    fun isMarked(url: String): Boolean = url.substringAfter('#', "").let { it == TAG || it.startsWith("$TAG=") }

    fun plain(url: String): String = url.substringBefore('#')

    /**
     * Pilihan awal di Beranda kalau hasil Cek berupa beberapa kualitas dari satu video (semua berpenanda): hanya yang pertama
     * (terbaik, daftarnya terurut dari yang terbaik). Null = bukan kasus itu, pakai aturan biasa (semua tercentang).
     */
    fun preselect(files: List<RemoteFile>): Set<String>? =
        if (files.size > 1 && files.all { it.kind == MediaKind.HLS }) setOf(files.first().path) else null
}

/**
 * v0.36.765: nama file unduhan dari Temuan: judul halaman + resolusi. File biasa (bukan HLS) membawanya di fragment
 * `#nama=`, yang tidak pernah sampai ke server.
 */
object MediaName {
    private const val TAG = "nama="
    private const val MAX_TITLE = 110
    private val GENERIC = setOf("index", "playlist", "master", "main", "manifest", "chunklist", "media", "stream", "hls", "video", "audio", "prog_index", "videoplayback", "file", "download")
    private val CODE = Regex("[0-9a-fA-F_-]{12,}|\\d+p?")

    /** Judul halaman yang layak jadi nama; "" kalau kosong atau cuma alamat. */
    fun title(raw: String): String {
        val t = raw.trim()
        if (t.isEmpty() || t.startsWith("http://") || t.startsWith("https://") || t == "about:blank") return ""
        var cut = t.take(MAX_TITLE)
        if (cut.isNotEmpty() && Character.isHighSurrogate(cut.last())) cut = cut.dropLast(1)
        return DirectLinks.cleanName(cut)
    }

    fun stem(title: String, quality: String): String = if (quality.isEmpty()) title else "$title ($quality)"

    /** Nama dari alamat yang tidak bercerita apa-apa (index, video, deretan angka/hex). */
    fun generic(fileName: String): Boolean {
        val s = fileName.substringBeforeLast('.').lowercase()
        return s in GENERIC || CODE.matches(s)
    }

    fun mark(url: String, stem: String): String = url.substringBefore('#') + "#" + TAG + URLEncoder.encode(stem, "UTF-8")

    /** Nama file [picked] diganti nama titipan di [url] (ekstensi [picked] dipertahankan). */
    fun apply(url: String, picked: String): String {
        val frag = url.substringAfter('#', "")
        if (!frag.startsWith(TAG)) return picked
        val stem = decode(frag.substring(TAG.length))
        if (stem.isEmpty()) return picked
        val ext = picked.substringAfterLast('.', "")
        return DirectLinks.cleanName(if (ext.isEmpty()) stem else "$stem.$ext")
    }

    /** Nama di penanda HLS, "" kalau tidak ada. */
    fun ofHls(url: String): String {
        val frag = url.substringAfter('#', "")
        return if (frag.startsWith("hls=")) DirectLinks.cleanName(decode(frag.substring(4))) else ""
    }

    private fun decode(s: String): String = try {
        URLDecoder.decode(s, "UTF-8")
    } catch (_: Exception) {
        ""
    }
}
