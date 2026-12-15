package app.dumulbungkus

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
import java.util.zip.ZipInputStream

/**
 * v0.36.201 (Fase 3, pagar HLS): karakterisasi [ZipDownloader] jalur HLS (`pumpHls`) sebelum HLS/VTT dipotong dari engine.
 * Playlist media VOD dan tiga segmen dilayani [FakeServer]; sumbernya ([HlsFakeExtractor]) mengembalikan [DownloadSource.hls],
 * jadi playlist dibaca, segmen diambil berurutan, dan hasilnya ditulis ke zip (test 1) atau folder di memori (test 2) lewat
 * kode engine yang sebenarnya.
 *
 * Mengunci perilaku SEKARANG, seperti [ZipDownloaderEngineTest]: kalau bedah engine mengubahnya, berhenti dan periksa, jangan
 * melonggarkan test. Belum tercakup (menyusul kalau perlu): AES-128, BYTERANGE/fMP4, jalur paralel `hlsParallel`, VTT, DASH.
 * Tidak ada test yang memicu percobaan ulang, jadi tidak ada jeda tunggu (backoff) di sini.
 */
class ZipDownloaderHlsTest {
    @get:Rule val timeout: Timeout = Timeout(120, TimeUnit.SECONDS)

    private lateinit var server: FakeServer

    @Before fun up() {
        server = FakeServer()
    }

    @After fun down() {
        server.close()
    }

    /** Sumber palsu: alamat file (tanpa penanda `#hls`) diserahkan sebagai playlist HLS, seperti yang dilakukan DirectExtractor. */
    private class HlsFakeExtractor : Extractor {
        override val id: String = "fakehls"
        override val label: String = "FakeHls"
        override val needsLogin: Boolean = false

        override fun canHandle(url: String): Boolean = true

        override fun keyOf(url: String): String = url

        override suspend fun fetch(url: String): ShareInfo = throw UnsupportedOperationException("HlsFakeExtractor.fetch tidak dipakai")

        override fun resolveDownload(file: RemoteFile, probe: HeadProbe): List<DownloadSource> =
            listOf(DownloadSource("hls", HlsMark.plain(file.dlink), hls = true))
    }

    // segmen kedua lebih besar dari penyangga baca 64 KB, supaya satu segmen dibaca dalam beberapa putaran
    private val seg0 = FakeServer.pattern(30_000, 41)
    private val seg1 = FakeServer.pattern(150_000, 42)
    private val seg2 = FakeServer.pattern(5_000, 43)
    private val joined = seg0 + seg1 + seg2

    private val playlistText = """
        #EXTM3U
        #EXT-X-VERSION:3
        #EXT-X-TARGETDURATION:4
        #EXT-X-MEDIA-SEQUENCE:0
        #EXTINF:4.0,
        seg0.ts
        #EXTINF:4.0,
        seg1.ts
        #EXTINF:4.0,
        seg2.ts
        #EXT-X-ENDLIST
    """.trimIndent()

    private fun mount() {
        server.route("/hls/index.m3u8") { ex, _ -> FakeServer.serveData(ex, playlistText.toByteArray(), honorRange = false) }
        server.route("/hls/seg0.ts") { ex, _ -> FakeServer.serveData(ex, seg0, honorRange = false) }
        server.route("/hls/seg1.ts") { ex, _ -> FakeServer.serveData(ex, seg1, honorRange = false) }
        server.route("/hls/seg2.ts") { ex, _ -> FakeServer.serveData(ex, seg2, honorRange = false) }
    }

    // ukuran di RemoteFile hanya perkiraan untuk HLS (laju bit x durasi); sengaja jauh dari ukuran sebenarnya
    private fun hlsFile() = RemoteFile(
        path = "/Album/video.ts",
        name = "video.ts",
        size = 500_000L,
        dlink = HlsMark.mark("${server.base}/hls/index.m3u8"),
    )

    private fun share(f: RemoteFile) = ShareInfo(title = "/Album", files = listOf(f), all = listOf(f))

    @Test fun segmentsAreJoinedInOrderIntoOneZipEntryAndProgressEndsAtRealSize() {
        mount()
        val extractor = HlsFakeExtractor()
        val dl = ZipDownloader(extractorFor = { extractor })
        val info = share(hlsFile())
        val name = dl.plan(info, keepFolders = true, reserveReport = true).single().name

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
        assertTrue(failed.isEmpty())
        assertEquals(listOf(name), entries.keys.toList()) // satu entry, tanpa _gagal.txt
        assertTrue(joined.contentEquals(entries.getValue(name))) // segmen tersambung berurutan, byte per byte
        // satu pembacaan playlist, satu permintaan per segmen, tanpa Range (segmen HLS adalah file utuh)
        assertEquals(1, server.hitsOn("/hls/index.m3u8").size)
        for (p in listOf("/hls/seg0.ts", "/hls/seg1.ts", "/hls/seg2.ts")) {
            val h = server.hitsOn(p)
            assertEquals(1, h.size)
            assertNull(h[0].range)
        }
        // perkiraan 500.000 dikoreksi di ujung: progres berhenti di ukuran sebenarnya (100%), bukan di perkiraan awal
        assertTrue(progress.any { it.fileBytes == joined.size.toLong() && it.fileTotal == joined.size.toLong() })
    }

    @Test fun resumeSkipsSegmentsAlreadyWrittenAndFetchesOnlyTheRest() {
        mount()
        val extractor = HlsFakeExtractor()
        val dl = ZipDownloader(extractorFor = { extractor })
        val info = share(hlsFile())
        val plan = dl.plan(info, keepFolders = true, reserveReport = false)
        val name = plan.single().name

        // keadaan sesi lalu: dua segmen pertama sudah tertulis utuh di .part, dan ukurannya tercatat di HlsIndex
        val units = HlsParser.parseMedia(playlistText, "${server.base}/hls/index.m3u8").units
        val key = HlsIndex.keyOf(name, units)
        HlsIndex.save(key, longArrayOf(seg0.size.toLong(), seg1.size.toLong(), -1L))
        val folder = MemoryFolder()
        folder.partials[name] = seg0 + seg1
        val resumeAt = (seg0.size + seg1.size).toLong()

        try {
            val failed = runBlocking { dl.downloadToFolder(plan, folder) { } }

            assertTrue(failed.isEmpty())
            assertTrue(joined.contentEquals(folder.finals.getValue(name))) // .part diteruskan jadi file utuh yang sama
            assertTrue(folder.partials.isEmpty())
            assertEquals(listOf("begin:$name:$resumeAt", "end:$name"), folder.calls.toList()) // dibuka di byte terakhir, bukan dari nol
            // hanya segmen terakhir yang diunduh; dua yang sudah tertulis dilewati tanpa satu pun permintaan
            assertEquals(1, server.hitsOn("/hls/index.m3u8").size)
            assertTrue(server.hitsOn("/hls/seg0.ts").isEmpty())
            assertTrue(server.hitsOn("/hls/seg1.ts").isEmpty())
            assertEquals(1, server.hitsOn("/hls/seg2.ts").size)
        } finally {
            HlsIndex.clear(key)
        }
    }
}
