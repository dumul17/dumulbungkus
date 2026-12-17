package app.dumulbungkus.extract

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
import org.json.JSONObject
import java.io.IOException
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import app.dumulbungkus.core.BODY_PARSE_MAX
import app.dumulbungkus.core.textCapped

/** Galat yang pesannya sudah ramah dan boleh ditampilkan apa adanya (tanpa diterjemahkan [ErrorMessages]). */
class FriendlyException(message: String) : IOException(message)

/** Rujukan ke sesuatu di Google Drive. [kind] belum tentu diketahui untuk link `open?id=`. */
data class DriveRef(val id: String, val kind: Kind, val resourceKey: String = "") {
    enum class Kind { FILE, FOLDER, UNKNOWN, NATIVE }
}

/** Membaca link Google Drive publik. Murni (tanpa jaringan). */
object DriveLinks {
    private val HOSTS = setOf("drive.google.com", "docs.google.com", "drive.usercontent.google.com")
    private val PARTS = Regex("^https?://([^/?#]+)([^?#]*)(?:\\?([^#]*))?", RegexOption.IGNORE_CASE)
    private val FOLDER = Regex("/folders/([A-Za-z0-9_-]+)")
    private val FILE = Regex("/file/(?:u/\\d+/)?d/([A-Za-z0-9_-]+)")
    private val NATIVE = Regex("^/(?:document|spreadsheets|presentation|forms|drawings)/(?:u/\\d+/)?d/([A-Za-z0-9_-]+)")

    private fun valid(id: String) = id.length >= 10 && id.all { it.isLetterOrDigit() && it.code < 128 || it == '_' || it == '-' }

    private fun query(raw: String?): Map<String, String> {
        if (raw.isNullOrEmpty()) return emptyMap()
        return raw.split('&').mapNotNull {
            val i = it.indexOf('=')
            if (i <= 0) null else it.substring(0, i) to it.substring(i + 1)
        }.toMap()
    }

    fun parse(url: String): DriveRef? {
        val m = PARTS.find(url.trim()) ?: return null
        val host = m.groupValues[1].lowercase().substringBefore(':')
        if (host !in HOSTS) return null
        val path = m.groupValues[2]
        val q = query(m.groupValues[3])
        val rk = q["resourcekey"].orEmpty()

        FOLDER.find(path)?.let { return if (valid(it.groupValues[1])) DriveRef(it.groupValues[1], DriveRef.Kind.FOLDER, rk) else null }
        FILE.find(path)?.let { return if (valid(it.groupValues[1])) DriveRef(it.groupValues[1], DriveRef.Kind.FILE, rk) else null }
        if (host == "docs.google.com") {
            NATIVE.find(path)?.let { return if (valid(it.groupValues[1])) DriveRef(it.groupValues[1], DriveRef.Kind.NATIVE) else null }
        }
        val id = q["id"] ?: return null
        if (!valid(id)) return null
        val kind = when {
            path.startsWith("/open") -> DriveRef.Kind.UNKNOWN
            path.startsWith("/uc") || path.endsWith("/download") -> DriveRef.Kind.FILE
            else -> return null
        }
        return DriveRef(id, kind, rk)
    }

    private fun rk(resourceKey: String) = if (resourceKey.isEmpty()) "" else "&resourcekey=" + URLEncoder.encode(resourceKey, "UTF-8")

    /** Alamat unduh langsung. `confirm=t` melewati halaman peringatan virus untuk file besar (terbukti di E0b). */
    fun downloadUrl(id: String, resourceKey: String = ""): String =
        "https://drive.usercontent.google.com/download?id=$id&export=download&confirm=t" + rk(resourceKey)

    /** Cadangan: alamat lama yang dialihkan ke alamat di atas. */
    fun legacyUrl(id: String): String = "https://drive.google.com/uc?export=download&confirm=t&id=$id"

    fun listUrl(id: String, resourceKey: String = ""): String = "https://drive.google.com/embeddedfolderview?id=$id" + rk(resourceKey)

    /** ID file dari alamat unduh yang dibuat [downloadUrl]. */
    fun idOf(downloadUrl: String): String? = Regex("[?&]id=([A-Za-z0-9_-]+)").find(downloadUrl)?.groupValues?.get(1)
}

/** [LinkSource] untuk Google Drive publik: tanpa login. */
object DriveSource : LinkSource {
    override val id: String = "drive"
    override val label: String = "Google Drive"
    // true: ikon akun di top bar muncul untuk link Drive (login Google untuk file privat). Link publik tetap jalan tanpa login.
    override val needsLogin: Boolean = true
    override fun canHandle(url: String): Boolean = DriveLinks.parse(url) != null
    override fun keyOf(url: String): String = "drive:" + (DriveLinks.parse(url)?.id ?: url.trim().lowercase())

    /** Alasan yang bisa dibaca user kalau Drive membalas halaman web (bukan file) pada alamat unduh. */
    fun explainHtml(page: String): String = when {
        page.contains("quota", ignoreCase = true) || page.contains("too many users", ignoreCase = true) ->
            "kuota unduhan Google Drive untuk file ini habis (biasanya pulih dalam sekitar 24 jam)"
        page.contains("accounts.google.com") || page.contains("ServiceLogin") || page.contains("Sign in", ignoreCase = true) ->
            "file ini tidak publik (butuh login Google)"
        else -> "Drive membalas halaman web, bukan file (link tidak publik atau file sudah dihapus)"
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

class DriveListing(val title: String, val entries: List<DriveEntry>)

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
 * Google Drive publik (file tunggal dan folder, termasuk subfolder), tanpa login dan tanpa API key.
 * Cara kerjanya hasil pengintaian E0a/E0b: daftar isi dari `embeddedfolderview` (tanpa ukuran), ukuran dari
 * `Content-Range` permintaan `Range: bytes=0-0`, unduhan dari `drive.usercontent.google.com/download` + `confirm=t`.
 *
 * Catatan: ini scraping halaman yang tidak resmi, bisa berubah kapan saja.
 */
class DriveExtractor(
    /** Sudah login Google? Murah dan aman dipanggil di thread mana pun. */
    private val signedIn: () -> Boolean = { false },
    /** Access token Drive API, atau null (belum login / izin perlu diperbarui). BLOKIR: hanya dari thread IO. */
    private val token: () -> String? = { null },
    /** v0.36.225: teks progres Cek yang lama (membaca folder). Extractor tidak tahu siapa yang menampilkannya; pemasang (`Extractors`) yang menyambung. */
    private val onProgress: (String) -> Unit = {},
) : Extractor {

    override val id: String get() = DriveSource.id
    override val label: String get() = DriveSource.label
    override val needsLogin: Boolean get() = DriveSource.needsLogin
    override val maxConnections: Int get() = MAX_CONNECTIONS
    override fun canHandle(url: String): Boolean = DriveSource.canHandle(url)
    override fun keyOf(url: String): String = DriveSource.keyOf(url)

    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    override suspend fun fetch(url: String): ShareInfo = withContext(Dispatchers.IO) {
        // v0.36.119: scope operasi ini, diikat ke Job pemanggil: Cek dibatalkan = call dan jeda retry di bawah diputus
        val scope = ExtractScope().also { it.bind(coroutineContext[Job]) }
        val ref = DriveLinks.parse(url.trim()) ?: throw FriendlyException("Bukan link Google Drive yang dikenali")
        if (ref.kind == DriveRef.Kind.NATIVE) throw FriendlyException(MSG_NATIVE)
        try {
            fetchPublic(ref, scope)
        } catch (e: FriendlyException) {
            // dokumen Google (Docs/Sheets/Slides) memang tidak didukung, login tidak mengubahnya
            if (e.message == MSG_ONLY_NATIVE) throw e
            // link publik gagal (privat, kosong, atau tidak bisa diunduh): kalau sudah login Google, coba lewat Drive API
            if (signedIn()) fetchApi(ref, scope) else throw FriendlyException(e.message.orEmpty() + MSG_LOGIN_HINT)
        }
    }

    /** Cara lama: tanpa login, membaca halaman publik. Melempar [FriendlyException] kalau tidak bisa dibuka. */
    private suspend fun fetchPublic(ref: DriveRef, scope: ExtractScope): ShareInfo = when (ref.kind) {
        DriveRef.Kind.NATIVE -> throw FriendlyException(MSG_NATIVE)
        DriveRef.Kind.FILE -> fetchFile(ref, scope)
        DriveRef.Kind.FOLDER -> fetchFolder(ref, scope) ?: throw FriendlyException(MSG_EMPTY)
        // link open?id= bisa folder atau file: coba sebagai folder, kalau tidak ada isinya perlakukan sebagai file
        DriveRef.Kind.UNKNOWN -> fetchFolder(ref, scope) ?: fetchFile(ref, scope)
    }

    override fun resolveDownload(file: RemoteFile, probe: HeadProbe): List<DownloadSource> = buildList {
        if (file.dlink.startsWith(API_FILES)) {
            // file dari Drive API (login Google): token segar tiap percobaan unduh. resourcekey (kalau ada) ikut di
            // belakang tanda # supaya tidak terkirim ke server, lalu dijadikan header.
            val headers = HashMap<String, String>()
            token()?.let { headers["Authorization"] = "Bearer $it" }
            val rk = file.dlink.substringAfter("#rk=", "")
            val id = file.dlink.substringAfter(API_FILES).substringBefore('?')
            if (rk.isNotEmpty()) headers["X-Goog-Drive-Resource-Keys"] = "$id/${URLDecoder.decode(rk, "UTF-8")}"
            add(DownloadSource("drive-api", file.dlink.substringBefore('#'), headers))
            return@buildList
        }
        add(DownloadSource("drive", file.dlink, explainHtml = DriveSource::explainHtml))
        val id = DriveLinks.idOf(file.dlink)
        if (id != null) add(DownloadSource("drive-uc", DriveLinks.legacyUrl(id), explainHtml = DriveSource::explainHtml))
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
    private suspend fun fetchFolder(ref: DriveRef, scope: ExtractScope): ShareInfo? {
        val first = list(ref.id, ref.resourceKey, scope)
        if (first.entries.isEmpty()) return null

        val rootName = cleanName(first.title).ifEmpty { ref.id }
        val rootPath = "/$rootName"
        val crawl = Crawl()
        crawl.seen.add(ref.id)
        val queue = ArrayDeque<Triple<String, String, Int>>() // id folder, path, kedalaman

        fun process(listing: DriveListing, prefix: String, depth: Int) {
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
                list(id, "", scope)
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
            throw FriendlyException(if (crawl.natives > 0) MSG_ONLY_NATIVE else MSG_EMPTY)
        }

        val debug = "[drive: folder=${crawl.folders}, file=${crawl.files.size}, ukuran diukur menyusul, " +
            "dokumen Google dilewati=${crawl.natives}, folder gagal dibaca=${crawl.errors}, dipotong=${crawl.truncated}, folder kembar dilewati=${crawl.dups}]"
        return ShareInfo(title = rootPath, files = crawl.files, debug = debug)
    }

    /** Nama unik di dalam satu daftar: kembar diberi " (2)", " (3)" sebelum ekstensi. */
    private fun unique(crawl: Crawl, path: String): String {
        if (crawl.used.add(path)) return path
        val slash = path.lastIndexOf('/')
        val dot = path.lastIndexOf('.')
        val base = if (dot > slash + 1) path.substring(0, dot) else path
        val ext = if (dot > slash + 1) path.substring(dot) else ""
        var i = 2
        while (true) {
            val candidate = "$base ($i)$ext"
            if (crawl.used.add(candidate)) return candidate
            i++
        }
    }

    private fun cleanName(raw: String): String = raw.replace('/', '_').replace('\\', '_').trim()

    private fun list(id: String, resourceKey: String, scope: ExtractScope): DriveListing {
        var last: IOException? = null
        for (attempt in 0 until 3) {
            try {
                val req = Request.Builder().url(DriveLinks.listUrl(id, resourceKey)).build()
                scope.withCall(client.newCall(req)) { r ->
                    if (r.request.url.host.startsWith("accounts.google")) throw FriendlyException(MSG_PRIVATE)
                    if (r.code == 401 || r.code == 403 || r.code == 404) throw FriendlyException(MSG_PRIVATE)
                    if (!r.isSuccessful) throw IOException("HTTP ${r.code}")
                    return DriveParser.parse(r.body?.textCapped(BODY_PARSE_MAX).orEmpty())
                }
            } catch (e: FriendlyException) {
                throw e
            } catch (e: IOException) {
                last = e
                scope.check() // call diputus karena dibatalkan bukan kegagalan yang perlu diulang
                if (attempt < 2) scope.sleep(1500L * (attempt + 1))
            }
        }
        throw last ?: IOException("Gagal membaca folder Drive")
    }

    // ---------- Drive API (login Google) ----------

    private class ApiCrawl {
        val files = mutableListOf<RemoteFile>()
        val used = HashSet<String>()
        val seen = HashSet<String>() // v0.36.108: lihat Crawl.seen
        var dups = 0
        var folders = 0
        var natives = 0
        var errors = 0
        var truncated = false
    }

    /** Daftar dan ukuran dari Drive API resmi, atas nama akun yang login. Ukuran langsung ada, tidak perlu diukur menyusul. */
    private fun fetchApi(ref: DriveRef, scope: ExtractScope): ShareInfo {
        val tk = token() ?: throw FriendlyException(MSG_LOGIN_EXPIRED)
        val meta = apiGet(API_FILES + ref.id + "?fields=" + enc("id,name,mimeType,size") + API_COMMON, tk, ref, scope)
        val mime = meta.optString("mimeType")
        val name = cleanName(meta.optString("name")).ifEmpty { ref.id }
        return when {
            mime == FOLDER_MIME -> fetchApiFolder(ref, name, tk, scope)
            mime.startsWith("application/vnd.google-apps.") -> throw FriendlyException(MSG_NATIVE)
            else -> {
                val size = meta.optString("size").toLongOrNull() ?: 0L
                val file = RemoteFile(
                    path = "/$name", name = name, size = size,
                    dlink = apiDownloadUrl(ref.id, ref.resourceKey), source = DriveSource.id,
                )
                ShareInfo(title = "/$name", files = listOf(file), debug = "[drive-api: file tunggal, ukuran=$size]")
            }
        }
    }

    private fun fetchApiFolder(ref: DriveRef, rootName: String, tk: String, scope: ExtractScope): ShareInfo {
        val rootPath = "/$rootName"
        val crawl = ApiCrawl()
        crawl.used.add(rootPath)
        crawl.seen.add(ref.id)
        val queue = ArrayDeque<Triple<String, String, Int>>() // id folder, path, kedalaman
        queue.addLast(Triple(ref.id, rootPath, 0))
        while (queue.isNotEmpty()) {
            scope.check() // v0.36.119: penelusuran berhenti di sela folder juga
            val (folderId, prefix, depth) = queue.removeFirst()
            crawl.folders++
            onProgress("Membaca folder Drive (login)… ${crawl.folders} folder, ${crawl.files.size} file")
            val entries = try {
                apiList(folderId, tk, if (folderId == ref.id) ref else null, scope)
            } catch (e: CancellationException) {
                throw e
            } catch (e: FriendlyException) {
                if (folderId == ref.id) throw e // folder utama gagal dibaca: jelaskan alasannya
                crawl.errors++
                continue
            } catch (e: IOException) {
                if (folderId == ref.id) throw e
                crawl.errors++
                continue
            }
            for (e in entries) {
                val id = e.optString("id")
                val mime = e.optString("mimeType")
                val name = cleanName(e.optString("name")).ifEmpty { id }
                when {
                    id.isEmpty() -> Unit
                    mime == FOLDER_MIME -> {
                        if (name == "__MACOSX") continue // sampah dari pembuat zip di Mac
                        if (!crawl.seen.add(id)) { crawl.dups++; continue } // folder yang sama sudah dikunjungi atau menunggu di antrean
                        if (depth + 1 > MAX_DEPTH || crawl.folders + queue.size >= MAX_FOLDERS) {
                            crawl.truncated = true
                        } else {
                            queue.addLast(Triple(id, apiUnique(crawl, "$prefix/$name"), depth + 1))
                        }
                    }
                    mime.startsWith("application/vnd.google-apps.") -> crawl.natives++ // Docs/Sheets/Slides dan pintasan
                    name == ".DS_Store" -> Unit
                    crawl.files.size >= MAX_FILES -> crawl.truncated = true
                    else -> {
                        val path = apiUnique(crawl, "$prefix/$name")
                        crawl.files += RemoteFile(
                            path = path,
                            name = path.substringAfterLast('/'),
                            size = e.optString("size").toLongOrNull() ?: 0L,
                            dlink = apiDownloadUrl(id, ""),
                            thumb = e.optString("thumbnailLink"),
                            source = DriveSource.id,
                        )
                    }
                }
            }
        }
        if (crawl.files.isEmpty()) {
            throw FriendlyException(if (crawl.natives > 0) MSG_ONLY_NATIVE else MSG_EMPTY_LOGIN)
        }
        val debug = "[drive-api: folder=${crawl.folders}, file=${crawl.files.size}, " +
            "dokumen Google dilewati=${crawl.natives}, folder gagal dibaca=${crawl.errors}, dipotong=${crawl.truncated}, folder kembar dilewati=${crawl.dups}]"
        return ShareInfo(title = rootPath, files = crawl.files, debug = debug)
    }

    /** Isi satu folder (semua halaman). */
    private fun apiList(folderId: String, tk: String, root: DriveRef?, scope: ExtractScope): List<JSONObject> {
        val out = mutableListOf<JSONObject>()
        var page = ""
        var pages = 0
        do {
            val url = API_FILES.removeSuffix("/") + "?q=" + enc("'$folderId' in parents and trashed=false") +
                "&fields=" + enc("nextPageToken,files(id,name,mimeType,size,thumbnailLink)") +
                "&pageSize=1000&orderBy=" + enc("folder,name") + API_COMMON +
                "&includeItemsFromAllDrives=true" + if (page.isEmpty()) "" else "&pageToken=" + enc(page)
            val json = apiGet(url, tk, root, scope)
            val arr = json.optJSONArray("files")
            if (arr != null) for (i in 0 until arr.length()) arr.optJSONObject(i)?.let { out += it }
            val next = json.optString("nextPageToken")
            if (next == page) break // token yang sama berulang = server berputar, jangan ikut
            page = next
        } while (page.isNotEmpty() && out.size < MAX_FILES * 2 && ++pages < MAX_PAGES)
        return out
    }

    private fun apiGet(url: String, tk: String, root: DriveRef?, scope: ExtractScope): JSONObject {
        var last: IOException? = null
        for (attempt in 0 until 3) {
            try {
                val b = Request.Builder().url(url).header("Authorization", "Bearer $tk")
                if (root != null && root.resourceKey.isNotEmpty()) b.header("X-Goog-Drive-Resource-Keys", "${root.id}/${root.resourceKey}")
                scope.withCall(client.newCall(b.build())) { r ->
                    val body = r.body?.textCapped(BODY_PARSE_MAX).orEmpty()
                    when {
                        r.isSuccessful -> return JSONObject(body)
                        r.code == 401 -> throw FriendlyException(MSG_LOGIN_EXPIRED)
                        r.code == 404 -> throw FriendlyException(MSG_API_NOT_FOUND)
                        r.code == 403 -> throw FriendlyException(explainApi403(body))
                        r.code == 429 || r.code >= 500 -> throw IOException("HTTP ${r.code}") // dicoba lagi di bawah
                        else -> throw FriendlyException("Google Drive menolak permintaan (HTTP ${r.code}).")
                    }
                }
            } catch (e: FriendlyException) {
                throw e
            } catch (e: org.json.JSONException) {
                throw IOException("Balasan Drive API tidak terbaca")
            } catch (e: IOException) {
                last = e
                scope.check() // call diputus karena dibatalkan bukan kegagalan yang perlu diulang
                if (attempt < 2) scope.sleep(1500L * (attempt + 1))
            }
        }
        throw last ?: IOException("Gagal menghubungi Google Drive")
    }

    private fun explainApi403(body: String): String = when {
        body.contains("accessNotConfigured") || body.contains("SERVICE_DISABLED") ->
            "Drive API belum diaktifkan di project Google Cloud (APIs & Services, Library, Google Drive API, Enable)."
        body.contains("rateLimitExceeded") || body.contains("userRateLimitExceeded") ->
            "Google Drive membatasi permintaan untuk sementara. Coba lagi beberapa menit lagi."
        body.contains("insufficientPermissions") || body.contains("ACCESS_TOKEN_SCOPE_INSUFFICIENT") ->
            "Izin Drive belum lengkap. Ketuk ikon akun di kanan atas lalu login Google lagi."
        else -> "Akun Google yang login tidak punya akses ke file atau folder ini."
    }

    private fun apiDownloadUrl(id: String, resourceKey: String): String =
        API_FILES + id + "?alt=media" + API_COMMON + if (resourceKey.isEmpty()) "" else "#rk=" + enc(resourceKey)

    private fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")

    /** Nama unik di dalam satu daftar: kembar diberi " (2)", " (3)" sebelum ekstensi. */
    private fun apiUnique(crawl: ApiCrawl, path: String): String {
        if (crawl.used.add(path)) return path
        val slash = path.lastIndexOf('/')
        val dot = path.lastIndexOf('.')
        val base = if (dot > slash + 1) path.substring(0, dot) else path
        val ext = if (dot > slash + 1) path.substring(dot) else ""
        var i = 2
        while (true) {
            val candidate = "$base ($i)$ext"
            if (crawl.used.add(candidate)) return candidate
            i++
        }
    }

    // ---------- ukuran ----------

    private class Probe(val size: Long, val name: String, val problem: String)

    /** Satu permintaan `Range: bytes=0-0`: total ukuran dari `Content-Range`, nama asli dari `Content-Disposition`. */
    private fun probe(url: String, blocked: AtomicBoolean?, scope: ExtractScope): Probe? {
        for (attempt in 0 until 2) {
            try {
                val req = Request.Builder().url(url).header("Range", "bytes=0-0").build()
                scope.withCall(client.newCall(req)) { r ->
                    if (r.code == 429) {
                        blocked?.set(true)
                        return Probe(0L, "", "terlalu banyak permintaan, Drive membatasi")
                    }
                    val type = r.header("Content-Type").orEmpty()
                    if (type.startsWith("text/html", ignoreCase = true)) {
                        val page = try { r.body?.textCapped().orEmpty() } catch (_: IOException) { "" }
                        return Probe(0L, "", DriveSource.explainHtml(page))
                    }
                    if (r.code != 200 && r.code != 206) return Probe(0L, "", "HTTP ${r.code}")
                    val total = if (r.code == 206) {
                        r.header("Content-Range")?.substringAfterLast('/')?.trim()?.toLongOrNull() ?: 0L
                    } else {
                        r.body?.contentLength()?.coerceAtLeast(0L) ?: 0L
                    }
                    return Probe(total, filenameFrom(r.header("Content-Disposition")).orEmpty(), "")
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

    private fun fetchFile(ref: DriveRef, scope: ExtractScope): ShareInfo {
        val url = DriveLinks.downloadUrl(ref.id, ref.resourceKey)
        val p = probe(url, null, scope) ?: throw IOException("Gagal menghubungi Google Drive")
        if (p.problem.isNotEmpty()) throw FriendlyException("File tidak bisa diunduh: ${p.problem}.")
        val name = cleanName(p.name).ifEmpty { ref.id }
        val file = RemoteFile(path = "/$name", name = name, size = p.size, dlink = url, source = DriveSource.id)
        return ShareInfo(title = "/$name", files = listOf(file), debug = "[drive: file tunggal, ukuran=${p.size}]")
    }

    private fun filenameFrom(cd: String?): String? {
        if (cd == null) return null
        Regex("filename\\*\\s*=\\s*UTF-8''([^;]+)", RegexOption.IGNORE_CASE).find(cd)?.let {
            return try { URLDecoder.decode(it.groupValues[1].trim().replace("+", "%2B"), "UTF-8") } catch (_: Exception) { null }
        }
        Regex("filename\\s*=\\s*\"([^\"]*)\"", RegexOption.IGNORE_CASE).find(cd)?.let { return it.groupValues[1] }
        Regex("filename\\s*=\\s*([^;]+)", RegexOption.IGNORE_CASE).find(cd)?.let { return it.groupValues[1].trim() }
        return null
    }

    companion object {
        private const val MAX_FOLDERS = 300
        private const val MAX_DEPTH = 8
        private const val MAX_PAGES = 100 // batas halaman per folder (halaman kosong berantai tidak menambah out.size)
        private const val MAX_FILES = 5000
        private const val MEASURE_PARALLEL = 4

        private const val API_FILES = "https://www.googleapis.com/drive/v3/files/"
        private const val API_COMMON = "&supportsAllDrives=true"
        private const val FOLDER_MIME = "application/vnd.google-apps.folder"
        private const val MSG_LOGIN_HINT = " Kalau file ini memang privat, login Google lewat ikon akun di kanan atas, lalu Cek lagi."
        private const val MSG_LOGIN_EXPIRED = "Login Google sudah kedaluwarsa atau belum diizinkan. Ketuk ikon akun di kanan atas, login lagi, lalu Cek lagi."
        private const val MSG_API_NOT_FOUND = "File atau folder tidak ditemukan, atau akun Google yang login tidak punya akses ke sana."
        private const val MSG_EMPTY_LOGIN = "Folder ini kosong."

        private const val MSG_PRIVATE = "Folder atau file ini tidak bisa dibuka. Pastikan aksesnya \"Siapa saja yang memiliki link\"."
        private const val MSG_EMPTY = "Folder ini kosong, atau bukan publik (aksesnya harus \"Siapa saja yang memiliki link\")."
        private const val MSG_ONLY_NATIVE = "Folder ini hanya berisi Google Docs, Sheets, atau Slides, yang belum didukung."
        private const val MSG_NATIVE = "Google Docs, Sheets, dan Slides belum didukung. Link file atau folder biasa bisa dipakai."

        /** v0.35.90 (Paralel Drive, P1): batas atas koneksi per file. Pilihan user (P4) tidak boleh melewatinya. */
        const val MAX_CONNECTIONS = 6
    }
}
