package app.dumulbungkus.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

/** Batch refactor 1 (karakterisasi saja): perilaku lama PlayProxy dikunci apa adanya, termasuk kuirknya. */
class PlayProxyCharacterizationTest {
    private val route = { kind: String, abs: String -> "[$kind]$abs" }
    private val base = "https://cdn.example.com/a/b/index.m3u8?tok=1"

    @Test fun rewritePlaylistMasterDanSegmen() {
        val out = PlayProxy.rewrite(
            "#EXTM3U\n#EXT-X-STREAM-INF:BW=1\nv/low.m3u8\n../seg1.ts\nchild.m3u8?x=1\nseg.M3U8\n",
            base, route,
        )
        assertEquals(
            "#EXTM3U\n#EXT-X-STREAM-INF:BW=1\n[p]https://cdn.example.com/a/b/v/low.m3u8\n" +
                "[s]https://cdn.example.com/a/seg1.ts\n[p]https://cdn.example.com/a/b/child.m3u8?x=1\n" +
                "[s]https://cdn.example.com/a/b/seg.M3U8\n\n",
            out,
        )
    }

    @Test fun rewriteAtributUriPerJenisBaris() {
        val out = PlayProxy.rewrite(
            "#EXT-X-KEY:METHOD=AES-128,URI=\"key.bin\"\n" +
                "#EXT-X-MEDIA:TYPE=AUDIO,URI=\"aud.m3u8\"\n" +
                "#EXT-X-I-FRAME-STREAM-INF:URI=\"ifr.m3u8\"\n" +
                "#EXT-X-MAP:URI=\"init.mp4\"\n",
            base, route,
        )
        assertEquals(
            "#EXT-X-KEY:METHOD=AES-128,URI=\"[s]https://cdn.example.com/a/b/key.bin\"\n" +
                "#EXT-X-MEDIA:TYPE=AUDIO,URI=\"[p]https://cdn.example.com/a/b/aud.m3u8\"\n" +
                "#EXT-X-I-FRAME-STREAM-INF:URI=\"[p]https://cdn.example.com/a/b/ifr.m3u8\"\n" +
                "#EXT-X-MAP:URI=\"[s]https://cdn.example.com/a/b/init.mp4\"\n\n",
            out,
        )
    }

    @Test fun rewriteKuirkBarisKosongCrlfDanBaseRusak() {
        // flag STREAM-INF tidak direset baris kosong/komentar; CRLF jadi LF; akhir selalu newline
        assertEquals(
            "#EXT-X-STREAM-INF:BW=1\n\n# komentar\n[p]https://cdn.example.com/a/b/seg.ts\n",
            PlayProxy.rewrite("#EXT-X-STREAM-INF:BW=1\r\n\r\n# komentar\r\nseg.ts", base, route),
        )
        assertEquals("[s]seg.ts\n", PlayProxy.rewrite(" seg.ts ", "bukan url", route))
        assertEquals("\n", PlayProxy.rewrite("", base, route))
    }

    @Test fun hostOfHanyaAlamatHttpValid() {
        assertEquals("example.com", PlayProxy.hostOf("https://User:Pass@EXAMPLE.com:8443/x"))
        assertEquals("127.0.0.1", PlayProxy.hostOf("http://127.0.0.1:9/"))
        assertNull(PlayProxy.hostOf("example.com/x"))
        assertNull(PlayProxy.hostOf("ftp://example.com/"))
        assertNull(PlayProxy.hostOf(""))
    }

    @Test fun readHeadSampaiBarisKosongCrlf() {
        val head = "GET /x HTTP/1.1\r\nRange: bytes=0-\r\n\r\nsisa"
        assertEquals(
            "GET /x HTTP/1.1\r\nRange: bytes=0-\r\n\r\n",
            PlayProxy.readHead(ByteArrayInputStream(head.toByteArray(Charsets.ISO_8859_1))),
        )
        assertNull(PlayProxy.readHead(ByteArrayInputStream("GET /x\n\n".toByteArray())))
        assertNull(PlayProxy.readHead(ByteArrayInputStream(ByteArray(0))))
    }

    @Test fun replyDanPlaylistReplyBytePersis() {
        val out = ByteArrayOutputStream()
        PlayProxy.reply(out, "404 Not Found")
        assertEquals(
            "HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n",
            out.toString(Charsets.ISO_8859_1),
        )
        val get = ByteArrayOutputStream()
        PlayProxy.playlistReply(get, "é\n", head = false)
        assertEquals(
            "HTTP/1.1 200 OK\r\nContent-Type: application/vnd.apple.mpegurl\r\n" +
                "Content-Length: 3\r\nConnection: close\r\n\r\né\n",
            get.toString(Charsets.UTF_8),
        )
        val head = ByteArrayOutputStream()
        PlayProxy.playlistReply(head, "é\n", head = true)
        assertEquals(
            "HTTP/1.1 200 OK\r\nContent-Type: application/vnd.apple.mpegurl\r\n" +
                "Content-Length: 3\r\nConnection: close\r\n\r\n",
            head.toString(Charsets.UTF_8),
        )
    }
}
