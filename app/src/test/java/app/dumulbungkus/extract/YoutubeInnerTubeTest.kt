package app.dumulbungkus.extract

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Batch 1 YouTube (branch): saringan format murni. Parse JSONObject tidak diuji di JVM
 * (org.json stub di unit test); buktinya dari dialog di HP.
 */
class YoutubeInnerTubeTest {
    private fun f(
        kind: YoutubeInnerTube.Kind,
        mime: String,
        codecs: String,
        url: String = "https://rr1.googlevideo.com/videoplayback?expire=1",
        adaptive: Boolean = kind != YoutubeInnerTube.Kind.PROGRESSIVE,
    ) = YoutubeInnerTube.Format(
        itag = 137, kind = kind, mimeType = mime, codecs = codecs, qualityLabel = "1080p",
        width = 1920, height = 1080, fps = 30, bitrate = 4_000_000,
        contentLength = 10_000_000L, url = url, adaptive = adaptive,
    )

    @Test fun hanyaAvc1Mp4aYangBisaDigabung() {
        assertTrue(f(YoutubeInnerTube.Kind.VIDEO, "video/mp4", "avc1.640028").usable)
        assertTrue(f(YoutubeInnerTube.Kind.AUDIO, "audio/mp4", "mp4a.40.2").usable)
        assertTrue(f(YoutubeInnerTube.Kind.PROGRESSIVE, "video/mp4", "avc1.42001E, mp4a.40.2").usable)
        assertFalse(f(YoutubeInnerTube.Kind.VIDEO, "video/webm", "vp9").usable)
        assertFalse(f(YoutubeInnerTube.Kind.VIDEO, "video/mp4", "av01.0.12M.08").usable)
        assertFalse(f(YoutubeInnerTube.Kind.AUDIO, "audio/webm", "opus").usable)
        assertFalse(f(YoutubeInnerTube.Kind.PROGRESSIVE, "video/mp4", "avc1.42001E").usable)
    }

    @Test fun tanpaUrlLangsungTidakDipakai() {
        assertFalse(f(YoutubeInnerTube.Kind.VIDEO, "video/mp4", "avc1.640028", url = "").usable)
        assertFalse(f(YoutubeInnerTube.Kind.VIDEO, "video/mp4", "avc1.640028", url = "http://rr1.googlevideo.com/x").usable)
    }

    @Test fun sabrOnlyKalauAdaPenandaDanNolYangBisaDiambil() {
        val sabr = probe(serverAbr = true, formats = listOf(f(YoutubeInnerTube.Kind.VIDEO, "video/webm", "vp9")))
        assertTrue(sabr.sabrOnly)
        val lengkap = probe(serverAbr = true, formats = listOf(f(YoutubeInnerTube.Kind.VIDEO, "video/mp4", "avc1.640028")))
        assertFalse(lengkap.sabrOnly)
        assertEquals(1, lengkap.usable.size)
        val kosongTanpaSabr = probe(serverAbr = false, formats = emptyList())
        assertFalse(kosongTanpaSabr.sabrOnly)
    }

    private fun probe(serverAbr: Boolean, formats: List<YoutubeInnerTube.Format>) = YoutubeInnerTube.Probe(
        title = "Judul", author = "Kanal", lengthSeconds = 60, isLive = false,
        status = "OK", reason = "", formats = formats, totalFormats = formats.size,
        adaptiveFormats = formats.size, progressiveFormats = 0,
        urlFormats = formats.count { it.url.isNotEmpty() },
        cipherFormats = formats.count { it.url.isEmpty() },
        serverAbr = serverAbr, hlsManifest = false, expiresInSeconds = 21_600,
    )
}
