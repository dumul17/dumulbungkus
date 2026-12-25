package app.dumulbungkus

import app.dumulbungkus.core.DownloadSource
import app.dumulbungkus.core.HeadProbe
import app.dumulbungkus.core.RemoteFile
import app.dumulbungkus.core.ShareInfo
import app.dumulbungkus.download.FailedFile
import app.dumulbungkus.download.ZipDirectory
import app.dumulbungkus.download.ZipDownloader
import app.dumulbungkus.download.ZipProgress
import app.dumulbungkus.extract.Extractor
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.Timeout
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.zip.ZipInputStream
import kotlin.concurrent.thread

/**
 * v0.36.191 (Fase 3, harness engine): pagar karakterisasi [ZipDownloader] sebelum dibedah. Mesin diuji lewat jalur zip
 * ([ZipDownloader.downloadToZip]) lawan server lokal palsu ([FakeServer]), jadi jaringan, Range, putus di tengah, alamat
 * kedaluwarsa, dan potongan paralel berjalan sungguhan; hanya sumbernya ([FakeExtractor]) dan tujuannya (zip di memori) yang palsu.
 *
 * Isi test ini mengunci perilaku SEKARANG. Kalau bedah engine mengubah salah satunya, itu perubahan perilaku: berhenti dan
 * periksa, jangan melonggarkan test. Jalur gabung zip ada di [ZipDownloaderMergeTest], jalur folder di [ZipDownloaderFolderTest] (sink di memori). Belum tercakup (menyusul):
 * HLS/DASH, batas laju, dan offline.
 *
 * Catatan waktu: jeda antar percobaan engine nyata (1,5 dtk x nomor percobaan), jadi test yang memutus atau menolak
 * memakan beberapa detik. Itu disengaja; tidak ada jam palsu di engine.
 */
class ZipDownloaderEngineTest {
    @get:Rule val timeout: Timeout = Timeout(180, TimeUnit.SECONDS)

    private lateinit var server: FakeServer

    @Before fun up() {
        server = FakeServer()
    }

    @After fun down() {
        server.close()
    }

    private class Outcome(val failed: List<FailedFile>, val entries: Map<String, ByteArray>, val progress: List<ZipProgress>)

    private fun rf(path: String, size: Int, url: String) =
        RemoteFile(path = path, name = path.substringAfterLast('/'), size = size.toLong(), dlink = url)

    private fun share(vararg files: RemoteFile) = ShareInfo(title = "/Album", files = files.toList(), all = files.toList())

    private fun runZip(dl: ZipDownloader, info: ShareInfo): Outcome {
        val out = ByteArrayOutputStream()
        val progress = CopyOnWriteArrayList<ZipProgress>()
        val failed = runBlocking { dl.downloadToZip(info, out) { progress += it } }
        val entries = LinkedHashMap<String, ByteArray>()
        ZipInputStream(ByteArrayInputStream(out.toByteArray())).use { z ->
            while (true) {
                val e = z.nextEntry ?: break
                entries[e.name] = z.readBytes()
            }
        }
        return Outcome(failed, entries, progress)
    }

    // ---------- jalur biasa: satu koneksi ----------

    @Test fun plainDownloadWritesEveryFileWithPlannedNames() {
        val a = FakeServer.pattern(70_000, 1)
        val b = FakeServer.pattern(1, 2)
        val c = FakeServer.pattern(200_000, 3)
        server.route("/a.bin") { ex, _ -> FakeServer.serveData(ex, a) }
        server.route("/b.bin") { ex, _ -> FakeServer.serveData(ex, b) }
        server.route("/c.bin") { ex, _ -> FakeServer.serveData(ex, c) }
        val fake = FakeExtractor()
        val dl = ZipDownloader(extractorFor = { fake })
        val info = share(
            rf("/Album/a.bin", a.size, "${server.base}/a.bin"),
            rf("/Album/sub/b.bin", b.size, "${server.base}/b.bin"),
            rf("/c.bin", c.size, "${server.base}/c.bin"),
        )
        val names = dl.plan(info, keepFolders = true, reserveReport = true).map { it.name }
        val r = runZip(dl, info)

        assertTrue(r.failed.isEmpty())
        assertEquals(names, r.entries.keys.toList()) // nama dan urutan persis rencana, tanpa _gagal.txt
        assertTrue(a.contentEquals(r.entries.getValue(names[0])))
        assertTrue(b.contentEquals(r.entries.getValue(names[1])))
        assertTrue(c.contentEquals(r.entries.getValue(names[2])))
        // satu permintaan per file, tanpa Range
        for (p in listOf("/a.bin", "/b.bin", "/c.bin")) {
            val h = server.hitsOn(p)
            assertEquals(1, h.size)
            assertNull(h[0].range)
        }
        // progres terakhir = semua byte tertulis
        assertEquals((a.size + b.size + c.size).toLong(), r.progress.last().overallBytes)
    }

    @Test fun cutBodyResumesFromLastWrittenByteWithRange() {
        val data = FakeServer.pattern(300_000, 4)
        val cutAt = 120_000
        server.route("/cut.bin") { ex, n -> if (n == 1) FakeServer.serveCut(ex, data, cutAt) else FakeServer.serveData(ex, data) }
        val fake = FakeExtractor()
        val dl = ZipDownloader(extractorFor = { fake })
        val info = share(rf("/Album/cut.bin", data.size, "${server.base}/cut.bin"))
        val name = dl.plan(info, true, true).single().name
        val r = runZip(dl, info)

        assertTrue(r.failed.isEmpty())
        assertTrue(data.contentEquals(r.entries.getValue(name))) // tidak ada byte hilang atau tertempel dua kali
        val h = server.hitsOn("/cut.bin")
        assertEquals(2, h.size)
        assertNull(h[0].range)
        assertEquals("bytes=$cutAt-", h[1].range) // lanjut tepat dari byte terakhir yang tertulis
    }

    @Test fun serverIgnoringRangeOnResumeStillGivesExactFile() {
        val data = FakeServer.pattern(250_000, 5)
        val cutAt = 90_000
        server.route("/norange.bin") { ex, n ->
            if (n == 1) FakeServer.serveCut(ex, data, cutAt) else FakeServer.serveData(ex, data, honorRange = false)
        }
        val fake = FakeExtractor()
        val dl = ZipDownloader(extractorFor = { fake })
        val info = share(rf("/Album/norange.bin", data.size, "${server.base}/norange.bin"))
        val name = dl.plan(info, true, true).single().name
        val r = runZip(dl, info)

        assertTrue(r.failed.isEmpty())
        assertTrue(data.contentEquals(r.entries.getValue(name))) // bagian lama dilewati, bukan ditulis ulang
        val h = server.hitsOn("/norange.bin")
        assertEquals(2, h.size)
        assertEquals("bytes=$cutAt-", h[1].range) // tetap diminta lanjut; server yang menolak, pengunduh yang melompati
    }

    @Test fun changedSameSizeFileOnResumeFailsClearlyInsteadOfSplicing() {
        val lama = FakeServer.pattern(250_000, 11)
        val baru = FakeServer.pattern(250_000, 12) // ukuran sama, isi beda
        val cutAt = 90_000
        server.route("/ganti.bin") { ex, n ->
            when (n) {
                1 -> {
                    val o = ex.begin(200, lama.size.toLong(), "Content-Type" to "application/octet-stream", "ETag" to "\"v1\"")
                    o.write(lama, 0, cutAt); o.flush(); ex.drop()
                }
                2 -> {
                    // If-Range v1 tidak cocok lagi: server benar membalas 200 penuh versi baru
                    val o = ex.begin(200, baru.size.toLong(), "Content-Type" to "application/octet-stream", "ETag" to "\"v2\"")
                    o.write(baru); o.flush()
                }
                else -> {
                    val o = ex.begin(200, baru.size.toLong(), "Content-Type" to "application/octet-stream", "ETag" to "\"v2\"")
                    o.write(baru); o.flush()
                }
            }
        }
        val fake = FakeExtractor()
        val dl = ZipDownloader(extractorFor = { fake })
        val info = share(rf("/Album/ganti.bin", baru.size, "${server.base}/ganti.bin"))
        val name = dl.plan(info, true, true).single().name
        val r = runZip(dl, info)

        // Entry zip sesi ini sudah terbuka dan byte versi lama sudah tertulis; zip yang dialirkan
        // tidak bisa ditarik/dipotong, jadi hasil yang benar gagal terang, bukan sambungan lama+baru.
        // Ulang dari awal hanya untuk sisa yang belum terbuka (mis. .part folder sesi lalu).
        assertEquals(1, r.failed.size)
        assertTrue(r.failed[0].reason.contains("lanjutan ditolak"))
        // entry yang sudah dibuka tetap ada (terpotong, isi versi lama saja) dan tercatat di laporan
        assertEquals(listOf(name, ZipDirectory.REPORT_NAME), r.entries.keys.toList())
        assertTrue(lama.copyOf(cutAt).contentEquals(r.entries.getValue(name)))
        assertTrue(String(r.entries.getValue(ZipDirectory.REPORT_NAME)).contains("ganti.bin"))
        val h = server.hitsOn("/ganti.bin")
        assertEquals(2, h.size)
        assertEquals("bytes=$cutAt-", h[1].range)
        assertEquals("\"v1\"", h[1].ifRange)
    }

    @Test fun weakValidatorChangedOnResumeFailsInsteadOfSplicing() {
        // v0.36.594: server hanya memberi ETag lemah. Nilainya berubah = bukti positif versi
        // berubah, sambungan ukuran sama ditolak; lemah tidak dikirim sebagai If-Range.
        val lama = FakeServer.pattern(250_000, 21)
        val baru = FakeServer.pattern(250_000, 22)
        val cutAt = 90_000
        server.route("/lemah.bin") { ex, n ->
            when (n) {
                1 -> {
                    val o = ex.begin(200, lama.size.toLong(), "Content-Type" to "application/octet-stream", "ETag" to "W/\"v1\"")
                    o.write(lama, 0, cutAt); o.flush(); ex.drop()
                }
                else -> {
                    val o = ex.begin(206, (baru.size - cutAt).toLong(), "Content-Type" to "application/octet-stream",
                        "Content-Range" to "bytes $cutAt-${baru.size - 1}/${baru.size}", "ETag" to "W/\"v2\"")
                    o.write(baru, cutAt, baru.size - cutAt); o.flush()
                }
            }
        }
        val fake = FakeExtractor()
        val dl = ZipDownloader(extractorFor = { fake })
        val info = share(rf("/Album/lemah.bin", baru.size, "${server.base}/lemah.bin"))
        val name = dl.plan(info, true, true).single().name
        val r = runZip(dl, info)
        assertEquals(1, r.failed.size)
        assertTrue(r.failed[0].reason.contains("lanjutan ditolak"))
        assertTrue(lama.copyOf(cutAt).contentEquals(r.entries.getValue(name)))
        val h = server.hitsOn("/lemah.bin")
        assertEquals(2, h.size)
        assertEquals("bytes=$cutAt-", h[1].range)
        assertNull(h[1].ifRange) // lemah tidak dikirim If-Range
    }

    @Test fun parallelDifferingWeakEtagsWithSameDateStillCompletes() {
        // node berbeda memberi ETag lemah berbeda untuk file yang sama; tanggalnya sama
        val big = FakeServer.pattern(33 * 1024 * 1024, 31)
        server.route("/node.bin") { ex, n ->
            if (ex.header("Range")?.startsWith("bytes=0-") != true) Thread.sleep(700) // potongan pertama mendarat dulu
            val node = if (ex.header("Range")?.startsWith("bytes=0-") == true) 1 else 2
            val extra = arrayOf("ETag" to "W/\"node$node\"", "Last-Modified" to "Wed, 21 Oct 2015 07:28:00 GMT")
            val m = Regex("""bytes=(\d+)-(\d*)""").matchEntire(ex.header("Range")?.trim().orEmpty())
            if (m == null) {
                val o = ex.begin(200, big.size.toLong(), "Content-Type" to "application/octet-stream", *extra); o.write(big); o.flush()
            } else {
                val a = m.groupValues[1].toInt()
                val b = m.groupValues[2].toIntOrNull() ?: (big.size - 1)
                val o = ex.begin(206, (b - a + 1).toLong(), "Content-Type" to "application/octet-stream", "Content-Range" to "bytes $a-$b/${big.size}", *extra)
                o.write(big, a, b - a + 1); o.flush()
            }
        }
        val fake = FakeExtractor(maxConnections = 4)
        val dl = ZipDownloader(extractorFor = { fake }, parallelConnections = { 3 }, chunkMb = { 4 })
        val info = share(rf("/Album/node.bin", big.size, "${server.base}/node.bin"))
        val name = dl.plan(info, true, true).single().name
        val r = runZip(dl, info)

        assertEquals("", r.failed.joinToString { it.reason })
        assertTrue(server.hitsOn("/node.bin").size > 2) // jalur paralel benar-benar dipakai
        assertTrue(big.contentEquals(r.entries.getValue(name)))
    }

    @Test fun parallelWeakOnlyEtagChangeIsRefused() {
        // hanya ETag lemah (tanpa tanggal) dan nilainya berubah di tengah: sambungan tetap ditolak
        val big = FakeServer.pattern(33 * 1024 * 1024, 31)
        server.route("/lemahparalel.bin") { ex, n ->
            if (ex.header("Range")?.startsWith("bytes=0-") != true) Thread.sleep(700) // potongan pertama mendarat dulu
            val node = if (ex.header("Range")?.startsWith("bytes=0-") == true) 1 else 2
            val extra = arrayOf("ETag" to "W/\"node$node\"")
            val m = Regex("""bytes=(\d+)-(\d*)""").matchEntire(ex.header("Range")?.trim().orEmpty())
            if (m == null) {
                val o = ex.begin(200, big.size.toLong(), "Content-Type" to "application/octet-stream", *extra); o.write(big); o.flush()
            } else {
                val a = m.groupValues[1].toInt()
                val b = m.groupValues[2].toIntOrNull() ?: (big.size - 1)
                val o = ex.begin(206, (b - a + 1).toLong(), "Content-Type" to "application/octet-stream", "Content-Range" to "bytes $a-$b/${big.size}", *extra)
                o.write(big, a, b - a + 1); o.flush()
            }
        }
        val fake = FakeExtractor(maxConnections = 4)
        val dl = ZipDownloader(extractorFor = { fake }, parallelConnections = { 3 }, chunkMb = { 4 })
        val info = share(rf("/Album/lemahparalel.bin", big.size, "${server.base}/lemahparalel.bin"))
        val name = dl.plan(info, true, true).single().name
        val r = runZip(dl, info)

        assertEquals(1, r.failed.size)
        assertTrue(r.failed[0].reason.contains("lanjutan ditolak"))
    }

    @Test fun persistentServerErrorFailsAfterThreeAttemptsAndIsReported() {
        server.route("/boom.bin") { ex, _ -> FakeServer.serveStatus(ex, 500) }
        val fake = FakeExtractor()
        val dl = ZipDownloader(extractorFor = { fake })
        val info = share(rf("/Album/boom.bin", 1000, "${server.base}/boom.bin"))
        val r = runZip(dl, info)

        assertEquals(1, r.failed.size)
        assertTrue(r.failed[0].reason.contains("HTTP 500"))
        assertEquals(3, server.hitsOn("/boom.bin").size) // MAX_ATTEMPTS
        assertEquals(listOf(ZipDirectory.REPORT_NAME), r.entries.keys.toList()) // file gagal tidak meninggalkan entry setengah jadi
        assertTrue(String(r.entries.getValue(ZipDirectory.REPORT_NAME)).contains("boom.bin"))
    }

    @Test fun unknownSourceFailsWithoutAnyRequest() {
        val dl = ZipDownloader() // extractorFor bawaan: tidak ada sumber
        val info = share(rf("/Album/x.bin", 10, "${server.base}/x.bin"))
        val r = runZip(dl, info)

        assertEquals(1, r.failed.size)
        assertTrue(r.failed[0].reason.contains("tidak dikenali"))
        assertTrue(server.hits.isEmpty())
    }

    @Test fun pauseHoldsBeforeTheRequestAndSpendsNoAttempt() {
        val data = FakeServer.pattern(50_000, 6)
        server.route("/pause.bin") { ex, _ -> FakeServer.serveData(ex, data) }
        val paused = AtomicBoolean(true)
        val hitsWhilePaused = AtomicInteger(-1)
        val fake = FakeExtractor()
        val dl = ZipDownloader(extractorFor = { fake }, isPaused = { paused.get() })
        val info = share(rf("/Album/pause.bin", data.size, "${server.base}/pause.bin"))
        val name = dl.plan(info, true, true).single().name
        val t = thread {
            Thread.sleep(900)
            hitsWhilePaused.set(server.hits.size)
            paused.set(false)
        }
        val r = runZip(dl, info)
        t.join()

        assertEquals(0, hitsWhilePaused.get()) // selama dijeda tidak ada permintaan sama sekali
        assertTrue(r.failed.isEmpty())
        assertTrue(data.contentEquals(r.entries.getValue(name)))
        assertEquals(1, server.hitsOn("/pause.bin").size) // dijeda tidak memakai jatah percobaan
        assertTrue(r.progress.any { it.name == "Dijeda" })
    }

    // ---------- alamat kedaluwarsa (403/410) ----------

    @Test fun expiredLinkIsRefreshedWithoutSpendingAnAttempt() {
        val data = FakeServer.pattern(200_000, 7)
        server.route("/old.bin") { ex, _ -> FakeServer.serveStatus(ex, 403) }
        server.route("/new.bin") { ex, _ -> FakeServer.serveData(ex, data) }
        val path = "/Album/exp.bin"
        val fake = FakeExtractor { listOf(rf(path, data.size, "${server.base}/new.bin")) }
        val dl = ZipDownloader(extractorFor = { fake })
        dl.shareLink = "https://share.example/s/abc"
        val info = share(rf(path, data.size, "${server.base}/old.bin"))
        val name = dl.plan(info, true, true).single().name
        val r = runZip(dl, info)

        assertTrue(r.failed.isEmpty())
        assertTrue(data.contentEquals(r.entries.getValue(name)))
        assertEquals(1, fake.refreshCalls.get())
        assertEquals(1, server.hitsOn("/old.bin").size) // tidak diulang ke alamat lama
        assertEquals(1, server.hitsOn("/new.bin").size)
        assertNull(server.hitsOn("/new.bin")[0].range)
    }

    @Test fun expiryAfterCutRefreshesThenResumesFromLastByte() {
        val data = FakeServer.pattern(260_000, 8)
        val cutAt = 100_000
        // alamat lama: putus di tengah, lalu kedaluwarsa; alamat baru melayani Range
        server.route("/old2.bin") { ex, n -> if (n == 1) FakeServer.serveCut(ex, data, cutAt) else FakeServer.serveStatus(ex, 403) }
        server.route("/new2.bin") { ex, _ -> FakeServer.serveData(ex, data) }
        val path = "/Album/exp2.bin"
        val fake = FakeExtractor { listOf(rf(path, data.size, "${server.base}/new2.bin")) }
        val dl = ZipDownloader(extractorFor = { fake })
        dl.shareLink = "https://share.example/s/abc"
        val info = share(rf(path, data.size, "${server.base}/old2.bin"))
        val name = dl.plan(info, true, true).single().name
        val r = runZip(dl, info)

        assertTrue(r.failed.isEmpty())
        assertTrue(data.contentEquals(r.entries.getValue(name)))
        assertEquals(1, fake.refreshCalls.get())
        assertEquals(2, server.hitsOn("/old2.bin").size)
        val h = server.hitsOn("/new2.bin")
        assertEquals(1, h.size)
        assertEquals("bytes=$cutAt-", h[0].range) // alamat baru dilanjutkan dari byte terakhir, bukan dari nol
    }

    // ---------- beberapa koneksi untuk satu file (potongan) ----------

    private val big: ByteArray by lazy { FakeServer.pattern(32 * 1024 * 1024 + 5000, 9) }

    private class Span(val a: Long, val b: Long)

    private fun spans(path: String): List<Span> = server.hitsOn(path).map {
        val m = Regex("""bytes=(\d+)-(\d+)""").matchEntire(it.range.orEmpty())
        Span(m!!.groupValues[1].toLong(), m.groupValues[2].toLong())
    }.sortedBy { it.a }

    @Test fun parallelDownloadFetchesContiguousRangesAndAssemblesExactFile() {
        server.route("/big.bin") { ex, _ -> FakeServer.serveData(ex, big) }
        val fake = FakeExtractor(maxConnections = 4)
        val dl = ZipDownloader(extractorFor = { fake }, parallelConnections = { 3 }, chunkMb = { 4 })
        val info = share(rf("/Album/big.bin", big.size, "${server.base}/big.bin"))
        val name = dl.plan(info, true, true).single().name
        val r = runZip(dl, info)

        assertTrue(r.failed.isEmpty())
        assertTrue(big.contentEquals(r.entries.getValue(name)))
        val s = spans("/big.bin") // setiap permintaan berRange tertutup (a-b): tidak ada yang meminta seluruh file
        val chunk = 4L * 1024 * 1024
        assertEquals(9, s.size) // 8 potongan penuh + sisa 5000 byte
        assertEquals(0L, s.first().a)
        for (i in 1 until s.size) assertEquals(s[i - 1].b + 1, s[i].a) // bersambung, tanpa tumpang tindih
        for (i in 0 until s.size - 1) assertEquals(chunk, s[i].b - s[i].a + 1)
        assertEquals(big.size - 1L, s.last().b)
    }

    @Test fun parallelRejectedByServerFallsBackToSingleConnection() {
        // server menjawab 200 penuh untuk Range tertutup (a-b): bukan 206, jadi potongan ditolak (ChunkFatal)
        server.route("/big2.bin") { ex, _ ->
            val h = ex.header("Range")
            val closed = h != null && Regex("""bytes=\d+-\d+""").matches(h.trim())
            FakeServer.serveData(ex, big, honorRange = !closed)
        }
        val fake = FakeExtractor(maxConnections = 4)
        val dl = ZipDownloader(extractorFor = { fake }, parallelConnections = { 3 }, chunkMb = { 4 })
        val info = share(rf("/Album/big2.bin", big.size, "${server.base}/big2.bin"))
        val name = dl.plan(info, true, true).single().name
        val r = runZip(dl, info)

        assertTrue(r.failed.isEmpty()) // turun ke satu koneksi, bukan gagal
        assertTrue(big.contentEquals(r.entries.getValue(name)))
        val h = server.hitsOn("/big2.bin")
        assertTrue(h.any { it.range != null }) // paralel dicoba dulu
        assertEquals(1, h.count { it.range == null }) // lalu tepat satu permintaan penuh tanpa Range
    }

    /**
     * v0.36.587 (M11): byte lama terbuka bervalidator sumber pertama, sumber pertama menolak
     * lanjutan karena validator beda (FATAL, e.done tidak berubah). Sumber kedua bertag beda
     * tidak boleh menyambung di atas byte lama tanpa If-Range.
     */
    @Test fun secondSourceNeverSplicesOntoFirstSourceBytes() {
        val lama = FakeServer.pattern(250_000, 31)
        val baru = FakeServer.pattern(250_000, 32)
        val cutAt = 90_000
        server.route("/satu.bin") { ex, n ->
            if (n == 1) {
                val o = ex.begin(200, lama.size.toLong(), "Content-Type" to "application/octet-stream", "ETag" to "\"v1\"")
                o.write(lama, 0, cutAt); o.flush(); ex.drop()
            } else {
                val o = ex.begin(206, (baru.size - cutAt).toLong(), "Content-Type" to "application/octet-stream",
                    "Content-Range" to "bytes $cutAt-${baru.size - 1}/${baru.size}", "ETag" to "\"v2\"")
                o.write(baru, cutAt, baru.size - cutAt); o.flush()
            }
        }
        server.route("/dua.bin") { ex, _ -> FakeServer.serveData(ex, baru) }
        val twoSources = object : Extractor {
            override val id: String = "fake2"
            override val label: String = "Fake2"
            override val needsLogin: Boolean = false
            override fun canHandle(url: String): Boolean = true
            override fun keyOf(url: String): String = url
            override suspend fun fetch(url: String): ShareInfo = throw UnsupportedOperationException("tidak dipakai")
            override fun resolveDownload(file: RemoteFile, probe: HeadProbe): List<DownloadSource> = listOf(
                DownloadSource("satu", "${server.base}/satu.bin"),
                DownloadSource("dua", "${server.base}/dua.bin"),
            )
        }
        val dl = ZipDownloader(extractorFor = { twoSources })
        val info = share(rf("/Album/campur.bin", lama.size, "${server.base}/satu.bin"))
        val name = dl.plan(info, true, true).single().name
        val r = runZip(dl, info)

        assertEquals(1, r.failed.size) // gagal terang, bukan campuran lama+baru
        assertTrue(server.hitsOn("/dua.bin").isEmpty()) // sumber kedua tidak pernah diminta menyambung
        assertEquals(cutAt, r.entries.getValue(name).size)
        assertTrue(lama.copyOf(cutAt).contentEquals(r.entries.getValue(name)))
    }

    /**
     * v0.36.587 (M11): potongan paralel yang validatornya beda di tengah tidak boleh tercampur.
     * Potongan pertama versi lama, sisanya versi baru ukuran sama; hasil akhir harus utuh satu
     * versi (lama, lewat turun ke satu koneksi), bukan sambungan keduanya.
     */
    @Test fun parallelValidatorChangeNeverMixesVersions() {
        val lama = FakeServer.pattern(big.size, 41)
        val baru = FakeServer.pattern(big.size, 42)
        server.route("/bigv.bin") { ex, _ ->
            val h = ex.header("Range").orEmpty()
            val m = Regex("bytes=(\\d+)-(\\d+)").matchEntire(h.trim())
            if (m == null) {
                // jalur sekuensial sesudah paralel gagal: layani versi lama utuh/lanjutannya
                val a = Regex("bytes=(\\d+)-").matchEntire(h.trim())?.groupValues?.get(1)?.toInt() ?: 0
                if (a == 0) {
                    val o = ex.begin(200, lama.size.toLong(), "Content-Type" to "application/octet-stream", "ETag" to "\"v1\"")
                    o.write(lama); o.flush()
                } else {
                    val o = ex.begin(206, (lama.size - a).toLong(), "Content-Type" to "application/octet-stream",
                        "Content-Range" to "bytes $a-${lama.size - 1}/${lama.size}", "ETag" to "\"v1\"")
                    o.write(lama, a, lama.size - a); o.flush()
                }
            } else {
                val a = m.groupValues[1].toInt()
                val b = m.groupValues[2].toInt()
                val data = if (a == 0) lama else baru
                val o = ex.begin(206, (b - a + 1).toLong(), "Content-Type" to "application/octet-stream",
                    "Content-Range" to "bytes $a-$b/${data.size}", "ETag" to if (a == 0) "\"v1\"" else "\"v2\"")
                o.write(data, a, b - a + 1); o.flush()
            }
        }
        val fake = FakeExtractor(maxConnections = 4)
        val dl = ZipDownloader(extractorFor = { fake }, parallelConnections = { 3 }, chunkMb = { 4 })
        val info = share(rf("/Album/bigv.bin", lama.size, "${server.base}/bigv.bin"))
        val name = dl.plan(info, true, true).single().name
        val r = runZip(dl, info)

        assertTrue(r.failed.isEmpty())
        assertTrue(lama.contentEquals(r.entries.getValue(name))) // utuh versi lama, bukan campuran
    }

    /**
     * v0.36.562 (M11): server mengirim lebih banyak dari ukuran rencana (versi lain / badan galat HTTP 200). Dulu
     * kelebihannya ikut tertulis dan EOF dinyatakan lengkap. v0.36.570 (NB-L1): sumber berikutnya tetap dicoba, semua sumber oversize baru gagal, alasannya jelas,
     * dan entry di zip tidak pernah melewati ukuran rencana.
     */
    @Test fun oversizedBodyFailsInsteadOfCompleting() {
        val planned = 50_000
        val bigger = FakeServer.pattern(60_000, 71)
        server.route("/over.bin") { ex, _ -> FakeServer.serveData(ex, bigger) }
        val fake = FakeExtractor()
        val dl = ZipDownloader(extractorFor = { fake })
        val info = share(rf("/Album/over.bin", planned, "${server.base}/over.bin"))
        val name = dl.plan(info, true, true).single().name
        val r = runZip(dl, info)

        assertEquals(1, r.failed.size)
        assertTrue(r.failed[0].reason.contains("lebih dari ukuran rencana"))
        assertTrue((r.entries[name]?.size ?: 0) <= planned)
        assertTrue(String(r.entries.getValue(ZipDirectory.REPORT_NAME)).contains("over.bin"))
        assertEquals(1, server.hitsOn("/over.bin").size) // semua sumber oversize: tidak diulang, alasannya tidak tertimpa
    }

    /**
     * v0.36.570 (NB-L1): sumber pertama mengirim lebih dari ukuran rencana (badan galat/versi lain), sumber
     * kedua yang benar tetap dicoba dalam percobaan yang sama dan file selesai utuh.
     */
    @Test fun oversizedFirstSourceFallsBackToSecondSource() {
        val planned = FakeServer.pattern(50_000, 72)
        val bigger = FakeServer.pattern(60_000, 71)
        server.route("/over1.bin") { ex, _ -> FakeServer.serveData(ex, bigger) }
        server.route("/over2.bin") { ex, _ -> FakeServer.serveData(ex, planned) }
        val twoSources = object : Extractor {
            override val id: String = "fake2"
            override val label: String = "Fake2"
            override val needsLogin: Boolean = false
            override fun canHandle(url: String): Boolean = true
            override fun keyOf(url: String): String = url
            override suspend fun fetch(url: String): ShareInfo = throw UnsupportedOperationException("tidak dipakai")
            override fun resolveDownload(file: RemoteFile, probe: HeadProbe): List<DownloadSource> = listOf(
                DownloadSource("satu", "${server.base}/over1.bin"),
                DownloadSource("dua", "${server.base}/over2.bin"),
            )
        }
        val dl = ZipDownloader(extractorFor = { twoSources })
        val info = share(rf("/Album/over.bin", planned.size, "${server.base}/over1.bin"))
        val name = dl.plan(info, true, true).single().name
        val r = runZip(dl, info)

        assertTrue(r.failed.isEmpty())
        assertTrue(planned.contentEquals(r.entries.getValue(name)))
        assertEquals(1, server.hitsOn("/over1.bin").size)
        assertEquals(1, server.hitsOn("/over2.bin").size)
    }

    // ---------- v0.36.592: ukuran tidak diketahui, EOF chunked bukan bukti lengkap ----------

    private fun rfUnknown(path: String, url: String) =
        RemoteFile(path = path, name = path.substringAfterLast('/'), size = 0L, dlink = url, sizeUnknown = true)

    @Test fun chunkedUnknownSizeProvenBy416Completes() {
        val data = FakeServer.pattern(120_000, 21)
        server.route("/chunked.bin") { ex, _ ->
            if (ex.header("Range") == null) {
                FakeServer.serveChunked(ex, data, extra = arrayOf("ETag" to "\"v1\""))
            } else {
                val o = ex.begin(416, 0, "Content-Range" to "bytes */${data.size}", "ETag" to "\"v1\"")
                o.flush()
            }
        }
        val fake = FakeExtractor()
        val dl = ZipDownloader(extractorFor = { fake })
        val info = share(rfUnknown("/Album/chunked.bin", "${server.base}/chunked.bin"))
        val name = dl.plan(info, true, true).single().name
        val r = runZip(dl, info)

        assertTrue(r.failed.isEmpty())
        assertTrue(data.contentEquals(r.entries.getValue(name)))
        val h = server.hitsOn("/chunked.bin")
        assertEquals(2, h.size) // unduhan + probe akhir file
        assertNull(h[0].range)
        assertEquals("bytes=${data.size}-${data.size}", h[1].range)
        assertEquals("\"v1\"", h[1].ifRange) // validator byte yang tertulis ikut probe
    }

    @Test fun chunkedTerminatorEarlyResumesTheRest() {
        val data = FakeServer.pattern(200_000, 22)
        val cutAt = 80_000
        server.route("/dini.bin") { ex, n ->
            when {
                ex.header("Range") == null -> FakeServer.serveChunked(ex, data, cutAt) // terminator dini: EOF bersih di 80 ribu
                n == 2 -> FakeServer.serveData(ex, data) // probe: 206 membuktikan masih ada isi sampai 200 ribu
                else -> FakeServer.serveData(ex, data) // lanjutan sungguhan dari byte terakhir
            }
        }
        val fake = FakeExtractor()
        val dl = ZipDownloader(extractorFor = { fake })
        val info = share(rfUnknown("/Album/dini.bin", "${server.base}/dini.bin"))
        val name = dl.plan(info, true, true).single().name
        val r = runZip(dl, info)

        assertTrue(r.failed.isEmpty())
        assertTrue(data.contentEquals(r.entries.getValue(name))) // bukan COMPLETE terpotong di 80 ribu
        val h = server.hitsOn("/dini.bin")
        assertEquals(3, h.size)
        assertEquals("bytes=$cutAt-$cutAt", h[1].range) // probe satu byte
        assertEquals("bytes=$cutAt-", h[2].range)
    }

    @Test fun chunkedServerIgnoringRangeStillCompletes() {
        val data = FakeServer.pattern(90_000, 23)
        // server sah yang mengabaikan Range dan tidak memberi ukuran (mis. arsip yang dibuat saat diminta):
        // probe tidak membuktikan apa-apa, jadi EOF chunked yang bersih tetap diterima
        server.route("/tanpabukti.bin") { ex, _ -> FakeServer.serveChunked(ex, data) }
        val fake = FakeExtractor()
        val dl = ZipDownloader(extractorFor = { fake })
        val info = share(rfUnknown("/Album/tanpabukti.bin", "${server.base}/tanpabukti.bin"))
        val name = dl.plan(info, true, true).single().name
        val r = runZip(dl, info)

        assertTrue(r.failed.isEmpty())
        assertTrue(data.contentEquals(r.entries.getValue(name)))
        assertEquals(2, server.hitsOn("/tanpabukti.bin").size) // unduhan + probe, tanpa unduh ulang
    }

    @Test fun chunkedProbeRefusedStillCompletes() {
        val data = FakeServer.pattern(90_000, 26)
        // link sekali pakai: permintaan kedua ditolak, padahal unduhan pertama berakhir bersih
        server.route("/sekali.bin") { ex, n -> if (n == 1) FakeServer.serveChunked(ex, data) else FakeServer.serveStatus(ex, 403) }
        val fake = FakeExtractor()
        val dl = ZipDownloader(extractorFor = { fake })
        val info = share(rfUnknown("/Album/sekali.bin", "${server.base}/sekali.bin"))
        val name = dl.plan(info, true, true).single().name
        val r = runZip(dl, info)

        assertTrue(r.failed.isEmpty())
        assertTrue(data.contentEquals(r.entries.getValue(name)))
        assertEquals(2, server.hitsOn("/sekali.bin").size)
    }

    @Test fun short206RangeAdoptsTotalAndContinues() {
        val data = FakeServer.pattern(200_000, 24)
        val cutAt = 90_000
        server.route("/pendek.bin") { ex, n ->
            when (n) {
                1 -> FakeServer.serveChunked(ex, data, cutAt)
                2 -> FakeServer.serveData(ex, data) // probe 206: total 200 ribu diadopsi
                3 -> {
                    // lanjutan dijawab rentang lebih pendek dari totalnya (60 ribu dari sisa 110 ribu)
                    val o = ex.begin(206, 60_000, "Content-Type" to "application/octet-stream", "Content-Range" to "bytes $cutAt-${cutAt + 59_999}/${data.size}")
                    o.write(data, cutAt, 60_000); o.flush()
                }
                else -> FakeServer.serveData(ex, data)
            }
        }
        val fake = FakeExtractor()
        val dl = ZipDownloader(extractorFor = { fake })
        val info = share(rfUnknown("/Album/pendek.bin", "${server.base}/pendek.bin"))
        val name = dl.plan(info, true, true).single().name
        val r = runZip(dl, info)

        assertTrue(r.failed.isEmpty())
        assertTrue(data.contentEquals(r.entries.getValue(name))) // EOF di 150 ribu bukan COMPLETE
        val h = server.hitsOn("/pendek.bin")
        assertEquals(4, h.size)
        assertEquals("bytes=${cutAt + 60_000}-", h[3].range)
    }

    @Test fun resumeAnswered416WithExactTotalCompletes() {
        val data = FakeServer.pattern(90_000, 25)
        server.route("/sudahpenuh.bin") { ex, n ->
            when (n) {
                1 -> FakeServer.serveChunked(ex, data)
                2 -> FakeServer.serveStatus(ex, 500) // probe galat: boleh dicoba lagi
                else -> {
                    val o = ex.begin(416, 0, "Content-Range" to "bytes */${data.size}")
                    o.flush()
                }
            }
        }
        val fake = FakeExtractor()
        val dl = ZipDownloader(extractorFor = { fake })
        val info = share(rfUnknown("/Album/sudahpenuh.bin", "${server.base}/sudahpenuh.bin"))
        val name = dl.plan(info, true, true).single().name
        val r = runZip(dl, info)

        assertTrue(r.failed.isEmpty())
        assertTrue(data.contentEquals(r.entries.getValue(name)))
        assertEquals(3, server.hitsOn("/sudahpenuh.bin").size)
    }
}
