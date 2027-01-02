package app.dumulbungkus.extract

import app.dumulbungkus.R

import app.dumulbungkus.core.DriveConfirm
import app.dumulbungkus.core.HttpClients
import app.dumulbungkus.core.BodyVerdict
import app.dumulbungkus.core.FailureKind
import app.dumulbungkus.core.FreeName
import app.dumulbungkus.core.DownloadSource
import app.dumulbungkus.core.RemoteFile
import app.dumulbungkus.core.ShareInfo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean
import app.dumulbungkus.core.BODY_PARSE_MAX
import app.dumulbungkus.core.textCapped
import app.dumulbungkus.core.DriveRef
import app.dumulbungkus.core.DriveLinks
import app.dumulbungkus.core.DriveSource
import app.dumulbungkus.core.ExtractScope
import app.dumulbungkus.core.HeadProbe
import app.dumulbungkus.core.ProbeReading

/** Galat yang pesannya sudah ramah dan boleh ditampilkan apa adanya (tanpa diterjemahkan [ErrorMessages]). */
class FriendlyException(message: String) : IOException(message) {
    var resId: Int = 0
        private set
    var args: Array<out Any> = emptyArray()
        private set
    constructor(resId: Int, vararg args: Any) : this("") {
        this.resId = resId
        this.args = args
    }
}

/** Satu baris di folder Drive. */
class DriveEntry(
    val id: String,
    val name: String,
    val isFolder: Boolean,
    /** Google Docs/Sheets/Slides dan sejenisnya: tidak bisa diunduh apa adanya. */
    val native: Boolean,
    val mime: String,
    val thumb: String,
)

class DriveListing(val title: String, val entries: List<DriveEntry>, val bodyTruncated: Boolean = false)

/**
 * Membaca halaman `embeddedfolderview`. Murni (tanpa jaringan), jadi gampang diuji. Bentuk halamannya tidak resmi:
 * kalau Google mengubahnya, hasilnya kosong dan Cek menampilkan pesan "folder kosong atau tidak publik".
 */
object DriveParser {
    private val ENTRY = Regex("id=\"entry-([A-Za-z0-9_-]+)\"")
    private val PAGE_TITLE = Regex("<title[^>]*>(.*?)</title>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val ENTRY_TITLE = Regex("flip-entry-title[^>]*>(.*?)</div>", RegexOption.DOT_MATCHES_ALL)
    private val HREF = Regex("href=\"([^\"]+)\"")
    private val MIME = Regex("/type/([A-Za-z0-9.+_-]+/[A-Za-z0-9.+_-]+)")
    private val THUMB = Regex("https://lh\\d*\\.googleusercontent\\.com/[^\"'\\s)<>]+")
    private val TAGS = Regex("<[^>]*>")
    private val NUMERIC = Regex("&#(x[0-9a-fA-F]+|[0-9]+);")
    private val NATIVE_HREF = Regex("docs\\.google\\.com/(?:document|spreadsheets|presentation|forms|drawings)/")
    private val TITLE_SUFFIX = Regex("\\s*[-–—]\\s*Google Drive\\s*$", RegexOption.IGNORE_CASE)

    fun unescape(s: String): String {
        var r = s.replace("&lt;", "<").replace("&gt;", ">")
            .replace("&quot;", "\"").replace("&#39;", "'").replace("&apos;", "'").replace("&nbsp;", " ")
        r = NUMERIC.replace(r) {
            val g = it.groupValues[1]
            val code = if (g.startsWith("x")) g.substring(1).toIntOrNull(16) else g.toIntOrNull()
            if (code != null && code in 1..0x10FFFF) String(Character.toChars(code)) else it.value
        }
        return r.replace("&amp;", "&") // paling akhir, supaya "&amp;lt;" tidak terbuka dua kali
    }

    fun parse(html: String): DriveListing {
        val title = PAGE_TITLE.find(html)?.groupValues?.get(1)?.let { unescape(it).trim().replace(TITLE_SUFFIX, "") }.orEmpty()
        val starts = ENTRY.findAll(html).toList()
        val entries = starts.mapIndexed { i, m ->
            val end = if (i + 1 < starts.size) starts[i + 1].range.first else html.length
            val chunk = html.substring(m.range.first, end)
            val id = m.groupValues[1]
            val name = ENTRY_TITLE.find(chunk)?.groupValues?.get(1)?.let { unescape(it.replace(TAGS, "")).trim() }.orEmpty()
            val href = HREF.find(chunk)?.groupValues?.get(1)?.let { unescape(it) }.orEmpty()
            val mime = MIME.find(chunk)?.groupValues?.get(1).orEmpty()
            val isFolder = "/folders/" in href || mime == "application/vnd.google-apps.folder"
            val native = !isFolder && (mime.startsWith("application/vnd.google-apps.") || NATIVE_HREF.containsMatchIn(href))
            val thumb = if (isFolder) "" else THUMB.find(chunk)?.value?.let { unescape(it) }.orEmpty()
            DriveEntry(id, name.ifEmpty { id }, isFolder, native, mime, thumb)
        }
        return DriveListing(title, entries)
    }
}

/**
 * Google Drive lewat halaman web: file tunggal dan folder, termasuk subfolder, tanpa Drive API dan tanpa
 * izin OAuth. Link publik jalan tanpa login; link privat memakai cookie login Google dari browser mini
 * (hanya HTTPS host Drive, lihat [DriveLinks.cookieAllowed]).
 * Cara kerjanya hasil pengintaian E0a/E0b: daftar isi dari `embeddedfolderview` (tanpa ukuran), ukuran dari
 * `Content-Range` permintaan `Range: bytes=0-0`, unduhan dari `drive.usercontent.google.com/download` + `confirm=t`.
 *
 * Catatan: ini scraping halaman yang tidak resmi, bisa berubah kapan saja.
 */
class DriveExtractor(
    /** Cookie browser mini untuk alamat ini, atau kosong. Dipanggil dari thread IO / jalur unduh. */
    private val cookieFor: (String) -> String = { "" },
    /** v0.36.225: teks progres Cek yang lama (membaca folder). Extractor tidak tahu siapa yang menampilkannya; pemasang (`Extractors`) yang menyambung. */
    private val onProgress: (String) -> Unit = {},
) : Extractor {

    override val id: String get() = DriveSource.id
    override val label: String get() = DriveSource.label
    override val needsLogin: Boolean get() = DriveSource.needsLogin
    override val maxConnections: Int get() = MAX_CONNECTIONS
    override fun canHandle(url: String): Boolean = DriveSource.canHandle(url)
    override fun keyOf(url: String): String = DriveSource.keyOf(url)

    private val client: OkHttpClient = HttpClients.of(HttpClients.Preset.DOWNLOAD)

    private fun cookieHeaders(url: String, useCookie: Boolean = true): Map<String, String> {
        if (!useCookie || !DriveLinks.cookieAllowed(url)) return emptyMap()
        val cookie = cookieFor(url).trim()
        return if (cookie.isEmpty()) emptyMap() else mapOf("Cookie" to cookie)
    }

    private fun request(url: String, useCookie: Boolean = true): Request.Builder =
        Request.Builder().url(url).apply { for ((n, v) in cookieHeaders(url, useCookie)) header(n, v) }

    override suspend fun fetch(url: String): ShareInfo = withContext(Dispatchers.IO) {
        // v0.36.119: scope operasi ini, diikat ke Job pemanggil: Cek dibatalkan = call dan jeda retry di bawah diputus
        val scope = ExtractScope().also { it.bind(coroutineContext[Job]) }
        val ref = DriveLinks.parse(url.trim()) ?: throw FriendlyException(R.string.err_drive_unrecognized)
        if (ref.kind == DriveRef.Kind.NATIVE) throw FriendlyException(R.string.err_drive_native)
        try {
            // v0.36.647: publik dulu tanpa cookie (cookie basi tidak boleh merusak link publik),
            // gagal/kosong baru ulang seluruh jalur dengan cookie browser mini.
            try {
                fetchWeb(ref, scope, useCookie = false)
            } catch (e: FriendlyException) {
                if (e.resId == R.string.err_drive_only_native) throw e
                fetchWeb(ref, scope, useCookie = true)
            }
        } catch (e: FriendlyException) {
            // dokumen Google (Docs/Sheets/Slides) memang tidak didukung, login tidak mengubahnya
            if (e.resId == R.string.err_drive_only_native) throw e
            throw FriendlyException(R.string.err_drive_login_hint_append, e)
        }
    }

    /** Membaca halaman Drive; cookie browser mini ikut hanya ke host Drive. */
    private suspend fun fetchWeb(ref: DriveRef, scope: ExtractScope, useCookie: Boolean): ShareInfo = when (ref.kind) {
        DriveRef.Kind.NATIVE -> throw FriendlyException(R.string.err_drive_native)
        DriveRef.Kind.FILE -> fetchFile(ref, scope, useCookie)
        DriveRef.Kind.FOLDER -> fetchFolder(ref, scope, useCookie) ?: throw FriendlyException(R.string.err_drive_empty)
        // link open?id= bisa folder atau file: folder privat bisa melempar galat, bukan null; tetap coba file
        DriveRef.Kind.UNKNOWN -> try {
            fetchFolder(ref, scope, useCookie)
        } catch (e: FriendlyException) {
            if (e.resId == R.string.err_drive_only_native) throw e
            null
        } ?: fetchFile(ref, scope, useCookie)
    }

    override fun resolveDownload(file: RemoteFile, probe: HeadProbe): List<DownloadSource> = buildList {
        // v0.36.647: dlink Drive API lama di antrean diterjemahkan ke alamat web, cookie tidak dikirim ke googleapis.
        val oldApi = Regex("^https://www\\.googleapis\\.com/drive/v3/files/([A-Za-z0-9_-]+)(?:\\?[^#]*)?(?:#rk=([^&]+))?$").find(file.dlink)
        val primary = if (oldApi != null) {
            DriveLinks.downloadUrl(oldApi.groupValues[1], oldApi.groupValues[2])
        } else {
            file.dlink
        }
        add(DownloadSource("drive", primary, cookieHeaders(primary), explainHtml = DriveSource::explainHtml, followHtml = DriveConfirm::confirmUrl))
        val id = DriveLinks.idOf(primary)
        if (id != null) {
            val legacy = DriveLinks.legacyUrl(id)
            add(DownloadSource("drive-uc", legacy, cookieHeaders(legacy), explainHtml = DriveSource::explainHtml, followHtml = DriveConfirm::confirmUrl))
        }
    }

    // ---------- folder ----------

    private class Crawl {
        val files = mutableListOf<RemoteFile>()
        val used = HashSet<String>()
        val seen = HashSet<String>() // v0.36.108: id folder yang sudah dijadwalkan (pintasan / banyak induk tidak membuat putaran)
        var dups = 0 // v0.36.109: berapa kali folder kembar dilewati (muncul di diagnosa)
        var folders = 0
        var natives = 0
        var errors = 0
        var truncated = false
    }

    /** Null kalau halaman terbaca tapi tidak berisi apa-apa (folder kosong, tidak publik, atau ternyata sebuah file). */
    private suspend fun fetchFolder(ref: DriveRef, scope: ExtractScope, useCookie: Boolean): ShareInfo? {
        val first = list(ref.id, ref.resourceKey, scope, useCookie)
        if (first.entries.isEmpty()) return null

        val rootName = cleanName(first.title).ifEmpty { ref.id }
        val rootPath = "/$rootName"
        val crawl = Crawl()
        crawl.seen.add(ref.id)
        val queue = ArrayDeque<Triple<String, String, Int>>() // id folder, path, kedalaman

        fun process(listing: DriveListing, prefix: String, depth: Int) {
            if (listing.bodyTruncated) crawl.truncated = true
            crawl.folders++
            onProgress("Membaca folder Drive… ${crawl.folders} folder, ${crawl.files.size} file")
            for (e in listing.entries) {
                val name = cleanName(e.name).ifEmpty { e.id }
                when {
                    e.isFolder -> {
                        if (name == "__MACOSX") continue // sampah dari pembuat zip di Mac
                        if (e.id.isEmpty()) continue
                        if (!crawl.seen.add(e.id)) { crawl.dups++; continue } // folder yang sama sudah dikunjungi atau menunggu di antrean
                        if (depth + 1 > MAX_DEPTH || crawl.folders + queue.size >= MAX_FOLDERS) {
                            crawl.truncated = true
                        } else {
                            queue.addLast(Triple(e.id, unique(crawl, "$prefix/$name"), depth + 1))
                        }
                    }
                    e.native -> crawl.natives++
                    name == ".DS_Store" -> Unit
                    crawl.files.size >= MAX_FILES -> crawl.truncated = true
                    else -> {
                        val path = unique(crawl, "$prefix/$name")
                        crawl.files += RemoteFile(
                            path = path,
                            name = path.substringAfterLast('/'),
                            size = 0L,
                            dlink = DriveLinks.downloadUrl(e.id),
                            thumb = e.thumb,
                            source = DriveSource.id,
                            sizeUnknown = true, // diukur menyusul lewat fillSizes, supaya daftar langsung tampil
                        )
                    }
                }
            }
        }

        process(first, rootPath, 0)
        while (queue.isNotEmpty()) {
            scope.check() // v0.36.119: penelusuran berhenti di sela folder juga
            val (id, path, depth) = queue.removeFirst()
            val listing = try {
                listSub(id, scope, useCookie)
            } catch (e: CancellationException) {
                throw e
            } catch (e: FriendlyException) {
                crawl.errors++
                continue
            } catch (e: IOException) {
                crawl.errors++
                continue
            }
            process(listing, path, depth)
        }

        if (crawl.files.isEmpty()) {
            throw FriendlyException(if (crawl.natives > 0) R.string.err_drive_only_native else R.string.err_drive_empty)
        }

        val debug = "[drive: folder=${crawl.folders}, file=${crawl.files.size}, ukuran diukur menyusul, " +
            "dokumen Google dilewati=${crawl.natives}, folder gagal dibaca=${crawl.errors}, dipotong=${crawl.truncated}, folder kembar dilewati=${crawl.dups}]"
        return ShareInfo(
            title = rootPath,
            files = crawl.files,
            debug = debug,
            warnings = ShareInfo.warningsOf(
                if (crawl.truncated) ShareInfo.Warning(ShareInfo.Warning.Kind.TRUNCATED) else null,
                ShareInfo.Warning(ShareInfo.Warning.Kind.FOLDER_FAILED, crawl.errors),
                ShareInfo.Warning(ShareInfo.Warning.Kind.NATIVE, crawl.natives),
            ),
        )
    }

    /** Nama unik di dalam satu daftar: kembar diberi " (2)", " (3)" sebelum ekstensi. */
    private fun unique(crawl: Crawl, path: String): String =
        FreeName.bebas(FreeName.kandidat(path, konteks = FreeName.Konteks.PATH_LIST)) { !crawl.used.add(it) }!!

    private fun cleanName(raw: String): String = raw.replace('/', '_').replace('\\', '_').trim()

    /** Subfolder bisa privat walau induknya publik: gagal atau kosong tanpa cookie diulang dengan cookie browser mini. */
    private fun listSub(id: String, scope: ExtractScope, useCookie: Boolean): DriveListing {
        if (useCookie || cookieHeaders(DriveLinks.listUrl(id)).isEmpty()) return list(id, "", scope, useCookie)
        val pub = try {
            list(id, "", scope, false)
        } catch (e: FriendlyException) {
            return list(id, "", scope, true)
        } catch (e: IOException) {
            // retry publik sudah habis di list(); satu percobaan cookie masih layak (subfolder privat bisa
            // menjawab galat jaringan, bukan cuma 401/403) sebelum folder ini dinyatakan gagal dibaca
            return list(id, "", scope, true)
        }
        if (pub.entries.isNotEmpty()) return pub
        return try {
            list(id, "", scope, true)
        } catch (e: FriendlyException) {
            pub
        } catch (e: IOException) {
            pub // kosong publik tetap hasil yang sah; galat cookie tidak boleh menyamar jadi folder gagal
        }
    }

    private fun list(id: String, resourceKey: String, scope: ExtractScope, useCookie: Boolean): DriveListing {
        var last: IOException? = null
        for (attempt in 0 until 3) {
            try {
                val req = request(DriveLinks.listUrl(id, resourceKey), useCookie).build()
                scope.withCall(client.newCall(req)) { r ->
                    if (r.request.url.host.startsWith("accounts.google")) throw FriendlyException(R.string.err_drive_private)
                    if (r.code == 401 || r.code == 403 || r.code == 404) throw FriendlyException(R.string.err_drive_private)
                    if (!r.isSuccessful) throw IOException("HTTP ${r.code}")
                    val body = r.body
                    // true kalau isi body lebih dari batas, dihitung dalam byte (html.length menghitung karakter UTF-16)
                    val cut = body?.source()?.request(BODY_PARSE_MAX + 1L) == true
                    val html = body?.textCapped(BODY_PARSE_MAX).orEmpty()
                    val listing = DriveParser.parse(html)
                    return DriveListing(listing.title, listing.entries, bodyTruncated = cut)
                }
            } catch (e: FriendlyException) {
                throw e
            } catch (e: IOException) {
                last = e
                scope.check() // call diputus karena dibatalkan bukan kegagalan yang perlu diulang
                if (attempt < 2) scope.sleep(FailureKind.backoffMs(attempt + 1))
            }
        }
        throw last ?: IOException("Gagal membaca folder Drive")
    }

    // ---------- ukuran ----------

    private class Probe(val size: Long, val name: String, val problem: String)

    /** Satu permintaan `Range: bytes=0-0`: total ukuran dari `Content-Range`, nama asli dari `Content-Disposition`. */
    private fun probe(url: String, blocked: AtomicBoolean?, scope: ExtractScope, useCookie: Boolean = true, follow: Boolean = true): Probe? {
        for (attempt in 0 until 2) {
            try {
                val req = request(url, useCookie).header("Range", "bytes=0-0").build()
                scope.withCall(client.newCall(req)) { r ->
                    if (r.code == 429) {
                        blocked?.set(true)
                        return Probe(0L, "", "terlalu banyak permintaan, Drive membatasi")
                    }
                    val type = r.header("Content-Type").orEmpty()
                    if (BodyVerdict.classify(r.code, type, konteks = BodyVerdict.Konteks.CEK_AWALAN) == BodyVerdict.Halaman) {
                        val page = try { r.body?.textCapped(256 * 1024).orEmpty() } catch (_: IOException) { "" }
                        // v0.36.813: peringatan pindai virus: ulangi sekali ke alamat "Download anyway"
                        val next = if (follow) DriveConfirm.confirmUrl(page, url) else null
                        if (next != null) return probe(next, blocked, scope, useCookie, follow = false)
                        return Probe(0L, "", DriveSource.explainHtml(page))
                    }
                    if (r.code != 200 && r.code != 206) return Probe(0L, "", "HTTP ${r.code}")
                    val total = ProbeReading.probeSize(r.code, r.header("Content-Range"), r.body?.contentLength())
                    return Probe(total, ProbeReading.dispositionName(r.header("Content-Disposition")).orEmpty(), "")
                }
            } catch (e: IOException) {
                scope.check() // dibatalkan: jangan tidur lalu mencoba lagi, dan jangan menyamar jadi "gagal diukur"
                if (attempt == 0) scope.sleep(800) else return null
            }
        }
        return null
    }

    /**
     * Ukur ukuran file menyusul setelah daftar tampil: paralel [MEASURE_PARALLEL] (angka dari E0b, jangan dinaikkan
     * tanpa tes), berhenti kalau Drive membatasi (429). Tiap hasil langsung dilaporkan; yang gagal dilewati (ukurannya
     * tetap belum diketahui, file tetap bisa diunduh).
     */
    override suspend fun fillSizes(files: List<RemoteFile>, report: (path: String, size: Long) -> Unit) = coroutineScope {
        // v0.36.119: satu scope untuk semua pengukuran paralel ini, diikat ke Job pemanggil: dibatalkan = semua call diputus
        val scope = ExtractScope().also { it.bind(coroutineContext[Job]) }
        val gate = Semaphore(MEASURE_PARALLEL)
        val blocked = AtomicBoolean(false)
        files.filter { it.sizeUnknown }.map { f ->
            async(Dispatchers.IO) {
                gate.withPermit {
                    if (!blocked.get()) {
                        val p = probe(f.dlink, blocked, scope)
                        scope.check()
                        if (p != null && p.problem.isEmpty() && p.size > 0L) report(f.path, p.size)
                    }
                }
            }
        }.awaitAll()
        Unit
    }

    // ---------- file tunggal ----------

    private fun fetchFile(ref: DriveRef, scope: ExtractScope, useCookie: Boolean): ShareInfo {
        val url = DriveLinks.downloadUrl(ref.id, ref.resourceKey)
        val p = probe(url, null, scope, useCookie) ?: throw IOException("Gagal menghubungi Google Drive")
        if (p.problem.isNotEmpty()) throw FriendlyException(R.string.err_drive_file_unusable, p.problem)
        val name = cleanName(p.name).ifEmpty { ref.id }
        val file = RemoteFile(path = "/$name", name = name, size = p.size, dlink = url, source = DriveSource.id)
        return ShareInfo(title = "/$name", files = listOf(file), debug = "[drive: file tunggal, ukuran=${p.size}]")
    }

    companion object {
        private const val MAX_FOLDERS = 300
        private const val MAX_DEPTH = 8
        private const val MAX_FILES = 5000
        private const val MEASURE_PARALLEL = 4


        private const val MSG_EMPTY = "Folder ini kosong, atau bukan publik (aksesnya harus \"Siapa saja yang memiliki link\")."

        /** v0.35.90 (Paralel Drive, P1): batas atas koneksi per file. Pilihan user (P4) tidak boleh melewatinya. */
        const val MAX_CONNECTIONS = 32
    }
}
