package app.dumulbungkus.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** v0.36.678 (batch refactor 15): kebijakan PlaylistSession dikunci per jalur, beda rasanya tidak diratakan. */
class PlaylistSessionTest {
    private fun master(vararg baris: String): String = "#EXTM3U\n" + baris.joinToString("\n") + "\n"

    private val teks = master(
        "#EXT-X-STREAM-INF:BANDWIDTH=800000,RESOLUTION=640x360,CODECS=\"avc1.4d401f,mp4a.40.2\"",
        "360/index.m3u8",
        "#EXT-X-STREAM-INF:BANDWIDTH=2500000,RESOLUTION=1280x720,CODECS=\"avc1.640028,mp4a.40.2\"",
        "720/index.m3u8",
        "#EXT-X-STREAM-INF:BANDWIDTH=900000,RESOLUTION=640x360,CODECS=\"avc1.4d401f,mp4a.40.2\"",
        "360/index.m3u8",
        "#EXT-X-STREAM-INF:BANDWIDTH=64000,CODECS=\"mp4a.40.2\"",
        "audio/index.m3u8",
    )

    @Test fun dasarRelatifDanPemilikHeaderTerpisah() {
        val s = PlaylistSession.open(teks, relativeBase = "https://cdn.example/final/master.m3u8", headerOwner = "https://situs.example/master.m3u8")
        assertEquals("https://cdn.example/final/master.m3u8", s.relativeBase)
        assertEquals("https://situs.example/master.m3u8", s.headerOwner)
        // relatif selesai dari final redirect, bukan dari pemilik header
        assertEquals("https://cdn.example/final/720/index.m3u8", s.best()?.url)
    }

    @Test fun bestSeriPertamaDanMasterKosongNull() {
        val seri = PlaylistSession.open(
            master(
                "#EXT-X-STREAM-INF:BANDWIDTH=1000,RESOLUTION=640x360", "a/index.m3u8",
                "#EXT-X-STREAM-INF:BANDWIDTH=1000,RESOLUTION=640x360", "b/index.m3u8",
            ),
            "https://x.example/master.m3u8",
        )
        assertEquals("https://x.example/a/index.m3u8", seri.best()?.url)
        // STREAM-INF yatim tanpa baris URL: master kosong non-null, best null (pemanggil yang melempar)
        val yatim = PlaylistSession.open(master("#EXT-X-STREAM-INF:BANDWIDTH=1000"), "https://x.example/master.m3u8")
        assertTrue(yatim.variants!!.isEmpty())
        assertNull(yatim.best())
        assertNull(yatim.lowestThumb())
        assertTrue(yatim.choices(10).isEmpty())
    }

    @Test fun choicesUnikPertamaMenangTerbaikDuluDibatasi() {
        val s = PlaylistSession.open(teks, "https://x.example/master.m3u8")
        val c = s.choices(10)
        // duplikat URL 360: yang pertama (800k) menang, bukan yang belakangan (900k)
        assertEquals(listOf(720, 360, 0), c.map { it.height })
        assertEquals(800000L, c[1].bandwidth)
        assertEquals(listOf(720, 360), s.choices(2).map { it.height })
    }

    @Test fun lowestThumbVideoTerendahBukanAudio() {
        val s = PlaylistSession.open(teks, "https://x.example/master.m3u8")
        // audio 64k paling ringan tapi tanpa resolusi: thumbnail tetap video 360 terendah
        assertEquals(360, s.lowestThumb()?.height)
        assertEquals(800000L, s.lowestThumb()?.bandwidth)
    }

    @Test fun lowestThumbFallbackCodecDanBandwidthNol() {
        val s = PlaylistSession.open(
            master(
                "#EXT-X-STREAM-INF:BANDWIDTH=64000,CODECS=\"mp4a.40.2\"", "audio/index.m3u8",
                "#EXT-X-STREAM-INF:BANDWIDTH=0,CODECS=\"avc1.4d401f\"", "tanpa-laju/index.m3u8",
                "#EXT-X-STREAM-INF:BANDWIDTH=500000,CODECS=\"avc1.4d401f\"", "video/index.m3u8",
            ),
            "https://x.example/master.m3u8",
        )
        // tanpa resolusi semua: audio murni disaring, bandwidth 0 dianggap paling berat
        assertEquals("https://x.example/video/index.m3u8", s.lowestThumb()?.url)
        // saringan mp4a peka huruf persis lama: MP4A lolos sebagai calon
        val kapital = PlaylistSession.open(
            master("#EXT-X-STREAM-INF:BANDWIDTH=64000,CODECS=\"MP4A.40.2\"", "audio/index.m3u8"),
            "https://x.example/master.m3u8",
        )
        assertEquals("https://x.example/audio/index.m3u8", kapital.lowestThumb()?.url)
    }

    @Test fun playlistMediaBukanMaster() {
        val s = PlaylistSession.open(
            "#EXTM3U\n#EXTINF:6,\nseg1.ts\n#EXT-X-ENDLIST\n",
            relativeBase = "https://cdn.example/final/index.m3u8",
            headerOwner = "https://situs.example/index.m3u8",
        )
        assertNull(s.variants)
        assertNull(s.best())
        assertNull(s.lowestThumb())
        assertTrue(s.choices(10).isEmpty())
        assertTrue(s.renditions().isEmpty())
        assertEquals("https://cdn.example/final/seg1.ts", s.media().units[0].url)
    }

    @Test fun rewriteAllTidakMembuangVarian() {
        val s = PlaylistSession.open(teks, "https://x.example/dir/master.m3u8")
        val out = s.rewriteAll { kind, url -> "$kind:$url" }
        // semua alamat varian ikut ditulis ulang (termasuk duplikat dan audio), pemutar yang memilih
        assertEquals(4, out.lines().count { it.startsWith("p:https://x.example/dir/") })
    }
}
