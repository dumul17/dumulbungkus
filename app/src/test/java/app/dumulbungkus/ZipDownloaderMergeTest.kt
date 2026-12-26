package app.dumulbungkus

import app.dumulbungkus.core.RemoteFile
import app.dumulbungkus.core.ShareInfo
import app.dumulbungkus.download.FailedFile
import app.dumulbungkus.download.ZipDirectory
import app.dumulbungkus.download.ZipDownloader
import app.dumulbungkus.download.ZipEntryValidator
import app.dumulbungkus.download.ZipSink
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

    /** Entry zip lama sesudah 623: validator di komentar/extra entry. */
    private fun ZipOutputStream.putV(name: String, data: ByteArray, validator: String, upTo: Int = data.size) {
        val e = ZipEntry(name)
        ZipEntryValidator.applyTo(e, validator, "fake")
        putNextEntry(e)
        write(data, 0, upTo)
        closeEntry()
    }

    /** Baca entry + extra-nya (validator) dari zip hasil. */
    private fun readExtras(bytes: ByteArray): Map<String, Pair<String, String?>?> {
        val out = LinkedHashMap<String, Pair<String, String?>?>()
        ZipInputStream(ByteArrayInputStream(bytes)).use { z ->
            while (true) {
                val e = z.nextEntry ?: break
                out[e.name] = ZipEntryValidator.decode(e.extra)
                z.readBytes()
            }
        }
        return out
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

    private class Merged(val still: List<FailedFile>, val entries: Map<String, ByteArray>, val brokenExtra: List<String> = emptyList(), val raw: ByteArray = ByteArray(0))

    private fun merge(dl: ZipDownloader, failed: List<FailedFile>, old: ByteArray): Merged {
        val out = ByteArrayOutputStream()
        // v0.36.562 (H4): zip lama dibuka dua kali (periksa CRC, lalu salin)
        val r = runBlocking { dl.mergeToZip(failed, { ByteArrayInputStream(old) }, out) { } }
        val bytes = out.toByteArray()
        return Merged(r.still, readZip(bytes), r.brokenExtra, bytes)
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

    @Test fun legacyCompleteEntryWithoutValidatorIsRedownloadedAndOldReportIsDropped() {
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
        // v0.36.623 (M-C): tanpa validator tidak ada bukti versi sama, jadi diunduh ulang penuh
        assertEquals(1, server.hitsOn("/a.bin").size)
        assertNull(server.hitsOn("/a.bin")[0].range)
    }

    @Test fun extraEntriesZipSlipDibersihkanDanBentrokDiberiNomor() {
        // v0.36.601: entry luar rencana dari zip lama tidak diteruskan apa adanya; "../Album/a.bin"
        // dibersihkan jadi "Album/a.bin" lalu bentrok rencana jadi "Album/a (2).bin", bukan
        // ZipException dan bukan zip-slip di zip baru.
        val fake = FakeExtractor()
        val dl = ZipDownloader(extractorFor = { fake })
        server.route("/a.bin") { ex, _ -> FakeServer.serveData(ex, aData) }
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
        assertEquals(1, server.hitsOn("/a.bin").size) // entry rencana tanpa validator diunduh ulang
    }

    @Test fun legacyPartialEntryWithoutValidatorIsRedownloadedInFull() {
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
        assertTrue(bData.contentEquals(m.entries.getValue(bName)))
        val h = server.hitsOn("/b.bin")
        assertEquals(1, h.size)
        assertNull(h[0].range) // v0.36.623: tanpa validator byte lama tidak disambung, unduh penuh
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
        assertEquals(1, server.hitsOn("/a.bin").size) // utuh tapi tanpa validator: diunduh ulang
        val hb = server.hitsOn("/b.bin")
        assertEquals(1, hb.size)
        assertNull(hb[0].range) // terpotong tanpa validator: unduh penuh, bukan sambungan campuran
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
        assertEquals(1, server.hitsOn("/a.bin").size) // tanpa validator diunduh ulang, berhasil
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

    /**
     * v0.36.623 (M-C): entry utuh bervalidator yang terbukti sama (206 byte terakhir + ETag sama) disalin tanpa
     * mengunduh isi; satu-satunya permintaan adalah probe satu byte, dan validatornya ikut tertulis lagi.
     */
    @Test fun provenCompleteEntryIsCopiedWithOnlyAProbe() {
        val fake = FakeExtractor()
        val dl = ZipDownloader(extractorFor = { fake })
        server.route("/a.bin") { ex, _ ->
            val o = ex.begin(206, 1, "Content-Range" to "bytes ${aData.size - 1}-${aData.size - 1}/${aData.size}", "ETag" to "\"v1\"")
            o.write(aData, aData.size - 1, 1); o.flush()
        }
        val info = share(rf("/Album/a.bin", aData.size, "${server.base}/a.bin"))
        val plan = dl.plan(info, true, true)
        val aName = plan.single().name
        val old = zipOf { putV(aName, aData, "\"v1\"") }
        val m = merge(dl, plan, old)

        assertTrue(m.still.isEmpty())
        assertEquals(listOf(aName), m.entries.keys.toList())
        assertTrue(aData.contentEquals(m.entries.getValue(aName)))
        val h = server.hitsOn("/a.bin")
        assertEquals(1, h.size)
        assertEquals("bytes=${aData.size - 1}-${aData.size - 1}", h[0].range)
        assertEquals("\"v1\"", h[0].ifRange)
        assertEquals("\"v1\"" to "fake", readExtras(m.raw)[aName])
    }

    /** v0.36.623 (M-C): validator berubah = isi lama tidak dinyatakan hasil sekarang; unduh ulang penuh versi baru. */
    @Test fun changedValidatorEntryIsRedownloadedNotKept() {
        val fake = FakeExtractor()
        val dl = ZipDownloader(extractorFor = { fake })
        val newData = FakeServer.pattern(aData.size, 99) // ukuran sama, isi beda
        server.route("/a.bin") { ex, nth ->
            if (nth == 1) {
                val o = ex.begin(206, 1, "Content-Range" to "bytes ${aData.size - 1}-${aData.size - 1}/${aData.size}", "ETag" to "\"v2\"")
                o.write(newData, newData.size - 1, 1); o.flush()
            } else {
                val o = ex.begin(200, newData.size.toLong(), "ETag" to "\"v2\"")
                o.write(newData); o.flush()
            }
        }
        val info = share(rf("/Album/a.bin", aData.size, "${server.base}/a.bin"))
        val plan = dl.plan(info, true, true)
        val aName = plan.single().name
        val m = merge(dl, plan, zipOf { putV(aName, aData, "\"v1\"") })

        assertTrue(m.still.isEmpty())
        assertEquals(listOf(aName), m.entries.keys.toList()) // tanpa (lama): unduh ulangnya berhasil
        assertTrue(newData.contentEquals(m.entries.getValue(aName)))
        assertEquals(2, server.hitsOn("/a.bin").size) // probe + unduh penuh
        assertNull(server.hitsOn("/a.bin")[1].range)
        assertEquals("\"v2\"" to "fake", readExtras(m.raw)[aName])
    }

    /** v0.36.623 (M-C): tidak terbukti + unduh ulang gagal = isi lama diselamatkan "(lama)", file tetap gagal. */
    @Test fun unprovenEntryRescuedAsLamaWhenRedownloadFails() {
        val fake = FakeExtractor()
        val dl = ZipDownloader(extractorFor = { fake })
        server.route("/a.bin") { ex, _ -> FakeServer.serveStatus(ex, 500) }
        val info = share(rf("/Album/a.bin", aData.size, "${server.base}/a.bin"))
        val plan = dl.plan(info, true, true)
        val aName = plan.single().name
        val m = merge(dl, plan, zipOf { put(aName, aData) }) // zip lama tanpa validator

        assertEquals(1, m.still.size)
        assertEquals(listOf("Album/a (lama).bin", ZipDirectory.REPORT_NAME), m.entries.keys.toList())
        assertTrue(aData.contentEquals(m.entries.getValue("Album/a (lama).bin")))
    }

    /** v0.36.623 (M-C): salinan "(lama)" yang sudah ada tidak beranak jadi "(lama 2)" di Lanjutkan berikutnya. */
    @Test fun lamaCopyDoesNotBreedOnNextResume() {
        val fake = FakeExtractor()
        val dl = ZipDownloader(extractorFor = { fake })
        server.route("/a.bin") { ex, _ -> FakeServer.serveStatus(ex, 500) }
        val info = share(rf("/Album/a.bin", aData.size, "${server.base}/a.bin"))
        val plan = dl.plan(info, true, true)
        val aName = plan.single().name
        val old = zipOf {
            put(aName, aData)
            put("Album/a (lama).bin", aData)
        }
        val m = merge(dl, plan, old)

        assertEquals(1, m.still.size)
        assertEquals(listOf("Album/a (lama).bin", ZipDirectory.REPORT_NAME), m.entries.keys.toList())
    }

    /**
     * v0.36.623 r2: "(lama)" beda isi (v0) tidak menelan rescue entry rencana (v1): keduanya disimpan,
     * v1 sebagai "(lama 2)", supaya menghapus zip lama tidak menghilangkan v1.
     */
    @Test fun lamaCopyWithDifferentContentDoesNotSwallowRescue() {
        val fake = FakeExtractor()
        val dl = ZipDownloader(extractorFor = { fake })
        server.route("/a.bin") { ex, _ -> FakeServer.serveStatus(ex, 500) }
        val info = share(rf("/Album/a.bin", aData.size, "${server.base}/a.bin"))
        val plan = dl.plan(info, true, true)
        val aName = plan.single().name
        val v0 = FakeServer.pattern(aData.size, 77) // ukuran sama, isi beda
        val old = zipOf {
            put(aName, aData)
            put("Album/a (lama).bin", v0)
        }
        val m = merge(dl, plan, old)

        assertEquals(1, m.still.size)
        assertEquals(
            listOf("Album/a (lama).bin", "Album/a (lama 2).bin", ZipDirectory.REPORT_NAME),
            m.entries.keys.toList(),
        )
        assertTrue(v0.contentEquals(m.entries.getValue("Album/a (lama).bin")))
        assertTrue(aData.contentEquals(m.entries.getValue("Album/a (lama 2).bin")))
    }

    /** v0.36.623 r2: offline saat probe = merge berhenti sebelum zip baru ditulis, zip lama utuh. */
    @Test fun offlineProbeStopsMergeAndLeavesOldZipUntouched() {
        val fake = FakeExtractor()
        val dl = ZipDownloader(extractorFor = { fake }, isOnline = { false })
        val info = share(rf("/Album/a.bin", aData.size, "${server.base}/a.bin"))
        val plan = dl.plan(info, true, true)
        val aName = plan.single().name
        val old = zipOf { putV(aName, aData, "\"v1\"") }
        val out = ByteArrayOutputStream()
        var thrown: Throwable? = null
        try {
            runBlocking { dl.mergeToZip(plan, { ByteArrayInputStream(old) }, out) { } }
        } catch (t: Throwable) {
            thrown = t
        }
        assertTrue(thrown is java.io.IOException)
        assertEquals(0, out.size()) // tidak ada entry sehat yang berubah jadi "(lama)"
        assertTrue(server.hitsOn("/a.bin").isEmpty())
    }

    /** r3: satu file selalu 500 (online) tidak mengunci merge; isi+validatornya dipertahankan, file sehat tergabung. */
    @Test fun oneUncheckedFileDoesNotLockHealthyMerge() {
        val fake = FakeExtractor()
        val dl = ZipDownloader(extractorFor = { fake })
        server.route("/a.bin") { ex, _ -> FakeServer.serveStatus(ex, 500) }
        server.route("/b.bin") { ex, _ ->
            val o = ex.begin(206, 1, "Content-Range" to "bytes ${bData.size - 1}-${bData.size - 1}/${bData.size}", "ETag" to "\"v1\"")
            o.write(bData, bData.size - 1, 1); o.flush()
        }
        val info = share(rf("/Album/a.bin", aData.size, "${server.base}/a.bin"), rf("/Album/b.bin", bData.size, "${server.base}/b.bin"))
        val plan = dl.plan(info, true, true)
        val old = zipOf { putV(plan[0].name, aData, "\"v1\""); putV(plan[1].name, bData, "\"v1\"") }
        val m = merge(dl, plan, old)
        assertEquals(listOf(plan[0].name), m.still.map { it.name })
        assertTrue(aData.contentEquals(m.entries.getValue(plan[0].name)))
        assertTrue(bData.contentEquals(m.entries.getValue(plan[1].name)))
        assertEquals("\"v1\"" to "fake", readExtras(m.raw)[plan[0].name])
    }

    /** v0.36.625 r2: server error untuk semua file tidak me-retry tiap file; sesudah 3 beruntun probe sekali saja. */
    @Test fun massServerErrorDoesNotRetryEveryFile() {
        val fake = FakeExtractor()
        val dl = ZipDownloader(extractorFor = { fake })
        val datas = listOf(aData, bData, cData, aData, bData, cData)
        val files = datas.mapIndexed { i, d ->
            server.route("/f$i.bin") { ex, _ -> FakeServer.serveStatus(ex, 500) }
            rf("/Album/f$i.bin", d.size, "${server.base}/f$i.bin")
        }
        val plan = dl.plan(share(*files.toTypedArray()), true, true)
        val old = zipOf { plan.forEachIndexed { i, ff -> putV(ff.name, datas[i], "\"v1\"") } }
        val m = merge(dl, plan, old)
        assertEquals(plan.map { it.name }.toSet(), m.still.map { it.name }.toSet())
        plan.forEachIndexed { i, ff -> assertTrue(datas[i].contentEquals(m.entries.getValue(ff.name))) }
        val hits = (0 until 6).sumOf { server.hitsOn("/f$it.bin").size }
        assertTrue("sesudah 3 beruntun probe sekali per file, hits=$hits", hits <= 12)
    }

    /** v0.36.625 r2: tiga file 410 di depan tidak mengunci file sehat keempat; file sehat tetap terverifikasi. */
    @Test fun threeGoneFilesDoNotLockHealthyFourth() {
        val fake = FakeExtractor()
        val dl = ZipDownloader(extractorFor = { fake })
        val datas = listOf(aData, bData, cData, aData)
        val files = datas.mapIndexed { i, d ->
            if (i < 3) {
                server.route("/g$i.bin") { ex, _ -> FakeServer.serveStatus(ex, 410) }
            } else {
                server.route("/g$i.bin") { ex, _ ->
                    val o = ex.begin(206, 1, "Content-Range" to "bytes ${d.size - 1}-${d.size - 1}/${d.size}", "ETag" to "\"v1\"")
                    o.write(d, d.size - 1, 1); o.flush()
                }
            }
            rf("/Album/g$i.bin", d.size, "${server.base}/g$i.bin")
        }
        val plan = dl.plan(share(*files.toTypedArray()), true, true)
        val old = zipOf { plan.forEachIndexed { i, ff -> putV(ff.name, datas[i], "\"v1\"") } }
        val m = merge(dl, plan, old)
        assertEquals(plan.take(3).map { it.name }.toSet(), m.still.map { it.name }.toSet())
        assertTrue(aData.contentEquals(m.entries.getValue(plan[3].name)))
        assertEquals(1, server.hitsOn("/g3.bin").size)
    }

    /** v0.36.623 r2: Jeda yang memutus probe ditunggu lalu probe diulangi, bukan dianggap tidak terbukti. */
    @Test fun pauseDuringProbeWaitsAndRetriesProbe() {
        val fake = FakeExtractor()
        val paused = java.util.concurrent.atomic.AtomicBoolean(false)
        val dl = ZipDownloader(extractorFor = { fake }, isPaused = { paused.get() })
        val entered = java.util.concurrent.CountDownLatch(1)
        server.route("/a.bin") { ex, nth ->
            if (nth == 1) {
                entered.countDown()
                Thread.sleep(10_000) // probe pertama digantung; Jeda memutusnya dari sisi klien
            } else {
                val o = ex.begin(206, 1, "Content-Range" to "bytes ${aData.size - 1}-${aData.size - 1}/${aData.size}", "ETag" to "\"v1\"")
                o.write(aData, aData.size - 1, 1); o.flush()
            }
        }
        val info = share(rf("/Album/a.bin", aData.size, "${server.base}/a.bin"))
        val plan = dl.plan(info, true, true)
        val aName = plan.single().name
        val old = zipOf { putV(aName, aData, "\"v1\"") }
        val out = ByteArrayOutputStream()
        var failure: Throwable? = null
        val worker = Thread {
            try {
                runBlocking { dl.mergeToZip(plan, { ByteArrayInputStream(old) }, out) { } }
            } catch (t: Throwable) {
                failure = t
            }
        }
        worker.start()
        assertTrue(entered.await(10, TimeUnit.SECONDS))
        paused.set(true)
        dl.abortActive() // seperti tombol Jeda: koneksi probe diputus
        Thread.sleep(700)
        paused.set(false) // Lanjutkan: probe harus diulangi, entry tetap disalin
        worker.join(30_000)
        assertTrue(!worker.isAlive)
        assertNull(failure)
        val entries = readZip(out.toByteArray())
        assertEquals(listOf(aName), entries.keys.toList())
        assertTrue(aData.contentEquals(entries.getValue(aName)))
        assertEquals(2, server.hitsOn("/a.bin").size) // probe terputus + probe ulang, tanpa unduh penuh
    }

    /** v0.36.623 r2: label validator bisa dibetulkan sebelum byte pertama; extra alat lain tidak diteruskan. */
    @Test fun zipSinkLabelFixedBeforeFirstByteAndForeignExtraDropped() {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            val sink = ZipSink(zip)
            sink.saveValidator("a.bin", "\"v1\"", "sumber-lama")
            sink.begin("a.bin", 0)
            sink.saveValidator("a.bin", "\"v2\"", "sumber-baru") // percobaan ulang ganti sumber, belum ada byte
            sink.write(aData, 0, 10)
            sink.end()
            // extra Zip64 (0x0001) + extra acak dari zip alat lain: tidak diteruskan beginRaw
            val foreign = byteArrayOf(0x01, 0x00, 0x08, 0x00, 1, 2, 3, 4, 5, 6, 7, 8, 0x55, 0x54, 0x05, 0x00, 1, 0, 0, 0, 0)
            sink.beginRaw("extra.bin", foreign)
            sink.write(aData, 0, 10)
            sink.end()
        }
        val extras = readExtras(out.toByteArray())
        assertEquals("\"v2\"" to "sumber-baru", extras["a.bin"])
        assertNull(extras["extra.bin"])
        ZipInputStream(ByteArrayInputStream(out.toByteArray())).use { z ->
            z.nextEntry; z.readBytes()
            val e = z.nextEntry
            assertEquals("extra.bin", e.name)
            assertTrue(e.extra == null || e.extra.isEmpty())
        }
    }

    /** v0.36.623 (M-C): entry sebagian bervalidator terbukti diteruskan dari byte terakhir, bukan unduh penuh. */
    @Test fun provenPartialEntryResumesFromItsLastByte() {
        val fake = FakeExtractor()
        val dl = ZipDownloader(extractorFor = { fake })
        server.route("/b.bin") { ex, nth ->
            if (nth == 1) { // probe satu byte
                val k = 80_000
                val o = ex.begin(206, 1, "Content-Range" to "bytes $k-$k/${bData.size}", "ETag" to "\"v1\"")
                o.write(bData, k, 1); o.flush()
            } else {
                val h = ex.header("Range")!!
                val a = h.removePrefix("bytes=").removeSuffix("-").toInt()
                val o = ex.begin(206, (bData.size - a).toLong(),
                    "Content-Range" to "bytes $a-${bData.size - 1}/${bData.size}", "ETag" to "\"v1\"")
                o.write(bData, a, bData.size - a); o.flush()
            }
        }
        val info = share(rf("/Album/b.bin", bData.size, "${server.base}/b.bin"))
        val plan = dl.plan(info, true, true)
        val bName = plan.single().name
        val k = 80_000
        val m = merge(dl, plan, zipOf { putV(bName, bData, "\"v1\"", upTo = k) })

        assertTrue(m.still.isEmpty())
        assertTrue(bData.contentEquals(m.entries.getValue(bName)))
        val h = server.hitsOn("/b.bin")
        assertEquals(2, h.size)
        assertEquals("bytes=$k-$k", h[0].range)
        assertEquals("bytes=$k-", h[1].range)
        assertEquals("\"v1\"", h[1].ifRange)
    }

    /** v0.36.623 (M-C): unduhan segar ke zip menulis validator ke komentar+extra entry. */
    @Test fun freshZipDownloadStoresValidatorInEntryCommentAndExtra() {
        val fake = FakeExtractor()
        val dl = ZipDownloader(extractorFor = { fake })
        server.route("/a.bin") { ex, _ ->
            val o = ex.begin(200, aData.size.toLong(), "ETag" to "\"v1\"")
            o.write(aData); o.flush()
        }
        val info = share(rf("/Album/a.bin", aData.size, "${server.base}/a.bin"))
        val out = ByteArrayOutputStream()
        val failed = runBlocking { dl.downloadToZip(info, out) { } }
        assertTrue(failed.isEmpty())
        val aName = dl.plan(info, true, true).single().name
        assertEquals("\"v1\"" to "fake", readExtras(out.toByteArray())[aName])
        // komentar entry (central directory) membawa muatan yang sama
        val tmp = java.io.File.createTempFile("bungkus623", ".zip")
        try {
            tmp.writeBytes(out.toByteArray())
            java.util.zip.ZipFile(tmp).use { zf ->
                assertEquals("DBV1\nfake\n\"v1\"", zf.getEntry(aName).comment)
            }
        } finally {
            tmp.delete()
        }
    }
}
