package app.dumulbungkus

import app.dumulbungkus.core.DownloadSource
import app.dumulbungkus.core.HeadProbe
import app.dumulbungkus.core.RemoteFile
import app.dumulbungkus.core.ShareInfo
import app.dumulbungkus.download.FailedFile
import app.dumulbungkus.download.FolderTarget
import app.dumulbungkus.download.ResumeLostException
import app.dumulbungkus.download.ZipDownloader
import app.dumulbungkus.download.ZipProgress
import app.dumulbungkus.extract.Extractor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.Timeout
import java.io.ByteArrayOutputStream
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import kotlin.coroutines.coroutineContext

/**
 * Folder di memori yang meniru kontrak [FolderTarget] seperti [FolderSink] menjalankannya: file yang sedang ditulis adalah
 * sisa (`.part`, di [partials]) sampai [complete] meresmikannya ke [finals]; [end] dan [abort] menyimpan sisanya, tidak
 * membuangnya; [begin] dengan `resumeAt > 0` meneruskan sisa yang ada dan melempar [ResumeLostException] kalau hilang atau
 * lebih pendek. Hanya dipakai test; tidak menyentuh SAF.
 */
class MemoryFolder : FolderTarget {
    val finals = LinkedHashMap<String, ByteArray>()
    val partials = LinkedHashMap<String, ByteArray>()
    val asides = LinkedHashMap<String, ByteArray>() // .part lama yang disisihkan begin(resumeAt=0), seperti (lama) FolderSink
    val validators = LinkedHashMap<String, Pair<String, String?>>()

    /** Jejak panggilan `begin:<nama>:<resumeAt>` dan `end:<nama>`, urut. */
    val calls = CopyOnWriteArrayList<String>()

    @Volatile var aborted = 0

    private var cur: String? = null
    private var buf: ByteArrayOutputStream? = null
    private var lastEnded: String? = null

    override fun alreadyThere(name: String, f: RemoteFile): Boolean = finals[name]?.size?.toLong() == f.size

    override fun partialSize(name: String, size: Long): Long = partials[name]?.size?.toLong() ?: 0L

    /** v0.36.640: identitas tujuan resume yang ditiru dari FolderSink; kosong = perilaku lama test lain. */
    var resumeIdentityValue: String = ""
    override fun resumeIdentity(name: String): String = resumeIdentityValue

    override fun validResume(name: String, at: Long): Boolean = (partials[name]?.size ?: -1) >= at

    override fun partialValidator(name: String): Pair<String, String?>? = validators[name]

    override fun saveValidator(name: String, validator: String?, source: String?) {
        if (validator == null) validators.remove(name) else validators[name] = validator to source
    }

    override fun begin(name: String, resumeAt: Long) {
        val b = ByteArrayOutputStream()
        if (resumeAt > 0L) {
            val have = partials[name]
            if (have == null || have.size < resumeAt) throw ResumeLostException("sisa $name hilang atau terpotong")
            b.write(have, 0, resumeAt.toInt())
        } else {
            partials.remove(name)?.let { if (it.isNotEmpty()) asides["$name (lama)"] = it }
        }
        buf = b
        cur = name
        calls += "begin:$name:$resumeAt"
    }

    /** v0.36.640 r2: tiru FolderSink.beginFresh: sisa hanya dipakai ulang kalau prefix persis hasil gabungan. */
    override fun beginFresh(name: String, whole: ByteArray) {
        val have = partials[name]
        val reuse = have != null && have.size <= whole.size && whole.copyOf(have.size).contentEquals(have)
        if (!reuse) partials.remove(name)?.let { if (it.isNotEmpty()) asides["$name (lama)"] = it }
        buf = ByteArrayOutputStream()
        cur = name
        calls += "begin:$name:0"
    }

    override fun write(b: ByteArray, off: Int, len: Int) {
        buf!!.write(b, off, len)
    }

    override fun end() {
        val n = cur ?: return
        partials[n] = buf!!.toByteArray()
        cur = null
        buf = null
        lastEnded = n
        calls += "end:$n"
    }

    override fun complete() {
        val n = lastEnded ?: return
        finals[n] = partials.remove(n)!!
        lastEnded = null
    }

    override fun abort() {
        aborted++
        val n = cur ?: return
        partials[n] = buf!!.toByteArray()
        cur = null
        buf = null
    }
}

/**
 * v0.36.194 (Fase 3a-2): pagar karakterisasi jalur folder [ZipDownloader.downloadToFolder], sekarang bisa jalan tanpa SAF
 * karena engine hanya tahu [FolderTarget]. Kontrak [FolderTarget] di sini ditiru [MemoryFolder]; perilaku [FolderSink] sendiri
 * (SAF, ledger, nama bentrok, remux) tidak diuji di sini. Mengunci perilaku SEKARANG: kalau bedah engine mengubahnya, berhenti
 * dan periksa.
 */
class ZipDownloaderFolderTest {
    @get:Rule val timeout: Timeout = Timeout(120, TimeUnit.SECONDS)

    private lateinit var server: FakeServer

    @Before fun up() {
        server = FakeServer()
    }

    @After fun down() {
        server.close()
    }

    private val aData = FakeServer.pattern(60_000, 21)
    private val bData = FakeServer.pattern(220_000, 22)

    private fun rf(path: String, size: Int, url: String) =
        RemoteFile(path = path, name = path.substringAfterLast('/'), size = size.toLong(), dlink = url)

    private fun share(vararg files: RemoteFile) = ShareInfo(title = "/Album", files = files.toList(), all = files.toList())

    private fun items(dl: ZipDownloader, info: ShareInfo) = dl.plan(info, keepFolders = true, reserveReport = false)

    private fun runFolder(dl: ZipDownloader, items: List<FailedFile>, folder: MemoryFolder): Pair<List<FailedFile>, List<ZipProgress>> {
        val progress = CopyOnWriteArrayList<ZipProgress>()
        val failed = runBlocking { dl.downloadToFolder(items, folder) { progress += it } }
        return failed to progress
    }

    @Test fun freshDownloadWritesPartThenPromotesEachFile() {
        server.route("/a.bin") { ex, _ -> FakeServer.serveData(ex, aData) }
        server.route("/b.bin") { ex, _ -> FakeServer.serveData(ex, bData) }
        val fake = FakeExtractor()
        val dl = ZipDownloader(extractorFor = { fake })
        val info = share(
            rf("/Album/a.bin", aData.size, "${server.base}/a.bin"),
            rf("/Album/b.bin", bData.size, "${server.base}/b.bin"),
        )
        val plan = items(dl, info)
        val (aName, bName) = plan.map { it.name }
        val folder = MemoryFolder()
        val (failed, _) = runFolder(dl, plan, folder)

        assertTrue(failed.isEmpty())
        assertEquals(listOf(aName, bName), folder.finals.keys.toList())
        assertTrue(aData.contentEquals(folder.finals.getValue(aName)))
        assertTrue(bData.contentEquals(folder.finals.getValue(bName)))
        assertTrue(folder.partials.isEmpty()) // tidak ada sisa yang tertinggal
        assertEquals(listOf("begin:$aName:0", "end:$aName", "begin:$bName:0", "end:$bName"), folder.calls.toList())
        assertEquals(0, folder.aborted)
        for (p in listOf("/a.bin", "/b.bin")) {
            val h = server.hitsOn(p)
            assertEquals(1, h.size)
            assertNull(h[0].range)
        }
    }

    @Test fun fileAlreadyInFolderIsSkippedWithoutRequest() {
        server.route("/a.bin") { ex, _ -> FakeServer.serveData(ex, aData) }
        server.route("/b.bin") { ex, _ -> FakeServer.serveData(ex, bData) }
        val fake = FakeExtractor()
        val dl = ZipDownloader(extractorFor = { fake })
        val info = share(
            rf("/Album/a.bin", aData.size, "${server.base}/a.bin"),
            rf("/Album/b.bin", bData.size, "${server.base}/b.bin"),
        )
        val plan = items(dl, info)
        val (aName, bName) = plan.map { it.name }
        val folder = MemoryFolder()
        folder.finals[aName] = aData
        val (failed, progress) = runFolder(dl, plan, folder)

        assertTrue(failed.isEmpty())
        assertTrue(server.hitsOn("/a.bin").isEmpty()) // sudah ada dan utuh: dilewati
        assertEquals(1, server.hitsOn("/b.bin").size)
        assertTrue(bData.contentEquals(folder.finals.getValue(bName)))
        assertTrue(folder.calls.none { it.startsWith("begin:$aName") })
        // dilewati tetap dilaporkan ke layar sebagai file utuh
        assertTrue(progress.any { it.name == aName && it.fileBytes == aData.size.toLong() })
    }

    @Test fun leftoverPartIsResumedFromItsLastByteWithRange() {
        server.route("/b.bin") { ex, _ -> FakeServer.serveData(ex, bData) }
        val fake = FakeExtractor()
        val dl = ZipDownloader(extractorFor = { fake })
        val info = share(rf("/Album/b.bin", bData.size, "${server.base}/b.bin"))
        val plan = items(dl, info)
        val bName = plan.single().name
        val k = 90_000
        val folder = MemoryFolder()
        folder.partials[bName] = bData.copyOf(k) // sisa dari sesi lalu
        val (failed, _) = runFolder(dl, plan, folder)

        assertTrue(failed.isEmpty())
        assertTrue(bData.contentEquals(folder.finals.getValue(bName))) // k byte lama + sisanya, tanpa lubang
        assertTrue(folder.partials.isEmpty())
        val h = server.hitsOn("/b.bin")
        assertEquals(1, h.size)
        assertEquals("bytes=$k-", h[0].range)
        assertTrue(folder.calls.contains("begin:$bName:$k")) // dibuka untuk diteruskan, bukan ditimpa
    }

    private fun taggedExtractor(tag: String) = object : Extractor {
        override val id: String = "tagged"
        override val label: String = "Tagged"
        override val needsLogin: Boolean = false
        override fun canHandle(url: String): Boolean = true
        override fun keyOf(url: String): String = url
        override suspend fun fetch(url: String): ShareInfo = throw UnsupportedOperationException("tidak dipakai")
        override fun resolveDownload(file: RemoteFile, probe: HeadProbe): List<DownloadSource> =
            listOf(DownloadSource(tag, file.dlink))
    }

    /**
     * v0.36.587 r3 (M11): sesi kedua, sumber pemilik validator tidak muncul lagi (probe gagal,
     * daftar hanya sumber lain). .part tidak boleh nyangkut permanen: ulang dari nol, sisa lama
     * disisihkan (lama), hasil utuh versi yang diunduh sekarang.
     */
    @Test fun secondSessionValidatorOwnerMissingRestartsAndSetsAside() {
        server.route("/b.bin") { ex, _ -> FakeServer.serveData(ex, bData) }
        val dl = ZipDownloader(extractorFor = { taggedExtractor("dlink") })
        val info = share(rf("/Album/b.bin", bData.size, "${server.base}/b.bin"))
        val plan = items(dl, info)
        val bName = plan.single().name
        val k = 90_000
        val folder = MemoryFolder()
        folder.partials[bName] = FakeServer.pattern(k, 99) // byte versi/sumber lain
        folder.validators[bName] = "\"v1\"" to "sumber-lama"
        val (failed, _) = runFolder(dl, plan, folder)

        assertTrue(failed.isEmpty())
        assertTrue(bData.contentEquals(folder.finals.getValue(bName)))
        assertEquals(k, folder.asides.getValue("$bName (lama)").size) // sisa lama disisihkan, tidak dihapus/ditambal
        val h = server.hitsOn("/b.bin")
        assertEquals(1, h.size)
        assertNull(h[0].range) // ulang dari nol, bukan dilewati tanpa request
        assertNull(h[0].ifRange)
        assertTrue(folder.calls.contains("begin:$bName:0"))
    }

    /**
     * v0.36.587 r3 (M11): validator dari CDN boleh dilanjutkan lewat dlink (CDN hasil redirect
     * dlink, satu keluarga). Sesi probe CDN gagal tidak memaksa ulang dari nol.
     */
    @Test fun cdnValidatorResumesThroughDlink() {
        val k = 90_000
        server.route("/b.bin") { ex, _ ->
            val a = Regex("bytes=(\\d+)-").matchEntire(ex.header("Range").orEmpty().trim())?.groupValues?.get(1)?.toInt() ?: 0
            if (a == 0) {
                val o = ex.begin(200, bData.size.toLong(), "Content-Type" to "application/octet-stream", "ETag" to "\"v1\"")
                o.write(bData); o.flush()
            } else {
                val o = ex.begin(206, (bData.size - a).toLong(), "Content-Type" to "application/octet-stream",
                    "Content-Range" to "bytes $a-${bData.size - 1}/${bData.size}", "ETag" to "\"v1\"")
                o.write(bData, a, bData.size - a); o.flush()
            }
        }
        val dl = ZipDownloader(extractorFor = { taggedExtractor("dlink") })
        val info = share(rf("/Album/b.bin", bData.size, "${server.base}/b.bin"))
        val plan = items(dl, info)
        val bName = plan.single().name
        val folder = MemoryFolder()
        folder.partials[bName] = bData.copyOf(k)
        folder.validators[bName] = "\"v1\"" to "CDN"
        val (failed, _) = runFolder(dl, plan, folder)

        assertTrue(failed.isEmpty())
        assertTrue(bData.contentEquals(folder.finals.getValue(bName)))
        assertTrue(folder.asides.isEmpty()) // dilanjutkan, bukan diulang/disishkan
        val h = server.hitsOn("/b.bin")
        assertEquals(1, h.size)
        assertEquals("bytes=$k-", h[0].range)
        assertEquals("\"v1\"", h[0].ifRange)
    }

    @Test fun fullPartWithChangedWeakValidatorIsNotPromotedBlindly() {
        // v0.36.600: .part persis ukuran rencana tapi ETag lemah berubah di 416 = versi lain;
        // jangan diresmikan, ulang dari awal dan sisa lama disisihkan.
        val baru = FakeServer.pattern(bData.size, 77)
        server.route("/b.bin") { ex, _ ->
            if (ex.header("Range") == null) {
                val o = ex.begin(200, baru.size.toLong(), "Content-Type" to "application/octet-stream", "ETag" to "W/\"v2\"")
                o.write(baru); o.flush()
            } else {
                val o = ex.begin(416, 0, "Content-Range" to "bytes */${baru.size}", "ETag" to "W/\"v2\"")
                o.flush()
            }
        }
        val dl = ZipDownloader(extractorFor = { taggedExtractor("fake") })
        val info = share(rf("/Album/b.bin", bData.size, "${server.base}/b.bin"))
        val plan = items(dl, info)
        val bName = plan.single().name
        val folder = MemoryFolder()
        folder.partials[bName] = bData
        folder.validators[bName] = "W/\"v1\"" to "fake"
        val (failed, _) = runFolder(dl, plan, folder)

        assertTrue(failed.isEmpty())
        assertTrue(baru.contentEquals(folder.finals.getValue(bName)))
        assertTrue(bData.contentEquals(folder.asides.getValue("$bName (lama)")))
        val h = server.hitsOn("/b.bin")
        assertEquals(2, h.size)
        assertEquals("bytes=${bData.size}-", h[0].range)
        assertNull(h[1].range)
    }

    @Test fun fullPartIsPromotedWhen416HasNoTotal() {
        // v0.36.600 r2: 416 tanpa Content-Range bukan bukti versi berubah; .part penuh tidak boleh nyangkut
        server.route("/b.bin") { ex, _ ->
            val o = ex.begin(416, 0)
            o.flush()
        }
        val dl = ZipDownloader(extractorFor = { taggedExtractor("fake") })
        val info = share(rf("/Album/b.bin", bData.size, "${server.base}/b.bin"))
        val plan = items(dl, info)
        val bName = plan.single().name
        val folder = MemoryFolder()
        folder.partials[bName] = bData
        folder.validators[bName] = "\"v1\"" to "fake"
        val (failed, _) = runFolder(dl, plan, folder)

        assertTrue(failed.isEmpty())
        assertTrue(bData.contentEquals(folder.finals.getValue(bName)))
        assertTrue(folder.asides.isEmpty())
        assertEquals(1, server.hitsOn("/b.bin").size)
    }

    @Test fun resume416TotalBelowPlanIsNotFinalizedTruncated() {
        // v0.36.613 (M-B): rencana 220 ribu, .part 110 ribu, server kini hanya 110 ribu dan
        // menjawab 416 total persis byte yang ada. Dulu COMPLETE + file terpotong diresmikan;
        // sekarang menyusut dinilai terang dan tidak ada file final.
        val kecil = FakeServer.pattern(110_000, 78)
        server.route("/b.bin") { ex, _ ->
            if (ex.header("Range") == null) {
                val o = ex.begin(200, kecil.size.toLong(), "Content-Type" to "application/octet-stream")
                o.write(kecil); o.flush()
            } else {
                val o = ex.begin(416, 0, "Content-Range" to "bytes */${kecil.size}")
                o.flush()
            }
        }
        val dl = ZipDownloader(extractorFor = { taggedExtractor("fake") })
        val info = share(rf("/Album/b.bin", bData.size, "${server.base}/b.bin"))
        val plan = items(dl, info)
        val bName = plan.single().name
        val folder = MemoryFolder()
        folder.partials[bName] = bData.copyOf(kecil.size)
        val (failed, _) = runFolder(dl, plan, folder)

        assertTrue(failed.isNotEmpty())
        assertTrue(folder.finals.isEmpty())
    }

    @Test fun cancelKeepsThePartForNextTime() {
        // server mengirim 50.000 byte pertama lalu diam: unduhan dibatalkan saat byte pertama sudah tertulis
        server.route("/slow.bin") { ex, _ ->
            val o = ex.begin(200, bData.size.toLong(), "Content-Type" to "application/octet-stream")
            o.write(bData, 0, 50_000)
            o.flush()
            Thread.sleep(60_000)
        }
        val fake = FakeExtractor()
        val dl = ZipDownloader(extractorFor = { fake })
        val info = share(rf("/Album/slow.bin", bData.size, "${server.base}/slow.bin"))
        val plan = items(dl, info)
        val name = plan.single().name
        val folder = MemoryFolder()
        runBlocking {
            val job = launch(Dispatchers.Default) {
                val self = coroutineContext[Job]!!
                dl.downloadToFolder(plan, folder) { p ->
                    if (p.fileBytes > 0L) {
                        self.cancel()
                        dl.abortActive() // seperti Batal di service: putus koneksi supaya tidak menunggu timeout baca
                    }
                }
            }
            job.join()
        }

        assertEquals(1, folder.aborted)
        assertTrue(folder.finals.isEmpty()) // tidak diresmikan
        val part = folder.partials.getValue(name)
        assertTrue(part.isNotEmpty() && part.size < bData.size)
        assertTrue(bData.copyOf(part.size).contentEquals(part)) // sisa = awal file apa adanya, siap diteruskan
    }
}
