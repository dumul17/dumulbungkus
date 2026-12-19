package app.dumulbungkus

import app.dumulbungkus.core.Site
import app.dumulbungkus.core.UrlFast
import app.dumulbungkus.browser.sniff.MediaSniffer
import app.dumulbungkus.browser.tools.NetLog
import app.dumulbungkus.browser.sniff.SniffKind
import app.dumulbungkus.extract.DisguisedHls
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** v0.36.113: jalur cepat hot path `shouldInterceptRequest` (tanpa parse HttpUrl) tidak boleh beda hasil dari jalur penuh. */
class HotPathTest {
    @Test fun rawExtReadsLastSegmentExtension() {
        assertEquals("mp4", UrlFast.rawExt("https://cdn.example.com/a/b/video.MP4?x=1#frag"))
        assertEquals("m3u8", UrlFast.rawExt("http://h/a.m3u8"))
        assertEquals("gz", UrlFast.rawExt("https://h/x.tar.gz"))
        assertEquals("js", UrlFast.rawExt("https://example.com/a.js?u=x.mp4"))
        assertEquals("", UrlFast.rawExt("https://example.com/"))
        assertEquals("", UrlFast.rawExt("https://example.com"))
        assertEquals("", UrlFast.rawExt("https://example.com?x=a.mp4")) // titik hanya di query
        assertEquals("", UrlFast.rawExt("https://example.com/a#x.mp4")) // titik hanya di fragment
        assertEquals("", UrlFast.rawExt("https://example.com/dir.v2/file")) // titik di segmen sebelumnya
        assertEquals("", UrlFast.rawExt("https://example.com/a.mp4/")) // segmen terakhir kosong
        assertEquals("", UrlFast.rawExt("https://example.com/a.mp4/..")) // segmen titik: HttpUrl juga membuangnya jadi segmen kosong
    }

    @Test fun rawExtGivesUpOnAnythingUnusual() {
        assertNull(UrlFast.rawExt("data:text/plain,hi"))
        assertNull(UrlFast.rawExt("blob:https://example.com/uuid"))
        assertNull(UrlFast.rawExt("ftp://example.com/a.mp4"))
        assertNull(UrlFast.rawExt("https:///a.mp4")) // tanpa host
        assertNull(UrlFast.rawExt("https://"))
        assertNull(UrlFast.rawExt("https://example.com/a\\b.mp4")) // backslash: HttpUrl menganggapnya "/"
        assertNull(UrlFast.rawExt("https://example.com/a.mp%34")) // HttpUrl.pathSegments mendecode: ini a.mp4
        assertNull(UrlFast.rawExt("https://example.com/a%2Emp4"))
        assertEquals("js", UrlFast.rawExt("https://example.com/a.js?u=%41")) // '%' di query tidak masalah
    }

    @Test fun queryMayNameMimeIsLooseButNeverMissesAMimeParam() {
        assertTrue(UrlFast.queryMayNameMime("https://x/y?mime=video/mp4"))
        assertTrue(UrlFast.queryMayNameMime("https://x/y?a=1&content_type=video/mp4"))
        assertTrue(UrlFast.queryMayNameMime("https://x/y?contenttype=audio/mp4"))
        assertTrue(UrlFast.queryMayNameMime("https://x/y?type=video/mp4#t=1"))
        assertTrue(UrlFast.queryMayNameMime("https://x/y?%6dime=video/mp4")) // nama disandikan: jalur penuh yang memutuskan
        assertFalse(UrlFast.queryMayNameMime("https://x/y.js?v=3&lang=id"))
        assertFalse(UrlFast.queryMayNameMime("https://x/y.js"))
        assertFalse(UrlFast.queryMayNameMime("https://x/y#a?mime=1")) // '?' di dalam fragment bukan query
    }

    @Test fun classifyFastPathMatchesFullPath() {
        val corpus = listOf(
            "https://cdn.example.com/v/clip.mp4", "https://cdn.example.com/v/clip.MP4?token=abc", "https://cdn.example.com/v/clip.mp4#t=1",
            "https://cdn.example.com/a/b.m3u8", "https://cdn.example.com/a/b.m3u8?sig=1&e=2", "https://cdn.example.com/a/b.m3u",
            "https://cdn.example.com/a/b.mpd", "https://cdn.example.com/a/seg001.ts", "https://cdn.example.com/a/seg001.m4s?x=1",
            "https://cdn.example.com/a/song.mp3", "https://cdn.example.com/a/song.m4a?x=1", "https://cdn.example.com/a/song.opus",
            "https://rr1.googlevideo.com/videoplayback?mime=video%2Fmp4&id=1", "https://rr1.googlevideo.com/videoplayback?mime=audio%2Fmp4&id=1",
            "https://x.example.com/play?type=video/mp4", "https://x.example.com/play?content_type=application/x-mpegurl",
            "https://x.example.com/play.js?mime=video/mp4", "https://x.example.com/play?%6dime=video/mp4",
            "https://x.example.com/app.js", "https://x.example.com/style.css?v=3", "https://x.example.com/logo.png", "https://x.example.com/",
            "https://x.example.com", "https://x.example.com/api/v1/items?page=2&lang=id", "https://x.example.com/a#clip.mp4",
            "https://x.example.com?x=clip.mp4", "https://x.example.mp4", "https://x.example.com/a.mp4/..", "https://x.example.com/%61.mp4",
            "https://x.example.com/a.mp%34", "https://x.example.com/a%2Emp4", "https://x.example.com/a%2Ejs", "ftp://x.example.com/a.mp4", "data:video/mp4;base64,AAAA", "blob:https://x.example.com/uuid",
            "https://x.example.com/a\\b.mp4", "https:///a.mp4", "not a url", "",
            // v0.36.117: potongan streaming tidak lagi parse HttpUrl; harus tetap sama dengan jalur penuh
            "https://cdn.example.com/a/seg001.TS", "https://cdn.example.com/a/seg.ts?mime=video/mp4", "https://cdn.example.com/a/seg.m4s?type=video",
            "https://cdn.example.com/a/seg.cmfv", "https://cdn.example.com/a/seg.cmfa#x", "https://cdn.example.com/a/seg.mts",
            "https://u:p@cdn.example.com:8443/a/seg.ts?x=1", "https://[::1]/a/seg.ts", "https://cdn.example.com./a/seg.ts",
            "https://cdn.example.com/a.ts/..", "https://cdn.example.com/a.ts/.", "https://cdn.example.com/a.ts/", "https://cdn.example.com/a.ts/x.mp4",
            "https://cdn.example.com/%73eg.ts", "https://cdn.example.com/seg%2Ets", "https://cdn.example.com.ts", "https://cdn.example.com/.ts",
            "https://ex ample.com/a.ts", "http://cdn.example.com/a/seg.ts",
        )
        for (u in corpus) assertEquals(u, MediaSniffer.classifyFull(u), MediaSniffer.classify(u))
        assertEquals(SniffKind.VIDEO, MediaSniffer.classify("https://cdn.example.com/v/clip.mp4"))
        assertEquals(SniffKind.HLS, MediaSniffer.classify("https://cdn.example.com/a/b.m3u8?sig=1"))
        assertEquals(SniffKind.DASH, MediaSniffer.classify("https://cdn.example.com/a/b.mpd"))
        assertEquals(SniffKind.VIDEO, MediaSniffer.classify("https://rr1.googlevideo.com/videoplayback?mime=video%2Fmp4&id=1"))
        assertNull(MediaSniffer.classify("https://cdn.example.com/a/seg001.ts"))
        assertNull(MediaSniffer.classify("https://cdn.example.com/a/seg.m4s?mime=video/mp4"))
        assertNull(MediaSniffer.classify("https://x.example.com/app.js"))
    }

    @Test fun siteUnderMatchesDotSuffix() {
        assertTrue(Site.under("b.com", "b.com"))
        assertTrue(Site.under("a.b.com", "b.com"))
        assertTrue(Site.under("x.a.b.com", "b.com"))
        assertFalse(Site.under("ab.com", "b.com"))
        assertFalse(Site.under("xb.com", "b.com"))
        assertFalse(Site.under("com", "b.com"))
        assertFalse(Site.under("b.com", "a.b.com"))
        assertFalse(Site.under("b.com", ""))
        for (h in listOf("b.com", "a.b.com", "ab.com", "com", "", "b.com.", "x.y.z")) {
            for (d in listOf("b.com", "com", "", "z", "y.z")) {
                assertEquals("$h/$d", h == d || h.endsWith(".$d"), Site.under(h, d))
            }
        }
    }

    @Test fun disguisedHlsExtensionHelpers() {
        assertEquals("ts", DisguisedHls.extOf("https://x.example.com/seg/a.TS?y=1"))
        assertEquals("", DisguisedHls.extOf("https://x.example.com/seg/a"))
        assertNull(DisguisedHls.extOf("blob:https://x.example.com/uuid"))
        assertTrue(DisguisedHls.isSegmentLikeExt("ts"))
        assertTrue(DisguisedHls.isSegmentLikeExt("key"))
        assertFalse(DisguisedHls.isSegmentLikeExt("txt"))
        assertTrue(DisguisedHls.isCandidateExt("txt"))
        assertTrue(DisguisedHls.isCandidateExt(""))
        assertTrue(DisguisedHls.isCandidateExt("png"))
        assertFalse(DisguisedHls.isCandidateExt("mp4"))
        // bentuk lama (per alamat) dan bentuk baru (per ekstensi) sama
        for (u in listOf("https://x.example.com/p.txt", "https://x.example.com/p", "https://x.example.com/i.png", "https://x.example.com/v.mp4", "https://x.example.com/s.m4s", "https://x.example.com/k.key")) {
            val e = DisguisedHls.extOf(u)!!
            assertEquals(u, DisguisedHls.isSegmentLike(u), DisguisedHls.isSegmentLikeExt(e))
            assertEquals(u, DisguisedHls.isCandidate(u), DisguisedHls.isCandidateExt(e))
        }
        DisguisedHls.reset()
        DisguisedHls.note("https://x.example.com/p.txt", "r")
        DisguisedHls.note("https://x.example.com/i.png", "r", "png")
        val snap = DisguisedHls.snapshot()
        assertEquals(1, snap.first.size)
        assertEquals(1, snap.second.size)
        DisguisedHls.reset()
    }

    @Test fun netLogKeepsNewest400AndTypesByExtension() {
        NetLog.off = false
        NetLog.clear()
        for (i in 0 until 450) NetLog.add("GET", "https://x.example.com/$i.js", false, false)
        val s = NetLog.snapshot()
        assertEquals(400, s.size)
        assertEquals("https://x.example.com/50.js", s.first().url)
        assertEquals("https://x.example.com/449.js", s.last().url)
        NetLog.clear()
        NetLog.add("GET", "https://x.example.com/a.PNG?x=1", false, false)
        NetLog.add("GET", "https://x.example.com/f.woff2#frag", false, false)
        NetLog.add("GET", "https://x.example.com/a", false, true)
        NetLog.add("GET", "https://x.example.com/page.js", true, false)
        val t = NetLog.snapshot()
        assertEquals(listOf("gambar", "font", "lain", "dok"), t.map { it.type })
        assertTrue(t[2].blocked)
        NetLog.off = true
        NetLog.add("GET", "https://x.example.com/x.js", false, false)
        NetLog.off = false
        assertEquals(4, NetLog.snapshot().size)
        NetLog.clear()
        assertTrue(NetLog.snapshot().isEmpty())
    }

    /** v0.36.396: skor bayangan: bawaan -1 (pemanggil lama tidak berubah), tersimpan apa adanya, mengikuti kapasitas dan penyamaran. */
    @Test fun netLogKeepsShadowScore() {
        NetLog.off = false
        NetLog.clear()
        NetLog.add("GET", "https://x.example.com/a.js", false, false)
        NetLog.add("GET", "https://x.example.com/b.js", false, false, 82)
        NetLog.add("GET", "https://x.example.com/c.js", false, true, 0)
        assertEquals(listOf(-1, 82, 0), NetLog.snapshot().map { it.shadow })
        NetLog.off = true
        NetLog.add("GET", "https://x.example.com/d.js", false, false, 90)
        NetLog.off = false
        assertEquals(3, NetLog.snapshot().size)
        NetLog.clear()
        for (i in 0 until 450) NetLog.add("GET", "https://x.example.com/$i.js", false, false, i % 100)
        assertEquals(400, NetLog.snapshot().size)
        assertEquals(50, NetLog.snapshot().first().shadow)
        NetLog.clear()
    }
}
