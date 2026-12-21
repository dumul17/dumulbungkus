package app.dumulbungkus.extract

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * Branch youtube-newpipe: bagian murni PO Token (urai balasan minting, pagar bentuk
 * token, urai player WEB, cache provider). Minting BotGuard sungguhan butuh WebView
 * + jaringan YouTube; buktinya dialog di HP, bukan JVM.
 */
class YoutubePoTokenTest {
    private val token = "AbC-123_xYz".repeat(12) // 132 char, bentuk websafe-base64

    @Test fun balasanMintingTerbaca() {
        val m = YoutubePoToken.parseMintResult(
            """{"ok":true,"visitorData":"Cgt2aXNpdG9y","playerToken":"$token",""" +
                """"streamingToken":"$token","ttlSecs":43200,"elapsedMs":3210}""",
        )
        assertEquals("Cgt2aXNpdG9y", m.visitorData)
        assertEquals(token, m.playerToken)
        assertEquals(43200L, m.ttlSecs)
        assertEquals(3210L, m.elapsedMs)
    }

    @Test fun balasanMintingGagalMenyebutSebab() {
        try {
            YoutubePoToken.parseMintResult("""{"ok":false,"error":"Create HTTP 403"}""")
            fail("seharusnya melempar")
        } catch (e: Exception) {
            assertTrue(e.message!!.contains("Create HTTP 403"))
        }
    }

    @Test fun tokenTidakMasukAkalDitolak() {
        assertTrue(YoutubePoToken.isPlausibleToken(token))
        assertFalse(YoutubePoToken.isPlausibleToken("pendek"))
        assertFalse(YoutubePoToken.isPlausibleToken("a".repeat(100) + "+/"))
        try {
            YoutubePoToken.parseMintResult(
                """{"ok":true,"visitorData":"x","playerToken":"pendek","streamingToken":"$token"}""",
            )
            fail("seharusnya melempar")
        } catch (e: Exception) {
            assertTrue(e.message!!.contains("tidak masuk akal"))
        }
    }

    @Test fun tokenPanjangDariVisitorDataPanjangDiterima() {
        val panjang = "a".repeat(700)
        val m = YoutubePoToken.parseMintResult(
            """{"ok":true,"visitorData":"x","playerToken":"$token",""" +
                """"streamingToken":"$panjang","clientVersion":"2.20261218.01.00"}""",
        )
        assertEquals(panjang, m.streamingToken)
        assertEquals("2.20261218.01.00", m.clientVersion)
        assertFalse(YoutubePoToken.isPlausibleToken("a".repeat(4097)))
    }

    @Test fun playerWebDihitungDirectLawanCipher() {
        val probe = YoutubePoToken.parseWebPlayer(
            """
            {"playabilityStatus":{"status":"OK"},
             "videoDetails":{"title":"Contoh"},
             "streamingData":{
               "adaptiveFormats":[
                 {"mimeType":"video/mp4; codecs=\"avc1.640028\"","url":"https://rr1.googlevideo.com/v"},
                 {"mimeType":"video/webm; codecs=\"vp9\"","signatureCipher":"s=abc&url=https://rr1.googlevideo.com/v"},
                 {"mimeType":"audio/mp4; codecs=\"mp4a.40.2\"","url":"https://rr1.googlevideo.com/a"}
               ],
               "formats":[
                 {"mimeType":"video/mp4; codecs=\"avc1.42001E, mp4a.40.2\"","signatureCipher":"s=def"}
               ]}}
            """.trimIndent(),
        )
        assertEquals("OK", probe.status)
        assertEquals(4, probe.totalFormats)
        assertEquals(2, probe.directUrlCount)
        assertEquals(2, probe.cipherCount)
        assertEquals(2, probe.usableDirectCount)
    }

    @Test fun playerWebAntiBotTerbaca() {
        val probe = YoutubePoToken.parseWebPlayer(
            """{"playabilityStatus":{"status":"LOGIN_REQUIRED","reason":"Sign in to confirm"}}""",
        )
        assertEquals("LOGIN_REQUIRED", probe.status)
        assertEquals("Sign in to confirm", probe.reason)
        assertEquals(0, probe.totalFormats)
    }

    @Test fun providerHanyaWebDanHanyaCacheVideoSama() {
        val minted = YoutubePoToken.Minted("visitor", token, token, 43200, 1000)
        YoutubePoToken.cache("dQw4w9WgXcQ", minted)
        val hit = YoutubePoToken.getWebClientPoToken("dQw4w9WgXcQ")
        assertEquals("visitor", hit!!.visitorData)
        assertEquals(token, hit.playerRequestPoToken)
        assertNull(YoutubePoToken.getWebClientPoToken("videoLain11"))
        // Token WEB bukan token Android/iOS.
        assertNull(YoutubePoToken.getAndroidClientPoToken("dQw4w9WgXcQ"))
        assertNull(YoutubePoToken.getIosClientPoToken("dQw4w9WgXcQ"))
        assertNull(YoutubePoToken.getWebEmbedClientPoToken("dQw4w9WgXcQ"))
    }
}
