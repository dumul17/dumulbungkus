package app.dumulbungkus

import app.dumulbungkus.core.DownloadSource
import app.dumulbungkus.core.RemoteFile
import app.dumulbungkus.core.ShareInfo
import app.dumulbungkus.core.ExtractScope
import app.dumulbungkus.extract.Extractor
import app.dumulbungkus.core.HeadProbe
import java.io.BufferedOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/**
 * v0.36.191 (Fase 3, harness engine): perkakas test untuk [ZipDownloader] lawan server HTTP lokal palsu. Dipakai
 * [ZipDownloaderEngineTest].
 *
 * v0.36.192: dibangun di atas [ServerSocket] biasa, bukan `com.sun.net.httpserver`: Kotlin di unit test Android tidak melihat
 * paket `com.sun.*` (Unresolved reference 'sun'). Satu koneksi = satu permintaan (`Connection: close`), hanya GET.
 */

/** Satu permintaan yang diterima server palsu: [nth] = urutan ke-berapa untuk [path] (kunci route) itu (mulai 1). */
class Hit(val path: String, val range: String?, val nth: Int, val ifRange: String? = null)

/** Satu permintaan masuk beserta jalan untuk menjawabnya. */
class Exchange(private val socket: Socket, val path: String, private val headers: Map<String, String>) {
    private val out = BufferedOutputStream(socket.getOutputStream(), 64 * 1024)

    fun header(name: String): String? = headers[name.lowercase()]

    /** Tulis status dan header, lalu kembalikan aliran badan. [contentLength] dijanjikan ke klien (boleh lebih dari yang nanti ditulis). */
    fun begin(code: Int, contentLength: Long, vararg extra: Pair<String, String>): OutputStream {
        val sb = StringBuilder("HTTP/1.1 $code ${reason(code)}\r\n")
        sb.append("Content-Length: ").append(contentLength).append("\r\n")
        sb.append("Connection: close\r\n")
        for ((k, v) in extra) sb.append(k).append(": ").append(v).append("\r\n")
        sb.append("\r\n")
        out.write(sb.toString().toByteArray(Charsets.ISO_8859_1))
        return out
    }

    fun flush() {
        out.flush()
    }

    /** v0.36.592: mulai balasan chunked (tanpa Content-Length); badan ditulis per [chunk], ditutup [endChunks]. */
    fun beginChunked(code: Int, vararg extra: Pair<String, String>) {
        val sb = StringBuilder("HTTP/1.1 $code ${reason(code)}\r\n")
        sb.append("Transfer-Encoding: chunked\r\n")
        sb.append("Connection: close\r\n")
        for ((k, v) in extra) sb.append(k).append(": ").append(v).append("\r\n")
        sb.append("\r\n")
        out.write(sb.toString().toByteArray(Charsets.ISO_8859_1))
    }

    fun chunk(data: ByteArray, off: Int, len: Int) {
        if (len <= 0) return
        out.write((len.toString(16) + "\r\n").toByteArray(Charsets.ISO_8859_1))
        out.write(data, off, len)
        out.write("\r\n".toByteArray(Charsets.ISO_8859_1))
    }

    /** Terminator chunked: klien melihat EOF bersih di titik ini, berapa pun isi sebenarnya. */
    fun endChunks() {
        out.write("0\r\n\r\n".toByteArray(Charsets.ISO_8859_1))
        out.flush()
    }

    /** Putuskan koneksi sekarang (byte yang sudah di-[flush] tetap sampai ke klien, sisanya tidak). */
    fun drop() {
        try {
            out.flush()
        } catch (_: Throwable) {
        }
        socket.close()
    }

    private fun reason(code: Int): String = when (code) {
        200 -> "OK"
        206 -> "Partial Content"
        403 -> "Forbidden"
        404 -> "Not Found"
        500 -> "Internal Server Error"
        else -> "Status"
    }
}

class FakeServer : AutoCloseable {
    private val serverSocket = ServerSocket(0, 50, InetAddress.getLoopbackAddress())
    private val pool: ExecutorService = Executors.newCachedThreadPool()
    private val routes = ConcurrentHashMap<String, (Exchange, Int) -> Unit>()
    private val counters = ConcurrentHashMap<String, AtomicInteger>()

    /** Semua permintaan yang cocok dengan sebuah route, urut kedatangan. */
    val hits = CopyOnWriteArrayList<Hit>()

    init {
        pool.execute {
            try {
                while (true) {
                    val s = serverSocket.accept()
                    pool.execute { handle(s) }
                }
            } catch (_: Throwable) {
                // serverSocket ditutup oleh close()
            }
        }
    }

    val base: String get() = "http://127.0.0.1:${serverSocket.localPort}"

    /**
     * Pasang penangan untuk [path] (cocok awalan, route terpanjang menang, jadi pakai nama berbeda-beda). [handler] menerima
     * permintaan dan urutannya ke path itu. Galat di penangan (mis. klien memutus di tengah) ditelan: itu bagian dari skenario.
     */
    fun route(path: String, handler: (Exchange, Int) -> Unit) {
        routes[path] = handler
    }

    fun hitsOn(path: String): List<Hit> = hits.filter { it.path == path }

    private fun readHead(input: InputStream): String? {
        val sb = StringBuilder()
        while (sb.length < 16 * 1024) {
            val b = input.read()
            if (b == -1) return null
            sb.append(b.toChar())
            if (sb.length >= 4 && sb.endsWith("\r\n\r\n")) return sb.toString()
        }
        return null
    }

    private fun handle(s: Socket) {
        try {
            s.soTimeout = 30_000
            val head = readHead(s.getInputStream()) ?: return
            val lines = head.split("\r\n")
            val rawPath = lines[0].split(" ").getOrElse(1) { "/" }.substringBefore('?')
            val headers = HashMap<String, String>()
            for (l in lines.drop(1)) {
                val i = l.indexOf(':')
                if (i > 0) headers[l.substring(0, i).trim().lowercase()] = l.substring(i + 1).trim()
            }
            val ex = Exchange(s, rawPath, headers)
            val key = routes.keys.filter { rawPath.startsWith(it) }.maxByOrNull { it.length }
            if (key == null) {
                ex.begin(404, 0)
                ex.flush()
                return
            }
            val n = counters.computeIfAbsent(key) { AtomicInteger() }.incrementAndGet()
            hits += Hit(key, headers["range"], n, headers["if-range"])
            routes.getValue(key)(ex, n)
            ex.flush()
        } catch (_: Throwable) {
        } finally {
            try {
                s.close()
            } catch (_: Throwable) {
            }
        }
    }

    override fun close() {
        try {
            serverSocket.close()
        } catch (_: Throwable) {
        }
        pool.shutdownNow()
    }

    companion object {
        private val RANGE = Regex("""bytes=(\d+)-(\d*)""")

        /** Isi uji yang bisa dibangkitkan ulang dari [seed]: beda seed = beda isi, jadi file tertukar langsung ketahuan. */
        fun pattern(size: Int, seed: Int): ByteArray =
            ByteArray(size) { ((it * 31 + seed * 7 + (it ushr 8)) and 0xFF).toByte() }

        /** Jawab seperti server file biasa: 206 untuk `Range: bytes=a-[b]` (kalau [honorRange]), selain itu 200 penuh. */
        fun serveData(ex: Exchange, data: ByteArray, honorRange: Boolean = true) {
            val h = ex.header("Range")
            val m = if (honorRange && h != null) RANGE.matchEntire(h.trim()) else null
            if (m == null) {
                val o = ex.begin(200, data.size.toLong(), "Content-Type" to "application/octet-stream")
                o.write(data)
                o.flush()
                return
            }
            val a = m.groupValues[1].toInt()
            val b = (m.groupValues[2].toIntOrNull() ?: (data.size - 1)).coerceAtMost(data.size - 1)
            val o = ex.begin(
                206,
                (b - a + 1).toLong(),
                "Content-Type" to "application/octet-stream",
                "Content-Range" to "bytes $a-$b/${data.size}",
            )
            o.write(data, a, b - a + 1)
            o.flush()
        }

        /** Janjikan seluruh [data] (Content-Length penuh) tapi putus setelah [cutAt] byte: klien melihat koneksi mati di tengah badan. */
        fun serveCut(ex: Exchange, data: ByteArray, cutAt: Int) {
            val o = ex.begin(200, data.size.toLong(), "Content-Type" to "application/octet-stream")
            o.write(data, 0, cutAt)
            o.flush()
            ex.drop()
        }

        /** v0.36.592: kirim [len] byte pertama [data] sebagai chunked lalu terminator (EOF bersih, tanpa Content-Length). */
        fun serveChunked(ex: Exchange, data: ByteArray, len: Int = data.size, vararg extra: Pair<String, String>) {
            ex.beginChunked(200, "Content-Type" to "application/octet-stream", *extra)
            var off = 0
            while (off < len) {
                val n = minOf(64 * 1024, len - off)
                ex.chunk(data, off, n)
                off += n
            }
            ex.endChunks()
        }

        /** v0.36.645: chunked tanpa terminator lalu putus: klien melihat galat transport, bukan EOF bersih. */
        fun serveChunkedCut(ex: Exchange, data: ByteArray, cutAt: Int) {
            ex.beginChunked(200, "Content-Type" to "application/octet-stream")
            var off = 0
            while (off < cutAt) {
                val n = minOf(64 * 1024, cutAt - off)
                ex.chunk(data, off, n)
                off += n
            }
            ex.drop()
        }

        /** Balas hanya status [code] tanpa badan. */
        fun serveStatus(ex: Exchange, code: Int) {
            ex.begin(code, 0)
            ex.flush()
        }
    }
}

/**
 * [Extractor] palsu: alamat unduh = [RemoteFile.dlink] apa adanya, tanpa jaringan sendiri. [onRefresh] menjawab
 * [refreshFiles] (null = sumber tidak punya alamat baru); [refreshCalls] menghitung berapa kali dipanggil.
 */
class FakeExtractor(
    override val maxConnections: Int = 1,
    private val onRefresh: (String) -> List<RemoteFile>? = { null },
) : Extractor {
    override val id: String = "fake"
    override val label: String = "Fake"
    override val needsLogin: Boolean = false
    val refreshCalls = AtomicInteger(0)

    override fun canHandle(url: String): Boolean = true

    override fun keyOf(url: String): String = url

    override suspend fun fetch(url: String): ShareInfo = throw UnsupportedOperationException("FakeExtractor.fetch tidak dipakai")

    override fun resolveDownload(file: RemoteFile, probe: HeadProbe): List<DownloadSource> =
        listOf(DownloadSource("fake", file.dlink))

    override fun refreshFiles(link: String, scope: ExtractScope): List<RemoteFile>? {
        refreshCalls.incrementAndGet()
        return onRefresh(link)
    }
}
