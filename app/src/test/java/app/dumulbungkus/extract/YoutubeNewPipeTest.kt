package app.dumulbungkus.extract

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.schabi.newpipe.extractor.exceptions.AgeRestrictedContentException
import org.schabi.newpipe.extractor.exceptions.SignInConfirmNotBotException

/**
 * Branch youtube-newpipe: saringan format murni + terjemahan galat. Ekstraksi jaringan
 * tidak diuji di JVM; buktinya dari dialog di HP.
 */
class YoutubeNewPipeTest {
    private fun f(
        kind: YoutubeNewPipe.Kind,
        mime: String,
        codec: String,
        url: String = "https://rr1.googlevideo.com/videoplayback?expire=1",
        delivery: String = "DASH",
    ) = YoutubeNewPipe.Format(
        itag = 137, kind = kind, formatName = "MPEG_4", mimeType = mime, codec = codec,
        quality = "1080p", width = 1920, height = 1080, fps = 30, bitrate = 4_000_000,
        contentLength = 10_000_000L, delivery = delivery, url = url, manifestUrl = "",
    )

    @Test fun hanyaAvc1Mp4aYangBisaDigabung() {
        assertTrue(f(YoutubeNewPipe.Kind.VIDEO, "video/mp4", "avc1.640028").usable)
        assertTrue(f(YoutubeNewPipe.Kind.AUDIO, "audio/mp4", "mp4a.40.2").usable)
        assertTrue(
            f(YoutubeNewPipe.Kind.PROGRESSIVE, "video/mp4", "avc1.42001E", delivery = "PROGRESSIVE_HTTP").usable,
        )
        assertFalse(f(YoutubeNewPipe.Kind.VIDEO, "video/webm", "vp9").usable)
        assertFalse(f(YoutubeNewPipe.Kind.VIDEO, "video/mp4", "av01.0.12M.08").usable)
        assertFalse(f(YoutubeNewPipe.Kind.AUDIO, "audio/webm", "opus").usable)
        assertFalse(f(YoutubeNewPipe.Kind.AUDIO, "audio/mp4", "").usable)
    }

    @Test fun tanpaUrlLangsungAtauHlsTidakDipakai() {
        assertFalse(f(YoutubeNewPipe.Kind.VIDEO, "video/mp4", "avc1.640028", url = "").usable)
        assertFalse(
            f(YoutubeNewPipe.Kind.VIDEO, "video/mp4", "avc1.640028", url = "http://rr1.googlevideo.com/x").usable,
        )
        assertFalse(f(YoutubeNewPipe.Kind.VIDEO, "video/mp4", "avc1.640028", delivery = "HLS").usable)
    }

    @Test fun galatAntiBotDanUmurDibedakan() {
        val bot = YoutubeNewPipe.describe(SignInConfirmNotBotException("Sign in to confirm"))
        assertTrue(bot.contains("anti-bot"))
        assertTrue(bot.contains("SignInConfirmNotBotException"))
        val umur = YoutubeNewPipe.describe(AgeRestrictedContentException("age"))
        assertTrue(umur.contains("dibatasi umur"))
        assertFalse(umur.contains("anti-bot"))
    }
}
