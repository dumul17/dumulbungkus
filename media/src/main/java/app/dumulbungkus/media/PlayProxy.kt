package app.dumulbungkus.media

import android.net.Uri
import android.util.Log
import app.dumulbungkus.core.HttpClients
import app.dumulbungkus.core.RequestSpec
import app.dumulbungkus.core.BODY_PARSE_MAX
import app.dumulbungkus.core.BodyVerdict
import app.dumulbungkus.core.DownloadSource
import app.dumulbungkus.core.ExtractScope
import app.dumulbungkus.core.HlsPlaylist
import app.dumulbungkus.core.PrivateNet
import app.dumulbungkus.core.ProbeReading
import app.dumulbungkus.core.SourcePlan
import app.dumulbungkus.core.textCapped
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.BufferedInputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLEncoder
import java.security.SecureRandom
import java.util.concurrent.Executors
import java.util.concurrent.Semaphore
import java.util.concurrent.atomic.AtomicInteger

/**
 * v0.35.98: proxy HTTP mini di 127.0.0.1 untuk memutar video lewat pemutar luar. Pemutar hanya melihat alamat lokal
 * biasa; permintaan ke server (User-Agent browser, Cookie, header Range) dibuat di sini, persis seperti pengunduh.
 * Satu sesi pada satu waktu (memutar yang baru menutup yang lama); sesi berhenti sendiri kalau menganggur.
 * Tanpa library baru. Alamat lokal diberi token acak supaya app lain di HP tidak bisa ikut memakainya.
 *
 * v0.35.99: sesi HLS ([startHls]): playlist M3U8 dari TeraBox ditulis ulang supaya semua segmen dan playlist anak
 * lewat proxy ini juga (pemutar tidak perlu header apa pun).
 */
object PlayProxy {
    private val UA = ProbeReading.UA_WINDOWS
    private const val IDLE_MS = 15 * 60_000L
    private const val HLS_REFRESH_MS = 8 * 60_000L
    private const val BUF = 64 * 1024
    private const val MAX_KONEKSI = 32 // v0.36.827
    private const val HEAD_MS = 10_000L
    private const val HLS_ULANG_MS = 30_000L

    private val client: OkHttpClient by lazy {
        // v0.36.643: pemegang token tidak boleh menjangkau jaringan lokal lewat proxy, termasuk lewat redirect
        HttpClients.of(HttpClients.Preset.PLAY)
    }

    private var current: Session? = null

    /**
     * Mulai sesi untuk satu file. [first] = alamat yang sudah didapat; [refresh] = hitung ulang alamat (dipakai kalau
     * semuanya gagal, mis. link bertanda tangan kedaluwarsa). Mengembalikan alamat lokal, atau null kalau gagal mulai.
     */
    @Synchronized
    fun start(first: List<DownloadSource>, refresh: () -> List<DownloadSource>, name: String, mime: String): String? {
        current?.stop()
        current = null
        return try {
            val s = Session(first, refresh, mime, null, null)
            current = s
            s.begin()
            val file = URLEncoder.encode(name, "UTF-8").replace("+", "%20")
            "http://127.0.0.1:${s.port}/${s.token}/$file"
        } catch (_: Exception) {
            current = null
            null
        }
    }

    /**
     * v0.35.99: sesi HLS. [first] = playlist yang sudah didapat; [refresh] = ambil lagi (link bertanda tangan kedaluwarsa).
     * v0.36.119: [refresh] menerima [ExtractScope] milik sesi ini; sesi berhenti (diganti sesi baru, menganggur)
     * membatalkannya, jadi refresh yang sedang jalan diputus dan tidak menggantung utas proxy. Scope ini terpisah
     * dari scope ambilan pertama di pemanggil: membatalkan yang satu tidak membunuh yang lain.
     */
    @Synchronized
    fun startHls(first: HlsPlaylist, refresh: (ExtractScope) -> HlsPlaylist): String? {
        current?.stop()
        current = null
        return try {
            val s = Session(emptyList(), { emptyList() }, "video/mp2t", first, refresh)
            current = s
            s.begin()
            "http://127.0.0.1:${s.port}/${s.token}/index.m3u8"
        } catch (_: Exception) {
            current = null
            null
        }
    }


    // Batch refactor 1: fungsi murni sesi diangkat apa adanya supaya bisa dikarakterisasi test.
    internal fun hostOf(url: String): String? = try { url.toHttpUrl().host } catch (_: Exception) { null }

    /** Tulis ulang playlist: setiap alamat (relatif atau absolut) menjadi alamat proxy ini. */
    internal fun rewrite(text: String, baseUrl: String, route: (String, String) -> String): String {
        val base = try { baseUrl.toHttpUrl() } catch (_: Exception) { null }
        fun abs(ref: String): String = base?.resolve(ref.trim())?.toString() ?: ref.trim()
        val uriAttr = Regex("URI=\"([^\"]+)\"")
        val sb = StringBuilder()
        var nextIsPlaylist = false
        for (raw in text.lines()) {
            val line = raw.trimEnd('\r')
            when {
                line.startsWith("#EXT-X-STREAM-INF") -> {
                    nextIsPlaylist = true
                    sb.append(line)
                }
                line.startsWith("#") -> {
                    val kind = if (line.startsWith("#EXT-X-MEDIA") || line.startsWith("#EXT-X-I-FRAME")) "p" else "s"
                    sb.append(uriAttr.replace(line) { m -> "URI=\"" + route(kind, abs(m.groupValues[1])) + "\"" })
                }
                line.isBlank() -> sb.append(line)
                else -> {
                    val a = abs(line)
                    val kind = if (nextIsPlaylist || a.substringBefore('?').endsWith(".m3u8")) "p" else "s"
                    sb.append(route(kind, a))
                    nextIsPlaylist = false
                }
            }
            sb.append('\n')
        }
        return sb.toString()
    }

    internal fun playlistReply(out: OutputStream, text: String, head: Boolean) {
        val bytes = text.toByteArray(Charsets.UTF_8)
        out.write(
            ("HTTP/1.1 200 OK\r\nContent-Type: application/vnd.apple.mpegurl\r\n" +
                "Content-Length: ${bytes.size}\r\nConnection: close\r\n\r\n").toByteArray(Charsets.ISO_8859_1),
        )
        if (!head) out.write(bytes)
        out.flush()
    }

    internal fun readHead(input: InputStream): String? {
        val sb = StringBuilder()
        // v0.36.827: batas waktu total, supaya header yang menetes tidak menahan utas
        val tenggat = System.currentTimeMillis() + HEAD_MS
        while (sb.length < 16 * 1024 && System.currentTimeMillis() < tenggat) {
            val b = input.read()
            if (b < 0) return null
            sb.append(b.toChar())
            if (sb.length >= 4 && sb.endsWith("\r\n\r\n")) return sb.toString()
        }
        return null
    }

    internal fun reply(out: OutputStream, status: String) {
        out.write("HTTP/1.1 $status\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray(Charsets.ISO_8859_1))
        out.flush()
    }

    private class Session(
        sources: List<DownloadSource>,
        private val refresh: () -> List<DownloadSource>,
        private val mime: String,
        hls: HlsPlaylist?,
        private val hlsRefresh: ((ExtractScope) -> HlsPlaylist)?,
    ) {
        private val server = ServerSocket(0, 16, InetAddress.getByName("127.0.0.1"))
        val port: Int get() = server.localPort
        val token: String = run {
            val b = ByteArray(12)
            SecureRandom().nextBytes(b)
            b.joinToString("") { "%02x".format(it) }
        }

        @Volatile private var srcs: List<DownloadSource> = sources
        @Volatile private var hlsCur: HlsPlaylist? = hls
        @Volatile private var hlsAt = System.currentTimeMillis()
        @Volatile private var last = System.currentTimeMillis()
        @Volatile private var stopped = false
        private val hlsScope = ExtractScope() // v0.36.119: milik sesi ini, untuk refresh playlist saja
        // v0.36.643: allowlist alamat persis yang dirujuk playlist yang ditulis ulang sesi ini.
        // Token saja tidak lagi cukup untuk meminta URL pilihan pemutar.
        private val allowed = LinkedHashSet<String>()
        private val active = AtomicInteger(0)
        private val reqCount = AtomicInteger(0)
        private val slot = Semaphore(MAX_KONEKSI)
        private val pool = Executors.newCachedThreadPool { r -> Thread(r, "PlayProxy").apply { isDaemon = true } }

        fun begin() {
            pool.execute { acceptLoop() }
            pool.execute { idleLoop() }
        }

        fun stop() {
            stopped = true
            hlsScope.cancel() // v0.36.119: refresh playlist yang sedang jalan diputus, bukan ditunggu timeout-nya
            try { server.close() } catch (_: IOException) {}
            pool.shutdownNow()
        }

        private fun acceptLoop() {
            while (!stopped) {
                val sock = try { server.accept() } catch (_: IOException) { break }
                if (!slot.tryAcquire()) {
                    try { sock.close() } catch (_: IOException) {}
                    continue
                }
                try {
                    pool.execute {
                        try { handle(sock) } finally { slot.release() }
                    }
                } catch (_: Exception) {
                    slot.release()
                    try { sock.close() } catch (_: IOException) {}
                }
            }
        }

        private fun idleLoop() {
            while (!stopped) {
                try { Thread.sleep(30_000) } catch (_: InterruptedException) { return }
                if (active.get() == 0 && System.currentTimeMillis() - last > IDLE_MS) {
                    synchronized(PlayProxy) { if (current === this) current = null }
                    stop()
                    return
                }
            }
        }

        private fun handle(sock: Socket) {
            active.incrementAndGet()
            try {
                sock.soTimeout = 30_000
                serve(sock)
            } catch (e: Exception) {
                // pemutar menutup koneksi (seek, tutup): wajar; v0.35.102: tetap dicatat singkat untuk diagnosa HLS
                if (hlsCur != null) Log.i("BungkusHls", "koneksi putus: ${e.javaClass.simpleName} ${e.message?.take(60)}")
            } finally {
                active.decrementAndGet()
                last = System.currentTimeMillis()
                try { sock.close() } catch (_: IOException) {}
            }
        }

        private fun serve(sock: Socket) {
            val input = BufferedInputStream(sock.getInputStream())
            val out = sock.getOutputStream()
            val head = readHead(input) ?: return
            val lines = head.split("\r\n")
            val first = lines[0].split(" ")
            if (first.size < 2) return
            val method = first[0]
            if (!first[1].startsWith("/$token/")) {
                if (hlsCur != null) Log.w("BungkusHls", "404 jalur salah: ${first[1].substringBefore('?').take(40)}")
                reply(out, "404 Not Found")
                return
            }
            if (method != "GET" && method != "HEAD") {
                if (hlsCur != null) Log.w("BungkusHls", "405 metode $method")
                reply(out, "405 Method Not Allowed")
                return
            }
            var range: String? = null
            var ua = ""
            for (l in lines.drop(1)) {
                val i = l.indexOf(':')
                if (i > 0 && l.substring(0, i).trim().equals("range", ignoreCase = true)) range = l.substring(i + 1).trim()
                if (i > 0 && l.substring(0, i).trim().equals("user-agent", ignoreCase = true)) ua = l.substring(i + 1).trim()
            }
            if (hlsCur != null) {
                // permintaan pertama (dan semua non-segmen) dicatat lengkap dengan User-Agent pemutar; segmen hanya 5 pertama
                val kind = first[1].removePrefix("/$token/").substringBefore('?').take(12)
                if (kind != "s" || reqCount.incrementAndGet() <= 5) {
                    Log.i("BungkusHls", "req $method $kind range=$range ua=${ua.take(60)}")
                }
            }
            last = System.currentTimeMillis()
            val isHead = method == "HEAD"
            if (hlsCur != null) {
                serveHls(out, first[1].removePrefix("/$token/"), range, isHead)
                return
            }
            val resp = openUpstream(range, isHead)
            if (resp == null) {
                reply(out, "502 Bad Gateway")
                return
            }
            resp.use { r -> writeResponse(out, r, isHead) }
        }

        /** Tulis status, header, dan isi balasan server ke pemutar. */
        private fun writeResponse(out: OutputStream, r: Response, head: Boolean, ctOverride: String? = null) {
            val ct = ctOverride ?: r.header("Content-Type")
                ?.takeIf { it.isNotBlank() && !it.startsWith("application/octet-stream", ignoreCase = true) }
                ?: mime
            val sb = StringBuilder("HTTP/1.1 ${r.code} ${if (r.code == 206) "Partial Content" else if (r.code == 416) "Range Not Satisfiable" else "OK"}\r\n")
            sb.append("Content-Type: ").append(ct).append("\r\n")
            r.header("Content-Length")?.let { sb.append("Content-Length: ").append(it).append("\r\n") }
            r.header("Content-Range")?.let { sb.append("Content-Range: ").append(it).append("\r\n") }
            sb.append("Accept-Ranges: bytes\r\nConnection: close\r\n\r\n")
            out.write(sb.toString().toByteArray(Charsets.ISO_8859_1))
            out.flush()
            if (head) return
            val body = r.body ?: return
            val buf = ByteArray(BUF)
            body.byteStream().use { ins ->
                while (true) {
                    val n = ins.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                    last = System.currentTimeMillis()
                }
            }
            out.flush()
        }

        // ---------- HLS (v0.35.99) ----------

        @Synchronized // v0.36.827: satu refresh pada satu waktu
        private fun currentHls(): HlsPlaylist? {
            val cur = hlsCur ?: return null
            val ref = hlsRefresh
            if (ref != null && System.currentTimeMillis() - hlsAt > HLS_REFRESH_MS) {
                try {
                    hlsCur = ref(hlsScope)
                    hlsAt = System.currentTimeMillis()
                } catch (_: Exception) {
                    // pakai yang lama; kalau memang kedaluwarsa, permintaan berikutnya gagal dan pemutar berhenti
                    hlsAt = System.currentTimeMillis() - HLS_REFRESH_MS + HLS_ULANG_MS // coba lagi nanti, bukan tiap permintaan
                }
            }
            return hlsCur ?: cur
        }

        private fun serveHls(out: OutputStream, rest: String, range: String?, head: Boolean) {
            val h = currentHls() ?: run { reply(out, "502 Bad Gateway"); return }
            if (rest.startsWith("index.m3u8")) {
                val firstRef = h.text.lines().map { it.trim() }.firstOrNull { it.isNotEmpty() && !it.startsWith("#") }
                Log.i("BungkusHls", "index.m3u8 diminta: ${h.text.length}B, ref pertama=${firstRef?.substringBefore('?')?.take(90)}")
                playlistReply(out, PlaylistSession.open(h.text, h.url, h.owned.owner ?: h.url).rewriteAll(::route), head)
                return
            }
            val u = Uri.parse("http://x/$rest").getQueryParameter("u")
            if (u == null || !(u.startsWith("https://") || u.startsWith("http://"))) {
                reply(out, "400 Bad Request")
                return
            }
            val host = hostOf(u)
            val listed = synchronized(allowed) { u in allowed }
            if (!listed || host == null || PrivateNet.isPrivateHost(host)) {
                reply(out, "403 Forbidden")
                return
            }
            if (rest.startsWith("p?")) {
                // playlist anak (kualitas, audio): ambil lalu tulis ulang seperti playlist utama
                val r = try {
                    call(DownloadSource("hls", u, h.owned.forUrl(u)), null, false)
                } catch (e: IOException) {
                    Log.w("BungkusHls", "playlist anak galat host=${hostOf(u)}: ${e.message}")
                    null
                }
                var finalUrl: String = u // u sudah lolos cek null di atas; tanpa tipe eksplisit inferensinya String?
                val text = r?.use {
                    if (!it.isSuccessful) Log.w("BungkusHls", "playlist anak HTTP ${it.code} host=${hostOf(u)}")
                    finalUrl = it.request.url.toString() // v0.36.643: relatif anak dari alamat final redirect
                    if (it.isSuccessful) it.body?.textCapped(BODY_PARSE_MAX).orEmpty() else ""
                }.orEmpty()
                if (!text.trimStart().startsWith("#EXTM3U")) {
                    reply(out, "502 Bad Gateway")
                    return
                }
                playlistReply(out, PlaylistSession.open(text, finalUrl, h.owned.owner ?: finalUrl).rewriteAll(::route), head)
                return
            }
            // segmen atau kunci: diteruskan apa adanya (Range ikut)
            // v0.36.643: kebijakan sama dengan pengunduh: rahasia hanya se-situs playlist, Referer/UA tetap lintas host
            val segHeaders = h.owned.forUrl(u) // v0.36.646: dari pemilik asal, anak B tidak menghapus cookie untuk segmen yang kembali ke A
            val r = try {
                call(DownloadSource("seg", u, segHeaders), range, head)
            } catch (e: IOException) {
                Log.w("BungkusHls", "segmen galat host=${hostOf(u)}: ${e.message}")
                null
            }
            if (r == null) {
                reply(out, "502 Bad Gateway")
                return
            }
            r.use {
                // v0.36.650 r2: segmen/kunci yang dibalas halaman web (login/challenge 200
                // text/html) tidak diteruskan ke pemutar; 502 terang lebih jujur daripada
                // pemutar menelan HTML sebagai segmen. Segmen samaran .html berisi byte
                // media tetap diteruskan, labelnya diganti mime sesi supaya pemutar tidak
                // menolak dari Content-Type. HEAD tidak diintip (badannya kosong).
                val htmlLabel = BodyVerdict.mimePersisHtml(it.header("Content-Type"))
                val page = !head && it.code in 200..299 && htmlLabel && it.body != null && try {
                    BodyVerdict.classify(it.code, it.header("Content-Type"), peek = { it.peekBody(512).bytes() }, konteks = BodyVerdict.Konteks.PLAY) == BodyVerdict.Halaman
                } catch (_: IOException) {
                    true // badan putus saat diintip: 502 terang, bukan diteruskan setengah
                }
                if (page) {
                    Log.w("BungkusHls", "segmen dibalas halaman web host=${hostOf(u)}")
                    reply(out, "502 Bad Gateway")
                } else if (it.code in 200..299 || it.code == 416) {
                    writeResponse(out, it, head, ctOverride = if (htmlLabel) mime else null)
                } else {
                    Log.w("BungkusHls", "segmen HTTP ${it.code} host=${hostOf(u)} header=${segHeaders.isNotEmpty()} range=$range")
                    reply(out, "502 Bad Gateway")
                }
            }
        }

        private fun route(kind: String, abs: String): String {
            synchronized(allowed) {
                allowed.add(abs)
                while (allowed.size > 20_000) allowed.remove(allowed.first()) // sesi live panjang: yang tertua gugur
            }
            return "http://127.0.0.1:$port/$token/$kind?u=${URLEncoder.encode(abs, "UTF-8")}"
        }

        // ---------- file biasa ----------

        /** Buka alamat dari server: coba tiap sumber berurutan; kalau semua gagal, hitung ulang alamat sekali lalu ulangi. */
        private fun openUpstream(range: String?, head: Boolean): Response? {
            var list = srcs
            for (attempt in 0..1) {
                for (src in list) {
                    val r = try { call(src, range, head) } catch (_: IOException) { null } ?: continue
                    val html = BodyVerdict.classify(r.code, r.header("Content-Type"), konteks = BodyVerdict.Konteks.PLAY_PLAIN) == BodyVerdict.Halaman
                    if (r.code == 416 || (r.code in 200..299 && !html)) {
                        srcs = listOf(src) + list.filter { it !== src }
                        return r
                    }
                    r.close()
                }
                if (SourcePlan.putarBolehRefresh(attempt)) {
                    list = try { refresh() } catch (_: Exception) { emptyList() }
                    if (list.isEmpty()) return null
                    srcs = list
                }
            }
            return null
        }

        private fun call(src: DownloadSource, range: String?, head: Boolean): Response {
            // identity sebelum owned: header sumber boleh menimpanya (perilaku lama PlayProxy)
            val req = RequestSpec(src.url, UA, src.headers, identity = RequestSpec.Identity.BEFORE_OWNED, range = range, head = head).build()
            return client.newCall(req).execute()
        }

    }
}
