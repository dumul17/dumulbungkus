package app.dumulbungkus

import app.dumulbungkus.download.ResumeCheck
import app.dumulbungkus.media.HlsParser
import org.junit.Assert.assertEquals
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

    @Test fun chunkAndSegmentRanges() {
        assertNull(ResumeCheck.rangeProblem("bytes 1000-1999/5000", 1000, 1000, 1000))
        assertNull(ResumeCheck.rangeProblem("bytes 4000-4499/4500", 500, 4000, 1000)) // ujung file: lebih pendek boleh
        assertNotNull(ResumeCheck.rangeProblem("bytes 0-999/5000", 1000, 1000, 1000))
        assertNotNull(ResumeCheck.rangeProblem("bytes 1000-2999/5000", 2000, 1000, 1000)) // lebih panjang dari diminta
        assertNotNull(ResumeCheck.rangeProblem(null, 999, 1000, 1000))
        assertNull(ResumeCheck.rangeProblem(null, 1000, 1000, 1000))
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
    }
}
