package app.dumulbungkus

import app.dumulbungkus.core.DownloadSource
import app.dumulbungkus.core.HlsMark
import app.dumulbungkus.core.RemoteFile
import app.dumulbungkus.core.ShareInfo
import app.dumulbungkus.download.EngineWire
import app.dumulbungkus.download.FailedFile
import app.dumulbungkus.download.ZipDownloader
import app.dumulbungkus.download.deferHlsPrefix
import app.dumulbungkus.download.hlsLeaseEstimate
import app.dumulbungkus.download.ZipProgress
import app.dumulbungkus.extract.Extractor
import app.dumulbungkus.core.HeadProbe
import app.dumulbungkus.media.HlsIndex
import app.dumulbungkus.media.HlsParser
import app.dumulbungkus.media.HlsUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import okhttp3.Protocol
import org.junit.rules.Timeout
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.zip.ZipInputStream

/**
 * v0.36.201 (Fase 3, pagar HLS): karakterisasi [ZipDownloader] jalur HLS (`pumpHls`) sebelum HLS/VTT dipotong dari engine.
 * Playlist media VOD dan tiga segmen dilayani [FakeServer]; sumbernya ([HlsFakeExtractor]) mengembalikan [DownloadSource.hls],
 * jadi playlist dibaca, segmen diambil berurutan, dan hasilnya ditulis ke zip (test 1) atau folder di memori (test 2) lewat
 * kode engine yang sebenarnya.
 * v0.36.202: test 3 untuk jalur paralel `hlsParallel` (enam segmen, tiga koneksi): segmen diambil bersamaan tapi tertulis
 * menurut urutan playlist, tarikan di depan penulis dibatasi jendela koneksi + 1, dan progres tidak pernah mundur.
 * v0.36.203: test 4 untuk cabang `hlsParallel` yang MENYERAH ke satu koneksi (potongan > 24 MiB, `HLS_UNIT_MAX_BYTES`): satu
 * segmen kecil + satu segmen 24 MiB + 1 byte. Hasil tetap utuh, segmen besar diminta dua kali (sekali dibuang paralel, sekali
 * jalan satu koneksi), segmen kecil yang sudah tertulis tidak diminta ulang.
 *
 * Mengunci perilaku SEKARANG, seperti [ZipDownloaderEngineTest]: kalau bedah engine mengubahnya, berhenti dan periksa, jangan
 * melonggarkan test. Belum tercakup (menyusul kalau perlu): AES-128, BYTERANGE/fMP4, VTT, DASH.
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
    private class HlsFakeExtractor(
        override val maxConnections: Int = 1,
        private val headers: Map<String, String> = emptyMap(),
    ) : Extractor {
        override val id: String = "fakehls"
        override val label: String = "FakeHls"
        override val needsLogin: Boolean = false

        override fun canHandle(url: String): Boolean = true

        override fun keyOf(url: String): String = url

        override suspend fun fetch(url: String): ShareInfo = throw UnsupportedOperationException("HlsFakeExtractor.fetch tidak dipakai")

        override fun resolveDownload(file: RemoteFile, probe: HeadProbe): List<DownloadSource> =
            listOf(DownloadSource("hls", HlsMark.plain(file.dlink), headers, hls = true))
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

    /** v0.36.650: halaman login/challenge 200 text/html, bukan isi segmen/trek/subtitle. */
    private fun serveHtml(ex: Exchange, contentType: String = "text/html; charset=utf-8") {
        val page = "<html><body>login dulu</body></html>".toByteArray()
        val o = ex.begin(200, page.size.toLong(), "Content-Type" to contentType)
        o.write(page)
        o.flush()
    }


    /** v0.36.650 r2: isi biner segmen samaran, tapi labelnya text/html dari ekstensi .html. */
    private fun serveBinaryHtmlLabel(ex: Exchange, data: ByteArray) {
        val o = ex.begin(200, data.size.toLong(), "Content-Type" to "text/html; charset=utf-8")
        o.write(data)
        o.flush()
    }

    /** v0.36.650 r2: galat teks polos 200 berlabel text/html, tanpa tag HTML. */
    private fun servePlainTextHtmlLabel(ex: Exchange) {
        val page = "Access denied, login dulu".toByteArray()
        val o = ex.begin(200, page.size.toLong(), "Content-Type" to "text/html; charset=utf-8")
        o.write(page)
        o.flush()
    }

    // ukuran di RemoteFile hanya perkiraan untuk HLS (laju bit x durasi); sengaja jauh dari ukuran sebenarnya
    private fun hlsFile(playlistPath: String = "/hls/index.m3u8") = RemoteFile(
        path = "/Album/video.ts",
        name = "video.ts",
        size = 500_000L,
        dlink = HlsMark.mark("${server.base}$playlistPath"),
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

    @Test fun masterRedirectCrossSiteVariantAndSegmentsDoNotCarryCookie() {
        // v0.36.643 r2: master localhost dialihkan ke 127.0.0.1 (beda situs). Cookie pemilik
        // alamat asal tidak boleh menjadi milik alamat final: permintaan varian dan segmen
        // di situs final wajib tanpa Cookie, sementara Referer tetap ikut.
        val cookies = CopyOnWriteArrayList<Pair<String, String?>>()
        val referers = CopyOnWriteArrayList<Pair<String, String?>>()
        fun capture(path: String, ex: Exchange) {
            cookies += path to ex.header("Cookie")
            referers += path to ex.header("Referer")
        }
        server.route("/master.m3u8") { ex, _ ->
            capture("/master.m3u8", ex)
            ex.begin(302, 0, "Location" to "${server.base}/final/master.m3u8")
        }
        val master = "#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=800000,RESOLUTION=640x360\nvariant.m3u8\n"
        server.route("/final/master.m3u8") { ex, _ ->
            capture("/final/master.m3u8", ex)
            FakeServer.serveData(ex, master.toByteArray(), honorRange = false)
        }
        val media = "#EXTM3U\n#EXT-X-TARGETDURATION:4\n#EXTINF:4.0,\nseg0.ts\n#EXTINF:4.0,\nseg1.ts\n#EXT-X-ENDLIST\n"
        server.route("/final/variant.m3u8") { ex, _ ->
            capture("/final/variant.m3u8", ex)
            FakeServer.serveData(ex, media.toByteArray(), honorRange = false)
        }
        server.route("/final/seg0.ts") { ex, _ -> capture("/final/seg0.ts", ex); FakeServer.serveData(ex, seg0, honorRange = false) }
        server.route("/final/seg1.ts") { ex, _ -> capture("/final/seg1.ts", ex); FakeServer.serveData(ex, seg1, honorRange = false) }
        val port = server.base.substringAfterLast(':')
        val file = RemoteFile(
            path = "/Album/video.ts",
            name = "video.ts",
            size = 500_000L,
            dlink = HlsMark.mark("http://localhost:$port/master.m3u8"),
        )
        val extractor = HlsFakeExtractor(headers = mapOf("Cookie" to "sesi=rahasia", "Referer" to "https://contoh.example/tonton"))
        val dl = ZipDownloader(extractorFor = { extractor })
        val out = ByteArrayOutputStream()
        val failed = runBlocking { dl.downloadToZip(share(file), out) {} }
        assertTrue(failed.isEmpty())
        val cookieByPath = cookies.toMap()
        assertEquals("sesi=rahasia", cookieByPath["/master.m3u8"])
        assertNull(cookieByPath["/final/master.m3u8"])
        assertNull(cookieByPath["/final/variant.m3u8"])
        assertNull(cookieByPath["/final/seg0.ts"])
        assertNull(cookieByPath["/final/seg1.ts"])
        val refererByPath = referers.toMap()
        assertEquals("https://contoh.example/tonton", refererByPath["/final/variant.m3u8"])
        assertEquals("https://contoh.example/tonton", refererByPath["/final/seg0.ts"])
    }

    @Test fun masterVariantCdnSegmentsBackToOriginKeepCookie() {
        // v0.36.646 jalur A->B->A: master localhost, varian 127.0.0.1 (beda situs, tanpa
        // Cookie), segmen absolut kembali ke localhost wajib membawa Cookie lagi. Dulu
        // ownedHeaders ditimpa hasil saringan di varian, segmen A kehilangan cookie (403).
        val cookies = CopyOnWriteArrayList<Pair<String, String?>>()
        fun capture(path: String, ex: Exchange) { cookies += path to ex.header("Cookie") }
        val port = server.base.substringAfterLast(':')
        val master = "#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=800000,RESOLUTION=640x360\nhttp://127.0.0.1:$port/variant.m3u8\n"
        server.route("/aba/master.m3u8") { ex, _ -> capture("/aba/master.m3u8", ex); FakeServer.serveData(ex, master.toByteArray(), honorRange = false) }
        val media = "#EXTM3U\n#EXT-X-TARGETDURATION:4\n#EXTINF:4.0,\nhttp://localhost:$port/aba/seg0.ts\n#EXTINF:4.0,\nhttp://localhost:$port/aba/seg1.ts\n#EXT-X-ENDLIST\n"
        server.route("/variant.m3u8") { ex, _ -> capture("/variant.m3u8", ex); FakeServer.serveData(ex, media.toByteArray(), honorRange = false) }
        server.route("/aba/seg0.ts") { ex, _ -> capture("/aba/seg0.ts", ex); FakeServer.serveData(ex, seg0, honorRange = false) }
        server.route("/aba/seg1.ts") { ex, _ -> capture("/aba/seg1.ts", ex); FakeServer.serveData(ex, seg1, honorRange = false) }
        val file = RemoteFile(
            path = "/Album/video.ts",
            name = "video.ts",
            size = 500_000L,
            dlink = HlsMark.mark("http://localhost:$port/aba/master.m3u8"),
        )
        val extractor = HlsFakeExtractor(headers = mapOf("Cookie" to "sesi=rahasia", "Referer" to "https://contoh.example/tonton"))
        val dl = ZipDownloader(extractorFor = { extractor })
        val out = ByteArrayOutputStream()
        val failed = runBlocking { dl.downloadToZip(share(file), out) {} }
        assertTrue(failed.isEmpty())
        val cookieByPath = cookies.toMap()
        assertEquals("sesi=rahasia", cookieByPath["/aba/master.m3u8"])
        assertNull(cookieByPath["/variant.m3u8"])
        assertEquals("sesi=rahasia", cookieByPath["/aba/seg0.ts"])
        assertEquals("sesi=rahasia", cookieByPath["/aba/seg1.ts"])
    }

    @Test fun emptySegment200FailsInsteadOfCompletingZeroBytes() {
        // v0.36.581: segmen membalas 200 tanpa isi (token kedaluwarsa) tidak boleh jadi COMPLETE 0 byte
        server.route("/hls/index.m3u8") { ex, _ -> FakeServer.serveData(ex, playlistText.toByteArray(), honorRange = false) }
        server.route("/hls/seg0.ts") { ex, _ -> FakeServer.serveData(ex, ByteArray(0), honorRange = false) }
        server.route("/hls/seg1.ts") { ex, _ -> FakeServer.serveData(ex, seg1, honorRange = false) }
        server.route("/hls/seg2.ts") { ex, _ -> FakeServer.serveData(ex, seg2, honorRange = false) }
        val extractor = HlsFakeExtractor()
        val dl = ZipDownloader(extractorFor = { extractor })
        val out = ByteArrayOutputStream()
        val failed = runBlocking { dl.downloadToZip(share(hlsFile()), out) {} }
        assertEquals(1, failed.size)
        assertTrue(failed[0].reason.contains("kosong"))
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
        HlsIndex.savePrefix(key, HlsIndex.Prefix(1, seg1.size.toLong(), crcOf(seg1, seg1.size)))
        val folder = MemoryFolder()
        folder.partials[name] = seg0 + seg1
        val resumeAt = (seg0.size + seg1.size).toLong()

        try {
            val failed = runBlocking { dl.downloadToFolder(plan, folder) { } }

            assertTrue(failed.isEmpty())
            assertTrue(joined.contentEquals(folder.finals.getValue(name))) // .part diteruskan jadi file utuh yang sama
            assertTrue(folder.partials.isEmpty())
            assertEquals(listOf("begin:$name:$resumeAt", "end:$name"), folder.calls.toList()) // dibuka di byte terakhir, bukan dari nol
            // v0.36.644: segmen batas persis (seg1) diunduh ulang sekali untuk verifikasi
            // CRC sebelum ekor ditulis; seg0 yang lebih awal tetap dilewati tanpa permintaan
            assertEquals(1, server.hitsOn("/hls/index.m3u8").size)
            assertTrue(server.hitsOn("/hls/seg0.ts").isEmpty())
            assertEquals(1, server.hitsOn("/hls/seg1.ts").size)
            assertEquals(1, server.hitsOn("/hls/seg2.ts").size)
        } finally {
            HlsIndex.clear(key)
        }
    }

    // ---- test 3 (v0.36.202): jalur paralel hlsParallel ----
    // enam segmen berukuran beda-beda; segmen pertama sengaja dilambatkan supaya yang di belakangnya selesai lebih dulu
    private val parSegs = listOf(
        FakeServer.pattern(30_000, 51),
        FakeServer.pattern(150_000, 52),
        FakeServer.pattern(5_000, 53),
        FakeServer.pattern(70_000, 54),
        FakeServer.pattern(20_000, 55),
        FakeServer.pattern(9_000, 56),
    )
    private val parJoined = parSegs.fold(ByteArray(0)) { acc, b -> acc + b }
    private val parPlaylist = buildString {
        append("#EXTM3U\n#EXT-X-VERSION:3\n#EXT-X-TARGETDURATION:4\n#EXT-X-MEDIA-SEQUENCE:0\n")
        for (i in parSegs.indices) append("#EXTINF:4.0,\np$i.ts\n")
        append("#EXT-X-ENDLIST\n")
    }

    @Test fun parallelFetchesAheadButWritesInPlaylistOrderWithinTheWindowAndProgressNeverGoesBack() {
        val inFlight = AtomicInteger(0)
        val peak = AtomicInteger(0)
        val pairSeen = AtomicBoolean(false) // dua segmen pernah dilayani bersamaan (bukti paralelnya, lihat v0.36.332 di bawah)
        val slowReleased = AtomicBoolean(false)
        val earlyIndexes = CopyOnWriteArrayList<Int>() // segmen selain yang pertama yang diminta SEBELUM segmen pertama dilepas

        fun serveTracked(ex: Exchange, i: Int) {
            if (peak.accumulateAndGet(inFlight.incrementAndGet()) { a, b -> maxOf(a, b) } >= 2) pairSeen.set(true)
            try {
                if (i in 0..2) {
                    // v0.36.224: dulu tidur tetap 500 ms; di runner lambat segmen lain belum sempat datang, `peak` tinggal 1 dan test
                    // merah tanpa ada yang salah di engine. Lalu segmen pertama ditahan sampai segmen lain datang.
                    // v0.36.332: itu pun masih flaky (CI merah lagi di `peak >= 2`). Urutan klaim pekerja bukan urutan tiba di server:
                    // segmen 0 bisa tiba paling akhir, sesudah 1-3 selesai, dan saat itu jendela tarikan (koneksi + 1) melarang
                    // segmen baru datang, jadi gerbang menahan segmen 0 sendirian sampai batas waktu dan `peak` tinggal 1.
                    // Sekarang tiga segmen pertama (klaim awal tiga pekerja) sama-sama menunggu `pairSeen`: yang tiba pertama
                    // menunggu, yang tiba kedua menyalakan `pairSeen`, jadi tidak ada segmen yang selesai sebelum dua benar-benar
                    // dilayani bersamaan, urutan tiba bagaimana pun. Yang tiba ketiga sesudah pasangan terlihat langsung lolos.
                    // Batas 10 detik supaya paralel yang betul-betul mati tetap gagal di `peak`, bukan menggantung.
                    val deadline = System.nanoTime() + 10_000_000_000L
                    while (!pairSeen.get() && System.nanoTime() < deadline) Thread.sleep(10)
                    if (i == 0) {
                        // jeda singkat supaya permintaan yang melanggar jendela tarikan sempat kelihatan di `earlyIndexes`
                        Thread.sleep(300)
                        slowReleased.set(true) // sebelum badan dikirim: permintaan berikutnya yang melihat true pasti datang sesudah segmen pertama sampai
                    }
                } else if (!slowReleased.get()) {
                    earlyIndexes += i
                }
                FakeServer.serveData(ex, parSegs[i], honorRange = false)
            } finally {
                inFlight.decrementAndGet()
            }
        }

        server.route("/hls/pindex.m3u8") { ex, _ -> FakeServer.serveData(ex, parPlaylist.toByteArray(), honorRange = false) }
        for (i in parSegs.indices) server.route("/hls/p$i.ts") { ex, _ -> serveTracked(ex, i) }

        val extractor = HlsFakeExtractor(maxConnections = 3)
        val dl = ZipDownloader(extractorFor = { extractor }, parallelConnections = { 3 })
        val info = share(hlsFile("/hls/pindex.m3u8"))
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
        assertEquals(listOf(name), entries.keys.toList())
        // tertulis menurut urutan playlist walau segmen 1-3 sampai lebih dulu dari segmen 0, byte per byte
        assertTrue(parJoined.contentEquals(entries.getValue(name)))
        // satu pembacaan playlist, satu permintaan per segmen, tanpa Range
        assertEquals(1, server.hitsOn("/hls/pindex.m3u8").size)
        for (i in parSegs.indices) {
            val h = server.hitsOn("/hls/p$i.ts")
            assertEquals(1, h.size)
            assertNull(h[0].range)
        }
        // benar-benar paralel: paling sedikit dua segmen sedang dilayani bersamaan
        assertTrue(peak.get() >= 2)
        // jendela tarikan = koneksi + 1 = 4 potongan: selagi segmen 0 belum tertulis, segmen 4 dan 5 belum boleh diminta
        assertTrue(earlyIndexes.all { it in 1..3 })
        // progres: tidak pernah mundur, dan perkiraan 500.000 dikoreksi ke ukuran sebenarnya di ujung
        assertTrue(progress.map { it.fileBytes }.zipWithNext().all { (a, b) -> a <= b })
        assertTrue(progress.any { it.fileBytes == parJoined.size.toLong() && it.fileTotal == parJoined.size.toLong() })
    }

    // ---- test 4 (v0.36.203): cabang paralel menyerah ke satu koneksi (potongan > 24 MiB) ----
    // Batas HLS_UNIT_MAX_BYTES (24 MiB) private di engine, jadi angkanya ditulis ulang di sini: kalau batas itu berubah, test ini
    // sengaja ikut berhenti supaya diperiksa. Tepat 24 MiB masih lolos; 24 MiB + 1 byte sudah menyerah.
    @Test fun parallelGivesUpOnOversizedSegmentThenFinishesOnOneConnectionWithoutRefetchingWhatIsAlreadyWritten() {
        val small = FakeServer.pattern(10_000, 61)
        val big = FakeServer.pattern(24 * 1024 * 1024 + 1, 62)
        val playlist = "#EXTM3U\n#EXT-X-VERSION:3\n#EXT-X-TARGETDURATION:4\n#EXT-X-MEDIA-SEQUENCE:0\n" +
            "#EXTINF:4.0,\no0.ts\n#EXTINF:4.0,\no1.ts\n#EXT-X-ENDLIST\n"
        server.route("/hls/oindex.m3u8") { ex, _ -> FakeServer.serveData(ex, playlist.toByteArray(), honorRange = false) }
        server.route("/hls/o0.ts") { ex, _ -> FakeServer.serveData(ex, small, honorRange = false) }
        server.route("/hls/o1.ts") { ex, _ ->
            // dilambatkan supaya segmen kecil pasti sudah sampai ke penulis sebelum yang besar membuat jalur paralel menyerah
            Thread.sleep(400)
            FakeServer.serveData(ex, big, honorRange = false)
        }

        val extractor = HlsFakeExtractor(maxConnections = 3)
        val dl = ZipDownloader(extractorFor = { extractor }, parallelConnections = { 3 })
        val info = share(hlsFile("/hls/oindex.m3u8"))
        val name = dl.plan(info, keepFolders = true, reserveReport = true).single().name
        val key = HlsIndex.keyOf(name, HlsParser.parseMedia(playlist, "${server.base}/hls/oindex.m3u8").units)

        try {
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
            assertTrue((small + big).contentEquals(entries.getValue(name))) // utuh dan berurutan walau jalurnya ganti di tengah
            assertEquals(1, server.hitsOn("/hls/oindex.m3u8").size) // playlist tidak dibaca ulang saat jalur ganti
            // segmen kecil sudah tertulis oleh jalur paralel: jalur satu koneksi melewatinya tanpa permintaan
            val s0 = server.hitsOn("/hls/o0.ts")
            assertEquals(1, s0.size)
            assertNull(s0[0].range)
            // segmen besar: sekali dibuang jalur paralel (melewati 24 MiB), sekali diambil jalur satu koneksi; keduanya tanpa Range
            val s1 = server.hitsOn("/hls/o1.ts")
            assertEquals(2, s1.size)
            assertTrue(s1.all { it.range == null })
            // progres berhenti di ukuran sebenarnya, bukan di perkiraan 500.000
            val total = (small.size + big.size).toLong()
            assertTrue(progress.any { it.fileBytes == total && it.fileTotal == total })
        } finally {
            HlsIndex.clear(key)
        }
    }

    /**
     * v0.36.562 (H5): lanjut dari .part yang sudah memuat sebagian segmen kedua, tapi segmen itu sekarang lebih pendek
     * dari byte yang sudah tertulis (playlist berubah antar-sesi). Dulu ukuran barunya diterima dan segmen ketiga
     * tersambung di batas yang salah, hasilnya dinyatakan lengkap tapi korup. Sekarang gagal tetap, .part tidak
     * disambung dan tidak diresmikan.
     */
    @Test fun resumeWithShrunkSegmentFailsInsteadOfSplicing() {
        val shrunk = FakeServer.pattern(50_000, 44) // seg1 dulu 150.000, sekarang 50.000
        server.route("/hls/index.m3u8") { ex, _ -> FakeServer.serveData(ex, playlistText.toByteArray(), honorRange = false) }
        server.route("/hls/seg0.ts") { ex, _ -> FakeServer.serveData(ex, seg0, honorRange = false) }
        server.route("/hls/seg1.ts") { ex, _ -> FakeServer.serveData(ex, shrunk, honorRange = false) }
        server.route("/hls/seg2.ts") { ex, _ -> FakeServer.serveData(ex, seg2, honorRange = false) }
        val extractor = HlsFakeExtractor()
        val dl = ZipDownloader(extractorFor = { extractor })
        val info = share(hlsFile())
        val plan = dl.plan(info, keepFolders = true, reserveReport = false)
        val name = plan.single().name

        val units = HlsParser.parseMedia(playlistText, "${server.base}/hls/index.m3u8").units
        val key = HlsIndex.keyOf(name, units)
        HlsIndex.save(key, longArrayOf(seg0.size.toLong(), seg1.size.toLong(), -1L))
        val folder = MemoryFolder()
        val partial = seg0 + seg1.copyOf(100_000) // seg0 utuh + 100.000 byte pertama seg1 versi lama
        folder.partials[name] = partial

        try {
            val failed = runBlocking { dl.downloadToFolder(plan, folder) { } }

            assertEquals(1, failed.size)
            assertTrue(failed[0].reason.contains("menyusut"))
            assertTrue(folder.finals.isEmpty()) // tidak diresmikan
            assertTrue(partial.contentEquals(folder.partials.getValue(name))) // sisa utuh, tidak disambung segmen berikut
            assertTrue(folder.asides.isEmpty()) // fix CI 644: pemotongan ke batas bukan restart, sisa tidak disisihkan
            assertTrue(server.hitsOn("/hls/seg0.ts").isEmpty()) // segmen selesai tidak diunduh ulang
            assertTrue(server.hitsOn("/hls/seg2.ts").isEmpty()) // berhenti di segmen yang menyusut
        } finally {
            HlsIndex.clear(key)
        }
    }

    /** v0.36.562 (H5): sama seperti di atas, tapi jalur paralel (offset dulu di-clamp, ukuran baru diterima). */
    @Test fun parallelResumeWithShrunkSegmentFailsInsteadOfSplicing() {
        val shrunk = FakeServer.pattern(50_000, 44)
        server.route("/hls/index.m3u8") { ex, _ -> FakeServer.serveData(ex, playlistText.toByteArray(), honorRange = false) }
        server.route("/hls/seg0.ts") { ex, _ -> FakeServer.serveData(ex, seg0, honorRange = false) }
        server.route("/hls/seg1.ts") { ex, _ -> FakeServer.serveData(ex, shrunk, honorRange = false) }
        server.route("/hls/seg2.ts") { ex, _ -> FakeServer.serveData(ex, seg2, honorRange = false) }
        val extractor = HlsFakeExtractor(maxConnections = 3)
        val dl = ZipDownloader(extractorFor = { extractor }, parallelConnections = { 3 })
        val info = share(hlsFile())
        val plan = dl.plan(info, keepFolders = true, reserveReport = false)
        val name = plan.single().name

        val units = HlsParser.parseMedia(playlistText, "${server.base}/hls/index.m3u8").units
        val key = HlsIndex.keyOf(name, units)
        HlsIndex.save(key, longArrayOf(seg0.size.toLong(), seg1.size.toLong(), -1L))
        val folder = MemoryFolder()
        val partial = seg0 + seg1.copyOf(100_000)
        folder.partials[name] = partial

        try {
            val failed = runBlocking { dl.downloadToFolder(plan, folder) { } }

            assertEquals(1, failed.size)
            assertTrue(failed[0].reason.contains("menyusut")) // v0.36.576 (DM2): sama seperti jalur sekuensial
            assertTrue(folder.finals.isEmpty())
            assertTrue(partial.contentEquals(folder.partials.getValue(name)))
        } finally {
            HlsIndex.clear(key)
        }
    }

    /** v0.36.580: catatan hilang = sisa tak terverifikasi dipotong ke nol dan diunduh ulang; hasil tetap COMPLETE isi sekarang. */
    @Test fun resumeWithoutSizeIndexStillCompletes() {
        mount()
        val extractor = HlsFakeExtractor()
        val dl = ZipDownloader(extractorFor = { extractor })
        val info = share(hlsFile())
        val plan = dl.plan(info, keepFolders = true, reserveReport = false)
        val name = plan.single().name
        val key = HlsIndex.keyOf(name, HlsParser.parseMedia(playlistText, "${server.base}/hls/index.m3u8").units)
        HlsIndex.clear(key)
        val folder = MemoryFolder()
        folder.partials[name] = seg0 + seg1.copyOf(100_000)

        try {
            val failed = runBlocking { dl.downloadToFolder(plan, folder) { } }

            assertTrue(failed.isEmpty())
            assertTrue(joined.contentEquals(folder.finals.getValue(name)))
        } finally {
            HlsIndex.clear(key)
        }
    }

    /** v0.36.580: catatan hilang = sisa tak terverifikasi dipotong ke nol dan diunduh ulang; hasil tetap COMPLETE isi sekarang. */
    @Test fun parallelResumeWithoutSizeIndexStillCompletes() {
        mount()
        val extractor = HlsFakeExtractor(maxConnections = 3)
        val dl = ZipDownloader(extractorFor = { extractor }, parallelConnections = { 3 })
        val info = share(hlsFile())
        val plan = dl.plan(info, keepFolders = true, reserveReport = false)
        val name = plan.single().name
        val key = HlsIndex.keyOf(name, HlsParser.parseMedia(playlistText, "${server.base}/hls/index.m3u8").units)
        HlsIndex.clear(key)
        val folder = MemoryFolder()
        folder.partials[name] = seg0 + seg1.copyOf(100_000)

        try {
            val failed = runBlocking { dl.downloadToFolder(plan, folder) { } }

            assertTrue(failed.isEmpty())
            assertTrue(joined.contentEquals(folder.finals.getValue(name)))
        } finally {
            HlsIndex.clear(key)
        }
    }

    /**
     * v0.36.570 (NB-M2): segmen menyusut tapi masih lebih panjang dari byte yang sudah tertulis. Dulu ekor versi
     * pendeknya tertulis dulu baru FATAL di EOF, dan resume berikutnya melewati ekor salah itu. Sekarang deklarasi
     * Content-Length diperiksa lawan catatan terbukti sebelum menulis: sisa tidak berubah sama sekali.
     */
    @Test fun resumeWithShrunkSegmentLongerThanWrittenFailsBeforeWritingTail() {
        val shrunk = FakeServer.pattern(120_000, 44) // seg1 dulu 150.000, sudah tertulis 100.000, sekarang 120.000
        server.route("/hls/index.m3u8") { ex, _ -> FakeServer.serveData(ex, playlistText.toByteArray(), honorRange = false) }
        server.route("/hls/seg0.ts") { ex, _ -> FakeServer.serveData(ex, seg0, honorRange = false) }
        server.route("/hls/seg1.ts") { ex, _ -> FakeServer.serveData(ex, shrunk, honorRange = false) }
        server.route("/hls/seg2.ts") { ex, _ -> FakeServer.serveData(ex, seg2, honorRange = false) }
        val extractor = HlsFakeExtractor()
        val dl = ZipDownloader(extractorFor = { extractor })
        val info = share(hlsFile())
        val plan = dl.plan(info, keepFolders = true, reserveReport = false)
        val name = plan.single().name
        val key = HlsIndex.keyOf(name, HlsParser.parseMedia(playlistText, "${server.base}/hls/index.m3u8").units)
        HlsIndex.save(key, longArrayOf(seg0.size.toLong(), seg1.size.toLong(), -1L))
        val folder = MemoryFolder()
        val partial = seg0 + seg1.copyOf(100_000)
        folder.partials[name] = partial
        try {
            val failed = runBlocking { dl.downloadToFolder(plan, folder) { } }
            assertEquals(1, failed.size)
            assertTrue(failed[0].reason.contains("berubah ukuran"))
            assertTrue(folder.finals.isEmpty())
            assertTrue(partial.contentEquals(folder.partials.getValue(name))) // ekor versi pendek tidak tertulis
        } finally {
            HlsIndex.clear(key)
        }
    }

    /**
     * v0.36.570 (NB-M2): deklarasi Content-Length sesi lalu yang berbohong (200.000, sebenarnya 150.000) tersimpan
     * provisional negatif, bukan pembanding terbukti. Resume dengan segmen sebenarnya yang konsisten selesai utuh,
     * bukan FATAL selamanya.
     */
    @Test fun resumeWithProvisionalDeclaredSizeStillCompletes() {
        mount()
        val extractor = HlsFakeExtractor()
        val dl = ZipDownloader(extractorFor = { extractor })
        val info = share(hlsFile())
        val plan = dl.plan(info, keepFolders = true, reserveReport = false)
        val name = plan.single().name
        val key = HlsIndex.keyOf(name, HlsParser.parseMedia(playlistText, "${server.base}/hls/index.m3u8").units)
        HlsIndex.save(key, longArrayOf(seg0.size.toLong(), -200_001L, -1L)) // provisional: deklarasi 200.000 belum terbukti
        val folder = MemoryFolder()
        folder.partials[name] = seg0 + seg1.copyOf(100_000)
        try {
            val failed = runBlocking { dl.downloadToFolder(plan, folder) { } }
            assertTrue(failed.isEmpty())
            assertTrue(joined.contentEquals(folder.finals.getValue(name)))
        } finally {
            HlsIndex.clear(key)
        }
    }

    /** v0.36.570 (NB-M2): Content-Length berbohong lalu putus di percobaan pertama, percobaan ulang yang konsisten selesai. */
    @Test fun lyingContentLengthThenConsistentRetryCompletes() {
        server.route("/hls/index.m3u8") { ex, _ -> FakeServer.serveData(ex, playlistText.toByteArray(), honorRange = false) }
        server.route("/hls/seg0.ts") { ex, _ -> FakeServer.serveData(ex, seg0, honorRange = false) }
        server.route("/hls/seg1.ts") { ex, n ->
            if (n == 1) {
                val o = ex.begin(200, 200_000L, "Content-Type" to "application/octet-stream") // janji 200.000
                o.write(seg1, 0, 100_000)
                o.flush()
                ex.drop()
            } else {
                FakeServer.serveData(ex, seg1, honorRange = false) // sebenarnya 150.000, konsisten
            }
        }
        server.route("/hls/seg2.ts") { ex, _ -> FakeServer.serveData(ex, seg2, honorRange = false) }
        val extractor = HlsFakeExtractor()
        val dl = ZipDownloader(extractorFor = { extractor })
        val info = share(hlsFile())
        val plan = dl.plan(info, keepFolders = true, reserveReport = false)
        val name = plan.single().name
        val key = HlsIndex.keyOf(name, HlsParser.parseMedia(playlistText, "${server.base}/hls/index.m3u8").units)
        HlsIndex.clear(key)
        val folder = MemoryFolder()
        try {
            val failed = runBlocking { dl.downloadToFolder(plan, folder) { } }
            assertTrue(failed.isEmpty())
            assertTrue(joined.contentEquals(folder.finals.getValue(name)))
            assertEquals(2, server.hitsOn("/hls/seg1.ts").size)
        } finally {
            HlsIndex.clear(key)
        }
    }

    /** v0.36.570 (NB-M2): catatan provisional tetap menolak potongan yang jelas berubah. */
    @Test fun provisionalSegmentShrunkBelowWrittenFails() {
        val changed = FakeServer.pattern(80000, 45)
        server.route("/hls/index.m3u8") { ex, _ -> FakeServer.serveData(ex, playlistText.toByteArray(), honorRange = false) }
        server.route("/hls/seg0.ts") { ex, _ -> FakeServer.serveData(ex, seg0, honorRange = false) }
        server.route("/hls/seg1.ts") { ex, _ -> FakeServer.serveData(ex, changed, honorRange = false) }
        server.route("/hls/seg2.ts") { ex, _ -> FakeServer.serveData(ex, seg2, honorRange = false) }
        val extractor = HlsFakeExtractor()
        val dl = ZipDownloader(extractorFor = { extractor })
        val plan = dl.plan(share(hlsFile()), keepFolders = true, reserveReport = false)
        val name = plan.single().name
        val key = HlsIndex.keyOf(name, HlsParser.parseMedia(playlistText, "${server.base}/hls/index.m3u8").units)
        HlsIndex.save(key, longArrayOf(seg0.size.toLong(), -seg1.size - 1L, -1L))
        HlsIndex.savePrefix(key, HlsIndex.Prefix(1, 100_000L, crcOf(seg1, 100_000)))
        val folder = MemoryFolder()
        folder.partials[name] = seg0 + seg1.copyOf(100_000)
        try {
            val failed = runBlocking { dl.downloadToFolder(plan, folder) { } }
            assertEquals(1, failed.size)
            assertTrue(failed[0].reason.contains("menyusut"))
            assertTrue(folder.finals.isEmpty())
        } finally {
            HlsIndex.clear(key)
        }
    }

    /** v0.36.570 (NB-M2): catatan provisional tetap menolak potongan yang jelas berubah. */
    @Test fun provisionalSegmentLongerThanDeclaredFails() {
        val changed = seg1 + FakeServer.pattern(30_000, 46) // prefix sama (CRC lolos), lebih panjang dari deklarasi
        server.route("/hls/index.m3u8") { ex, _ -> FakeServer.serveData(ex, playlistText.toByteArray(), honorRange = false) }
        server.route("/hls/seg0.ts") { ex, _ -> FakeServer.serveData(ex, seg0, honorRange = false) }
        server.route("/hls/seg1.ts") { ex, _ -> FakeServer.serveData(ex, changed, honorRange = false) }
        server.route("/hls/seg2.ts") { ex, _ -> FakeServer.serveData(ex, seg2, honorRange = false) }
        val extractor = HlsFakeExtractor()
        val dl = ZipDownloader(extractorFor = { extractor })
        val plan = dl.plan(share(hlsFile()), keepFolders = true, reserveReport = false)
        val name = plan.single().name
        val key = HlsIndex.keyOf(name, HlsParser.parseMedia(playlistText, "${server.base}/hls/index.m3u8").units)
        HlsIndex.save(key, longArrayOf(seg0.size.toLong(), -seg1.size - 1L, -1L))
        HlsIndex.savePrefix(key, HlsIndex.Prefix(1, 100_000L, crcOf(seg1, 100_000)))
        val folder = MemoryFolder()
        folder.partials[name] = seg0 + seg1.copyOf(100_000)
        try {
            val failed = runBlocking { dl.downloadToFolder(plan, folder) { } }
            assertEquals(1, failed.size)
            assertTrue(failed[0].reason.contains("berubah ukuran"))
            assertTrue(folder.finals.isEmpty())
        } finally {
            HlsIndex.clear(key)
        }
    }

    private fun crcOf(bytes: ByteArray, len: Int): Long =
        java.util.zip.CRC32().apply { update(bytes, 0, len) }.value

    private fun mountSeg1(seg1Now: ByteArray) {
        server.route("/hls/index.m3u8") { ex, _ -> FakeServer.serveData(ex, playlistText.toByteArray(), honorRange = false) }
        server.route("/hls/seg0.ts") { ex, _ -> FakeServer.serveData(ex, seg0, honorRange = false) }
        server.route("/hls/seg1.ts") { ex, _ -> FakeServer.serveData(ex, seg1Now, honorRange = false) }
        server.route("/hls/seg2.ts") { ex, _ -> FakeServer.serveData(ex, seg2, honorRange = false) }
    }

    /**
     * v0.36.572: celah yang ditinggalkan 570 r2. Deklarasi lama 150.000 (provisional), sudah tertulis 100.000,
     * versi sekarang 120.000 beda isi: lolos semua cek ukuran (di antara tertulis dan deklarasi lama), tapi
     * CRC prefix-nya tidak cocok, jadi gagal sebelum ekor versi baru tersambung ke prefix versi lama.
     */
    @Test fun provisionalSegmentChangedWithinDeclaredBoundsFailsOnPrefixCrc() {
        mountSeg1(FakeServer.pattern(120_000, 44))
        val extractor = HlsFakeExtractor()
        val dl = ZipDownloader(extractorFor = { extractor })
        val plan = dl.plan(share(hlsFile()), keepFolders = true, reserveReport = false)
        val name = plan.single().name
        val key = HlsIndex.keyOf(name, HlsParser.parseMedia(playlistText, "${server.base}/hls/index.m3u8").units)
        HlsIndex.save(key, longArrayOf(seg0.size.toLong(), -seg1.size - 1L, -1L))
        HlsIndex.savePrefix(key, HlsIndex.Prefix(1, 100_000L, crcOf(seg1, 100_000)))
        val folder = MemoryFolder()
        val partial = seg0 + seg1.copyOf(100_000)
        folder.partials[name] = partial
        try {
            val failed = runBlocking { dl.downloadToFolder(plan, folder) { } }
            assertEquals(1, failed.size)
            assertTrue(failed[0].reason.contains("berubah isi"))
            assertTrue(folder.finals.isEmpty())
            assertTrue(partial.contentEquals(folder.partials.getValue(name))) // ekor versi baru tidak tertulis
            assertTrue(server.hitsOn("/hls/seg2.ts").isEmpty())
        } finally {
            HlsIndex.clear(key)
        }
    }

    /** v0.36.640: ekor versi baru yang gagal di EOF tidak mengacuni prefix CRC catatan lama. */
    @Test fun changedSegmentTailDoesNotPoisonPrefixCrc() {
        val changed = seg1.copyOf(100_000) + FakeServer.pattern(20_000, 44)
        server.route("/hls/index.m3u8") { ex, _ -> FakeServer.serveData(ex, playlistText.toByteArray(), honorRange = false) }
        server.route("/hls/seg0.ts") { ex, _ -> FakeServer.serveData(ex, seg0, honorRange = false) }
        server.route("/hls/seg1.ts") { ex, _ -> FakeServer.serveChunked(ex, changed) }
        server.route("/hls/seg2.ts") { ex, _ -> FakeServer.serveData(ex, seg2, honorRange = false) }
        val extractor = HlsFakeExtractor()
        val dl = ZipDownloader(extractorFor = { extractor })
        val plan = dl.plan(share(hlsFile()), keepFolders = true, reserveReport = false)
        val name = plan.single().name
        val key = HlsIndex.keyOf(name, HlsParser.parseMedia(playlistText, "${server.base}/hls/index.m3u8").units)
        HlsIndex.save(key, longArrayOf(seg0.size.toLong(), seg1.size.toLong(), -1L))
        HlsIndex.savePrefix(key, HlsIndex.Prefix(1, 100_000L, crcOf(seg1, 100_000)))
        val folder = MemoryFolder()
        folder.partials[name] = seg0 + seg1.copyOf(100_000)
        try {
            val failed = runBlocking { dl.downloadToFolder(plan, folder) { } }
            assertEquals(1, failed.size)
            assertTrue(failed[0].reason.contains("berubah ukuran"))
            val prefix = HlsIndex.loadPrefix(key)!!
            assertEquals(100_000L, prefix.len)
            assertEquals(crcOf(seg1, 100_000), prefix.crc)
        } finally {
            HlsIndex.clear(key)
        }
    }

    /** v0.36.640: playlist berubah sesudah byte tertulis di sesi terbuka tidak disambung. */
    @Test fun playlistChangedInOpenSessionFailsInsteadOfSplicing() {
        val changedPlaylist = playlistText.replace("seg1.ts", "segX.ts")
        server.route("/hls/index.m3u8") { ex, n ->
            FakeServer.serveData(ex, (if (n == 1) playlistText else changedPlaylist).toByteArray(), honorRange = false)
        }
        server.route("/hls/seg0.ts") { ex, _ -> FakeServer.serveData(ex, seg0, honorRange = false) }
        server.route("/hls/seg1.ts") { ex, _ -> FakeServer.serveStatus(ex, 500) }
        server.route("/hls/segX.ts") { ex, _ -> FakeServer.serveData(ex, seg1, honorRange = false) }
        server.route("/hls/seg2.ts") { ex, _ -> FakeServer.serveData(ex, seg2, honorRange = false) }
        val extractor = HlsFakeExtractor()
        val dl = ZipDownloader(extractorFor = { extractor })
        val plan = dl.plan(share(hlsFile()), keepFolders = true, reserveReport = false)
        val name = plan.single().name
        val key = HlsIndex.keyOf(name, HlsParser.parseMedia(playlistText, "${server.base}/hls/index.m3u8").units)
        HlsIndex.clear(key)
        val folder = MemoryFolder()
        try {
            val failed = runBlocking { dl.downloadToFolder(plan, folder) { } }
            assertEquals(1, failed.size)
            assertTrue(failed[0].reason.contains("playlist berubah"))
            assertTrue(server.hitsOn("/hls/segX.ts").isEmpty())
            assertTrue(folder.finals.isEmpty())
        } finally {
            HlsIndex.clear(key)
        }
    }

    /** v0.36.640 r2: matriks deferPrefix — CL sama maju, tidak diketahui/beda ditunda, awal segar maju. */
    @Test fun deferPrefixMatrix() {
        assertTrue(!deferHlsPrefix(already = 0L, knownSize = -1L, provisional = -1L, declared = 300_000L))
        assertTrue(!deferHlsPrefix(already = 90_000L, knownSize = -1L, provisional = 300_000L, declared = 300_000L))
        assertTrue(!deferHlsPrefix(already = 90_000L, knownSize = 300_000L, provisional = -1L, declared = 300_000L))
        assertTrue(deferHlsPrefix(already = 90_000L, knownSize = -1L, provisional = 300_000L, declared = -1L))
        assertTrue(deferHlsPrefix(already = 90_000L, knownSize = 300_000L, provisional = -1L, declared = 280_000L))
        assertTrue(deferHlsPrefix(already = 90_000L, knownSize = -1L, provisional = -1L, declared = 300_000L))
        // v0.36.645: chunked/AES tanpa deklarasi dan tanpa catatan ukuran tetap ditunda
        assertTrue(deferHlsPrefix(already = 90_000L, knownSize = -1L, provisional = -1L, declared = -1L))
        // sesi pertama chunked: prefix awal tetap dicatat selagi menulis
        assertTrue(!deferHlsPrefix(already = 0L, knownSize = -1L, provisional = -1L, declared = -1L))
    }

    /** v0.36.645: lease paralel tidak boleh di bawah rangeLen yang dialokasikan BAOS di muka. */
    @Test fun leaseEstimateCountsRangeLen() {
        assertEquals(20_000_000L, hlsLeaseEstimate(known = -1L, seenMax = 0L, rangeLen = 20_000_000L))
        assertEquals(20_000_000L, hlsLeaseEstimate(known = 3_000_000L, seenMax = 0L, rangeLen = 20_000_000L))
        assertEquals(3_000_000L, hlsLeaseEstimate(known = 3_000_000L, seenMax = 0L, rangeLen = -1L))
        assertEquals(2L * 1024 * 1024, hlsLeaseEstimate(known = -1L, seenMax = 0L, rangeLen = -1L))
    }

    /**
     * v0.36.645: resume chunked tanpa catatan ukuran, ekor versi lain putus sebelum EOF:
     * prefix CRC tidak teracuni, run berikutnya versi lama pulih dan COMPLETE.
     */
    @Test fun chunkedChangedTailDropDoesNotPoisonPrefixCrc() {
        val changed = seg1.copyOf(100_000) + FakeServer.pattern(50_000, 44)
        server.route("/hls/index.m3u8") { ex, _ -> FakeServer.serveData(ex, playlistText.toByteArray(), honorRange = false) }
        server.route("/hls/seg0.ts") { ex, _ -> FakeServer.serveData(ex, seg0, honorRange = false) }
        server.route("/hls/seg1.ts") { ex, n ->
            // fix CI 645: putus harus menutup semua percobaan run pertama:
            // retry potongan 3x di dalam retry file 3x = 9 hit, bukan 3.
            // Dulu hit ke-4 sudah versi lama utuh, run pertama COMPLETE.
            if (n <= 9) FakeServer.serveChunkedCut(ex, changed, 110_000)
            else FakeServer.serveData(ex, seg1, honorRange = false)
        }
        server.route("/hls/seg2.ts") { ex, _ -> FakeServer.serveData(ex, seg2, honorRange = false) }
        val extractor = HlsFakeExtractor()
        val dl = ZipDownloader(extractorFor = { extractor })
        val plan = dl.plan(share(hlsFile()), keepFolders = true, reserveReport = false)
        val name = plan.single().name
        val key = HlsIndex.keyOf(name, HlsParser.parseMedia(playlistText, "${server.base}/hls/index.m3u8").units)
        HlsIndex.save(key, longArrayOf(seg0.size.toLong(), -1L, -1L))
        HlsIndex.savePrefix(key, HlsIndex.Prefix(1, 100_000L, crcOf(seg1, 100_000)))
        val folder = MemoryFolder()
        folder.partials[name] = seg0 + seg1.copyOf(100_000)
        try {
            val failed = runBlocking { dl.downloadToFolder(plan, folder) { } }
            assertEquals(1, failed.size)
            assertEquals(9, server.hitsOn("/hls/seg1.ts").size)
            val prefix = HlsIndex.loadPrefix(key)!!
            assertEquals(100_000L, prefix.len)
            assertEquals(crcOf(seg1, 100_000), prefix.crc)
            val failed2 = runBlocking { dl.downloadToFolder(plan, folder) { } }
            assertTrue(failed2.isEmpty())
            assertEquals(10, server.hitsOn("/hls/seg1.ts").size)
            assertTrue(joined.contentEquals(folder.finals.getValue(name)))
        } finally {
            HlsIndex.clear(key)
        }
    }

    /**
     * Klaster 1 sweep v646 (regresi 645): resume sisa lama 100.000 byte seg1 dengan catatan
     * CRC 100.000, sesi ini menulis ekor chunked sampai 110.000 lalu putus (prefix persisten
     * sengaja tidak maju), retry sink terbuka yang sama kini dilayani [changed]. Dulu retry
     * hanya memverifikasi 100.000 pertama: versi menyusut/beda isi sesudahnya diterima dan
     * seg2 tersambung bergeser/campuran jadi COMPLETE. Sekarang CRC ekor memori sesi ini
     * (110.000) wajib cocok sebelum ekor baru ditulis. [parallelRetry] = gangguan menutup
     * tiga percobaan potongan sekuensial, retry file berikutnya masuk jalur paralel.
     * Hasil: daftar gagal, folder, dan kunci catatan (pemanggil membersihkan kuncinya).
     */
    private fun openSinkTailRetry(
        parallelRetry: Boolean,
        changed: ByteArray,
        freshProvisional: Boolean = false,
    ): Triple<List<FailedFile>, MemoryFolder, String> {
        val conns = AtomicInteger(1)
        val cutHits = if (parallelRetry) 3 else 1
        server.route("/hls/index.m3u8") { ex, _ -> FakeServer.serveData(ex, playlistText.toByteArray(), honorRange = false) }
        server.route("/hls/seg0.ts") { ex, _ -> FakeServer.serveData(ex, seg0, honorRange = false) }
        server.route("/hls/seg1.ts") { ex, n ->
            if (n <= cutHits) {
                if (parallelRetry && n == cutHits) conns.set(3) // retry file berikut masuk paralel, sink tetap terbuka
                FakeServer.serveChunkedCut(ex, seg1, 110_000)
            } else {
                FakeServer.serveChunked(ex, changed)
            }
        }
        server.route("/hls/seg2.ts") { ex, _ -> FakeServer.serveData(ex, seg2, honorRange = false) }
        val extractor = HlsFakeExtractor(maxConnections = 3)
        val dl = ZipDownloader(extractorFor = { extractor }, parallelConnections = { conns.get() })
        val plan = dl.plan(share(hlsFile()), keepFolders = true, reserveReport = false)
        val name = plan.single().name
        val key = HlsIndex.keyOf(name, HlsParser.parseMedia(playlistText, "${server.base}/hls/index.m3u8").units)
        val folder = MemoryFolder()
        if (freshProvisional) {
            // seg1 segar (belum ada byte tertulis) tapi deklarasi lama 150.000 tercatat
            // provisional: chunked membuat prefix ditunda walau already=0 di tulisan pertama.
            HlsIndex.save(key, longArrayOf(seg0.size.toLong(), -seg1.size - 1L, -1L))
            HlsIndex.savePrefix(key, HlsIndex.Prefix(0, seg0.size.toLong(), crcOf(seg0, seg0.size)))
            folder.partials[name] = seg0
        } else {
            HlsIndex.save(key, longArrayOf(seg0.size.toLong(), -1L, -1L))
            HlsIndex.savePrefix(key, HlsIndex.Prefix(1, 100_000L, crcOf(seg1, 100_000)))
            folder.partials[name] = seg0 + seg1.copyOf(100_000)
        }
        val failed = runBlocking { dl.downloadToFolder(plan, folder) { } }
        return Triple(failed, folder, key)
    }

    /** Klaster 1 sweep v646, sekuensial menyusut: versi baru 105.000, awalan 100.000 sama, ekor tertulis 110.000. */
    @Test fun openSinkRetryShrunkChunkedFailsInsteadOfShifting() {
        val (failed, folder, key) = openSinkTailRetry(parallelRetry = false, changed = seg1.copyOf(105_000))
        try {
            assertEquals(1, failed.size)
            assertTrue(failed[0].reason.contains("menyusut"))
            assertTrue(folder.finals.isEmpty())
            assertTrue(server.hitsOn("/hls/seg2.ts").isEmpty()) // berhenti sebelum segmen berikut tersambung bergeser
            // CRC ekor hanya di memori: catatan persisten tetap 100.000, tidak teracuni
            val prefix = HlsIndex.loadPrefix(key)!!
            assertEquals(100_000L, prefix.len)
            assertEquals(crcOf(seg1, 100_000), prefix.crc)
            // antar-sesi pulih: ekor tak terverifikasi dipotong ke catatan, versi lama COMPLETE utuh
            server.route("/hls/seg1.ts") { ex, _ -> FakeServer.serveData(ex, seg1, honorRange = false) }
            val extractor = HlsFakeExtractor()
            val dl = ZipDownloader(extractorFor = { extractor })
            val plan = dl.plan(share(hlsFile()), keepFolders = true, reserveReport = false)
            val failed2 = runBlocking { dl.downloadToFolder(plan, folder) { } }
            assertTrue(failed2.isEmpty())
            assertTrue(joined.contentEquals(folder.finals.values.single()))
        } finally {
            HlsIndex.clear(key)
        }
    }

    /** Klaster 1 sweep v646, sekuensial beda isi: versi baru lebih panjang, beda mulai sesudah catatan 100.000. */
    @Test fun openSinkRetryChangedChunkedTailFailsInsteadOfSplicing() {
        val changed = seg1.copyOf(100_000) + FakeServer.pattern(60_000, 44)
        val (failed, folder, key) = openSinkTailRetry(parallelRetry = false, changed = changed)
        try {
            assertEquals(1, failed.size)
            assertTrue(failed[0].reason.contains("berubah isi"))
            assertTrue(folder.finals.isEmpty())
            assertTrue(server.hitsOn("/hls/seg2.ts").isEmpty())
            // ekor versi baru tidak tertulis: sisa persis seg0 + 110.000 byte versi lama
            assertTrue((seg0 + seg1.copyOf(110_000)).contentEquals(folder.partials.values.single()))
            val prefix = HlsIndex.loadPrefix(key)!!
            assertEquals(100_000L, prefix.len)
            assertEquals(crcOf(seg1, 100_000), prefix.crc)
        } finally {
            HlsIndex.clear(key)
        }
    }

    /** Klaster 1 sweep v646, kembar paralel menyusut: ekor ditulis sekuensial, retry paralel dilayani versi 105.000. */
    @Test fun openSinkParallelRetryShrunkChunkedFailsInsteadOfShifting() {
        val (failed, folder, key) = openSinkTailRetry(parallelRetry = true, changed = seg1.copyOf(105_000))
        try {
            assertEquals(1, failed.size)
            assertTrue(failed[0].reason.contains("menyusut"))
            assertTrue(folder.finals.isEmpty())
            val prefix = HlsIndex.loadPrefix(key)!!
            assertEquals(100_000L, prefix.len)
            assertEquals(crcOf(seg1, 100_000), prefix.crc)
        } finally {
            HlsIndex.clear(key)
        }
    }

    /** Klaster 1 sweep v646, kembar paralel beda isi: chunk utuh beda mulai sesudah catatan 100.000. */
    @Test fun openSinkParallelRetryChangedChunkedTailFailsInsteadOfSplicing() {
        val changed = seg1.copyOf(100_000) + FakeServer.pattern(60_000, 44)
        val (failed, folder, key) = openSinkTailRetry(parallelRetry = true, changed = changed)
        try {
            assertEquals(1, failed.size)
            assertTrue(failed[0].reason.contains("berubah isi"))
            assertTrue(folder.finals.isEmpty())
            assertTrue((seg0 + seg1.copyOf(110_000)).contentEquals(folder.partials.values.single()))
            val prefix = HlsIndex.loadPrefix(key)!!
            assertEquals(100_000L, prefix.len)
            assertEquals(crcOf(seg1, 100_000), prefix.crc)
        } finally {
            HlsIndex.clear(key)
        }
    }

    /**
     * Klaster 1 sweep v646, segmen segar provisional: seg1 belum tertulis tapi deklarasi
     * lama 150.000 tercatat, tulisan chunked pertama putus di 110.000 (prefix ditunda
     * walau already=0), retry dilayani versi beda isi 140.000 yang masih di dalam
     * provisional. Dulu tidak ada CRC yang mencakup 110.000 itu dan ekor versi baru
     * tersambung jadi COMPLETE campuran; CRC ekor memori sekarang menangkapnya.
     */
    @Test fun openSinkFreshProvisionalChangedChunkedFailsInsteadOfSplicing() {
        val changed = FakeServer.pattern(140_000, 44)
        val (failed, folder, key) = openSinkTailRetry(parallelRetry = false, changed = changed, freshProvisional = true)
        try {
            assertEquals(1, failed.size)
            assertTrue(failed[0].reason.contains("berubah isi"))
            assertTrue(folder.finals.isEmpty())
            assertTrue(server.hitsOn("/hls/seg2.ts").isEmpty())
            assertTrue((seg0 + seg1.copyOf(110_000)).contentEquals(folder.partials.values.single()))
            val prefix = HlsIndex.loadPrefix(key)!!
            assertEquals(0, prefix.index) // ekor hanya di memori, catatan persisten tetap seg0
            assertEquals(seg0.size.toLong(), prefix.len)
        } finally {
            HlsIndex.clear(key)
        }
    }

    /**
     * v0.36.640 r2: jeda kedua pada potongan besar memajukan prefix kalau Content-Length sama dengan catatan.
     * r3: deterministik, bukan balapan timing. Server berhenti di gerbang byte tetap (1,25 MB lalu
     * 2,9 MB) sampai test melepasnya, dan jeda dipicu ambang prefix tercatat, bukan callback progres
     * yang di-throttle 200 ms. Ambang 1,0/2,0 MB sengaja di bawah titik simpan prefix persisten
     * (tiap 1 MiB byte baru): ambang lama 1,2/2,8 MB bisa tidak pernah terlihat sebelum gerbang
     * server menahan aliran, jadi isPaused tidak pernah true dan test menggantung. Flag yang
     * disetel di dalam isPaused saat ia membalas true ditunggu sebelum tahap diganti, jadi jeda
     * pertama/kedua tidak bisa terlewat; hit big.ts = 3 membuktikan dua sesi jeda benar terjadi.
     */
    @Test fun secondPauseAdvancesPrefixWhenContentLengthMatchesRecord() {
        val data = FakeServer.pattern(4_000_000, 77)
        val playlist = """
            #EXTM3U
            #EXT-X-VERSION:3
            #EXT-X-TARGETDURATION:4
            #EXTINF:4.0,
            big.ts
            #EXT-X-ENDLIST
        """.trimIndent()
        val gate1 = 1_250_000
        val gate2 = 2_900_000
        val release1 = AtomicBoolean(false)
        val release2 = AtomicBoolean(false)
        server.route("/hls/index.m3u8") { ex, _ -> FakeServer.serveData(ex, playlist.toByteArray(), honorRange = false) }
        server.route("/hls/big.ts") { ex, _ ->
            val out = ex.begin(200, data.size.toLong(), "Content-Type" to "application/octet-stream")
            var off = 0
            while (off < data.size) {
                val gate = when {
                    off < gate1 && !release1.get() -> gate1
                    off < gate2 && !release2.get() -> gate2
                    else -> data.size
                }
                val n = minOf(64 * 1024, gate - off, data.size - off)
                if (n <= 0) {
                    // di gerbang: tunggu test melepas (batas 60 dtk supaya handler tidak menggantung selamanya)
                    val deadline = System.currentTimeMillis() + 60_000L
                    while (System.currentTimeMillis() < deadline &&
                        ((off <= gate1 && !release1.get()) || (off in (gate1 + 1)..gate2 && !release2.get()))
                    ) Thread.sleep(10)
                    continue
                }
                out.write(data, off, n)
                out.flush()
                off += n
            }
        }
        // jeda dipicu prefix tercatat mencapai ambang, persis yang diuji; tahap 4 = tidak dijeda lagi.
        // Flag disetel di dalam isPaused saat ia membalas true: test menunggu flag itu sebelum
        // mengganti tahap, jadi pengunduh tidak bisa kehilangan jeda karena tahap keburu diganti.
        val stage = AtomicInteger(0)
        val pauseSeen1 = AtomicBoolean(false)
        val pauseSeen2 = AtomicBoolean(false)
        var recordKey: String? = null
        val extractor = HlsFakeExtractor()
        val dl = ZipDownloader(extractorFor = { extractor }, isPaused = {
            val len = recordKey?.let { HlsIndex.loadPrefix(it)?.len } ?: 0L
            val paused = (stage.get() == 0 && len >= 1_000_000L) || (stage.get() == 2 && len >= 2_000_000L)
            if (paused && stage.get() == 0) pauseSeen1.set(true)
            if (paused && stage.get() == 2) pauseSeen2.set(true)
            paused
        })
        val plan = dl.plan(share(hlsFile()), keepFolders = true, reserveReport = false)
        val name = plan.single().name
        val key = HlsIndex.keyOf(name, HlsParser.parseMedia(playlist, "${server.base}/hls/index.m3u8").units)
        recordKey = key
        HlsIndex.clear(key)
        val folder = MemoryFolder()
        var failed: List<app.dumulbungkus.download.FailedFile> = emptyList()
        try {
            runBlocking {
                val job = launch(Dispatchers.Default) {
                    failed = dl.downloadToFolder(plan, folder) { }
                }
                fun awaitPrefix(min: Long): Long {
                    val deadline = System.currentTimeMillis() + 60_000L
                    while (System.currentTimeMillis() < deadline) {
                        val len = HlsIndex.loadPrefix(key)?.len ?: 0L
                        if (len >= min) return len
                        if (job.isCompleted) break
                        Thread.sleep(10)
                    }
                    throw AssertionError("prefix tidak mencapai $min; terakhir=${HlsIndex.loadPrefix(key)?.len}")
                }
                fun awaitPause(seen: AtomicBoolean, label: String) {
                    val deadline = System.currentTimeMillis() + 60_000L
                    while (System.currentTimeMillis() < deadline) {
                        if (seen.get()) return
                        if (job.isCompleted) break
                        Thread.sleep(10)
                    }
                    throw AssertionError(
                        "jeda $label tidak teramati; prefix=${HlsIndex.loadPrefix(key)?.len} " +
                            "hit big.ts=${server.hitsOn("/hls/big.ts").size}"
                    )
                }
                awaitPrefix(1_000_000L)
                // lepas gerbang selagi tahap 0: chunk berikutnya membuat loop pengunduh memanggil
                // isPaused dan benar-benar jeda; flag-nya ditunggu sebelum tahap diganti
                release1.set(true)
                awaitPause(pauseSeen1, "pertama")
                val first = HlsIndex.loadPrefix(key)?.len ?: 0L
                assertTrue(first in 1_000_000L..(gate1 + 64 * 1024).toLong())
                stage.set(2)
                awaitPrefix(2_000_000L)
                release2.set(true)
                awaitPause(pauseSeen2, "kedua")
                val second = HlsIndex.loadPrefix(key)?.len ?: 0L
                assertTrue("jeda kedua mandek di $first", second > first)
                assertTrue(second in 2_000_000L..(gate2 + 64 * 1024).toLong())
                stage.set(4)
                job.join()
                // awal + lanjut sesudah jeda pertama + lanjut sesudah jeda kedua
                assertEquals(3, server.hitsOn("/hls/big.ts").size)
            }
            assertTrue(failed.isEmpty())
            assertTrue(data.contentEquals(folder.finals.getValue(name)))
        } finally {
            stage.set(4); release1.set(true); release2.set(true)
            HlsIndex.clear(key)
        }
    }

    private fun tokenPlaylist(token: String) = playlistText
        .replace("seg0.ts", "$token/seg0.ts")
        .replace("seg1.ts", "$token/seg1.ts")
        .replace("seg2.ts", "$token/seg2.ts")

    /** v0.36.640 r2: token path berganti saat retry bukan FATAL; catatan pindah dan segmen selesai dilewati. */
    @Test fun tokenPathChangeOnRetryMigratesRecordAndCompletes() {
        server.route("/hls/index.m3u8") { ex, n ->
            FakeServer.serveData(ex, tokenPlaylist(if (n == 1) "token1" else "token2").toByteArray(), honorRange = false)
        }
        server.route("/hls/token1/seg0.ts") { ex, _ -> FakeServer.serveData(ex, seg0, honorRange = false) }
        server.route("/hls/token1/seg1.ts") { ex, _ -> FakeServer.serveStatus(ex, 500) }
        server.route("/hls/token1/seg2.ts") { ex, _ -> FakeServer.serveData(ex, seg2, honorRange = false) }
        server.route("/hls/token2/seg0.ts") { ex, _ -> FakeServer.serveData(ex, seg0, honorRange = false) }
        server.route("/hls/token2/seg1.ts") { ex, _ -> FakeServer.serveData(ex, seg1, honorRange = false) }
        server.route("/hls/token2/seg2.ts") { ex, _ -> FakeServer.serveData(ex, seg2, honorRange = false) }
        val extractor = HlsFakeExtractor()
        val dl = ZipDownloader(extractorFor = { extractor })
        val plan = dl.plan(share(hlsFile()), keepFolders = true, reserveReport = false)
        val name = plan.single().name
        val key1 = HlsIndex.keyOf(name, HlsParser.parseMedia(tokenPlaylist("token1"), "${server.base}/hls/index.m3u8").units)
        val key2 = HlsIndex.keyOf(name, HlsParser.parseMedia(tokenPlaylist("token2"), "${server.base}/hls/index.m3u8").units)
        HlsIndex.clear(key1); HlsIndex.clear(key2)
        val folder = MemoryFolder()
        try {
            val failed = runBlocking { dl.downloadToFolder(plan, folder) { } }
            assertTrue(failed.isEmpty())
            assertTrue(joined.contentEquals(folder.finals.getValue(name)))
            // v0.36.644: catatan migrasi, tapi seg0 di batas persis diverifikasi CRC sekali
            // dari alamat token baru sebelum seg1 ditulis
            assertEquals(1, server.hitsOn("/hls/token2/seg0.ts").size)
            assertEquals(1, server.hitsOn("/hls/token2/seg1.ts").size)
        } finally {
            HlsIndex.clear(key1); HlsIndex.clear(key2)
        }
    }

    /** v0.36.640 r2: token path sama nama tapi isi batas berubah tetap ditangkap CRC sesudah migrasi. */
    @Test fun tokenPathChangeStillVerifiesPrefixCrc() {
        val changed = FakeServer.pattern(seg1.size, 44)
        server.route("/hls/index.m3u8") { ex, n ->
            FakeServer.serveData(ex, tokenPlaylist(if (n == 1) "token1" else "token2").toByteArray(), honorRange = false)
        }
        server.route("/hls/token1/seg0.ts") { ex, _ -> FakeServer.serveData(ex, seg0, honorRange = false) }
        server.route("/hls/token1/seg1.ts") { ex, n ->
            if (n == 1) FakeServer.serveCut(ex, seg1, 100_000) else FakeServer.serveStatus(ex, 500)
        }
        server.route("/hls/token2/seg0.ts") { ex, _ -> FakeServer.serveData(ex, seg0, honorRange = false) }
        server.route("/hls/token2/seg1.ts") { ex, _ -> FakeServer.serveData(ex, changed, honorRange = false) }
        server.route("/hls/token2/seg2.ts") { ex, _ -> FakeServer.serveData(ex, seg2, honorRange = false) }
        val extractor = HlsFakeExtractor()
        val dl = ZipDownloader(extractorFor = { extractor })
        val plan = dl.plan(share(hlsFile()), keepFolders = true, reserveReport = false)
        val name = plan.single().name
        val key1 = HlsIndex.keyOf(name, HlsParser.parseMedia(tokenPlaylist("token1"), "${server.base}/hls/index.m3u8").units)
        val key2 = HlsIndex.keyOf(name, HlsParser.parseMedia(tokenPlaylist("token2"), "${server.base}/hls/index.m3u8").units)
        HlsIndex.clear(key1); HlsIndex.clear(key2)
        val folder = MemoryFolder()
        try {
            val failed = runBlocking { dl.downloadToFolder(plan, folder) { } }
            assertEquals(1, failed.size)
            assertTrue(failed[0].reason.contains("berubah isi"))
            assertTrue(folder.finals.isEmpty())
            assertTrue((seg0 + seg1.copyOf(100_000)).contentEquals(folder.partials.getValue(name)))
            assertTrue(server.hitsOn("/hls/token2/seg0.ts").isEmpty())
        } finally {
            HlsIndex.clear(key1); HlsIndex.clear(key2)
        }
    }

    /**
     * v0.36.640 r3: master dimuat ulang saat retry dan varian terbaik berganti 720p -> 1080p,
     * nama segmen sama persis. Di batas segmen CRC tidak mengecek apa pun, jadi ini wajib FATAL,
     * bukan segmen 1080p disambung ke prefix 720p lalu dinyatakan selesai.
     */
    @Test fun masterVariantChangeOnRetryFailsInsteadOfSplicing() {
        val master720 = """
            #EXTM3U
            #EXT-X-STREAM-INF:BANDWIDTH=2000000,RESOLUTION=1280x720,CODECS="avc1.64001f,mp4a.40.2"
            720/index.m3u8
        """.trimIndent()
        val master1080 = """
            #EXTM3U
            #EXT-X-STREAM-INF:BANDWIDTH=2000000,RESOLUTION=1280x720,CODECS="avc1.64001f,mp4a.40.2"
            720/index.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=5000000,RESOLUTION=1920x1080,CODECS="avc1.640028,mp4a.40.2"
            1080/index.m3u8
        """.trimIndent()
        server.route("/hls/master.m3u8") { ex, n ->
            FakeServer.serveData(ex, (if (n == 1) master720 else master1080).toByteArray(), honorRange = false)
        }
        server.route("/hls/720/index.m3u8") { ex, _ -> FakeServer.serveData(ex, playlistText.toByteArray(), honorRange = false) }
        server.route("/hls/1080/index.m3u8") { ex, _ -> FakeServer.serveData(ex, playlistText.toByteArray(), honorRange = false) }
        server.route("/hls/720/seg0.ts") { ex, _ -> FakeServer.serveData(ex, seg0, honorRange = false) }
        server.route("/hls/720/seg1.ts") { ex, _ -> FakeServer.serveStatus(ex, 500) }
        server.route("/hls/720/seg2.ts") { ex, _ -> FakeServer.serveData(ex, seg2, honorRange = false) }
        server.route("/hls/1080/seg0.ts") { ex, _ -> FakeServer.serveData(ex, FakeServer.pattern(seg0.size, 61), honorRange = false) }
        server.route("/hls/1080/seg1.ts") { ex, _ -> FakeServer.serveData(ex, FakeServer.pattern(seg1.size, 62), honorRange = false) }
        server.route("/hls/1080/seg2.ts") { ex, _ -> FakeServer.serveData(ex, FakeServer.pattern(seg2.size, 63), honorRange = false) }
        val extractor = HlsFakeExtractor()
        val dl = ZipDownloader(extractorFor = { extractor })
        val plan = dl.plan(share(hlsFile("/hls/master.m3u8")), keepFolders = true, reserveReport = false)
        val name = plan.single().name
        val key720 = HlsIndex.keyOf(name, HlsParser.parseMedia(playlistText, "${server.base}/hls/720/index.m3u8").units)
        val key1080 = HlsIndex.keyOf(name, HlsParser.parseMedia(playlistText, "${server.base}/hls/1080/index.m3u8").units)
        HlsIndex.clear(key720); HlsIndex.clear(key1080)
        val folder = MemoryFolder()
        try {
            val failed = runBlocking { dl.downloadToFolder(plan, folder) { } }
            assertEquals(1, failed.size)
            assertTrue(failed[0].reason.contains("playlist berubah"))
            assertTrue(server.hitsOn("/hls/1080/seg0.ts").isEmpty())
            assertTrue(server.hitsOn("/hls/1080/seg1.ts").isEmpty())
            assertTrue(folder.finals.isEmpty())
            assertTrue(seg0.contentEquals(folder.partials.getValue(name)))
        } finally {
            HlsIndex.clear(key720); HlsIndex.clear(key1080)
        }
    }

    /** v0.36.640 r3: DASH tidak ikut jalur longgar token path; path trek berubah sesudah byte tertulis = FATAL. */
    @Test fun dashPathChangeOnRetryFailsInsteadOfSplicing() {
        val data = FakeServer.pattern(300_000, 71)
        server.route("/dash/token1/video.mp4") { ex, n ->
            if (n == 1) FakeServer.serveCut(ex, data, 100_000) else FakeServer.serveStatus(ex, 500)
        }
        server.route("/dash/token2/video.mp4") { ex, _ -> FakeServer.serveData(ex, data, honorRange = false) }
        val resolves = AtomicInteger(0)
        val extractor = object : Extractor {
            override val id: String = "fakedash"
            override val label: String = "FakeDash"
            override val needsLogin: Boolean = false
            override fun canHandle(url: String): Boolean = true
            override fun keyOf(url: String): String = url
            override suspend fun fetch(url: String): ShareInfo = throw UnsupportedOperationException("tidak dipakai")
            override fun resolveDownload(file: RemoteFile, probe: HeadProbe): List<DownloadSource> {
                val token = if (resolves.incrementAndGet() == 1) "token1" else "token2"
                return listOf(DownloadSource("dash", "${server.base}/dash/$token/video.mp4", dash = true))
            }
        }
        val dl = ZipDownloader(extractorFor = { extractor })
        val file = RemoteFile(path = "/Album/video.dash", name = "video.dash", size = data.size.toLong(), dlink = "${server.base}/dash/token1/video.mp4")
        val plan = dl.plan(share(file), keepFolders = true, reserveReport = false)
        val name = plan.single().name
        val folder = MemoryFolder()
        val failed = runBlocking { dl.downloadToFolder(plan, folder) { } }
        assertEquals(1, failed.size)
        assertTrue(failed[0].reason.contains("playlist berubah"))
        assertTrue(server.hitsOn("/dash/token2/video.mp4").isEmpty())
        assertTrue(folder.finals.isEmpty())
    }

    /** v0.36.640 r2: catatan kunci lama unduhan dijeda dimigrasikan ke kunci tujuan baru sesudah update. */
    @Test fun legacyRecordMigratesToDestinationKeyAfterUpdate() {
        mount()
        val extractor = HlsFakeExtractor()
        val dl = ZipDownloader(extractorFor = { extractor })
        val plan = dl.plan(share(hlsFile()), keepFolders = true, reserveReport = false)
        val name = plan.single().name
        val units = HlsParser.parseMedia(playlistText, "${server.base}/hls/index.m3u8").units
        val legacyKey = HlsIndex.legacyKeyOf(name, units)
        val newKey = HlsIndex.keyOf(name, units, "folder-a")
        HlsIndex.clear(legacyKey); HlsIndex.clear(newKey)
        HlsIndex.save(legacyKey, longArrayOf(seg0.size.toLong(), -seg1.size - 1L, -1L))
        HlsIndex.savePrefix(legacyKey, HlsIndex.Prefix(1, 100_000L, crcOf(seg1, 100_000)))
        val folder = MemoryFolder()
        folder.resumeIdentityValue = "folder-a"
        folder.partials[name] = seg0 + seg1.copyOf(100_000)
        try {
            val failed = runBlocking { dl.downloadToFolder(plan, folder) { } }
            assertTrue(failed.isEmpty())
            assertTrue(joined.contentEquals(folder.finals.getValue(name)))
            assertTrue(server.hitsOn("/hls/seg0.ts").isEmpty()) // catatan lama terbaca lewat migrasi
            assertNull(HlsIndex.loadPrefix(legacyKey))
        } finally {
            HlsIndex.clear(legacyKey); HlsIndex.clear(newKey)
        }
    }

    /** v0.36.572: sama ukuran beda isi juga lolos cek ukuran; CRC prefix yang menangkapnya. */
    @Test fun sameSizeDifferentContentFailsOnPrefixCrc() {
        mountSeg1(FakeServer.pattern(seg1.size, 44))
        val extractor = HlsFakeExtractor()
        val dl = ZipDownloader(extractorFor = { extractor })
        val plan = dl.plan(share(hlsFile()), keepFolders = true, reserveReport = false)
        val name = plan.single().name
        val key = HlsIndex.keyOf(name, HlsParser.parseMedia(playlistText, "${server.base}/hls/index.m3u8").units)
        HlsIndex.save(key, longArrayOf(seg0.size.toLong(), seg1.size.toLong(), -1L))
        HlsIndex.savePrefix(key, HlsIndex.Prefix(1, 100_000L, crcOf(seg1, 100_000)))
        val folder = MemoryFolder()
        val partial = seg0 + seg1.copyOf(100_000)
        folder.partials[name] = partial
        try {
            val failed = runBlocking { dl.downloadToFolder(plan, folder) { } }
            assertEquals(1, failed.size)
            assertTrue(failed[0].reason.contains("berubah isi"))
            assertTrue(folder.finals.isEmpty())
            assertTrue(partial.contentEquals(folder.partials.getValue(name)))
        } finally {
            HlsIndex.clear(key)
        }
    }

    /** v0.36.572: jalur paralel mencocokkan CRC prefix yang sama sebelum menulis ekor chunk. */
    @Test fun parallelSegmentChangedWithinDeclaredBoundsFailsOnPrefixCrc() {
        mountSeg1(FakeServer.pattern(120_000, 44))
        val extractor = HlsFakeExtractor(maxConnections = 3)
        val dl = ZipDownloader(extractorFor = { extractor }, parallelConnections = { 3 })
        val plan = dl.plan(share(hlsFile()), keepFolders = true, reserveReport = false)
        val name = plan.single().name
        val key = HlsIndex.keyOf(name, HlsParser.parseMedia(playlistText, "${server.base}/hls/index.m3u8").units)
        HlsIndex.save(key, longArrayOf(seg0.size.toLong(), -seg1.size - 1L, -1L))
        HlsIndex.savePrefix(key, HlsIndex.Prefix(1, 100_000L, crcOf(seg1, 100_000)))
        val folder = MemoryFolder()
        val partial = seg0 + seg1.copyOf(100_000)
        folder.partials[name] = partial
        try {
            val failed = runBlocking { dl.downloadToFolder(plan, folder) { } }
            assertEquals(1, failed.size)
            assertTrue(failed[0].reason.contains("berubah isi"))
            assertTrue(folder.finals.isEmpty())
            assertTrue(partial.contentEquals(folder.partials.getValue(name)))
        } finally {
            HlsIndex.clear(key)
        }
    }

    /** v0.36.572: prefix yang sama persis (resume normal) tidak ditolak CRC; hasil gabungan utuh. */
    @Test fun matchingPrefixCrcStillCompletes() {
        mount()
        val extractor = HlsFakeExtractor()
        val dl = ZipDownloader(extractorFor = { extractor })
        val plan = dl.plan(share(hlsFile()), keepFolders = true, reserveReport = false)
        val name = plan.single().name
        val key = HlsIndex.keyOf(name, HlsParser.parseMedia(playlistText, "${server.base}/hls/index.m3u8").units)
        HlsIndex.save(key, longArrayOf(seg0.size.toLong(), -seg1.size - 1L, -1L))
        HlsIndex.savePrefix(key, HlsIndex.Prefix(1, 100_000L, crcOf(seg1, 100_000)))
        val folder = MemoryFolder()
        folder.partials[name] = seg0 + seg1.copyOf(100_000)
        try {
            val failed = runBlocking { dl.downloadToFolder(plan, folder) { } }
            assertTrue(failed.isEmpty())
            assertTrue(joined.contentEquals(folder.finals.getValue(name)))
        } finally {
            HlsIndex.clear(key)
        }
    }

    /** v0.36.572: proses dimatikan paksa: catatan tertinggal di segmen 2, .part sudah masuk segmen 3. Bukan "menyusut". */
    @Test fun laggingPrefixRecordAfterKillStillCompletes() {
        mount()
        val extractor = HlsFakeExtractor()
        val dl = ZipDownloader(extractorFor = { extractor })
        val plan = dl.plan(share(hlsFile()), keepFolders = true, reserveReport = false)
        val name = plan.single().name
        val key = HlsIndex.keyOf(name, HlsParser.parseMedia(playlistText, "${server.base}/hls/index.m3u8").units)
        HlsIndex.save(key, longArrayOf(seg0.size.toLong(), -seg1.size - 1L, -1L))
        HlsIndex.savePrefix(key, HlsIndex.Prefix(1, 50_000L, crcOf(seg1, 50_000)))
        val folder = MemoryFolder()
        folder.partials[name] = seg0 + seg1 + seg2.copyOf(1_000)
        try {
            val failed = runBlocking { dl.downloadToFolder(plan, folder) { } }
            assertTrue(failed.isEmpty())
            assertTrue(joined.contentEquals(folder.finals.getValue(name)))
        } finally {
            HlsIndex.clear(key)
        }
    }

    /** v0.36.572: proses dimatikan paksa: catatan tertinggal di segmen 2, .part sudah masuk segmen 3. Bukan "menyusut". */
    @Test fun parallelLaggingPrefixRecordAfterKillStillCompletes() {
        mount()
        val extractor = HlsFakeExtractor(maxConnections = 3)
        val dl = ZipDownloader(extractorFor = { extractor }, parallelConnections = { 3 })
        val plan = dl.plan(share(hlsFile()), keepFolders = true, reserveReport = false)
        val name = plan.single().name
        val key = HlsIndex.keyOf(name, HlsParser.parseMedia(playlistText, "${server.base}/hls/index.m3u8").units)
        HlsIndex.save(key, longArrayOf(seg0.size.toLong(), -seg1.size - 1L, -1L))
        HlsIndex.savePrefix(key, HlsIndex.Prefix(1, 50_000L, crcOf(seg1, 50_000)))
        val folder = MemoryFolder()
        folder.partials[name] = seg0 + seg1 + seg2.copyOf(1_000)
        try {
            val failed = runBlocking { dl.downloadToFolder(plan, folder) { } }
            assertTrue(failed.isEmpty())
            assertTrue(joined.contentEquals(folder.finals.getValue(name)))
        } finally {
            HlsIndex.clear(key)
        }
    }

    /**
     * v0.36.580 (H5 sisa): catatan hilang sama sekali dan segmen batas menyusut. Dulu jalur lama menyambung
     * di batas salah lalu FATAL sisa lebih besar (atau campuran). Sekarang sisa tak terverifikasi dipotong
     * ke nol dan hasil akhirnya isi playlist sekarang persis.
     */
    @Test fun resumeWithoutIndexAndShrunkSegmentRedownloadsCurrentPlaylist() {
        val shrunk = FakeServer.pattern(50_000, 44)
        mountSeg1(shrunk)
        val extractor = HlsFakeExtractor()
        val dl = ZipDownloader(extractorFor = { extractor })
        val plan = dl.plan(share(hlsFile()), keepFolders = true, reserveReport = false)
        val name = plan.single().name
        val key = HlsIndex.keyOf(name, HlsParser.parseMedia(playlistText, "${server.base}/hls/index.m3u8").units)
        HlsIndex.clear(key)
        val folder = MemoryFolder()
        folder.partials[name] = seg0 + seg1.copyOf(100_000) // versi lama, tanpa catatan apa pun
        try {
            val failed = runBlocking { dl.downloadToFolder(plan, folder) { } }
            assertTrue(failed.isEmpty())
            assertTrue((seg0 + shrunk + seg2).contentEquals(folder.finals.getValue(name)))
        } finally {
            HlsIndex.clear(key)
        }
    }

    /** v0.36.580: tanpa catatan, segmen batas sama ukuran beda isi: hasil harus versi sekarang utuh, bukan campuran. */
    @Test fun resumeWithoutIndexAndSameSizeDifferentContentIsNotMixed() {
        val changed = FakeServer.pattern(seg1.size, 44)
        mountSeg1(changed)
        val extractor = HlsFakeExtractor()
        val dl = ZipDownloader(extractorFor = { extractor })
        val plan = dl.plan(share(hlsFile()), keepFolders = true, reserveReport = false)
        val name = plan.single().name
        val key = HlsIndex.keyOf(name, HlsParser.parseMedia(playlistText, "${server.base}/hls/index.m3u8").units)
        HlsIndex.clear(key)
        val folder = MemoryFolder()
        folder.partials[name] = seg0 + seg1.copyOf(100_000)
        try {
            val failed = runBlocking { dl.downloadToFolder(plan, folder) { } }
            assertTrue(failed.isEmpty())
            assertTrue((seg0 + changed + seg2).contentEquals(folder.finals.getValue(name)))
        } finally {
            HlsIndex.clear(key)
        }
    }

    /** v0.36.580: sama seperti di atas, jalur paralel. */
    @Test fun parallelResumeWithoutIndexAndSameSizeDifferentContentIsNotMixed() {
        val changed = FakeServer.pattern(seg1.size, 44)
        mountSeg1(changed)
        val extractor = HlsFakeExtractor(maxConnections = 3)
        val dl = ZipDownloader(extractorFor = { extractor }, parallelConnections = { 3 })
        val plan = dl.plan(share(hlsFile()), keepFolders = true, reserveReport = false)
        val name = plan.single().name
        val key = HlsIndex.keyOf(name, HlsParser.parseMedia(playlistText, "${server.base}/hls/index.m3u8").units)
        HlsIndex.clear(key)
        val folder = MemoryFolder()
        folder.partials[name] = seg0 + seg1.copyOf(100_000)
        try {
            val failed = runBlocking { dl.downloadToFolder(plan, folder) { } }
            assertTrue(failed.isEmpty())
            assertTrue((seg0 + changed + seg2).contentEquals(folder.finals.getValue(name)))
        } finally {
            HlsIndex.clear(key)
        }
    }

    /**
     * v0.36.580: catatan CRC tertinggal (kill di jendela simpan), .part sudah masuk segmen 3, segmen 2
     * sekarang menyusut ke antara recorded.len dan already. Ekor tak terverifikasi dipotong ke prefix CRC,
     * hasil akhir isi playlist sekarang, bukan campuran dan bukan FATAL palsu.
     */
    @Test fun laggingPrefixRecordAndShrunkSegmentRedownloadsTail() {
        val shrunk = FakeServer.pattern(80_000, 44)
        // prefix 50.000 pertama harus sama supaya CRC lolos: versi sekarang = prefix lama + ekor baru pendek
        val seg1Now = seg1.copyOf(50_000) + shrunk.copyOf(30_000)
        mountSeg1(seg1Now)
        val extractor = HlsFakeExtractor()
        val dl = ZipDownloader(extractorFor = { extractor })
        val plan = dl.plan(share(hlsFile()), keepFolders = true, reserveReport = false)
        val name = plan.single().name
        val key = HlsIndex.keyOf(name, HlsParser.parseMedia(playlistText, "${server.base}/hls/index.m3u8").units)
        HlsIndex.save(key, longArrayOf(seg0.size.toLong(), -seg1.size - 1L, -1L))
        HlsIndex.savePrefix(key, HlsIndex.Prefix(1, 50_000L, crcOf(seg1, 50_000)))
        val folder = MemoryFolder()
        folder.partials[name] = seg0 + seg1 + seg2.copyOf(1_000)
        try {
            val failed = runBlocking { dl.downloadToFolder(plan, folder) { } }
            assertTrue(failed.isEmpty())
            assertTrue((seg0 + seg1Now + seg2).contentEquals(folder.finals.getValue(name)))
        } finally {
            HlsIndex.clear(key)
        }
    }

    /** v0.36.580: sama seperti di atas, jalur paralel. */
    @Test fun parallelLaggingPrefixRecordAndShrunkSegmentRedownloadsTail() {
        val shrunk = FakeServer.pattern(80_000, 44)
        val seg1Now = seg1.copyOf(50_000) + shrunk.copyOf(30_000)
        mountSeg1(seg1Now)
        val extractor = HlsFakeExtractor(maxConnections = 3)
        val dl = ZipDownloader(extractorFor = { extractor }, parallelConnections = { 3 })
        val plan = dl.plan(share(hlsFile()), keepFolders = true, reserveReport = false)
        val name = plan.single().name
        val key = HlsIndex.keyOf(name, HlsParser.parseMedia(playlistText, "${server.base}/hls/index.m3u8").units)
        HlsIndex.save(key, longArrayOf(seg0.size.toLong(), -seg1.size - 1L, -1L))
        HlsIndex.savePrefix(key, HlsIndex.Prefix(1, 50_000L, crcOf(seg1, 50_000)))
        val folder = MemoryFolder()
        folder.partials[name] = seg0 + seg1 + seg2.copyOf(1_000)
        try {
            val failed = runBlocking { dl.downloadToFolder(plan, folder) { } }
            assertTrue(failed.isEmpty())
            assertTrue((seg0 + seg1Now + seg2).contentEquals(folder.finals.getValue(name)))
        } finally {
            HlsIndex.clear(key)
        }
    }

    /** v0.36.576 (DM2): varian provisional jalur paralel juga menyebut "menyusut", bukan "berubah ukuran". */
    @Test fun parallelProvisionalSegmentShrunkBelowWrittenSaysShrunk() {
        val shrunk = FakeServer.pattern(50_000, 44)
        server.route("/hls/index.m3u8") { ex, _ -> FakeServer.serveData(ex, playlistText.toByteArray(), honorRange = false) }
        server.route("/hls/seg0.ts") { ex, _ -> FakeServer.serveData(ex, seg0, honorRange = false) }
        server.route("/hls/seg1.ts") { ex, _ -> FakeServer.serveData(ex, shrunk, honorRange = false) }
        server.route("/hls/seg2.ts") { ex, _ -> FakeServer.serveData(ex, seg2, honorRange = false) }
        val extractor = HlsFakeExtractor(maxConnections = 3)
        val dl = ZipDownloader(extractorFor = { extractor }, parallelConnections = { 3 })
        val plan = dl.plan(share(hlsFile()), keepFolders = true, reserveReport = false)
        val name = plan.single().name
        val key = HlsIndex.keyOf(name, HlsParser.parseMedia(playlistText, "${server.base}/hls/index.m3u8").units)
        HlsIndex.save(key, longArrayOf(seg0.size.toLong(), -seg1.size - 1L, -1L)) // provisional 150.000
        HlsIndex.savePrefix(key, HlsIndex.Prefix(1, 100_000L, crcOf(seg1, 100_000)))
        val folder = MemoryFolder()
        val partial = seg0 + seg1.copyOf(100_000)
        folder.partials[name] = partial
        try {
            val failed = runBlocking { dl.downloadToFolder(plan, folder) { } }
            assertEquals(1, failed.size)
            assertTrue(failed[0].reason.contains("menyusut"))
            assertTrue(folder.finals.isEmpty())
            assertTrue(partial.contentEquals(folder.partials.getValue(name)))
        } finally {
            HlsIndex.clear(key)
        }
    }

    /**
     * v0.36.580 r3: lanjut dari zip lama. Entry HLS lama (segmen 2 versi lama, tanpa catatan) tidak disalin
     * ke zip baru; file diunduh ulang penuh, jadi segmen yang berubah isi tidak tersambung jadi campuran.
     * Dulu byte salinan masuk sebelum playlist dibaca dan pemotongan pumpHls dilewati (entry sudah open).
     */
    @Test fun mergeFromOldZipRedownloadsHlsInsteadOfSplicingChangedSegment() {
        val changed = FakeServer.pattern(seg1.size, 44)
        mountSeg1(changed)
        val extractor = HlsFakeExtractor()
        val dl = ZipDownloader(extractorFor = { extractor })
        val plan = dl.plan(share(hlsFile()), keepFolders = true, reserveReport = false)
        val name = plan.single().name
        val key = HlsIndex.keyOf(name, HlsParser.parseMedia(playlistText, "${server.base}/hls/index.m3u8").units)
        HlsIndex.clear(key)
        val old = ByteArrayOutputStream().also { baos ->
            java.util.zip.ZipOutputStream(baos).use { z ->
                z.putNextEntry(java.util.zip.ZipEntry(name))
                z.write(seg0 + seg1.copyOf(100_000)) // sisa sesi lalu: segmen 2 versi lama
                z.closeEntry()
            }
        }.toByteArray()
        val out = ByteArrayOutputStream()
        try {
            val r = runBlocking { dl.mergeToZip(plan, { ByteArrayInputStream(old) }, out) { } }
            assertTrue(r.still.isEmpty())
            val entries = LinkedHashMap<String, ByteArray>()
            ZipInputStream(ByteArrayInputStream(out.toByteArray())).use { z ->
                while (true) {
                    val e = z.nextEntry ?: break
                    entries[e.name] = z.readBytes()
                }
            }
            assertTrue((seg0 + changed + seg2).contentEquals(entries.getValue(name)))
            // diunduh ulang penuh: semua segmen diminta, bukan diteruskan dari byte salinan
            for (p in listOf("/hls/seg0.ts", "/hls/seg1.ts", "/hls/seg2.ts")) {
                assertEquals(1, server.hitsOn(p).size)
            }
        } finally {
            HlsIndex.clear(key)
        }
    }

    /** v0.36.580 r3: sama seperti di atas, tiga koneksi. */
    @Test fun parallelMergeFromOldZipRedownloadsHlsInsteadOfSplicingChangedSegment() {
        val changed = FakeServer.pattern(seg1.size, 44)
        mountSeg1(changed)
        val extractor = HlsFakeExtractor(maxConnections = 3)
        val dl = ZipDownloader(extractorFor = { extractor }, parallelConnections = { 3 })
        val plan = dl.plan(share(hlsFile()), keepFolders = true, reserveReport = false)
        val name = plan.single().name
        val key = HlsIndex.keyOf(name, HlsParser.parseMedia(playlistText, "${server.base}/hls/index.m3u8").units)
        HlsIndex.clear(key)
        val old = ByteArrayOutputStream().also { baos ->
            java.util.zip.ZipOutputStream(baos).use { z ->
                z.putNextEntry(java.util.zip.ZipEntry(name))
                z.write(seg0 + seg1.copyOf(100_000))
                z.closeEntry()
            }
        }.toByteArray()
        val out = ByteArrayOutputStream()
        try {
            val r = runBlocking { dl.mergeToZip(plan, { ByteArrayInputStream(old) }, out) { } }
            assertTrue(r.still.isEmpty())
            val entries = LinkedHashMap<String, ByteArray>()
            ZipInputStream(ByteArrayInputStream(out.toByteArray())).use { z ->
                while (true) {
                    val e = z.nextEntry ?: break
                    entries[e.name] = z.readBytes()
                }
            }
            assertTrue((seg0 + changed + seg2).contentEquals(entries.getValue(name)))
        } finally {
            HlsIndex.clear(key)
        }
    }

    /** v0.36.580 r4: link mati saat unduh ulang, isi HLS dari zip lama tidak boleh hilang. */
    @Test fun mergeFromOldZipKeepsOldHlsWhenRedownloadFails() {
        val extractor = HlsFakeExtractor() // tanpa mount(): playlist 404
        val dl = ZipDownloader(extractorFor = { extractor })
        val plan = dl.plan(share(hlsFile()), keepFolders = true, reserveReport = false)
        val name = plan.single().name
        val old = ByteArrayOutputStream().also { baos ->
            java.util.zip.ZipOutputStream(baos).use { z ->
                z.putNextEntry(java.util.zip.ZipEntry(name))
                z.write(joined)
                z.closeEntry()
            }
        }.toByteArray()
        val out = ByteArrayOutputStream()
        val r = runBlocking { dl.mergeToZip(plan, { ByteArrayInputStream(old) }, out) { } }
        assertEquals(1, r.still.size)
        val entries = LinkedHashMap<String, ByteArray>()
        ZipInputStream(ByteArrayInputStream(out.toByteArray())).use { z ->
            while (true) {
                val e = z.nextEntry ?: break
                entries[e.name] = z.readBytes()
            }
        }
        assertTrue(joined.contentEquals(entries.getValue(name.removeSuffix(".ts") + " (lama).ts")))
    }

    private fun bigPlaylistText(count: Int): String = buildString {
        append("#EXTM3U\n#EXT-X-VERSION:3\n#EXT-X-TARGETDURATION:4\n#EXT-X-MEDIA-SEQUENCE:0\n")
        for (i in 0 until count) append("#EXTINF:4.0,\nbig$i.ts\n")
        append("#EXT-X-ENDLIST\n")
    }

    /**
     * v0.36.576 (DM1): potongan 600 KB tidak ada yang mencapai 1 MB sendirian. Dulu penghitung simpan
     * direset per potongan dan simpan berkala hanya tiap 10 potongan, jadi 9 potongan (5,4 MB) tertulis
     * tanpa catatan tersimpan di tengah. Sekarang byte sejak simpan terakhir dihitung lintas potongan:
     * saat potongan ke-9 diminta (8 potongan = 4,8 MB sudah tertulis), catatan CRC tersimpan harus
     * sudah maju sampai < 1 MB di belakang.
     */
    @Test fun prefixRecordSavedAcrossSmallSegmentsSequential() {
        val count = 10
        val size = 600_000
        val segs = (0 until count).map { FakeServer.pattern(size, 60 + it) }
        val text = bigPlaylistText(count)
        val observed = java.util.concurrent.atomic.AtomicReference<HlsIndex.Prefix?>(null)
        var key = ""
        server.route("/hls/index.m3u8") { ex, _ -> FakeServer.serveData(ex, text.toByteArray(), honorRange = false) }
        for (i in 0 until count) {
            server.route("/hls/big$i.ts") { ex, _ ->
                if (i == 8) observed.set(HlsIndex.loadPrefix(key))
                FakeServer.serveData(ex, segs[i], honorRange = false)
            }
        }
        val extractor = HlsFakeExtractor()
        val dl = ZipDownloader(extractorFor = { extractor })
        val plan = dl.plan(share(hlsFile()), keepFolders = true, reserveReport = false)
        val name = plan.single().name
        key = HlsIndex.keyOf(name, HlsParser.parseMedia(text, "${server.base}/hls/index.m3u8").units)
        HlsIndex.clear(key)
        val folder = MemoryFolder()
        try {
            val failed = runBlocking { dl.downloadToFolder(plan, folder) { } }
            assertTrue(failed.isEmpty())
            val rec = observed.get()
            assertTrue("catatan CRC belum tersimpan saat potongan ke-9 diminta", rec != null)
            val recordedAt = rec!!.index.toLong() * size + rec.len
            assertTrue("catatan tertinggal $recordedAt dari ${8L * size} tertulis", recordedAt > 8L * size - 1024L * 1024L)
        } finally {
            HlsIndex.clear(key)
        }
    }

    /** v0.36.576 (DM1): jalur paralel penghitung lintas potongannya sama; potongan terakhir hanya bisa diambil sesudah penulis maju. */
    @Test fun prefixRecordSavedAcrossSmallSegmentsParallel() {
        val count = 10
        val size = 600_000
        val segs = (0 until count).map { FakeServer.pattern(size, 60 + it) }
        val text = bigPlaylistText(count)
        val observed = java.util.concurrent.atomic.AtomicReference<HlsIndex.Prefix?>(null)
        var key = ""
        server.route("/hls/index.m3u8") { ex, _ -> FakeServer.serveData(ex, text.toByteArray(), honorRange = false) }
        for (i in 0 until count) {
            server.route("/hls/big$i.ts") { ex, _ ->
                if (i == count - 1) observed.set(HlsIndex.loadPrefix(key))
                FakeServer.serveData(ex, segs[i], honorRange = false)
            }
        }
        val extractor = HlsFakeExtractor(maxConnections = 2)
        val dl = ZipDownloader(extractorFor = { extractor }, parallelConnections = { 2 })
        val plan = dl.plan(share(hlsFile()), keepFolders = true, reserveReport = false)
        val name = plan.single().name
        key = HlsIndex.keyOf(name, HlsParser.parseMedia(text, "${server.base}/hls/index.m3u8").units)
        HlsIndex.clear(key)
        val folder = MemoryFolder()
        try {
            val failed = runBlocking { dl.downloadToFolder(plan, folder) { } }
            assertTrue(failed.isEmpty())
            val rec = observed.get()
            assertTrue("catatan CRC belum tersimpan saat potongan terakhir diambil", rec != null)
            val recordedAt = rec!!.index.toLong() * size + rec.len
            // jendela ambil-di-depan = koneksi + 1, jadi potongan terakhir baru diambil sesudah >= 7 potongan tertulis
            assertTrue("catatan tertinggal $recordedAt", recordedAt > 3_000_000L)
        } finally {
            HlsIndex.clear(key)
        }
    }

    @Test fun vttResumeDoesNotSpliceOldPrefixWithChangedPlaylist() {
        // v0.36.600: prefix .vtt lama tidak dipercaya; hasil gabungan baru ditulis penuh,
        // sisa lama disisihkan, bukan prefix lama + suffix baru.
        val playlist = """
            #EXTM3U
            #EXT-X-VERSION:3
            #EXT-X-TARGETDURATION:4
            #EXTINF:4.0,
            sub0.vtt
            #EXTINF:4.0,
            sub1.vtt
            #EXT-X-ENDLIST
        """.trimIndent()
        server.route("/hls/index.m3u8") { ex, _ -> FakeServer.serveData(ex, playlist.toByteArray(), honorRange = false) }
        server.route("/hls/sub0.vtt") { ex, _ -> FakeServer.serveData(ex, "WEBVTT\n\n00:00.000 --> 00:01.000\nBARU-SATU\n".toByteArray(), honorRange = false) }
        server.route("/hls/sub1.vtt") { ex, _ -> FakeServer.serveData(ex, "WEBVTT\n\n00:01.000 --> 00:02.000\nBARU-DUA\n".toByteArray(), honorRange = false) }
        val extractor = HlsFakeExtractor()
        val dl = ZipDownloader(extractorFor = { extractor })
        val file = RemoteFile(path = "/Album/sub.vtt", name = "sub.vtt", size = 500_000L, dlink = HlsMark.mark("${server.base}/hls/index.m3u8"))
        val plan = dl.plan(share(file), keepFolders = true, reserveReport = false)
        val name = plan.single().name
        val folder = MemoryFolder()
        folder.partials[name] = "WEBVTT\n\n00:00.000 --> 00:01.000\nLAMA-SATU\n".toByteArray()
        val failed = runBlocking { dl.downloadToFolder(plan, folder) { } }

        assertTrue(failed.isEmpty())
        val out = String(folder.finals.getValue(name))
        assertTrue(out.contains("BARU-SATU"))
        assertTrue(out.contains("BARU-DUA"))
        assertTrue(!out.contains("LAMA-SATU"))
        assertTrue(folder.asides.containsKey("$name (lama)"))
        assertTrue(folder.calls.contains("begin:$name:0"))
    }

    /** v0.36.640 r2: sisa VTT yang terbukti prefix hasil gabungan dipakai ulang tanpa (lama), hasil tetap utuh baru. */
    @Test fun vttVerifiedPrefixIsReusedWithoutAside() {
        val playlist = """
            #EXTM3U
            #EXT-X-VERSION:3
            #EXT-X-TARGETDURATION:4
            #EXTINF:4.0,
            sub0.vtt
            #EXTINF:4.0,
            sub1.vtt
            #EXT-X-ENDLIST
        """.trimIndent()
        server.route("/hls/index.m3u8") { ex, _ -> FakeServer.serveData(ex, playlist.toByteArray(), honorRange = false) }
        server.route("/hls/sub0.vtt") { ex, _ -> FakeServer.serveData(ex, "WEBVTT\n\n00:00.000 --> 00:01.000\nBARU-SATU\n".toByteArray(), honorRange = false) }
        server.route("/hls/sub1.vtt") { ex, _ -> FakeServer.serveData(ex, "WEBVTT\n\n00:01.000 --> 00:02.000\nBARU-DUA\n".toByteArray(), honorRange = false) }
        val extractor = HlsFakeExtractor()
        val dl = ZipDownloader(extractorFor = { extractor })
        val file = RemoteFile(path = "/Album/sub.vtt", name = "sub.vtt", size = 500_000L, dlink = HlsMark.mark("${server.base}/hls/index.m3u8"))
        val plan = dl.plan(share(file), keepFolders = true, reserveReport = false)
        val name = plan.single().name
        val folder = MemoryFolder()
        folder.partials[name] = "WEBVTT\n\n00:00.000 --> 00:01.000\nBARU-SATU\n".toByteArray()
        val failed = runBlocking { dl.downloadToFolder(plan, folder) { } }
        assertTrue(failed.isEmpty())
        val out = String(folder.finals.getValue(name))
        assertTrue(out.contains("BARU-SATU"))
        assertTrue(out.contains("BARU-DUA"))
        assertTrue(folder.asides.isEmpty())
    }

    /** v0.36.642: trek DASH chunked ditutup bersih lebih pendek dari total probe tidak boleh COMPLETE. */
    @Test fun dashTrackShorterThanProbeFailsInsteadOfCompleting() {
        val video = FakeServer.pattern(200_000, 81)
        val audio = FakeServer.pattern(50_000, 82)
        // video utuh, suara chunked berhenti bersih di separuh: tanpa Content-Length tidak ada galat transport
        server.route("/dash/video.mp4") { ex, _ -> FakeServer.serveData(ex, video, honorRange = false) }
        server.route("/dash/audio.mp4") { ex, _ -> FakeServer.serveChunked(ex, audio, 25_000) }
        val extractor = object : Extractor {
            override val id: String = "fakedash"
            override val label: String = "FakeDash"
            override val needsLogin: Boolean = false
            override fun canHandle(url: String): Boolean = true
            override fun keyOf(url: String): String = url
            override suspend fun fetch(url: String): ShareInfo = throw UnsupportedOperationException("tidak dipakai")
            override fun resolveDownload(file: RemoteFile, probe: HeadProbe): List<DownloadSource> =
                listOf(DownloadSource("dash", "${server.base}/dash/video.mp4", dash = true, dashAudio = "${server.base}/dash/audio.mp4"))
        }
        val dl = ZipDownloader(extractorFor = { extractor })
        val file = RemoteFile(
            path = "/Album/video.dash", name = "video.dash",
            size = (video.size + audio.size).toLong(), dlink = "${server.base}/dash/video.mp4",
        )
        val plan = dl.plan(share(file), keepFolders = true, reserveReport = false)
        val name = plan.single().name
        val folder = MemoryFolder()
        val failed = runBlocking { dl.downloadToFolder(plan, folder) { } }
        assertEquals(1, failed.size)
        assertTrue(failed[0].reason.contains("tidak utuh"))
        assertTrue(folder.finals.isEmpty())
        // r2: catatan ukuran trek yang gagal cek dibuang. Run kedua ke folder yang sama
        // dengan suara sekarang utuh harus mengunduh ulang dan COMPLETE; dulu kedua trek
        // dilewati dari catatan, total tetap kurang, dan FATAL berulang tanpa unduh ulang.
        server.route("/dash/audio.mp4") { ex, _ -> FakeServer.serveData(ex, audio, honorRange = false) }
        val retryPlan = dl.plan(share(file), keepFolders = true, reserveReport = false)
        val retryFailed = runBlocking { dl.downloadToFolder(retryPlan, folder) { } }
        assertTrue(retryFailed.isEmpty())
        assertTrue((video + audio).contentEquals(folder.finals.getValue(name)))
        assertEquals(2, server.hitsOn("/dash/video.mp4").size)
        assertEquals(2, server.hitsOn("/dash/audio.mp4").size)
    }

    /**
     * v0.36.644: resume tepat di batas segmen + query segmen berotasi (id=2) dengan isi
     * sama ukuran beda isi. Query dibuang dari kunci catatan, jadi tanpa verifikasi batas
     * ekor versi baru menyambung prefix lama lalu COMPLETE; sekarang FATAL berubah isi
     * dan segmen ekor tidak pernah diminta.
     */
    @Test fun exactBoundaryQueryRotationChangedContentFails() {
        val changed = FakeServer.pattern(seg1.size, 44)
        val queryPlaylist = playlistText.replace("seg1.ts", "seg1.ts?id=2").replace("seg2.ts", "seg2.ts?id=2")
        server.route("/hls/index.m3u8") { ex, _ -> FakeServer.serveData(ex, queryPlaylist.toByteArray(), honorRange = false) }
        server.route("/hls/seg0.ts") { ex, _ -> FakeServer.serveData(ex, seg0, honorRange = false) }
        server.route("/hls/seg1.ts") { ex, _ -> FakeServer.serveData(ex, changed, honorRange = false) }
        server.route("/hls/seg2.ts") { ex, _ -> FakeServer.serveData(ex, seg2, honorRange = false) }
        val extractor = HlsFakeExtractor()
        val dl = ZipDownloader(extractorFor = { extractor })
        val plan = dl.plan(share(hlsFile()), keepFolders = true, reserveReport = false)
        val name = plan.single().name
        val key = HlsIndex.keyOf(name, HlsParser.parseMedia(queryPlaylist, "${server.base}/hls/index.m3u8").units)
        HlsIndex.clear(key)
        HlsIndex.save(key, longArrayOf(seg0.size.toLong(), seg1.size.toLong(), -1L))
        HlsIndex.savePrefix(key, HlsIndex.Prefix(1, seg1.size.toLong(), crcOf(seg1, seg1.size)))
        val folder = MemoryFolder()
        val partial = seg0 + seg1
        folder.partials[name] = partial
        try {
            val failed = runBlocking { dl.downloadToFolder(plan, folder) { } }
            assertEquals(1, failed.size)
            assertTrue(failed[0].reason.contains("berubah isi"))
            assertTrue(folder.finals.isEmpty())
            assertTrue(partial.contentEquals(folder.partials.getValue(name)))
            assertEquals(1, server.hitsOn("/hls/seg1.ts").size) // verifikasi batas
            assertTrue(server.hitsOn("/hls/seg2.ts").isEmpty()) // ekor tidak ditulis
        } finally {
            HlsIndex.clear(key)
        }
    }

    /** v0.36.644: kembar paralel verifikasi batas persis; isi batas berubah = FATAL sebelum ekor. */
    @Test fun parallelExactBoundaryChangedContentFails() {
        val changed = FakeServer.pattern(seg1.size, 44)
        server.route("/hls/index.m3u8") { ex, _ -> FakeServer.serveData(ex, playlistText.toByteArray(), honorRange = false) }
        server.route("/hls/seg0.ts") { ex, _ -> FakeServer.serveData(ex, seg0, honorRange = false) }
        server.route("/hls/seg1.ts") { ex, _ -> FakeServer.serveData(ex, changed, honorRange = false) }
        server.route("/hls/seg2.ts") { ex, _ -> FakeServer.serveData(ex, seg2, honorRange = false) }
        val extractor = HlsFakeExtractor(maxConnections = 3)
        val dl = ZipDownloader(extractorFor = { extractor }, parallelConnections = { 3 })
        val plan = dl.plan(share(hlsFile()), keepFolders = true, reserveReport = false)
        val name = plan.single().name
        val key = HlsIndex.keyOf(name, HlsParser.parseMedia(playlistText, "${server.base}/hls/index.m3u8").units)
        HlsIndex.clear(key)
        HlsIndex.save(key, longArrayOf(seg0.size.toLong(), seg1.size.toLong(), -1L))
        HlsIndex.savePrefix(key, HlsIndex.Prefix(1, seg1.size.toLong(), crcOf(seg1, seg1.size)))
        val folder = MemoryFolder()
        folder.partials[name] = seg0 + seg1
        try {
            val failed = runBlocking { dl.downloadToFolder(plan, folder) { } }
            assertEquals(1, failed.size)
            assertTrue(failed[0].reason.contains("berubah isi"))
            assertTrue(folder.finals.isEmpty())
            assertTrue(server.hitsOn("/hls/seg2.ts").isEmpty())
        } finally {
            HlsIndex.clear(key)
        }
    }

    /**
     * v0.36.644 r2: jeda di tengah segmen non-terakhir bukan batas persis. Ukuran seg1 masih
     * provisional negatif (deklarasi Content-Length) dan prefix CRC berakhir persis di byte
     * tertulis; blok pfx 644 asli menganggapnya potongan utuh lalu FATAL berubah ukuran.
     * Sekarang seg1 diunduh ulang, CRC prefix dicocokkan loop biasa, ekornya disambung.
     */
    @Test fun midSegmentPauseWithProvisionalSizeResumesAndCompletes() {
        mount()
        val extractor = HlsFakeExtractor()
        val dl = ZipDownloader(extractorFor = { extractor })
        val plan = dl.plan(share(hlsFile()), keepFolders = true, reserveReport = false)
        val name = plan.single().name
        val key = HlsIndex.keyOf(name, HlsParser.parseMedia(playlistText, "${server.base}/hls/index.m3u8").units)
        HlsIndex.clear(key)
        val half = seg1.size / 2
        HlsIndex.save(key, longArrayOf(seg0.size.toLong(), -seg1.size.toLong() - 1L, -1L))
        HlsIndex.savePrefix(key, HlsIndex.Prefix(1, half.toLong(), crcOf(seg1, half)))
        val folder = MemoryFolder()
        folder.partials[name] = seg0 + seg1.copyOf(half)
        try {
            val failed = runBlocking { dl.downloadToFolder(plan, folder) { } }
            assertTrue(failed.isEmpty())
            assertTrue(joined.contentEquals(folder.finals.getValue(name)))
            assertTrue(server.hitsOn("/hls/seg0.ts").isEmpty()) // segmen selesai dilewati
            assertEquals(1, server.hitsOn("/hls/seg1.ts").size) // diunduh ulang untuk CRC + ekor
            assertEquals(1, server.hitsOn("/hls/seg2.ts").size)
        } finally {
            HlsIndex.clear(key)
        }
    }

    /**
     * v0.36.644 r3: batas persis tanpa catatan CRC penuh, sink belum dibuka
     * (proses dimatikan paksa di jendela simpan): mulai ulang dari nol tanpa
     * FATAL sekali, .part lama disisihkan, hasil versi sekarang utuh.
     */
    @Test fun exactBoundaryWithoutCrcRecordRestartsCleanly() {
        mount()
        val extractor = HlsFakeExtractor()
        val dl = ZipDownloader(extractorFor = { extractor })
        val plan = dl.plan(share(hlsFile()), keepFolders = true, reserveReport = false)
        val name = plan.single().name
        val key = HlsIndex.keyOf(name, HlsParser.parseMedia(playlistText, "${server.base}/hls/index.m3u8").units)
        HlsIndex.clear(key)
        HlsIndex.save(key, longArrayOf(seg0.size.toLong(), seg1.size.toLong(), -1L))
        val folder = MemoryFolder()
        val partial = seg0 + seg1
        folder.partials[name] = partial
        try {
            val failed = runBlocking { dl.downloadToFolder(plan, folder) { } }
            assertTrue(failed.isEmpty())
            assertTrue(joined.contentEquals(folder.finals.getValue(name)))
            assertTrue(folder.asides.values.any { partial.contentEquals(it) })
            assertEquals(1, server.hitsOn("/hls/seg0.ts").size)
            assertEquals(1, server.hitsOn("/hls/seg1.ts").size)
            assertEquals(1, server.hitsOn("/hls/seg2.ts").size)
        } finally {
            HlsIndex.clear(key)
        }
    }

    /**
     * v0.36.644 r4: mulai ulang batas tanpa CRC membuang juga ukuran sesi lama.
     * Isi server berubah ukuran, lalu putus di tengah potongan pertama:
     * percobaan ulang tidak boleh membandingkan versi baru dengan ukuran lama
     * (FATAL "berubah ukuran" yang nyangkut), harus COMPLETE isi baru.
     */
    @Test fun exactBoundaryRestartWithChangedSizeAndMidSegmentDropCompletes() {
        val seg0Now = FakeServer.pattern(40_000, 91) // dulu 30.000 di catatan
        server.route("/hls/index.m3u8") { ex, _ -> FakeServer.serveData(ex, playlistText.toByteArray(), honorRange = false) }
        server.route("/hls/seg0.ts") { ex, n ->
            if (n == 1) {
                val o = ex.begin(200, seg0Now.size.toLong(), "Content-Type" to "application/octet-stream")
                o.write(seg0Now, 0, 10_000)
                o.flush()
                ex.drop() // putus di tengah potongan pertama sesudah restart
            } else {
                FakeServer.serveData(ex, seg0Now, honorRange = false)
            }
        }
        server.route("/hls/seg1.ts") { ex, _ -> FakeServer.serveData(ex, seg1, honorRange = false) }
        server.route("/hls/seg2.ts") { ex, _ -> FakeServer.serveData(ex, seg2, honorRange = false) }
        val extractor = HlsFakeExtractor()
        val dl = ZipDownloader(extractorFor = { extractor })
        val plan = dl.plan(share(hlsFile()), keepFolders = true, reserveReport = false)
        val name = plan.single().name
        val key = HlsIndex.keyOf(name, HlsParser.parseMedia(playlistText, "${server.base}/hls/index.m3u8").units)
        HlsIndex.clear(key)
        HlsIndex.save(key, longArrayOf(seg0.size.toLong(), seg1.size.toLong(), -1L)) // ukuran lama, tanpa prefix CRC
        val folder = MemoryFolder()
        val partial = seg0 + seg1
        folder.partials[name] = partial
        try {
            val failed = runBlocking { dl.downloadToFolder(plan, folder) { } }
            assertTrue(failed.isEmpty())
            assertTrue((seg0Now + seg1 + seg2).contentEquals(folder.finals.getValue(name)))
            assertTrue(folder.asides.values.any { partial.contentEquals(it) })
            assertEquals(2, server.hitsOn("/hls/seg0.ts").size) // putus sekali, ulang sekali
            assertEquals(1, server.hitsOn("/hls/seg1.ts").size)
            assertEquals(1, server.hitsOn("/hls/seg2.ts").size)
        } finally {
            HlsIndex.clear(key)
        }
    }

    /**
     * v0.36.644 r3: verifikasi batas persis melewati byte yang sudah tertulis;
     * progres tetap di-emit selagi skip, bukan diam sampai ekor tertulis.
     */
    @Test fun exactBoundaryVerificationEmitsProgressWhileSkipping() {
        val secondHalf = AtomicBoolean(false)
        server.route("/hls/index.m3u8") { ex, _ -> FakeServer.serveData(ex, playlistText.toByteArray(), honorRange = false) }
        server.route("/hls/seg0.ts") { ex, _ -> FakeServer.serveData(ex, seg0, honorRange = false) }
        server.route("/hls/seg1.ts") { ex, _ ->
            val out = ex.begin(200, seg1.size.toLong(), "Content-Type" to "application/octet-stream")
            out.write(seg1, 0, 65_536)
            out.flush()
            Thread.sleep(350)
            secondHalf.set(true)
            out.write(seg1, 65_536, seg1.size - 65_536)
            out.flush()
        }
        server.route("/hls/seg2.ts") { ex, _ -> FakeServer.serveData(ex, seg2, honorRange = false) }
        val extractor = HlsFakeExtractor()
        val dl = ZipDownloader(extractorFor = { extractor })
        val plan = dl.plan(share(hlsFile()), keepFolders = true, reserveReport = false)
        val name = plan.single().name
        val key = HlsIndex.keyOf(name, HlsParser.parseMedia(playlistText, "${server.base}/hls/index.m3u8").units)
        HlsIndex.clear(key)
        HlsIndex.save(key, longArrayOf(seg0.size.toLong(), seg1.size.toLong(), -1L))
        HlsIndex.savePrefix(key, HlsIndex.Prefix(1, seg1.size.toLong(), crcOf(seg1, seg1.size)))
        val folder = MemoryFolder()
        val partial = seg0 + seg1
        folder.partials[name] = partial
        val emittedAfterSecondHalf = CopyOnWriteArrayList<Boolean>()
        try {
            val failed = runBlocking {
                dl.downloadToFolder(plan, folder) { p ->
                    if (p.fileBytes == partial.size.toLong()) emittedAfterSecondHalf += secondHalf.get()
                }
            }
            assertTrue(failed.isEmpty())
            assertTrue(joined.contentEquals(folder.finals.getValue(name)))
            assertTrue("emit progres selagi verifikasi skip", emittedAfterSecondHalf.contains(true))
        } finally {
            HlsIndex.clear(key)
        }
    }

    /**
     * v0.36.644 r3: DASH video selesai, suara 403. Probe ekor 1 byte gagal
     * sebelum verifikasi, jadi trek video tidak diunduh ulang penuh tiap
     * Lanjutkan; sesudah suara pulih verifikasi CRC tetap jalan dan selesai.
     */
    @Test fun dashBoundaryAudioForbiddenDoesNotReverifyVideo() {
        val video = FakeServer.pattern(200_000, 83)
        val audio = FakeServer.pattern(50_000, 84)
        server.route("/dash/video.mp4") { ex, _ -> FakeServer.serveData(ex, video, honorRange = false) }
        server.route("/dash/audio.mp4") { ex, _ -> FakeServer.serveStatus(ex, 403) }
        val extractor = object : Extractor {
            override val id: String = "fakedash"
            override val label: String = "FakeDash"
            override val needsLogin: Boolean = false
            override fun canHandle(url: String): Boolean = true
            override fun keyOf(url: String): String = url
            override suspend fun fetch(url: String): ShareInfo = throw UnsupportedOperationException("tidak dipakai")
            override fun resolveDownload(file: RemoteFile, probe: HeadProbe): List<DownloadSource> =
                listOf(DownloadSource("dash", "${server.base}/dash/video.mp4", dash = true, dashAudio = "${server.base}/dash/audio.mp4"))
        }
        val dl = ZipDownloader(extractorFor = { extractor })
        val file = RemoteFile(
            path = "/Album/video.dash", name = "video.dash",
            size = (video.size + audio.size).toLong(), dlink = "${server.base}/dash/video.mp4",
        )
        val plan = dl.plan(share(file), keepFolders = true, reserveReport = false)
        val name = plan.single().name
        val units = listOf(
            HlsUnit("${server.base}/dash/video.mp4", 0L, -1L, null, null),
            HlsUnit("${server.base}/dash/audio.mp4", 0L, -1L, null, null),
        )
        val key = HlsIndex.keyOf(name, units)
        HlsIndex.clear(key)
        HlsIndex.save(key, longArrayOf(video.size.toLong(), -1L))
        HlsIndex.savePrefix(key, HlsIndex.Prefix(0, video.size.toLong(), crcOf(video, video.size)))
        val folder = MemoryFolder()
        folder.partials[name] = video
        try {
            val failed = runBlocking { dl.downloadToFolder(plan, folder) { } }
            assertEquals(1, failed.size)
            assertTrue(failed[0].reason.contains("trek suara HTTP 403"))
            assertTrue(folder.finals.isEmpty())
            assertTrue(video.contentEquals(folder.partials.getValue(name)))
            assertTrue(server.hitsOn("/dash/video.mp4").isEmpty()) // kuota video tidak dibakar
            // INTERRUPTED diulang loop percobaan file (MAX_ATTEMPTS=3): probe 1 byte per percobaan, video tetap 0 hit
            assertEquals(3, server.hitsOn("/dash/audio.mp4").size)
            server.route("/dash/audio.mp4") { ex, _ -> FakeServer.serveData(ex, audio) }
            val retryPlan = dl.plan(share(file), keepFolders = true, reserveReport = false)
            val retryFailed = runBlocking { dl.downloadToFolder(retryPlan, folder) { } }
            assertTrue(retryFailed.isEmpty())
            assertTrue((video + audio).contentEquals(folder.finals.getValue(name)))
            assertEquals(1, server.hitsOn("/dash/video.mp4").size) // verifikasi CRC sekali
            assertEquals(5, server.hitsOn("/dash/audio.mp4").size) // 3x probe gagal + probe lolos + unduh
        } finally {
            HlsIndex.clear(key)
        }
    }

    /** v0.36.748: klien segmen tidak lagi dipaksa HTTP/1.1; HTTP/2 dan HTTP/1.1 sama-sama boleh. */
    @Test fun segmentClientAllowsHttp2() {
        assertEquals(listOf(Protocol.HTTP_2, Protocol.HTTP_1_1), EngineWire().segmentClient.protocols)
    }

    /** v0.36.749: tiap pekerja paralel HTTP/2 dengan pool sendiri, bukan pool bersama. */
    @Test fun workerClientsHaveSeparatePools() {
        val wire = EngineWire()
        val a = wire.workerClient()
        val b = wire.workerClient()
        assertEquals(listOf(Protocol.HTTP_2, Protocol.HTTP_1_1), a.protocols)
        assertTrue(a.connectionPool !== b.connectionPool)
        assertTrue(a.connectionPool !== wire.segmentClient.connectionPool)
    }

    /** v0.36.642: segmen subtitle 200 kosong = FATAL, bukan subtitle kehilangan cue tapi COMPLETE. */
    @Test fun vttEmptySegmentFailsInsteadOfCompleting() {
        val playlist = """
            #EXTM3U
            #EXT-X-VERSION:3
            #EXT-X-TARGETDURATION:4
            #EXTINF:4.0,
            sub0.vtt
            #EXTINF:4.0,
            sub1.vtt
            #EXT-X-ENDLIST
        """.trimIndent()
        server.route("/hls/index.m3u8") { ex, _ -> FakeServer.serveData(ex, playlist.toByteArray(), honorRange = false) }
        server.route("/hls/sub0.vtt") { ex, _ -> FakeServer.serveData(ex, "WEBVTT\n\n00:00.000 --> 00:01.000\nSATU\n".toByteArray(), honorRange = false) }
        server.route("/hls/sub1.vtt") { ex, _ -> FakeServer.serveData(ex, ByteArray(0), honorRange = false) }
        val extractor = HlsFakeExtractor()
        val dl = ZipDownloader(extractorFor = { extractor })
        val file = RemoteFile(path = "/Album/sub.vtt", name = "sub.vtt", size = 500_000L, dlink = HlsMark.mark("${server.base}/hls/index.m3u8"))
        val plan = dl.plan(share(file), keepFolders = true, reserveReport = false)
        val folder = MemoryFolder()
        val failed = runBlocking { dl.downloadToFolder(plan, folder) { } }
        assertEquals(1, failed.size)
        assertTrue(failed[0].reason.contains("kosong"))
        assertTrue(folder.finals.isEmpty())
    }

    /** v0.36.650: segmen sekuensial 200 text/html ditolak sebelum byte HTML tertulis/dicatat. */
    @Test fun htmlSegment200FailsInsteadOfCompletingCorrupt() {
        server.route("/hls/index.m3u8") { ex, _ -> FakeServer.serveData(ex, playlistText.toByteArray(), honorRange = false) }
        server.route("/hls/seg0.ts") { ex, _ -> FakeServer.serveData(ex, seg0, honorRange = false) } // kontrol octet-stream tetap jalan
        server.route("/hls/seg1.ts") { ex, _ -> serveHtml(ex, "Text/HTML; charset=utf-8") }
        server.route("/hls/seg2.ts") { ex, _ -> FakeServer.serveData(ex, seg2, honorRange = false) }
        val extractor = HlsFakeExtractor()
        val dl = ZipDownloader(extractorFor = { extractor })
        val plan = dl.plan(share(hlsFile()), keepFolders = true, reserveReport = false)
        val name = plan.single().name
        val folder = MemoryFolder()
        val failed = runBlocking { dl.downloadToFolder(plan, folder) { } }
        assertEquals(1, failed.size)
        assertTrue(failed[0].reason.contains("halaman web"))
        assertTrue(folder.finals.isEmpty())
        assertTrue(seg0.contentEquals(folder.partials.getValue(name))) // hanya segmen sah sebelum HTML
        assertEquals(1, server.hitsOn("/hls/seg1.ts").size)
        assertTrue(server.hitsOn("/hls/seg2.ts").isEmpty())
    }

    /** v0.36.650: kembar paralelnya; chunk HTML tidak diterima dan vonisnya FATAL, bukan INTERRUPTED. */
    @Test fun parallelHtmlSegment200FailsInsteadOfCompletingCorrupt() {
        server.route("/hls/index.m3u8") { ex, _ -> FakeServer.serveData(ex, playlistText.toByteArray(), honorRange = false) }
        server.route("/hls/seg0.ts") { ex, _ -> FakeServer.serveData(ex, seg0, honorRange = false) }
        server.route("/hls/seg1.ts") { ex, _ -> serveHtml(ex) }
        server.route("/hls/seg2.ts") { ex, _ -> FakeServer.serveData(ex, seg2, honorRange = false) }
        val extractor = HlsFakeExtractor(maxConnections = 3)
        val dl = ZipDownloader(extractorFor = { extractor }, parallelConnections = { 3 })
        val plan = dl.plan(share(hlsFile()), keepFolders = true, reserveReport = false)
        val name = plan.single().name
        val folder = MemoryFolder()
        val failed = runBlocking { dl.downloadToFolder(plan, folder) { } }
        assertEquals(1, failed.size)
        assertTrue(failed[0].reason.contains("halaman web"))
        assertTrue(folder.finals.isEmpty())
        folder.partials[name]?.let { assertTrue(seg0.contentEquals(it)) } // seg2/HTML tidak pernah tertulis
        assertEquals(1, server.hitsOn("/hls/seg1.ts").size)
    }

    /** v0.36.650: potongan VTT 200 text/html tidak ikut ter-merge; label text/vtt sah tetap jalan. */
    @Test fun vttHtmlSegmentFailsInsteadOfCompleting() {
        val playlist = """
            #EXTM3U
            #EXT-X-VERSION:3
            #EXT-X-TARGETDURATION:4
            #EXTINF:4.0,
            sub0.vtt
            #EXTINF:4.0,
            sub1.vtt
            #EXT-X-ENDLIST
        """.trimIndent()
        server.route("/hls/index.m3u8") { ex, _ -> FakeServer.serveData(ex, playlist.toByteArray(), honorRange = false) }
        server.route("/hls/sub0.vtt") { ex, _ ->
            val cue = "WEBVTT\n\n00:00.000 --> 00:01.000\nSATU\n".toByteArray()
            val o = ex.begin(200, cue.size.toLong(), "Content-Type" to "text/vtt; charset=utf-8")
            o.write(cue)
            o.flush()
        }
        server.route("/hls/sub1.vtt") { ex, _ -> serveHtml(ex) }
        val extractor = HlsFakeExtractor()
        val dl = ZipDownloader(extractorFor = { extractor })
        val file = RemoteFile(path = "/Album/sub.vtt", name = "sub.vtt", size = 500_000L, dlink = HlsMark.mark("${server.base}/hls/index.m3u8"))
        val plan = dl.plan(share(file), keepFolders = true, reserveReport = false)
        val folder = MemoryFolder()
        val failed = runBlocking { dl.downloadToFolder(plan, folder) { } }
        assertEquals(1, failed.size)
        assertTrue(failed[0].reason.contains("halaman web"))
        assertTrue(folder.finals.isEmpty())
        assertEquals(1, server.hitsOn("/hls/sub1.vtt").size)
    }

    /** v0.36.650: DASH total probe tak diketahui; trek suara HTML tidak jadi COMPLETE korup. */
    @Test fun dashHtmlTrackWithUnknownTotalFailsInsteadOfCompleting() {
        val video = FakeServer.pattern(200_000, 85)
        server.route("/dash/video.mp4") { ex, _ -> FakeServer.serveData(ex, video, honorRange = false) }
        server.route("/dash/audio.mp4") { ex, _ -> serveHtml(ex) }
        val extractor = object : Extractor {
            override val id: String = "fakedash"
            override val label: String = "FakeDash"
            override val needsLogin: Boolean = false
            override fun canHandle(url: String): Boolean = true
            override fun keyOf(url: String): String = url
            override suspend fun fetch(url: String): ShareInfo = throw UnsupportedOperationException("tidak dipakai")
            override fun resolveDownload(file: RemoteFile, probe: HeadProbe): List<DownloadSource> =
                listOf(DownloadSource("dash", "${server.base}/dash/video.mp4", dash = true, dashAudio = "${server.base}/dash/audio.mp4"))
        }
        val dl = ZipDownloader(extractorFor = { extractor })
        val file = RemoteFile(
            path = "/Album/video.dash", name = "video.dash",
            size = 0L, dlink = "${server.base}/dash/video.mp4", // total probe tidak diketahui
        )
        val plan = dl.plan(share(file), keepFolders = true, reserveReport = false)
        val name = plan.single().name
        val folder = MemoryFolder()
        val failed = runBlocking { dl.downloadToFolder(plan, folder) { } }
        assertEquals(1, failed.size)
        assertTrue(failed[0].reason.contains("halaman web"))
        assertTrue(folder.finals.isEmpty())
        assertTrue(video.contentEquals(folder.partials.getValue(name)))
        assertEquals(1, server.hitsOn("/dash/audio.mp4").size)
    }

    /** v0.36.650: probe trek suara DASH yang dibalas HTML tidak membakar verifikasi video penuh. */
    @Test fun dashBoundaryAudioHtmlDoesNotReverifyVideo() {
        val video = FakeServer.pattern(200_000, 86)
        server.route("/dash/video.mp4") { ex, _ -> FakeServer.serveData(ex, video, honorRange = false) }
        server.route("/dash/audio.mp4") { ex, _ -> serveHtml(ex) }
        val extractor = object : Extractor {
            override val id: String = "fakedash"
            override val label: String = "FakeDash"
            override val needsLogin: Boolean = false
            override fun canHandle(url: String): Boolean = true
            override fun keyOf(url: String): String = url
            override suspend fun fetch(url: String): ShareInfo = throw UnsupportedOperationException("tidak dipakai")
            override fun resolveDownload(file: RemoteFile, probe: HeadProbe): List<DownloadSource> =
                listOf(DownloadSource("dash", "${server.base}/dash/video.mp4", dash = true, dashAudio = "${server.base}/dash/audio.mp4"))
        }
        val dl = ZipDownloader(extractorFor = { extractor })
        val file = RemoteFile(
            path = "/Album/video.dash", name = "video.dash",
            // total probe = video + suara; kalau hanya video, sisa sebesar video
            // sudah sama dengan total rencana dan engine selesai tanpa probe suara
            size = video.size.toLong() + 50_000L, dlink = "${server.base}/dash/video.mp4",
        )
        val plan = dl.plan(share(file), keepFolders = true, reserveReport = false)
        val name = plan.single().name
        val units = listOf(
            HlsUnit("${server.base}/dash/video.mp4", 0L, -1L, null, null),
            HlsUnit("${server.base}/dash/audio.mp4", 0L, -1L, null, null),
        )
        val key = HlsIndex.keyOf(name, units)
        HlsIndex.clear(key)
        HlsIndex.save(key, longArrayOf(video.size.toLong(), -1L))
        HlsIndex.savePrefix(key, HlsIndex.Prefix(0, video.size.toLong(), crcOf(video, video.size)))
        val folder = MemoryFolder()
        folder.partials[name] = video
        try {
            val failed = runBlocking { dl.downloadToFolder(plan, folder) { } }
            assertEquals(1, failed.size)
            assertTrue(failed[0].reason.contains("trek suara dibalas halaman web"))
            assertTrue(folder.finals.isEmpty())
            assertTrue(video.contentEquals(folder.partials.getValue(name)))
            assertTrue(server.hitsOn("/dash/video.mp4").isEmpty())
            assertEquals(1, server.hitsOn("/dash/audio.mp4").size)
        } finally {
            HlsIndex.clear(key)
        }
    }

    /** v0.36.650 r2: segmen samaran .html berisi byte media berlabel text/html tetap COMPLETE utuh. */
    @Test fun binarySegmentMislabeledHtmlStillCompletes() {
        server.route("/hls/index.m3u8") { ex, _ -> FakeServer.serveData(ex, playlistText.toByteArray(), honorRange = false) }
        server.route("/hls/seg0.ts") { ex, _ -> serveBinaryHtmlLabel(ex, seg0) }
        server.route("/hls/seg1.ts") { ex, _ -> serveBinaryHtmlLabel(ex, seg1) }
        server.route("/hls/seg2.ts") { ex, _ -> serveBinaryHtmlLabel(ex, seg2) }
        val extractor = HlsFakeExtractor()
        val dl = ZipDownloader(extractorFor = { extractor })
        val plan = dl.plan(share(hlsFile()), keepFolders = true, reserveReport = false)
        val name = plan.single().name
        val folder = MemoryFolder()
        val failed = runBlocking { dl.downloadToFolder(plan, folder) { } }
        assertTrue(failed.isEmpty())
        assertTrue(joined.contentEquals(folder.finals.getValue(name)))
    }

    /** v0.36.651: segmen samaran berkepala acak `<a` + byte biner (ciphertext/BYTERANGE) tetap COMPLETE. */
    @Test fun randomTagHeadBinarySegmentMislabeledHtmlStillCompletes() {
        val acak = ByteArray(30_000) { i -> ((i * 137 + 61) % 256).toByte() }
        acak[0] = '<'.code.toByte(); acak[1] = 'a'.code.toByte()
        server.route("/hls/index.m3u8") { ex, _ -> FakeServer.serveData(ex, playlistText.toByteArray(), honorRange = false) }
        server.route("/hls/seg0.ts") { ex, _ -> serveBinaryHtmlLabel(ex, acak) }
        server.route("/hls/seg1.ts") { ex, _ -> serveBinaryHtmlLabel(ex, seg1) }
        server.route("/hls/seg2.ts") { ex, _ -> serveBinaryHtmlLabel(ex, seg2) }
        val extractor = HlsFakeExtractor()
        val dl = ZipDownloader(extractorFor = { extractor })
        val plan = dl.plan(share(hlsFile()), keepFolders = true, reserveReport = false)
        val name = plan.single().name
        val folder = MemoryFolder()
        val failed = runBlocking { dl.downloadToFolder(plan, folder) { } }
        assertTrue(failed.isEmpty())
        assertTrue((acak + seg1 + seg2).contentEquals(folder.finals.getValue(name)))
    }

    /** v0.36.650 r2: teks polos galat berlabel text/html tetap ditolak, bukan lolos lagi. */
    @Test fun plainTextSegmentMislabeledHtmlFails() {
        server.route("/hls/index.m3u8") { ex, _ -> FakeServer.serveData(ex, playlistText.toByteArray(), honorRange = false) }
        server.route("/hls/seg0.ts") { ex, _ -> FakeServer.serveData(ex, seg0, honorRange = false) }
        server.route("/hls/seg1.ts") { ex, _ -> servePlainTextHtmlLabel(ex) }
        server.route("/hls/seg2.ts") { ex, _ -> FakeServer.serveData(ex, seg2, honorRange = false) }
        val extractor = HlsFakeExtractor()
        val dl = ZipDownloader(extractorFor = { extractor })
        val plan = dl.plan(share(hlsFile()), keepFolders = true, reserveReport = false)
        val name = plan.single().name
        val folder = MemoryFolder()
        val failed = runBlocking { dl.downloadToFolder(plan, folder) { } }
        assertEquals(1, failed.size)
        assertTrue(failed[0].reason.contains("halaman web"))
        assertTrue(folder.finals.isEmpty())
        assertTrue(seg0.contentEquals(folder.partials.getValue(name)))
        assertTrue(server.hitsOn("/hls/seg2.ts").isEmpty())
    }
}
