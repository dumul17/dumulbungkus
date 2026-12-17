package app.dumulbungkus.extract

import app.dumulbungkus.core.BODY_PARSE_MAX
import app.dumulbungkus.core.DownloadSource
import app.dumulbungkus.core.RedirectGuard
import app.dumulbungkus.core.RemoteFile
import app.dumulbungkus.core.ShareInfo
import app.dumulbungkus.core.textCapped
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.IOException
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/** Catatan diagnosa untuk membantu cari tahu kenapa daftar file kosong. */
private class Stats {
    var items = 0
    var dirs = 0
    var noDlink = 0
    var firstKeys = ""
    val dirErrors = mutableListOf<String>()
    var truncated = false // v0.36.109: batas file tercapai, seluruh penelusuran berhenti (bukan hanya loop terdalam)
    val seenDirs = HashSet<String>() // v0.36.108: path folder yang sudah dibuka (balasan berputar tidak membuat rekursi tanpa ujung)
}

// v0.36.108: batas penelusuran folder share (satu share wajar jauh di bawah ini)
private const val TB_MAX_DIR_DEPTH = 12
private const val TB_MAX_DIRS = 500
private const val TB_MAX_FILES = 50_000

/** Sumber TeraBox (murni: pengenalan link). Dipakai [TeraBoxExtractor] dan [Sources]. */
object TeraBoxSource : LinkSource {
    override val id: String = Sources.DEFAULT_ID // sumber bawaan
    override val label: String = "TeraBox"
    override val needsLogin: Boolean = true
    override fun canHandle(url: String): Boolean = TeraBoxExtractor.isValidTeraBoxUrl(url)
    override fun keyOf(url: String): String = (TeraBoxExtractor.extractSurl(url)?.removePrefix("1") ?: url).lowercase()
}

/**
 * Port dari TeraBoxExtractor.java (versi sederhana, tanpa thumbs/stream/proxy).
 * Cookie bersifat opsional: kalau link publik bisa diproses tanpa cookie, biarkan kosong.
 * Kalau TeraBox menolak, isi lewat [cookieProvider] (mis. hasil login WebView).
 *
 * Catatan: ini scraping endpoint tidak resmi, bisa berubah kapan saja.
 */
class TeraBoxExtractor(
    private val cookieProvider: () -> String = { "" },
    /** Setelan opt-in "paralel TeraBox" ([Prefs.teraParallel]); dibaca tiap kali dipakai, jadi berlaku mulai file berikutnya. */
    private val parallelOptIn: () -> Boolean = { false },
) : Extractor {

    override val id: String get() = TeraBoxSource.id
    override val label: String get() = TeraBoxSource.label
    override val needsLogin: Boolean get() = TeraBoxSource.needsLogin
    // bawaan 1: akun gratis dibatasi per akun, potongan paralel tidak menambah laju (tes chunk). Premium belum teruji, jadi opt-in
    override val maxConnections: Int get() = if (parallelOptIn()) PARALLEL_MAX else 1
    override val stickyFallback: Boolean get() = true
    override fun canHandle(url: String): Boolean = TeraBoxSource.canHandle(url)
    override fun keyOf(url: String): String = TeraBoxSource.keyOf(url)

    private val client: OkHttpClient = RedirectGuard.install(OkHttpClient.Builder())
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    private val noRedirectClient: OkHttpClient = client.newBuilder()
        .followRedirects(false)
        .followSslRedirects(false)
        .build()

    /** Alamat halaman share yang dibaca [fetchData]: hasil redirect, atau alamat `sharing/link` dari surl-nya. */
    private fun finalUrlFor(link: String, scope: ExtractScope): String {
        val redirected = followRedirects(link, 0, scope)
        if (redirected != link) return redirected
        val surl = extractSurl(link) ?: throw IOException("Tidak bisa ambil surl dari link")
        return "https://dm.1024tera.com/sharing/link?surl=$surl&clearCache=1"
    }

    /** v0.36.125: satu kali baca ulang daftar share untuk dlink yang baru; gagal apa pun = null (percobaan ulang biasa). */
    override fun refreshFiles(link: String, scope: ExtractScope): List<RemoteFile>? {
        val l = link.trim()
        if (!isValidTeraBoxUrl(l)) return null
        return try {
            fetchData(finalUrlFor(l, scope), scope).files.takeIf { it.isNotEmpty() }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            android.util.Log.w("BungkusRefresh", "baca ulang share gagal: ${e.javaClass.simpleName} ${e.message.orEmpty().take(120)}")
            null
        }
    }

    // ---------- API publik ----------

    override suspend fun fetch(url: String): ShareInfo = withContext(Dispatchers.IO) {
        // v0.36.119: scope operasi ini, diikat ke Job pemanggil: Cek dibatalkan = call dan jeda retry di bawah diputus
        val scope = ExtractScope().also { it.bind(coroutineContext[Job]) }
        val link = url.trim()
        require(isValidTeraBoxUrl(link)) { "Bukan link TeraBox yang valid" }

        // 1) ikuti redirect manual (terasharefile.com -> terabox.app -> dm.terabox.app)
        val finalUrl = finalUrlFor(link, scope)

        // 2) fetch dengan retry + exponential backoff (3x, 2s)
        var last: Exception? = null
        for (attempt in 1..3) {
            try {
                val info = fetchData(finalUrl, scope)
                if (info.files.isEmpty()) {
                    throw NoFilesException("Tidak ada file yang bisa diunduh. ${info.debug}")
                }
                return@withContext info
            } catch (e: CancellationException) {
                throw e // v0.36.119: dibatalkan pemanggil, jangan diulang
            } catch (e: NoFilesException) {
                throw e // jangan diulang, hasilnya akan sama
            } catch (e: VerifyException) {
                throw e // verifikasi tidak akan lewat dengan mengulang
            } catch (e: Exception) {
                last = e
                if (attempt < 3) scope.sleep(2000L * (1L shl (attempt - 1)))
            }
        }
        throw IOException("Gagal setelah 3 percobaan: ${last?.message}", last)
    }

    /**
     * Link CDN bertanda tangan di-resolve di sini, saat file mau diunduh (bukan saat Cek), jadi tidak sempat kedaluwarsa.
     * Urutan: alamat CDN langsung (tanpa cookie) dulu, lalu dlink aslinya dengan cookie.
     */
    override fun resolveDownload(file: RemoteFile, probe: HeadProbe): List<DownloadSource> {
        val cookie = cookieProvider()
        val headers: Map<String, String> = if (cookie.isEmpty()) emptyMap() else mapOf("Cookie" to cookie)
        val direct = probe.location(file.dlink, headers)
        return buildList {
            if (direct != null && direct != file.dlink) add(DownloadSource("CDN", direct))
            add(DownloadSource("dlink", file.dlink, headers))
        }
    }

    /**
     * v0.35.99: playlist HLS dari streaming resmi TeraBox (kualitas rendah, mis. 480p). Endpoint tidak resmi dan belum
     * terbukti di HP: kalau gagal, pesannya memuat potongan balasan server supaya mudah ditelusuri (logcat -s BungkusHls).
     */
    override fun hlsPlaylist(link: String, file: RemoteFile, quality: Int, fallback: Boolean, scope: ExtractScope): HlsPlaylist {
        // v0.35.101: Cek link sendiri butuh sampai 3 percobaan karena scraping halaman kadang meleset; HLS dulu hanya sekali
        var last: IOException? = null
        for (attempt in 1..3) {
            try {
                val p = hlsPlaylistOnce(link, file, quality, fallback, scope)
                android.util.Log.i("BungkusHls", "playlist ok (percobaan $attempt, ${p.text.length}B)")
                return p
            } catch (e: IOException) {
                scope.check() // v0.36.119: call diputus karena dibatalkan bukan kegagalan yang perlu diulang
                last = e
                android.util.Log.w("BungkusHls", "percobaan $attempt gagal: ${e.message}")
                if (e.message?.startsWith("fs_id") == true) throw e
                // v0.35.108: mode ketat (tanpa turun otomatis): server sudah menolak resolusi itu, mengulang tidak ada gunanya
                if (!fallback && e.message?.startsWith("HLS ditolak") == true) throw e
                if (attempt < 3) scope.sleep(1500L * attempt)
            }
        }
        throw last ?: IOException("HLS gagal")
    }

    /**
     * v0.35.108: jenis streaming yang dicoba, berurutan, untuk resolusi minta [q]. [fallback] = lanjut turun ke resolusi
     * di bawahnya kalau ditolak; mati = hanya jenis di resolusi [q] itu sendiri (untuk mengetes apa yang ditolak server).
     */
    private fun hlsTypes(q: Int, fallback: Boolean): List<Pair<Int, String>> {
        val all = listOf(
            1080 to "M3U8_AUTO_1080",
            720 to "M3U8_AUTO_720",
            480 to "M3U8_AUTO_480",
            480 to "M3U8_FLV_264_480",
            360 to "M3U8_AUTO_360",
            240 to "M3U8_AUTO_240",
        )
        val from = all.filter { it.first <= q }
        return if (fallback) from else from.filter { it.first == q }
    }

    /** Tinggi terbesar dari baris RESOLUTION=WxH di playlist (playlist induk); 0 kalau tidak ada. */
    private fun maxHeight(m3u8: String): Int =
        Regex("RESOLUTION=\\d+x(\\d+)").findAll(m3u8).maxOfOrNull { it.groupValues[1].toIntOrNull() ?: 0 } ?: 0

    private fun hlsPlaylistOnce(link: String, file: RemoteFile, quality: Int, fallback: Boolean, scope: ExtractScope): HlsPlaylist {
        if (file.fsid.isEmpty()) throw IOException("fs_id file kosong: Cek link ulang dulu")
        val cookie = cookieProvider()
        val clean = link.trim()
        val redirected = followRedirects(clean, 0, scope)
        val pageUrl = if (redirected != clean) {
            redirected
        } else {
            val surl = extractSurl(clean) ?: throw IOException("Tidak bisa ambil surl dari link")
            "https://dm.1024tera.com/sharing/link?surl=$surl&clearCache=1"
        }
        requireTeraBox(pageUrl)
        val pageReq = Request.Builder().url(pageUrl)
            .header("User-Agent", UA_PAGE)
            .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
            .apply { if (cookie.isNotEmpty()) header("Cookie", cookie) }
            .build()
        val (html, landed) = scope.withCall(client.newCall(pageReq)) { r ->
            if (!r.isSuccessful) throw IOException("Gagal buka halaman: HTTP ${r.code}")
            r.body?.textCapped(BODY_PARSE_MAX).orEmpty() to r.request.url.toString()
        }
        requireTeraBox(landed)
        val logid = findBetween(html, "dp-logid=", "&").orEmpty()
        val jsToken = findBetween(html, "fn%28%22", "%22%29") ?: throw IOException("jsToken tidak ketemu di halaman")
        val shorturl = extractSurl(landed) ?: throw IOException("surl tidak ketemu")
        val base = "https://dm.1024tera.com"
        val common = "app_id=250528&web=1&channel=dubox&clienttype=0&jsToken=$jsToken&dp-logid=$logid"

        fun field(o: JSONObject, k: String): String = if (o.has(k) && !o.isNull(k)) o.get(k).toString() else ""

        var diag = ""
        val info = try {
            getJson("$base/api/shorturlinfo?$common&shorturl=$shorturl&root=1", referer = clean, cookie = cookie, scope = scope)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            diag = "shorturlinfo: ${e.message}"
            JSONObject()
        }
        var shareid = field(info, "shareid").ifEmpty { field(info, "share_id") }
        var uk = field(info, "uk")
        var sign = field(info, "sign")
        var ts = field(info, "timestamp")
        if (shareid.isEmpty() || uk.isEmpty()) {
            val root = try {
                getJson(
                    "$base/share/list?$common&by=name&order=asc&site_referer=&shorturl=$shorturl&root=1",
                    referer = clean, cookie = cookie, scope = scope,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                diag += " list: ${e.message}"
                JSONObject()
            }
            if (shareid.isEmpty()) shareid = field(root, "shareid").ifEmpty { field(root, "share_id") }
            if (uk.isEmpty()) uk = field(root, "uk")
            if (sign.isEmpty()) sign = field(root, "sign")
            if (ts.isEmpty()) ts = field(root, "timestamp")
            if (shareid.isEmpty() || uk.isEmpty()) {
                throw IOException(
                    "Data share kurang (shareid=${shareid.isNotEmpty()} uk=${uk.isNotEmpty()}) $diag " +
                        "kunci_list=${root.keys().asSequence().joinToString(",")}",
                )
            }
        }
        // v0.35.100: sign dan timestamp tidak ada di balasan API (hanya shareid dan uk); coba ambil dari HTML halaman share
        if (sign.isEmpty()) sign = HTML_SIGN.find(html)?.groupValues?.get(1).orEmpty()
        if (ts.isEmpty()) ts = HTML_TS.find(html)?.groupValues?.get(1).orEmpty()
        val signDiag = if (sign.isEmpty() || ts.isEmpty()) {
            // jejak tanpa nilai rahasia: konteks di sekitar kata "sign" dengan deretan huruf-angka panjang dikaburkan
            val i = html.indexOf("sign", ignoreCase = true)
            val ctx = if (i < 0) "tak_ada_kata_sign" else html.substring(maxOf(0, i - 30), minOf(html.length, i + 60))
                .replace(Regex("[A-Za-z0-9+/=_-]{12,}"), "…").replace('\n', ' ')
            " sign_di_html=[$ctx] html=${html.length}B info_errno=${field(info, "errno")}"
        } else {
            ""
        }

        val headers = mutableMapOf<String, String>("Referer" to clean)
        if (cookie.isNotEmpty()) headers["Cookie"] = cookie
        val errors = mutableListOf<String>()
        for ((qp, type) in hlsTypes(quality, fallback)) {
            val url = "$base/share/streaming?channel=dubox&clienttype=0&web=1&app_id=250528&uk=$uk&shareid=$shareid" +
                "&primaryid=$shareid&type=$type&fid=${file.fsid}&sign=$sign&timestamp=$ts&jsToken=$jsToken&dp-logid=$logid"
            try {
                val req = Request.Builder().url(url)
                    .header("User-Agent", UA_API)
                    .header("Accept", "*/*")
                    .apply { for ((k, v) in headers) header(k, v) }
                    .build()
                val body = scope.withCall(client.newCall(req)) { r ->
                    if (!r.isSuccessful) throw IOException("HTTP ${r.code}")
                    r.body?.textCapped(BODY_PARSE_MAX).orEmpty()
                }
                if (body.trimStart().startsWith("#EXTM3U")) return HlsPlaylist(url, body, headers, qp, type, maxHeight(body))
                errors += "$type: ${body.take(200).replace('\n', ' ')}"
            } catch (e: IOException) {
                scope.check() // dibatalkan: jangan lanjut mencoba jenis berikutnya
                errors += "$type: ${e.message}"
            }
        }
        throw IOException("HLS ditolak (sign=${sign.isNotEmpty()} timestamp=${ts.isNotEmpty()}): ${errors.joinToString(" | ")}$signDiag")
    }

    // ---------- internal ----------

    private fun fetchData(url: String, scope: ExtractScope): ShareInfo {
        requireTeraBox(url)
        val cookie = cookieProvider()

        // halaman HTML -> ambil token
        val pageReq = Request.Builder().url(url)
            .header("User-Agent", UA_PAGE)
            .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
            .apply { if (cookie.isNotEmpty()) header("Cookie", cookie) }
            .build()

        val (html, landedUrl) = scope.withCall(client.newCall(pageReq)) { r ->
            if (!r.isSuccessful) throw IOException("Gagal buka halaman: HTTP ${r.code}")
            r.body?.textCapped(BODY_PARSE_MAX).orEmpty() to r.request.url.toString()
        }
        requireTeraBox(landedUrl) // halaman mendarat di luar TeraBox: jangan teruskan cookie ke panggilan API berikutnya

        val logid = findBetween(html, "dp-logid=", "&")
        val jsToken = findBetween(html, "fn%28%22", "%22%29")
        val shorturl = extractSurl(landedUrl)
        if (shorturl == null || jsToken == null) {
            throw IOException("Gagal ambil token (shorturl/jsToken). Mungkin perlu login cookie.")
        }

        // daftar root
        val rootUrl = "https://dm.1024tera.com/share/list?app_id=250528&web=1&channel=dubox" +
            "&clienttype=0&jsToken=$jsToken&dp-logid=${logid.orEmpty()}&by=name&order=asc" +
            "&site_referer=&shorturl=$shorturl&root=1"
        val root = getJson(rootUrl, referer = url, cookie = cookie, scope = scope)
        // balasan tanpa field errno tapi berisi errmsg "need verify" = TeraBox minta verifikasi
        if (!root.has("errno") && root.optString("errmsg").contains("verify", ignoreCase = true)) {
            throw VerifyException("Perlu verifikasi: code=${root.optInt("code", 0)} errmsg=${root.optString("errmsg")}")
        }
        val errno = root.optInt("errno", -1)
        if (errno != 0) {
            // diagnosa: errno=-1 bisa berarti field errno tidak ada di balasan (default), bukan kode asli
            throw IOException(
                "API error: errno=$errno (ada_field_errno=${root.has("errno")}) " +
                    "surl=$shorturl halaman=${landedUrl.take(120)} balasan=${root.toString().take(250)}",
            )
        }

        val title = root.optString("title", "")
        val files = mutableListOf<RemoteFile>()
        val stats = Stats()
        collect(root.optJSONArrayOrEmpty("list"), shorturl, jsToken, logid, cookie, files, stats, scope = scope)

        val debug = "[item=${stats.items}, folder=${stats.dirs}, tanpa dlink=${stats.noDlink}, " +
            "field=${stats.firstKeys}, error folder=${stats.dirErrors}, cookie=${cookie.isNotEmpty()}]"
        return ShareInfo(title = title, files = files, debug = debug)
    }

    /** Telusuri item; folder dibuka rekursif, file dikumpulkan lengkap dengan path-nya. */
    private fun collect(
        items: org.json.JSONArray,
        shorturl: String,
        jsToken: String,
        logid: String?,
        cookie: String,
        out: MutableList<RemoteFile>,
        stats: Stats,
        depth: Int = 0,
        scope: ExtractScope,
    ) {
        for (i in 0 until items.length()) {
            scope.check() // v0.36.119: penelusuran folder berhenti di sela item juga, bukan hanya saat call berikutnya
            if (stats.truncated) return
            val node = items.optJSONObject(i) ?: continue
            val path = node.optString("path", "")
            stats.items++
            if (stats.firstKeys.isEmpty()) {
                stats.firstKeys = node.keys().asSequence().joinToString(",")
            }

            if (node.optString("isdir", "0") == "1") {
                if (depth >= TB_MAX_DIR_DEPTH || stats.seenDirs.size >= TB_MAX_DIRS || !stats.seenDirs.add(path)) {
                    stats.dirErrors += "folder dilewati (batas atau berulang)"
                    continue
                }
                stats.dirs++
                try {
                    val dirUrl = "https://dm.1024tera.com/share/list?app_id=250528&web=1&channel=dubox" +
                        "&clienttype=0&jsToken=$jsToken&dp-logid=${logid.orEmpty()}&by=name&order=asc" +
                        "&site_referer=https%3A%2F%2Fwww.1024tera.com%2F&shorturl=$shorturl" +
                        "&dir=${URLEncoder.encode(path, "UTF-8")}&root=0"
                    val resp = getJson(dirUrl, referer = null, cookie = cookie, scope = scope)
                    val errno = resp.optInt("errno", -1)
                    if (errno == 0) {
                        collect(resp.optJSONArrayOrEmpty("list"), shorturl, jsToken, logid, cookie, out, stats, depth + 1, scope)
                    } else {
                        stats.dirErrors += "errno=$errno"
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // satu folder gagal jangan menggagalkan semuanya
                    stats.dirErrors += (e.message ?: "error")
                }
                continue
            }

            val dlink = node.optString("dlink", "")
            if (dlink.isEmpty()) {
                stats.noDlink++
                continue
            }
            if (out.size >= TB_MAX_FILES) {
                stats.dirErrors += "daftar dipotong di $TB_MAX_FILES file"
                stats.truncated = true
                return
            }
            out += RemoteFile(
                path = path,
                name = node.optString("server_filename", path.substringAfterLast('/')),
                size = node.optString("size", "0").toLongOrNull() ?: 0L,
                dlink = dlink,
                thumb = node.optJSONObject("thumbs")?.let { t ->
                    t.optString("url2").ifEmpty { t.optString("url3") }.ifEmpty { t.optString("url1") }
                }.orEmpty(),
                fsid = node.optString("fs_id", ""),
            )
        }
    }

    private fun followRedirects(url: String, depth: Int, scope: ExtractScope): String {
        if (depth >= 5) return url
        return try {
            // cookie hanya untuk host TeraBox: lompatan redirect ke host lain tidak boleh membawanya
            val cookie = if (isTeraBoxHost(url.toHttpUrlOrNull()?.host.orEmpty())) cookieProvider() else ""
            val req = Request.Builder().url(url)
                .header("User-Agent", UA_PAGE)
                .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                .apply { if (cookie.isNotEmpty()) header("Cookie", cookie) }
                .build()
            scope.withCall(noRedirectClient.newCall(req)) { r ->
                val loc = r.header("Location")
                if (r.isRedirect && !loc.isNullOrEmpty()) {
                    // Location bisa relatif
                    val next = r.request.url.resolve(loc)?.toString() ?: loc
                    followRedirects(next, depth + 1, scope)
                } else url
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            scope.check() // call diputus karena dibatalkan: jangan pura-pura redirect selesai
            url
        }
    }

    private fun getJson(url: String, referer: String?, cookie: String, scope: ExtractScope): JSONObject {
        val req = Request.Builder().url(url)
            .header("User-Agent", UA_API)
            .header("Accept", "application/json, text/plain, */*")
            .apply {
                if (referer != null) header("Referer", referer)
                if (cookie.isNotEmpty()) header("Cookie", cookie)
            }
            .build()
        return scope.withCall(client.newCall(req)) { r ->
            if (!r.isSuccessful) throw IOException("HTTP ${r.code}")
            JSONObject(r.body?.textCapped(BODY_PARSE_MAX).orEmpty())
        }
    }

    // ---------- util (port dari StringUtils / UrlValidator) ----------

    companion object {
        /** Koneksi paling banyak per file kalau opt-in menyala; sama dengan batas atas pilihan [Prefs.parallelCount]. */
        private const val PARALLEL_MAX = 6

        private const val UA_PAGE =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) " +
                "Chrome/138.0.0.0 Safari/537.36"
        // sama persis dengan UA halaman dan WebView login: verifikasi TeraBox bisa terikat ke UA
        private const val UA_API = UA_PAGE

        private val HOSTS = listOf(
            "mirrobox.com", "nephobox.com", "freeterabox.com", "1024tera.com", "4funbox.co",
            "4funbox.com", "terabox.app", "terabox.com", "1024tera.co", "momerybox.com",
            "teraboxapp.com", "tibibox.com", "teraboxlink.com", "terasharelink.com",
            "terafileshare.com", "teraboxshare.com", "terabox.club", "teraboxurl.com",
            "terasharefile.com", "terabox.fun", "gibibox.com", "terabox1024.com", "1024terabox.com",
        )

        /** Cookie hanya boleh menyentuh host TeraBox: alamat (hasil redirect) di luar itu ditolak. */
        fun requireTeraBox(url: String) {
            if (!isTeraBoxHost(url.toHttpUrlOrNull()?.host.orEmpty())) throw IOException("Link dialihkan ke luar TeraBox, dibatalkan")
        }

        /** [host] persis salah satu domain TeraBox atau subdomainnya ("terabox.com.evil.example" dan "evil.example/?x=terabox.com" bukan). */
        fun isTeraBoxHost(host: String): Boolean {
            val h = host.lowercase().trimEnd('.')
            return h.isNotEmpty() && HOSTS.any { h == it || h.endsWith(".$it") }
        }

        fun isValidTeraBoxUrl(url: String): Boolean {
            val t = url.trim()
            if (t.isEmpty()) return false
            // link tanpa skema ("terabox.com/s/1abc") tetap diterima seperti sebelumnya
            val u = (if (t.contains("://")) t else "https://$t").toHttpUrlOrNull() ?: return false
            return isTeraBoxHost(u.host)
        }

        fun findBetween(data: String, first: String, last: String): String? {
            val s = data.indexOf(first)
            if (s == -1) return null
            val start = s + first.length
            val e = data.indexOf(last, start)
            return if (e == -1) null else data.substring(start, e)
        }

        // v0.35.100: sign dan timestamp share di HTML halaman (bentuk biasa atau ber-escape dalam string JSON)
        private val HTML_SIGN = Regex("sign\\\\?\"\\s*:\\s*\\\\?\"([A-Za-z0-9+/=_-]{8,})")
        private val HTML_TS = Regex("timestamp\\\\?\"\\s*:\\s*\\\\?\"?(\\d{9,})")

        private val QUERY_SURL = Regex("[?&]surl=([A-Za-z0-9_-]+)")
        private val PATH_SURL = Regex("/s/([A-Za-z0-9_-]+)")
        private val BARE = Regex("([A-Za-z0-9_-]+)")

        fun extractSurl(input: String): String? {
            var url = input.trim()
            if (url.startsWith("1")) url = url.substring(1)

            QUERY_SURL.find(url)?.let { return it.groupValues[1] }

            PATH_SURL.find(url)?.let { return it.groupValues[1].removePrefix("1") }

            // v0.36.108: kode polos ("1AbC..." atau "AbC...?pwd=1") diterima, tapi bukan awalan alamat: "https://evil.example"
            // dulu menghasilkan surl "https", dan "terabox.com/x" menghasilkan "terabox" (identitas .part berbagai link bertabrakan)
            if (!url.contains("://")) {
                BARE.find(url)?.let { m ->
                    val next = url.getOrNull(m.range.last + 1)
                    if (m.range.first == 0 && (next == null || next == '?' || next == '&' || next == '#' || next.isWhitespace())) {
                        return m.groupValues[1].removePrefix("1")
                    }
                }
            }
            return null
        }
    }
}

private fun JSONObject.optJSONArrayOrEmpty(name: String): org.json.JSONArray =
    optJSONArray(name) ?: org.json.JSONArray()
