package app.dumulbungkus

import app.dumulbungkus.download.ResumeCheck
import app.dumulbungkus.media.HlsParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** v0.36.104: [ResumeCheck] dan validasi BYTERANGE di [HlsParser]. */
class ResumeCheckTest {
    @Test fun parseContentRange() {
        val r = ResumeCheck.parse(" bytes 100-199/1000 ")!!
        assertEquals(100L, r.start)
        assertEquals(199L, r.end)
        assertEquals(1000L, r.total)
        assertEquals(-1L, ResumeCheck.parse("bytes 0-9/*")!!.total)
        assertNull(ResumeCheck.parse(null))
        assertNull(ResumeCheck.parse("bytes */1000"))
        assertNull(ResumeCheck.parse("items 0-9/10"))
    }

    @Test fun fresh206TakDimintaDinilai() {
        assertNotNull(ResumeCheck.freshProblem(206, "bytes 500-1499/1000", 1000, 1000))
        assertNotNull(ResumeCheck.freshProblem(206, null, 1000, 1000))
        assertNotNull(ResumeCheck.freshProblem(206, "bytes 0-999/2000", 1000, 1000))
        assertNotNull(ResumeCheck.freshProblem(206, "bytes 0-1000/1000", -1, 1000))
        assertNotNull(ResumeCheck.freshProblem(206, "bytes 0-999/1000", 500, 1000))
        assertNull(ResumeCheck.freshProblem(206, "bytes 0-999/1000", 1000, 1000))
        assertNull(ResumeCheck.freshProblem(206, "bytes 0-499/1000", 500, 1000))
        assertNull(ResumeCheck.freshProblem(206, "bytes 0-999/*", -1, 0))
        assertNull(ResumeCheck.freshProblem(200, null, 1000, 1000))
        assertNotNull(ResumeCheck.freshProblem(206, "bytes 0-499/1000", 500, 0, requireFull = true))
        assertNull(ResumeCheck.freshProblem(206, "bytes 0-999/1000", 1000, 0, requireFull = true))
        assertNotNull(ResumeCheck.freshProblem(206, "bytes 0-499/*", 500, 0, requireFull = true))
        assertNotNull(ResumeCheck.freshProblem(206, "bytes 0-999/*", 1000, 0, requireFull = true))
    }

    @Test fun goodResume206() {
        assertNull(ResumeCheck.resumeProblem(206, "bytes 100-999/1000", 900, 100, 1000))
        assertNull(ResumeCheck.resumeProblem(206, "bytes 100-999/*", -1, 100, 1000))
        assertNull(ResumeCheck.resumeProblem(206, "bytes 100-999/1000", 900, 100, 0)) // ukuran harapan tidak diketahui
    }

    @Test fun badResume206() {
        assertNotNull(ResumeCheck.resumeProblem(206, "bytes 0-999/1000", 1000, 100, 1000)) // mulai salah
        assertNotNull(ResumeCheck.resumeProblem(206, "bytes 100-999/2000", 900, 100, 1000)) // file lain
        assertNotNull(ResumeCheck.resumeProblem(206, "bytes 100-99/1000", -1, 100, 1000)) // terbalik
        assertNotNull(ResumeCheck.resumeProblem(206, "bytes 100-1000/1000", -1, 100, 1000)) // melewati total
        assertNotNull(ResumeCheck.resumeProblem(206, "bytes 100-999/1000", 500, 100, 1000)) // panjang badan beda
        assertNotNull(ResumeCheck.resumeProblem(206, null, 900, 100, 0)) // header hilang, tidak bisa dibuktikan
        assertNotNull(ResumeCheck.resumeProblem(206, "garbage", 800, 100, 1000))
    }

    @Test fun missingContentRangeAcceptedOnlyWhenLengthProvesIt() {
        assertNull(ResumeCheck.resumeProblem(206, null, 900, 100, 1000))
        assertNotNull(ResumeCheck.resumeProblem(206, null, 899, 100, 1000))
        assertNotNull(ResumeCheck.resumeProblem(206, null, -1, 100, 1000))
    }

    @Test fun serverIgnoredRange200() {
        assertNull(ResumeCheck.resumeProblem(200, null, 1000, 100, 1000))
        assertNull(ResumeCheck.resumeProblem(200, null, -1, 100, 1000))
        assertNotNull(ResumeCheck.resumeProblem(200, null, 1200, 100, 1000)) // file berubah: jangan tempel
    }

    @Test fun validatorStrongEtagOrDateOnly() {
        assertEquals("\"abc\"", ResumeCheck.validator("\"abc\"", null))
        // v0.36.594: lemah dicatat sebagai validator lunak, tanggal tetap menang untuk If-Range
        assertEquals("W/\"abc\"", ResumeCheck.validator("W/\"abc\"", null))
        assertTrue(ResumeCheck.isWeak("W/\"abc\""))
        assertNull(ResumeCheck.ifRangeValidator("W/\"abc\"")) // tidak pernah dikirim If-Range
        assertEquals("\"abc\"", ResumeCheck.ifRangeValidator("\"abc\""))
        assertEquals(
            "Wed, 21 Oct 2015 07:28:00 GMT",
            ResumeCheck.validator("W/\"abc\"", "Wed, 21 Oct 2015 07:28:00 GMT"),
        )
        // bentuk tanggal HTTP lama tetap validator tanggal
        assertEquals("Wednesday, 21-Oct-15 07:28:00 GMT", ResumeCheck.validator(null, "Wednesday, 21-Oct-15 07:28:00 GMT"))
        assertEquals("Wed Oct 21 07:28:00 2015", ResumeCheck.validator(null, "Wed Oct 21 07:28:00 2015"))
        assertNull(ResumeCheck.validator(null, "kemarin"))
        assertNull(ResumeCheck.validator("abc", null))
    }

    @Test fun weakValidatorOnlyPositiveEvidence() {
        // berubah = bukti positif ditolak; sama/hilang/beda jenis = perilaku lama, bukan kegagalan
        assertNotNull(ResumeCheck.validatorProblem("W/\"v1\"", 206, "W/\"v2\"", null))
        assertNotNull(ResumeCheck.validatorProblem("W/\"v1\"", 200, "W/\"v2\"", null))
        assertNull(ResumeCheck.validatorProblem("W/\"v1\"", 206, "W/\"v1\"", null))
        assertNull(ResumeCheck.validatorProblem("W/\"v1\"", 206, null, null))
        assertNull(ResumeCheck.validatorProblem("W/\"v1\"", 200, null, null))
        assertNull(ResumeCheck.validatorProblem("W/\"v1\"", 206, "\"v2\"", null)) // kuat bukan sejenis lemah
    }

    @Test fun validatorProblemMatrix() {
        assertNull(ResumeCheck.validatorProblem(null, 200, "\"baru\"", null))
        assertNull(ResumeCheck.validatorProblem("\"lama\"", 206, "\"lama\"", null))
        assertNull(ResumeCheck.validatorProblem("\"lama\"", 206, null, null)) // 206 = If-Range diterima
        assertNotNull(ResumeCheck.validatorProblem("\"lama\"", 206, "\"baru\"", null))
        // server tanpa Range membalas 200: validator sejenis sama persis = versi sama, jalur lewati tetap jalan
        assertNull(ResumeCheck.validatorProblem("\"lama\"", 200, "\"lama\"", null))
        assertNotNull(ResumeCheck.validatorProblem("\"lama\"", 200, "\"baru\"", null))
        assertNotNull(ResumeCheck.validatorProblem("\"lama\"", 200, null, null)) // tanpa header: tak terbukti
        // beda jenis header bukan bukti berubah; yang dibandingkan hanya sejenis
        val tgl = "Wed, 21 Oct 2015 07:28:00 GMT"
        val tglBaru = "Thu, 22 Oct 2015 07:28:00 GMT"
        assertNull(ResumeCheck.validatorProblem("\"lama\"", 206, null, tglBaru))
        assertNull(ResumeCheck.validatorProblem(tgl, 206, "\"baru\"", null))
        assertNull(ResumeCheck.validatorProblem(tgl, 200, "\"baru\"", tgl))
        assertNotNull(ResumeCheck.validatorProblem(tgl, 206, "\"lama\"", tglBaru))
        assertNotNull(ResumeCheck.validatorProblem(tgl, 200, null, tglBaru))
    }

    @Test fun validatorSourceFamilyCdnDlink() {
        assertTrue(ResumeCheck.sameValidatorSource("CDN", "dlink")) // CDN hasil redirect dlink
        assertTrue(ResumeCheck.sameValidatorSource("dlink", "CDN"))
        assertTrue(ResumeCheck.sameValidatorSource("drive", "drive"))
        assertTrue(ResumeCheck.sameValidatorSource(null, "dlink")) // catatan lama tanpa pemilik
        assertTrue(ResumeCheck.sameValidatorSource("drive", "drive-uc")) // v0.36.647: keluarga Drive
        assertTrue(ResumeCheck.sameValidatorSource("drive-api", "drive"))
        assertFalse(ResumeCheck.sameValidatorSource("CDN", "drive"))
    }

    @Test fun chunkAndSegmentRanges() {
        assertNull(ResumeCheck.rangeProblem("bytes 1000-1999/5000", 1000, 1000, 1000))
        assertNull(ResumeCheck.rangeProblem("bytes 4000-4499/4500", 500, 4000, 1000)) // ujung file: lebih pendek boleh
        assertNotNull(ResumeCheck.rangeProblem("bytes 0-999/5000", 1000, 1000, 1000))
        assertNotNull(ResumeCheck.rangeProblem("bytes 1000-2999/5000", 2000, 1000, 1000)) // lebih panjang dari diminta
        assertNotNull(ResumeCheck.rangeProblem(null, 999, 1000, 1000))
        assertNull(ResumeCheck.rangeProblem(null, 1000, 1000, 1000))
        // v0.36.600: total potongan paralel wajib sama dengan rencana; total * tetap diterima
        assertNull(ResumeCheck.rangeProblem("bytes 1000-1999/5000", 1000, 1000, 1000, 5000))
        assertNotNull(ResumeCheck.rangeProblem("bytes 1000-1999/6000", 1000, 1000, 1000, 5000))
        assertNull(ResumeCheck.rangeProblem("bytes 1000-1999/*", 1000, 1000, 1000, 5000))
        assertNotNull(ResumeCheck.rangeProblem("bytes 4500-4999/4500", 500, 4500, 1000, 5000))
    }

    @Test fun invalidByteRangeIsAPlaylistProblem() {
        val base = "https://cdn.example.com/p/index.m3u8"
        fun media(range: String) = HlsParser.parseMedia(
            "#EXTM3U\n#EXT-X-VERSION:4\n#EXT-X-TARGETDURATION:6\n#EXTINF:6.0,\n#EXT-X-BYTERANGE:$range\nseg.ts\n#EXT-X-ENDLIST\n",
            base,
        )
        assertNull(media("1000@0").problem)
        assertNull(media("1000").problem)
        assertTrue(media("0@0").problem!!.contains("BYTERANGE"))
        assertTrue(media("-5@0").problem!!.contains("BYTERANGE"))
        assertTrue(media("abc").problem!!.contains("BYTERANGE"))
        // v0.36.639: offset ada tapi rusak bukan lanjutan diam-diam
        for (bad in listOf("100@abc", "100@-5", "100@5@6", "100@", "100@99999999999999999999")) {
            assertTrue(bad, media(bad).problem!!.contains("BYTERANGE"))
        }
        fun playlist(extra: String) = HlsParser.parseMedia(
            "#EXTM3U\n$extra\n#EXTINF:6.0,\nseg.ts\n#EXT-X-ENDLIST\n", base,
        )
        assertNull(playlist("#EXT-X-MAP:URI=\"init.mp4\",BYTERANGE=\"100@0\"").problem)
        assertTrue(playlist("#EXT-X-MAP:URI=\"init.mp4\",BYTERANGE=\"100@xyz\"").problem!!.contains("BYTERANGE"))
        assertNull(playlist("#EXT-X-KEY:METHOD=AES-128,URI=\"key.bin\"").problem)
        assertNull(playlist("#EXT-X-KEY:METHOD=AES-128,URI=\"key.bin\",IV=0x0123456789abcdef0123456789abcdef").problem)
        for (badIv in listOf("0xzz", "0x", "", "0x0123456789abcdef0123456789abcdef00")) {
            assertTrue(badIv, playlist("#EXT-X-KEY:METHOD=AES-128,URI=\"key.bin\",IV=$badIv").problem!!.contains("IV"))
        }
    }

    @Test fun malformedDeclarationsArePlaylistProblems() {
        val base = "https://cdn.example.com/p/index.m3u8"
        fun playlist(body: String) = HlsParser.parseMedia("#EXTM3U\n$body\n#EXT-X-ENDLIST\n", base)
        fun bad(body: String) = assertTrue(body, playlist(body).problem != null)
        // KEY: tanpa METHOD, METHOD kosong/ber-spasi, tag huruf kecil, duplikat, tanpa URI
        for (key in listOf(
            "#EXT-X-KEY:URI=\"key.bin\"",
            "#EXT-X-KEY:METHOD=,URI=\"key.bin\"",
            "#EXT-X-KEY:METHOD =AES-128,URI=\"key.bin\"",
            "#ext-x-key:METHOD=AES-128,URI=\"key.bin\"",
            "#EXT-X-KEY:METHOD=AES-128,METHOD=NONE,URI=\"key.bin\"",
            "#EXT-X-KEY:METHOD=AES-128",
            "#EXT-X-KEY:METHOD=AES-128,URI=\"\"",
        )) bad("$key\n#EXTINF:6,\nseg.ts")
        assertNull(playlist("#EXT-X-KEY:METHOD=NONE\n#EXTINF:6,\nseg.ts").problem)
        // MAP: tanpa URI, URI kosong, duplikat URI/BYTERANGE
        for (map in listOf(
            "#EXT-X-MAP:BYTERANGE=\"100@0\"",
            "#EXT-X-MAP:URI=\"\"",
            "#EXT-X-MAP:URI=\"init.mp4\",URI=\"lain.mp4\"",
            "#EXT-X-MAP:URI=\"init.mp4\",BYTERANGE=\"100@xyz\",BYTERANGE=\"100@0\"",
        )) bad("$map\n#EXTINF:6,\nseg.m4s")
        // MEDIA-SEQUENCE rusak, negatif, overflow, duplikat, sesudah segmen
        for (seq in listOf("abc", "", "-5", "99999999999999999999")) {
            bad("#EXT-X-MEDIA-SEQUENCE:$seq\n#EXTINF:6,\nseg.ts")
        }
        bad("#EXT-X-MEDIA-SEQUENCE:1\n#EXT-X-MEDIA-SEQUENCE:2\n#EXTINF:6,\nseg.ts")
        bad("#EXTINF:6,\nseg.ts\n#EXT-X-MEDIA-SEQUENCE:2")
        assertNull(playlist("#EXT-X-MEDIA-SEQUENCE:42\n#EXTINF:6,\nseg.ts").problem)
        // Mesin BYTERANGE: ganda, pending EOF/ENDLIST/MAP, lanjutan pertama/beda URL/basi
        bad("#EXTINF:6,\n#EXT-X-BYTERANGE:100@0\n#EXT-X-BYTERANGE:100@100\nseg.ts")
        bad("#EXTINF:6,\nseg.ts\n#EXT-X-BYTERANGE:100@0")
        bad("#EXTINF:6,\n#EXT-X-BYTERANGE:100@0\n#EXT-X-MAP:URI=\"init.mp4\"\nseg.m4s")
        bad("#EXTINF:6,\n#EXT-X-BYTERANGE:100@0\na.ts\n#EXTINF:6,\n#EXT-X-BYTERANGE:100\nb.ts")
        bad("#EXTINF:6,\n#EXT-X-BYTERANGE:100@0\na.ts\n#EXTINF:6,\na.ts\n#EXTINF:6,\n#EXT-X-BYTERANGE:100\na.ts")
        // Lanjutan sah tetap jalan, termasuk sesudah MAP satu berkas yang sama.
        val cont = playlist(
            "#EXT-X-MAP:URI=\"movie.mp4\",BYTERANGE=\"100@0\"\n" +
                "#EXTINF:6,\n#EXT-X-BYTERANGE:50\nmovie.mp4\n" +
                "#EXTINF:6,\n#EXT-X-BYTERANGE:25\nmovie.mp4",
        )
        assertNull(cont.problem)
        assertEquals(listOf(0L, 100L, 150L), cont.units.map { it.rangeStart })
        // v0.36.641 r2: MAP berulang di tengah tidak menimpa rantai segmen. Segmen 50@100
        // berakhir 150; MAP movie 100@0 diulang; lanjutan 50 harus mulai 150, bukan 100.
        val repeatedMap = playlist(
            "#EXT-X-MAP:URI=\"movie.mp4\",BYTERANGE=\"100@0\"\n" +
                "#EXTINF:6,\n#EXT-X-BYTERANGE:50@100\nmovie.mp4\n" +
                "#EXT-X-MAP:URI=\"movie.mp4\",BYTERANGE=\"100@0\"\n" +
                "#EXTINF:6,\n#EXT-X-BYTERANGE:50\nmovie.mp4",
        )
        assertNull(repeatedMap.problem)
        assertEquals(150L, repeatedMap.units.last().rangeStart)
        // MAP berkas lain di tengah juga tidak memutus rantai segmen movie.mp4.
        val otherMap = playlist(
            "#EXTINF:6,\n#EXT-X-BYTERANGE:50@100\nmovie.mp4\n" +
                "#EXT-X-MAP:URI=\"init.mp4\",BYTERANGE=\"100@0\"\n" +
                "#EXTINF:6,\n#EXT-X-BYTERANGE:50\nmovie.mp4",
        )
        assertNull(otherMap.problem)
        assertEquals(150L, otherMap.units.last().rangeStart)
        // Koma di ujung daftar atribut diterima seperti parser lama; koma ganda tetap ditolak.
        assertNull(playlist("#EXT-X-KEY:METHOD=AES-128,URI=\"key.bin\",\n#EXTINF:6,\nseg.ts").problem)
        assertNull(playlist("#EXT-X-MAP:URI=\"init.mp4\",BYTERANGE=\"100@0\",\n#EXTINF:6,\nseg.m4s").problem)
        bad("#EXT-X-KEY:METHOD=AES-128,URI=\"key.bin\",,\n#EXTINF:6,\nseg.ts")
        bad("#EXT-X-MAP:URI=\"init.mp4\",,\n#EXTINF:6,\nseg.m4s")
        // v0.36.644: MAP yatim (tanpa segmen sesudahnya), MAP dobel tanpa segmen di
        // antaranya, dan MAP sesudah ENDLIST jadi problem, bukan init ekor/dobel COMPLETE.
        bad("#EXTINF:6,\nseg.m4s\n#EXT-X-MAP:URI=\"init.mp4\"")
        bad("#EXT-X-MAP:URI=\"init.mp4\"\n#EXT-X-MAP:URI=\"lain.mp4\"\n#EXTINF:6,\nseg.m4s")
        bad("#EXT-X-MAP:URI=\"init.mp4\"")
        assertTrue(
            HlsParser.parseMedia(
                "#EXTM3U\n#EXTINF:6,\nseg.m4s\n#EXT-X-ENDLIST\n#EXT-X-MAP:URI=\"init.mp4\"\n", base,
            ).problem!!.contains("EXT-X-MAP"),
        )
        // ENDLIST harus persis dan segmen sesudahnya ditolak.
        assertTrue(HlsParser.parseMedia("#EXTM3U\n#EXTINF:6,\nseg.ts\n#EXT-X-ENDLISTXYZ\n", base).live)
        bad("#EXTINF:6,\nseg.ts\n#EXT-X-ENDLIST\n#EXTINF:6,\nlain.ts")
    }

    @Test fun endProofMatrix() {
        fun proof(code: Int, cr: String?, cl: Long, done: Long = 1000, saved: String? = null, etag: String? = null, lm: String? = null) =
            ResumeCheck.endProof(code, cr, cl, done, saved, etag, lm)
        // 416: total persis = terbukti habis; lebih besar = masih ada; lebih kecil = menyusut; tanpa total = tidak terbukti
        assertEquals(ResumeCheck.EndProof.COMPLETE, proof(416, "bytes */1000", 0))
        assertEquals(ResumeCheck.EndProof.MORE, proof(416, "bytes */2000", 0))
        assertEquals(ResumeCheck.EndProof.SHRUNK, proof(416, "bytes */500", 0))
        assertEquals(ResumeCheck.EndProof.UNPROVEN, proof(416, null, 0))
        assertEquals(1000L, ResumeCheck.unsatisfiedTotal("bytes */1000"))
        assertNull(ResumeCheck.unsatisfiedTotal("bytes 0-9/1000"))
        // 206 mulai tepat di byte terakhir = masih ada isi; mulai di tempat lain = galat probe
        assertEquals(ResumeCheck.EndProof.MORE, proof(206, "bytes 1000-1999/2000", 1000))
        assertEquals(ResumeCheck.EndProof.ERROR, proof(206, "bytes 0-999/2000", 1000))
        assertEquals(ResumeCheck.EndProof.ERROR, proof(206, null, 1000))
        // 200 (Range diabaikan): Content-Length persis = terbukti; lebih panjang = masih ada; selain itu tidak terbukti
        assertEquals(ResumeCheck.EndProof.COMPLETE, proof(200, null, 1000))
        assertEquals(ResumeCheck.EndProof.MORE, proof(200, null, 2000))
        assertEquals(ResumeCheck.EndProof.UNPROVEN, proof(200, null, 500))
        assertEquals(ResumeCheck.EndProof.UNPROVEN, proof(200, null, -1))
        assertEquals(ResumeCheck.EndProof.COMPLETE, proof(200, null, 0, done = 0))
        // galat sementara boleh dicoba lagi; penolakan 4xx tidak membuktikan apa-apa
        assertEquals(ResumeCheck.EndProof.ERROR, proof(500, null, 0))
        assertEquals(ResumeCheck.EndProof.ERROR, proof(408, null, 0))
        assertEquals(ResumeCheck.EndProof.ERROR, proof(429, null, 0))
        assertEquals(ResumeCheck.EndProof.UNPROVEN, proof(403, null, 0))
        // validator: 200 versi lain tidak membuktikan apa-apa; 206/416 yang membawa validator beda = versi berubah
        assertEquals(ResumeCheck.EndProof.COMPLETE, proof(200, null, 1000, saved = "\"v1\"", etag = "\"v1\""))
        assertEquals(ResumeCheck.EndProof.UNPROVEN, proof(200, null, 1000, saved = "\"v1\"", etag = "\"v2\""))
        assertEquals(ResumeCheck.EndProof.UNPROVEN, proof(200, null, 1000, saved = "\"v1\""))
        assertEquals(ResumeCheck.EndProof.COMPLETE, proof(416, "bytes */1000", 0, saved = "\"v1\""))
        assertEquals(ResumeCheck.EndProof.CHANGED, proof(416, "bytes */1000", 0, saved = "\"v1\"", etag = "\"v2\""))
        assertEquals(ResumeCheck.EndProof.MORE, proof(206, "bytes 1000-1999/2000", 1000, saved = "\"v1\"", etag = "\"v1\""))
        // v0.36.600: lemah berubah bukti positif juga di probe 200 dan 416; hilang tetap tidak membuktikan
        assertEquals(ResumeCheck.EndProof.CHANGED, proof(200, null, 1000, saved = "W/\"v1\"", etag = "W/\"v2\""))
        assertEquals(ResumeCheck.EndProof.CHANGED, proof(416, "bytes */1000", 0, saved = "W/\"v1\"", etag = "W/\"v2\""))
        assertEquals(ResumeCheck.EndProof.UNPROVEN, proof(200, null, 1000, saved = "W/\"v1\"")) // hilang: probe memetakan UNPROVEN jadi COMPLETE
        assertEquals(ResumeCheck.EndProof.UNPROVEN, proof(403, null, 0, saved = "W/\"v1\"", etag = "W/\"v2\""))
        // v0.36.613: total persis byte ada tapi di bawah rencana bukan COMPLETE (file menyusut
        // sejak direncanakan); total di atas rencana juga bukan file yang direncanakan.
        assertEquals(ResumeCheck.EndProof.SHRUNK, ResumeCheck.endProof(416, "bytes */1000", 0, 1000, null, null, null, expected = 2000))
        assertEquals(ResumeCheck.EndProof.SHRUNK, ResumeCheck.endProof(416, "bytes */1500", 0, 1000, null, null, null, expected = 2000))
        assertEquals(ResumeCheck.EndProof.CHANGED, ResumeCheck.endProof(416, "bytes */3000", 0, 1000, null, null, null, expected = 2000))
        assertEquals(ResumeCheck.EndProof.COMPLETE, ResumeCheck.endProof(416, "bytes */2000", 0, 2000, null, null, null, expected = 2000))
        assertEquals(ResumeCheck.EndProof.MORE, ResumeCheck.endProof(416, "bytes */2000", 0, 1000, null, null, null, expected = 2000))
        assertEquals(ResumeCheck.EndProof.SHRUNK, ResumeCheck.endProof(200, null, 1000, 1000, null, null, null, expected = 2000))
        assertEquals(ResumeCheck.EndProof.COMPLETE, ResumeCheck.endProof(416, "bytes */1000", 0, 1000, null, null, null, expected = 0))
        // total terbukti untuk adopsi sesudah MORE
        assertEquals(2000L, ResumeCheck.endProofTotal(416, "bytes */2000", 0))
        assertEquals(2000L, ResumeCheck.endProofTotal(206, "bytes 1000-1999/2000", 1000))
        assertEquals(0L, ResumeCheck.endProofTotal(206, "bytes 1000-1999/*", 1000))
        assertEquals(2000L, ResumeCheck.endProofTotal(200, null, 2000))
    }

    @Test fun weakChunkProblemMatrix() {
        val tgl = "Wed, 21 Oct 2015 07:28:00 GMT"
        // warisan lemah + tanggal baru muncul: tanggal tidak membuktikan byte lama
        assertNotNull(ResumeCheck.weakChunkProblem("W/\"v1\"", "W/\"v2\"", null, null, null, tgl))
        // node beda tapi tanggal yang sudah dikenal sama persis: file sama
        assertNull(ResumeCheck.weakChunkProblem("W/\"node1\"", "W/\"node2\"", null, null, tgl, tgl))
        assertNull(ResumeCheck.weakChunkProblem("W/\"node1\"", "W/\"node2\"", "\"kuat\"", "\"kuat\"", null, null))
        assertNotNull(ResumeCheck.weakChunkProblem("W/\"v1\"", "W/\"v2\"", "\"kuat\"", "\"lain\"", tgl, tgl + "x"))
        assertNull(ResumeCheck.weakChunkProblem("W/\"v1\"", "W/\"v1\"", null, null, null, tgl))
        assertNull(ResumeCheck.weakChunkProblem(null, "W/\"v2\"", null, null, null, tgl))
        assertNull(ResumeCheck.weakChunkProblem("W/\"v1\"", null, null, null, null, tgl))
    }

    @Test fun tiedWeakProofHanyaSebalasanDenganLemahYangDikenal() {
        val tgl = "Wed, 21 Oct 2015 07:28:00 GMT"
        // v0.36.617 (M-A): urutan celahnya. Warisan W/"v1"; potongan-1 tanpa ETag + tanggal
        // tertangkap (tidak terikat), potongan-2 W/"v2" + tanggal sama: tidak dimaafkan.
        assertNull(ResumeCheck.tiedWeakProof("W/\"v1\"", null, null, tgl))
        assertNull(ResumeCheck.tiedWeakProof("W/\"v1\"", "W/\"v2\"", null, tgl))
        assertNotNull(ResumeCheck.weakChunkProblem("W/\"v1\"", "W/\"v2\"", null, null, null, tgl))
        // tanggal yang pernah sebalasan dengan W/"v1" persis: terikat, memaafkan node beda
        val proof = ResumeCheck.tiedWeakProof("W/\"v1\"", "W/\"v1\"", null, tgl)!!
        assertNull(proof.strong)
        assertEquals(tgl, proof.date)
        assertNull(ResumeCheck.weakChunkProblem("W/\"v1\"", "W/\"v2\"", proof.strong, null, proof.date, tgl))
        // ETag kuat sebalasan juga terikat; tanpa kuat/tanggal tidak ada bukti
        assertEquals("\"kuat\"", ResumeCheck.tiedWeakProof("W/\"v1\"", "W/\"v1\"", "\"kuat\"", null)!!.strong)
        assertNull(ResumeCheck.tiedWeakProof("W/\"v1\"", "W/\"v1\"", null, null))
        assertNull(ResumeCheck.tiedWeakProof(null, "W/\"v1\"", null, tgl))
    }

    @Test fun zipProbeVerdictTigaHasil() {
        val tgl = "Wed, 21 Oct 2015 07:28:00 GMT"
        val proven = ResumeCheck.ZipProbe.PROVEN
        val changed = ResumeCheck.ZipProbe.CHANGED
        val unchecked = ResumeCheck.ZipProbe.UNCHECKED
        fun v(saved: String?, code: Int, cr: String?, cl: Long, done: Long, at: Long, etag: String?, lm: String? = null) =
            ResumeCheck.zipProbeVerdict(saved, code, cr, cl, done, 100, at, etag, lm)
        // entry utuh diprobe di byte terakhir: 206 total persis + validator sama
        assertEquals(proven, v("\"v1\"", 206, "bytes 99-99/100", 1, 100, 99, "\"v1\""))
        assertEquals(proven, v(tgl, 206, "bytes 99-99/100", 1, 100, 99, null, tgl))
        // 416 ke permintaan dalam rentang bukan bukti (server tidak cek If-Range bisa meloloskan)
        assertEquals(changed, v("\"v1\"", 416, "bytes */100", 0, 100, 99, "\"v1\""))
        // validator berubah / total beda / rentang beda: berubah
        assertEquals(changed, v("\"v1\"", 206, "bytes 99-99/100", 1, 100, 99, "\"v2\""))
        assertEquals(changed, v("\"v1\"", 206, "bytes 99-99/90", 1, 100, 99, "\"v1\""))
        assertEquals(changed, v("\"v1\"", 206, "bytes 98-98/100", 1, 100, 99, "\"v1\""))
        // lemah wajib sama persis; header hilang bukan bukti
        assertEquals(proven, v("W/\"v1\"", 206, "bytes 99-99/100", 1, 100, 99, "W/\"v1\""))
        assertEquals(changed, v("W/\"v1\"", 206, "bytes 99-99/100", 1, 100, 99, null))
        // entry sebagian: 206 mulai persis + total persis; If-Range kuat yang dihormati membuktikan
        assertEquals(proven, v("\"v1\"", 206, "bytes 40-40/100", 1, 40, 40, null))
        assertEquals(changed, v("\"v1\"", 206, "bytes 40-40/*", 1, 40, 40, "\"v1\""))
        assertEquals(changed, v("W/\"v1\"", 206, "bytes 40-40/100", 1, 40, 40, null))
        // 200: validator sejenis sama persis + ukuran persis saja
        assertEquals(proven, v("\"v1\"", 200, null, 100, 40, 40, "\"v1\""))
        assertEquals(changed, v("\"v1\"", 200, null, 100, 40, 40, null, tgl))
        assertEquals(changed, v("\"v1\"", 200, null, -1, 40, 40, "\"v1\""))
        // gangguan sesaat bukan bukti berubah: belum bisa dicek
        for (code in listOf(403, 410, 408, 429, 500, 503)) {
            assertEquals("kode $code", unchecked, v("\"v1\"", code, null, 0, 100, 99, null))
        }
        // validator berubah tetap berubah walau kodenya gangguan
        assertEquals(changed, v("\"v1\"", 503, null, 0, 100, 99, "\"v2\""))
        // tanpa validator / 404: berubah (unduh ulang yang menentukan)
        assertEquals(changed, v(null, 206, "bytes 99-99/100", 1, 100, 99, "\"v1\""))
        assertEquals(changed, v("\"v1\"", 404, null, 0, 100, 99, null))
    }
}
