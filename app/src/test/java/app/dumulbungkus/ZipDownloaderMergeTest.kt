package app.dumulbungkus

import app.dumulbungkus.core.RemoteFile
import app.dumulbungkus.core.ShareInfo
import app.dumulbungkus.download.FailedFile
import app.dumulbungkus.download.ZipDirectory
import app.dumulbungkus.download.ZipDownloader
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

    private class Merged(val still: List<FailedFile>, val entries: Map<String, ByteArray>, val brokenExtra: List<String> = emptyList())

    private fun merge(dl: ZipDownloader, failed: List<FailedFile>, old: ByteArray): Merged {
        val out = ByteArrayOutputStream()
        // v0.36.562 (H4): zip lama dibuka dua kali (periksa CRC, lalu salin)
        val r = runBlocking { dl.mergeToZip(failed, { ByteArrayInputStream(old) }, out) { } }
        return Merged(r.still, readZip(out.toByteArray()), r.brokenExtra)
    }

    /** Balik satu byte di tengah isi [data] di dalam [zip] (entry tanpa kompresi: isinya tertulis apa adanya), CRC jadi tidak cocok. */
    private fun corrupt(zip: ByteArray, data: ByteArray): ByteArray {
        val out = zip.copyOf()
        val needle = data.copyOf(64)
        var at = -1
        outer@ for (i in 0..out.size - needle.size) {
            for (j in needle.indices) if (out[i + j] != needle[j]) continue@outer
            at = i
            break
        }
        check(at >= 0) { "isi entry tidak ketemu di zip" }
        out[at + 100] = (out[at + 100].toInt() xor 0xFF).toByte()
        return out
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

    @Test fun extraEntriesZipSlipDibersihkanDanBentrokDiberiNomor() {
        // v0.36.601: entry luar rencana dari zip lama tidak diteruskan apa adanya; "../Album/a.bin"
        // dibersihkan jadi "Album/a.bin" lalu bentrok rencana jadi "Album/a (2).bin", bukan
        // ZipException dan bukan zip-slip di zip baru.
        val fake = FakeExtractor()
        val dl = ZipDownloader(extractorFor = { fake })
        val info = share(rf("/Album/a.bin", aData.size, "${server.base}/a.bin"))
        val plan = dl.plan(info, true, true)
        val aName = plan.single().name
        val old = zipOf {
            put("../Album/a.bin", "selundupan".toByteArray())
            put("/abs.txt", "abs".toByteArray())
            put("..\\win.txt", "win".toByteArray())
            put(aName, aData)
        }
        val m = merge(dl, plan, old)
        assertTrue(m.still.isEmpty())
        assertEquals(listOf("Album/a (2).bin", "abs.txt", "win.txt", aName), m.entries.keys.toList())
        assertTrue(server.hits.isEmpty())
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
     * v0.36.562 (H4, menggantikan karakterisasi v0.36.195): entry lama yang LEBIH PANJANG dari ukuran rencana tidak
     * lagi dianggap utuh dan disalin apa adanya — itu versi file lain. Byte lamanya dibuang, file diunduh ulang penuh
     * (satu permintaan tanpa Range), hasilnya persis ukuran rencana, tanpa `_gagal.txt`.
     */
    @Test fun oldEntryLongerThanPlannedSizeIsRedownloadedNotKept() {
        val fake = FakeExtractor()
        val dl = ZipDownloader(extractorFor = { fake })
        val planned = 100_000
        val plannedData = bData.copyOf(planned)
        server.route("/b.bin") { ex, _ -> FakeServer.serveData(ex, plannedData) }
        val info = share(rf("/Album/b.bin", planned, "${server.base}/b.bin"))
        val plan = dl.plan(info, true, true)
        val bName = plan.single().name
        val old = zipOf { put(bName, bData, upTo = planned + 5_000) }
        val m = merge(dl, plan, old)

        assertTrue(m.still.isEmpty())
        assertEquals(listOf(bName), m.entries.keys.toList()) // tanpa _gagal.txt
        assertTrue(plannedData.contentEquals(m.entries.getValue(bName))) // hasil unduh ulang, bukan entry lama kepanjangan
        val h = server.hitsOn("/b.bin")
        assertEquals(1, h.size)
        assertNull(h[0].range) // penuh dari awal, bukan diteruskan dari byte lama
    }

    /**
     * v0.36.562 (H4): entry rencana yang korup (CRC tidak cocok) tidak disalin ke zip baru (dulu byte korupnya tertulis
     * dan zip baru memberi CRC baru, gabungan dinyatakan sukses). Sekarang diunduh ulang penuh dan hasilnya utuh.
     */
    @Test fun corruptPlannedEntryIsRedownloadedNotLaundered() {
        val fake = FakeExtractor()
        val dl = ZipDownloader(extractorFor = { fake })
        server.route("/a.bin") { ex, _ -> FakeServer.serveData(ex, aData) }
        val info = share(rf("/Album/a.bin", aData.size, "${server.base}/a.bin"))
        val plan = dl.plan(info, true, true)
        val aName = plan.single().name
        val old = corrupt(zipOf { put(aName, aData) }, aData)
        val m = merge(dl, plan, old)

        assertTrue(m.still.isEmpty())
        // sesudah entry korup sisa zip lama tidak bisa dienumerasi (bisa jadi ada file di luar rencana), jadi tetap
        // dilaporkan: gabungan tidak dinyatakan lengkap dan zip lama tidak terhapus otomatis
        assertEquals(listOf(aName, ZipDirectory.REPORT_NAME), m.entries.keys.toList())
        assertEquals(1, m.brokenExtra.size)
        assertTrue(m.brokenExtra[0].contains("tidak terbaca"))
        assertTrue(aData.contentEquals(m.entries.getValue(aName))) // isi benar dari unduh ulang, bukan byte korup
        assertEquals(1, server.hitsOn("/a.bin").size)
    }

    /**
     * v0.36.562 (H4): entry di luar rencana yang korup tidak disalin dan tidak hilang diam-diam: masuk brokenExtra dan
     * `_gagal.txt`, jadi gabungan tidak dinyatakan lengkap (zip lama tidak terhapus otomatis).
     */
    @Test fun corruptExtraEntryIsReportedNotSilentlyDropped() {
        val fake = FakeExtractor()
        val dl = ZipDownloader(extractorFor = { fake })
        server.route("/a.bin") { ex, _ -> FakeServer.serveData(ex, aData) }
        val info = share(rf("/Album/a.bin", aData.size, "${server.base}/a.bin"))
        val plan = dl.plan(info, true, true)
        val aName = plan.single().name
        val extra = "Album/extra.bin"
        val old = corrupt(
            zipOf {
                put(extra, cData)
                put(aName, aData)
            },
            cData,
        )
        val m = merge(dl, plan, old)

        assertTrue(m.still.isEmpty()) // file rencana beres (diunduh ulang); yang korup bukan bahan coba ulang
        assertEquals(1, m.brokenExtra.size)
        assertTrue(m.brokenExtra[0].contains(extra))
        // extra korup tidak disalin; entry rencana sesudahnya tidak terbaca dari zip lama, jadi diunduh ulang
        assertEquals(listOf(aName, ZipDirectory.REPORT_NAME), m.entries.keys.toList())
        assertTrue(aData.contentEquals(m.entries.getValue(aName)))
        assertEquals(1, server.hitsOn("/a.bin").size)
        assertTrue(String(m.entries.getValue(ZipDirectory.REPORT_NAME)).contains(extra))
    }

    /**
     * v0.36.570 (NB-M3): entry rencana DEFLATED terpotong persis sesudah datanya, sebelum descriptor/CRC.
     * Ukuran terbaca persis rencana tapi CRC tidak pernah terbukti; dulu dinyatakan utuh apa adanya.
     * Sekarang byte lamanya tidak disalin dan file diunduh ulang penuh.
     */
    @Test fun truncatedExactlyAtPlannedSizeIsRedownloadedNotKept() {
        val fake = FakeExtractor()
        val dl = ZipDownloader(extractorFor = { fake })
        server.route("/a.bin") { ex, _ -> FakeServer.serveData(ex, aData) }
        val info = share(rf("/Album/a.bin", aData.size, "${server.base}/a.bin"))
        val plan = dl.plan(info, true, true)
        val aName = plan.single().name
        // header lokal DEFLATED ber-descriptor (bit 3), data terkompresi utuh, lalu EOF sebelum descriptor
        val def = Deflater(Deflater.DEFAULT_COMPRESSION, true)
        def.setInput(aData)
        def.finish()
        val comp = ByteArray(aData.size + 1024)
        val compLen = def.deflate(comp)
        def.end()
        val baos = ByteArrayOutputStream()
        fun le16(v: Int) { baos.write(v and 0xFF); baos.write((v ushr 8) and 0xFF) }
        fun le32(v: Long) { for (i in 0..3) baos.write(((v ushr (8 * i)) and 0xFF).toInt()) }
        le32(0x04034b50); le16(20); le16(0x08); le16(8); le16(0); le16(0)
        le32(0); le32(0); le32(0) // crc + ukuran di descriptor yang hilang
        val nameBytes = aName.toByteArray()
        le16(nameBytes.size); le16(0)
        baos.write(nameBytes)
        baos.write(comp, 0, compLen) // EOF di sini: descriptor tidak pernah sampai
        val m = merge(dl, plan, baos.toByteArray())

        assertTrue(m.still.isEmpty())
        assertEquals(listOf(aName), m.entries.keys.toList())
        assertTrue(aData.contentEquals(m.entries.getValue(aName)))
        assertEquals(1, server.hitsOn("/a.bin").size) // diunduh ulang, bukan diterima apa adanya
    }
}
