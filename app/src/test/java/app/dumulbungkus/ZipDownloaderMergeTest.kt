package app.dumulbungkus

import app.dumulbungkus.download.FailedFile
import app.dumulbungkus.download.ZipDirectory
import app.dumulbungkus.download.ZipDownloader
import app.dumulbungkus.extract.RemoteFile
import app.dumulbungkus.extract.ShareInfo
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
import java.util.concurrent.TimeUnit
import java.util.zip.CRC32
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * v0.36.193 (Fase 3, harness engine): pagar karakterisasi [ZipDownloader.mergeToZip] (Lanjutkan dari zip lama), memakai
 * [FakeServer] dan [FakeExtractor] dari [EngineTestKit]. Ini satu-satunya jalur "sisa terpotong" yang bisa diuji tanpa
 * [FolderSink] SAF: entry lama disalin ke zip baru, yang kurang diteruskan dari byte terakhir lewat header Range.
 *
 * Mengunci perilaku SEKARANG, seperti [ZipDownloaderEngineTest]: kalau bedah engine mengubahnya, berhenti dan periksa.
 * Zip lama dirakit programatis: yang rapi lewat [ZipOutputStream], yang terpotong (app ditutup paksa) lewat entry STORED yang
 * baru ditulis sebagian lalu tidak pernah ditutup, supaya jumlah byte yang tersisa persis diketahui.
 */
class ZipDownloaderMergeTest {
    @get:Rule val timeout: Timeout = Timeout(120, TimeUnit.SECONDS)

    private lateinit var server: FakeServer

    @Before fun up() {
        server = FakeServer()
    }

    @After fun down() {
        server.close()
    }

    private val aData = FakeServer.pattern(60_000, 11)
    private val bData = FakeServer.pattern(220_000, 12)
    private val cData = FakeServer.pattern(90_000, 13)

    private fun rf(path: String, size: Int, url: String) =
        RemoteFile(path = path, name = path.substringAfterLast('/'), size = size.toLong(), dlink = url)

    private fun share(vararg files: RemoteFile) = ShareInfo(title = "/Album", files = files.toList(), all = files.toList())

    private fun ZipOutputStream.put(name: String, data: ByteArray, upTo: Int = data.size) {
        putNextEntry(ZipEntry(name))
        write(data, 0, upTo)
        closeEntry()
    }

    /** Zip lama yang rapi (ditutup normal); [upTo] pada [put] membuat satu entry lebih pendek dari aslinya. */
    private fun zipOf(block: ZipOutputStream.() -> Unit): ByteArray {
        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { z ->
            z.setLevel(Deflater.NO_COMPRESSION)
            z.block()
        }
        return baos.toByteArray()
    }

    /** Zip yang terpotong: [aName] utuh, lalu [bName] baru tertulis [k] byte dari [bData] dan zipnya tidak pernah ditutup. */
    private fun truncatedZip(aName: String, aData: ByteArray, bName: String, bData: ByteArray, k: Int): ByteArray {
        val baos = ByteArrayOutputStream()
        val z = ZipOutputStream(baos)
        z.setLevel(Deflater.NO_COMPRESSION)
        z.put(aName, aData)
        val e = ZipEntry(bName)
        e.method = ZipEntry.STORED
        e.size = bData.size.toLong()
        e.compressedSize = bData.size.toLong()
        e.crc = CRC32().also { it.update(bData) }.value
        z.putNextEntry(e)
        z.write(bData, 0, k)
        return baos.toByteArray() // sengaja tidak ditutup: tanpa direktori tengah, entry terakhir terpotong
    }

    private fun readZip(bytes: ByteArray): Map<String, ByteArray> {
        val entries = LinkedHashMap<String, ByteArray>()
        ZipInputStream(ByteArrayInputStream(bytes)).use { z ->
            while (true) {
                val e = z.nextEntry ?: break
                entries[e.name] = z.readBytes()
            }
        }
        return entries
    }

    private class Merged(val still: List<FailedFile>, val entries: Map<String, ByteArray>)

    private fun merge(dl: ZipDownloader, failed: List<FailedFile>, old: ByteArray): Merged {
        val out = ByteArrayOutputStream()
        val still = runBlocking { dl.mergeToZip(failed, ByteArrayInputStream(old), out) { } }
        return Merged(still, readZip(out.toByteArray()))
    }

    @Test fun completeEntriesAreCopiedAsIsAndOldReportIsDropped() {
        val fake = FakeExtractor()
        val dl = ZipDownloader(extractorFor = { fake })
        server.route("/a.bin") { ex, _ -> FakeServer.serveData(ex, aData) }
        val info = share(rf("/Album/a.bin", aData.size, "${server.base}/a.bin"))
        val plan = dl.plan(info, true, true)
        val aName = plan.single().name
        val extra = "Album/extra.txt"
        val extraData = "bukan bagian rencana".toByteArray()
        val old = zipOf {
            put(extra, extraData)
            put(aName, aData)
            put(ZipDirectory.REPORT_NAME, "laporan lama".toByteArray())
        }
        val m = merge(dl, plan, old)

        assertTrue(m.still.isEmpty())
        assertEquals(listOf(extra, aName), m.entries.keys.toList()) // urutan zip lama; _gagal.txt lama tidak ikut
        assertTrue(extraData.contentEquals(m.entries.getValue(extra)))
        assertTrue(aData.contentEquals(m.entries.getValue(aName)))
        assertTrue(server.hits.isEmpty()) // yang sudah utuh tidak diunduh lagi
    }

    @Test fun cleanlyClosedPartialEntryResumesFromItsLastByte() {
        val fake = FakeExtractor()
        val dl = ZipDownloader(extractorFor = { fake })
        server.route("/b.bin") { ex, _ -> FakeServer.serveData(ex, bData) }
        val info = share(rf("/Album/b.bin", bData.size, "${server.base}/b.bin"))
        val plan = dl.plan(info, true, true)
        val bName = plan.single().name
        val aName = "Album/a.bin" // ada di zip lama, tidak di daftar gagal: disalin apa adanya
        val k = 80_000
        val old = zipOf {
            put(aName, aData)
            put(bName, bData, upTo = k) // dibatalkan di tengah: entry tertutup rapi tapi pendek
            put(ZipDirectory.REPORT_NAME, "laporan lama".toByteArray())
        }
        val m = merge(dl, plan, old)

        assertTrue(m.still.isEmpty())
        assertEquals(listOf(aName, bName), m.entries.keys.toList())
        assertTrue(aData.contentEquals(m.entries.getValue(aName)))
        assertTrue(bData.contentEquals(m.entries.getValue(bName))) // k byte lama + sisanya, tanpa lubang atau tumpang tindih
        val h = server.hitsOn("/b.bin")
        assertEquals(1, h.size)
        assertEquals("bytes=$k-", h[0].range)
    }

    @Test fun truncatedZipResumesLastEntryAndDownloadsTheMissingFile() {
        val fake = FakeExtractor()
        val dl = ZipDownloader(extractorFor = { fake })
        server.route("/a.bin") { ex, _ -> FakeServer.serveData(ex, aData) }
        server.route("/b.bin") { ex, _ -> FakeServer.serveData(ex, bData) }
        server.route("/c.bin") { ex, _ -> FakeServer.serveData(ex, cData) }
        val info = share(
            rf("/Album/a.bin", aData.size, "${server.base}/a.bin"),
            rf("/Album/b.bin", bData.size, "${server.base}/b.bin"),
            rf("/Album/c.bin", cData.size, "${server.base}/c.bin"),
        )
        val plan = dl.plan(info, true, true)
        val (aName, bName, cName) = plan.map { it.name }
        val k = 70_000
        val m = merge(dl, plan, truncatedZip(aName, aData, bName, bData, k))

        assertTrue(m.still.isEmpty())
        assertEquals(listOf(aName, bName, cName), m.entries.keys.toList())
        assertTrue(aData.contentEquals(m.entries.getValue(aName)))
        assertTrue(bData.contentEquals(m.entries.getValue(bName)))
        assertTrue(cData.contentEquals(m.entries.getValue(cName)))
        assertTrue(server.hitsOn("/a.bin").isEmpty()) // utuh di zip lama
        val hb = server.hitsOn("/b.bin")
        assertEquals(1, hb.size)
        assertEquals("bytes=$k-", hb[0].range) // yang terpotong diteruskan dari byte terakhir yang terbaca
        val hc = server.hitsOn("/c.bin")
        assertEquals(1, hc.size)
        assertNull(hc[0].range) // yang tidak ada sama sekali diunduh penuh di akhir
    }

    @Test fun stillFailingFileIsReportedWhileOldContentIsKept() {
        val fake = FakeExtractor()
        val dl = ZipDownloader(extractorFor = { fake })
        server.route("/a.bin") { ex, _ -> FakeServer.serveData(ex, aData) }
        server.route("/c.bin") { ex, _ -> FakeServer.serveStatus(ex, 500) }
        val info = share(
            rf("/Album/a.bin", aData.size, "${server.base}/a.bin"),
            rf("/Album/c.bin", cData.size, "${server.base}/c.bin"),
        )
        val plan = dl.plan(info, true, true)
        val (aName, cName) = plan.map { it.name }
        val old = zipOf { put(aName, aData) }
        val m = merge(dl, plan, old)

        assertEquals(1, m.still.size)
        assertEquals(cName, m.still[0].name)
        assertTrue(m.still[0].reason.contains("HTTP 500"))
        assertEquals(listOf(aName, ZipDirectory.REPORT_NAME), m.entries.keys.toList())
        assertTrue(aData.contentEquals(m.entries.getValue(aName))) // isi lama selamat
        assertTrue(String(m.entries.getValue(ZipDirectory.REPORT_NAME)).contains("c.bin"))
        assertEquals(3, server.hitsOn("/c.bin").size) // MAX_ATTEMPTS
        assertTrue(server.hitsOn("/a.bin").isEmpty())
    }

    /**
     * v0.36.195: karakterisasi `entry.done >= ff.file.size` di [ZipDownloader.mergeToZip]. Entry lama yang LEBIH PANJANG dari
     * ukuran rencana dianggap sudah penuh: disalin apa adanya (tidak dipotong, tidak diunduh ulang, nol request) dan tidak
     * dilaporkan gagal. Mengunci perilaku sekarang; kalau bedah engine mengubahnya, berhenti dan periksa.
     */
    @Test fun oldEntryLongerThanPlannedSizeCountsAsCompleteAndIsKeptWhole() {
        val fake = FakeExtractor()
        val dl = ZipDownloader(extractorFor = { fake })
        server.route("/b.bin") { ex, _ -> FakeServer.serveData(ex, bData) }
        val planned = 100_000
        val info = share(rf("/Album/b.bin", planned, "${server.base}/b.bin"))
        val plan = dl.plan(info, true, true)
        val bName = plan.single().name
        val longer = planned + 5_000
        val old = zipOf { put(bName, bData, upTo = longer) }
        val m = merge(dl, plan, old)

        assertTrue(m.still.isEmpty())
        assertEquals(listOf(bName), m.entries.keys.toList()) // tanpa _gagal.txt
        assertEquals(longer, m.entries.getValue(bName).size) // utuh seperti di zip lama, tidak dipotong ke ukuran rencana
        assertTrue(bData.copyOf(longer).contentEquals(m.entries.getValue(bName)))
        assertTrue(server.hits.isEmpty())
    }
}
