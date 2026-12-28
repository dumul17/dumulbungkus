package app.dumulbungkus.core

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.util.Locale

/**
 * v0.35.110: membaca link langsung ke SATU file (alamat http/https biasa, mis. https://situs.com/berkas.zip). Murni, tanpa jaringan.
 *
 * Beda dengan TeraBox dan Drive, link ini tidak punya ciri alamat khusus, jadi [DirectSource] menerima alamat http(s) apa saja
 * dan didaftarkan PALING AKHIR di [Sources]. Untuk deteksi otomatis (clipboard, Bagikan) dipakai [looksLikeFile]: hanya alamat
 * yang ujungnya berekstensi file yang dikenal, supaya link halaman web biasa tidak ditawarkan terus.
 */
object DirectLinks {
    /** Ekstensi file yang dianggap "jelas file" untuk deteksi otomatis. Tanpa html: itu halaman, bukan file. m3u8 (HLS) ikut sejak v0.36.7. */
    private val FILE_EXT = setOf(
        "zip", "rar", "7z", "tar", "gz", "tgz", "bz2", "xz", "iso", "img",
        "apk", "apks", "xapk", "aab", "exe", "msi", "dmg", "deb", "rpm", "jar",
        "pdf", "epub", "mobi", "doc", "docx", "xls", "xlsx", "ppt", "pptx",
        "mp4", "mkv", "webm", "avi", "mov", "flv", "wmv", "m4v", "3gp",
        "mp3", "m4a", "flac", "wav", "ogg", "opus", "aac",
        "jpg", "jpeg", "png", "gif", "webp", "bmp", "heic",
        "torrent",
        "m3u8", // v0.36.7: playlist HLS, diunduh dan disambung jadi satu file
    )

    /** Content-Type yang umum -> ekstensi, dipakai kalau nama file dari server tidak punya ekstensi. */
    private val TYPE_EXT = mapOf(
        "application/zip" to "zip",
        "application/x-zip-compressed" to "zip",
        "application/vnd.rar" to "rar",
        "application/x-rar-compressed" to "rar",
        "application/x-7z-compressed" to "7z",
        "application/gzip" to "gz",
        "application/x-tar" to "tar",
        "application/x-iso9660-image" to "iso",
        "application/vnd.android.package-archive" to "apk",
        "application/pdf" to "pdf",
        "video/mp4" to "mp4",
        "video/x-matroska" to "mkv",
        "video/webm" to "webm",
        "audio/mpeg" to "mp3",
        "audio/mp4" to "m4a",
        "image/jpeg" to "jpg",
        "image/png" to "png",
        "image/webp" to "webp",
        "image/gif" to "gif",
        // v0.36.131: berkas teks tanpa ekstensi di alamatnya (mis. /export?format=csv) tetap dapat ekstensi yang benar
        "text/csv" to "csv",
        "text/tab-separated-values" to "tsv",
        "text/markdown" to "md",
        "application/json" to "json",
        "application/xml" to "xml",
        "text/xml" to "xml",
        "text/plain" to "txt",
    )

    /** Alamat http/https yang valid (ada host), atau null. */
    fun parse(url: String): HttpUrl? = url.trim().toHttpUrlOrNull()

    /** Ujung alamatnya berekstensi file yang dikenal (https://x/y/berkas.zip?token=1 -> ya). */
    fun looksLikeFile(url: String): Boolean {
        val u = parse(url) ?: return false
        val last = u.pathSegments.lastOrNull().orEmpty()
        return last.substringAfterLast('.', "").lowercase(Locale.ROOT) in FILE_EXT
    }

    /** Ekstensi (tanpa titik) untuk [contentType] ("video/mp4; charset=..." boleh), atau kosong kalau tidak dikenal. */
    fun extFor(contentType: String): String =
        TYPE_EXT[contentType.substringBefore(';').trim().lowercase(Locale.ROOT)].orEmpty()

    /** Nama file dari header Content-Disposition (filename* lebih diutamakan), atau null. Satu parser di [ProbeReading]. */
    fun filenameFrom(cd: String?): String? = ProbeReading.dispositionName(cd)

    /**
     * v0.36.680: hasil Cek dari info DownloadListener WebView saja, tanpa probe ulang. WebView sudah menerima
     * balasan aslinya dan membuktikan ini attachment; probe `Range: bytes=0-0` sesudahnya bisa ditolak
     * dan dulu membunuh unduhan yang sebenarnya sah (ekspor Meta `file.php:`). Null = bukan attachment
     * terbukti, pemanggil wajib Cek seperti biasa: jenis disposition bukan persis attachment, alamat
     * bukan https (aturan link langsung tetap sama), playlist HLS, atau alamat berpenanda HLS/DASH
     * (kualitas dan segmennya tetap harus dibaca lewat Cek). Nama dihitung dengan aturan yang sama
     * seperti probe (`pickName` DirectExtractor): nama disposition, ujung alamat, host, ekstensi dari
     * MIME bila belum ada. [length] dari listener sengaja tidak dipercaya sebagai ukuran rencana: itu
     * ukuran yang dilaporkan server untuk balasan WebView (bisa terkompres gzip), sedangkan mesin
     * mengunduh identity dan menolak FATAL balasan yang lebih besar dari rencana. Ukuran selalu belum
     * diketahui di sini dan diukur dari balasan unduhan asli; harganya unduhan ini tidak paralel.
     */
    fun attachmentInfo(url: String, disposition: String?, mime: String?, length: Long): ShareInfo? {
        val jenis = disposition?.substringBefore(';')?.trim()
        if (!jenis.equals("attachment", ignoreCase = true)) return null
        val u = parse(url) ?: return null
        if (u.scheme != "https") return null
        val type = mime.orEmpty().substringBefore(';').trim().lowercase(Locale.ROOT)
        val seg = u.pathSegments.lastOrNull { it.isNotEmpty() }.orEmpty()
        val fromDisposition = filenameFrom(disposition).orEmpty()
        fun extOf(s: String) = s.substringAfterLast('.', "").lowercase(Locale.ROOT)
        if (type.contains("mpegurl") || extOf(seg) in setOf("m3u8", "m3u") || extOf(fromDisposition) in setOf("m3u8", "m3u")) return null
        fun hasExt(s: String) = s.substringAfterLast('.', "").let { it.isNotEmpty() && it.length <= 8 }
        val candidates = listOf(fromDisposition, seg.takeIf(::hasExt).orEmpty(), seg)
        var name = candidates.map { cleanName(it) }.firstOrNull { it.isNotEmpty() }.orEmpty()
        if (name.isEmpty()) name = cleanName(u.host)
        if (!hasExt(name)) {
            val ext = extFor(type)
            if (ext.isNotEmpty()) name += ".$ext"
        }
        val file = RemoteFile(
            path = "/$name",
            name = name,
            size = 0L,
            dlink = u.toString(),
            source = DirectSource.id,
            sizeUnknown = true,
        )
        if (file.kind != MediaKind.PLAIN) return null
        return ShareInfo(
            title = "/$name",
            files = listOf(file),
            debug = "[attachment: ukuran=?, dilaporkanListener=$length, tipe=$type, host=${u.host}]",
        )
    }

    /** Nama aman untuk file di zip atau folder: tanpa pemisah path dan karakter yang ditolak penyimpanan, panjangnya dibatasi. */
    fun cleanName(raw: String): String {
        var s = raw.replace(Regex("[/\\\\:*?\"<>|\\u0000-\\u001f]"), "_").trim().trimStart('.').trim()
        if (s.length > MAX_NAME) {
            val dot = s.lastIndexOf('.')
            val ext = if (dot > 0 && s.length - dot <= 10) s.substring(dot) else ""
            s = s.substring(0, MAX_NAME - ext.length).trimEnd() + ext
        }
        return s
    }

    /**
     * v0.36.135: nama unik di [used] (dicatat di sana). Nomor " (n)" ditempel SEBELUM dipotong ke [MAX_NAME] dan yang dipotong
     * adalah [stem]-nya, jadi nomor tidak pernah ikut terpotong. Dulu nama penuh dipotong sesudah nomor ditempel: dua nama
     * panjang yang sama di 150 karakter pertama menghasilkan kandidat yang itu-itu juga, dan loop tidak pernah berhenti.
     * Tiap [n] menghasilkan nama berbeda, jadi loop pasti berhenti.
     */
    fun uniqueName(used: MutableSet<String>, stem: String, ext: String): String {
        val dotExt = if (ext.isEmpty()) "" else ".$ext"
        var name = cleanName(stem + dotExt)
        if (used.add(name)) return name
        var n = 2
        while (true) {
            val suffix = " ($n)"
            val room = (MAX_NAME - suffix.length - dotExt.length).coerceAtLeast(1)
            var cut = stem.take(room)
            if (cut.isNotEmpty() && Character.isHighSurrogate(cut.last())) cut = cut.dropLast(1) // jangan belah pasangan surrogate
            name = cleanName(cut.trimEnd() + suffix + dotExt)
            if (used.add(name)) return name
            n++
        }
    }

    private const val MAX_NAME = 150
}

object DirectSource : LinkSource {
    override val id: String = "direct"
    override val label: String = "Link langsung"
    override val needsLogin: Boolean = false

    // menerima alamat http(s) apa saja; aman karena didaftarkan paling akhir di Sources dan Extractors
    override fun canHandle(url: String): Boolean = DirectLinks.parse(url) != null

    // kuncinya seluruh alamat tanpa #fragment (bagian setelah # tidak sampai ke server)
    override fun keyOf(url: String): String {
        val u = DirectLinks.parse(url) ?: return "direct:" + url.trim().lowercase(Locale.ROOT)
        return "direct:" + u.newBuilder().fragment(null).build().toString()
    }

    /** Alasan yang bisa dibaca user kalau alamat unduh membalas halaman web (bukan file). */
    fun explainHtml(@Suppress("UNUSED_PARAMETER") page: String): String =
        "server membalas halaman web, bukan file (link kedaluwarsa, butuh login, atau bukan link unduhan langsung)"
}

/**
 * v0.36.5: jalur unduhan tambahan untuk link langsung. Satu jalur = satu unduhan aktif ([DownloadHub] membatasi satu item aktif
 * per sumber), jadi beberapa file dari browser mini baru jalan bersamaan kalau tiap file mendapat "sumber" sendiri. Jalur
 * tambahan tidak menerima link apa pun ([canHandle] selalu false); mereka hanya dipakai lewat [RemoteFile.source].
 * [DirectSource] tetap jalur utama (Beranda, Bagikan, Lanjutkan).
 */
class DirectLaneSource(override val id: String, override val label: String) : LinkSource {
    override val needsLogin: Boolean = false
    override fun canHandle(url: String): Boolean = false
    override fun keyOf(url: String): String = DirectSource.keyOf(url)
}

/** Jalur link langsung yang terdaftar (murni; bagian yang butuh Context dan antrean ada di `DirectLanes`, `extract/`). */
object DirectLaneSet {
    /** Jumlah jalur yang didaftarkan (batas atas pilihan user), termasuk jalur utama. */
    const val MAX = 6

    /** Jalur tambahan (tanpa yang utama). Semua didaftarkan; yang dipakai browser hanya sebanyak [DirectLanes.chosen]. */
    val extra: List<DirectLaneSource> = (2..MAX).map { DirectLaneSource("direct$it", "Link langsung $it") }

    /** Semua id jalur, yang utama dulu. */
    val ids: List<String> = listOf(DirectSource.id) + extra.map { it.id }
}
