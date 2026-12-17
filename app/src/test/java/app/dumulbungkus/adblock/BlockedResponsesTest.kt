package app.dumulbungkus.adblock

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** v0.36.304: karakterisasi jawaban permintaan yang ditahan dan parser daftar bawaan. */
class BlockedResponsesTest {
    private class Env(val allowed: Boolean = false, val same: Boolean = true) : BlockedResponses.Env {
        override fun hostOf(url: String) = "a.com"
        override fun isAllowed(host: String) = allowed
        override fun sameSite(a: String, b: String) = same
        override fun emptyHit(pageHost: String, url: String) = true
    }

    private fun ask(env: Env = Env(), page: String = "a.com", on: Boolean = true, mode: Int = 1) =
        BlockedResponses.answersEmpty("https://a.com/x", page, null, on, mode, env)

    @Test fun mediaDikenaliDariEkstensiTanpaQuery() {
        assertTrue(BlockedResponses.isMedia("https://x.com/a.MP4?t=1#z"))
        assertFalse(BlockedResponses.isMedia("https://x.com/a.js?f=b.mp4"))
    }

    @Test fun bentukJawabanPerMode() {
        assertEquals(listOf(204, 404, 200, 200), (1..4).map { BlockedResponses.emptySpec(it).status })
        assertEquals("[]", BlockedResponses.emptySpec(3).body)
        assertEquals("{}", BlockedResponses.emptySpec(4).body)
    }

    @Test fun gerbangJawabanKosong() {
        assertTrue(ask())
        assertFalse(ask(on = false))
        assertFalse(ask(mode = 0))
        assertFalse(ask(page = ""))
        assertFalse(ask(env = Env(allowed = true)))
        assertFalse(ask(env = Env(same = false)))
    }

    @Test fun daftarBawaanMelewatiKomentarDanBarisKosong() {
        assertEquals(setOf("ads.com"), BundledHosts.parse(sequenceOf("# x", "", "  ADS.com ")))
    }
}
