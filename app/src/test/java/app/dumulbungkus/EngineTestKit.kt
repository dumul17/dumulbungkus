package app.dumulbungkus

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import java.net.InetAddress
import java.net.InetSocketAddress
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/**
 * v0.36.191 (Fase 3, harness engine): perkakas test untuk [ZipDownloader] lawan server HTTP lokal palsu. Murni JDK
 * (`com.sun.net.httpserver`), jadi tidak menambah dependensi. Dipakai [ZipDownloaderEngineTest].
 */

/** Satu permintaan yang diterima server palsu: [nth] = urutan ke-berapa untuk [path] itu (mulai 1). */
class Hit(val path: String, val range: String?, val nth: Int)

class FakeServer : AutoCloseable {
    private val server: HttpServer = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0)
    private val pool: ExecutorService = Executors.newCachedThreadPool()
    private val counters = ConcurrentHashMap<String, AtomicInteger>()

    /** Semua permintaan, urut kedatangan. */
    val hits = CopyOnWriteArrayList<Hit>()

    init {
        server.executor = pool
        server.start()
    }

    val base: String get() = "http://127.0.0.1:${server.address.port}"

    /**
     * Pasang penangan untuk [path] (cocok awalan, jadi pakai nama berbeda-beda). [handler] menerima pertukaran dan urutan
     * permintaan ke path itu. Galat di penangan (mis. klien memutus di tengah) ditelan: itu bagian dari skenario.
     */
    fun route(path: String, handler: (HttpExchange, Int) -> Unit) {
        server.createContext(path) { ex ->
            val n = counters.computeIfAbsent(path) { AtomicInteger() }.incrementAndGet()
            hits += Hit(path, ex.requestHeaders.getFirst("Range"), n)
            try {
                handler(ex, n)
            } catch (_: Throwable) {
            } finally {
                try {
                    ex.close()
                } catch (_: Throwable) {
                }
            }
        }
    }

    fun hitsOn(path: String): List<Hit> = hits.filter { it.path == path }

    override fun close() {
        server.stop(0)
        pool.shutdownNow()
    }

    companion object {
        private val RANGE = Regex("""bytes=(\d+)-(\d*)""")

        /** Isi uji yang bisa dibangkitkan ulang dari [seed]: beda seed = beda isi, jadi file tertukar langsung ketahuan. */
        fun pattern(size: Int, seed: Int): ByteArray =
            ByteArray(size) { ((it * 31 + seed * 7 + (it ushr 8)) and 0xFF).toByte() }

        /** Jawab seperti server file biasa: 206 untuk `Range: bytes=a-[b]` (kalau [honorRange]), selain itu 200 penuh. */
        fun serveData(ex: HttpExchange, data: ByteArray, honorRange: Boolean = true) {
            val h = ex.requestHeaders.getFirst("Range")
            val m = if (honorRange && h != null) RANGE.matchEntire(h.trim()) else null
            ex.responseHeaders.add("Content-Type", "application/octet-stream")
            if (m == null) {
                ex.sendResponseHeaders(200, data.size.toLong())
                ex.responseBody.use { it.write(data) }
                return
            }
            val a = m.groupValues[1].toInt()
            val b = m.groupValues[2].ifEmpty { null }?.toInt()?.coerceAtMost(data.size - 1) ?: (data.size - 1)
            ex.responseHeaders.add("Content-Range", "bytes $a-$b/${data.size}")
            ex.sendResponseHeaders(206, (b - a + 1).toLong())
            ex.responseBody.use { it.write(data, a, b - a + 1) }
        }

        /** Janjikan seluruh [data] (Content-Length penuh) tapi putus setelah [cutAt] byte: klien melihat koneksi mati di tengah badan. */
        fun serveCut(ex: HttpExchange, data: ByteArray, cutAt: Int) {
            ex.responseHeaders.add("Content-Type", "application/octet-stream")
            ex.sendResponseHeaders(200, data.size.toLong())
            ex.responseBody.write(data, 0, cutAt)
            ex.responseBody.flush()
            ex.close() // byte kurang dari yang dijanjikan: JDK memutus koneksinya (IOException di sini ditelan [route])
        }

        /** Balas hanya status [code] tanpa badan. */
        fun serveStatus(ex: HttpExchange, code: Int) {
            ex.sendResponseHeaders(code, -1)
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
