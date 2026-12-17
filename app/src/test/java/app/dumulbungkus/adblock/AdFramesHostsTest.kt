package app.dumulbungkus.adblock

import org.junit.Assert.assertEquals
import org.junit.Test

/** v0.36.300: daftar host yang ditanam ke penggagal fetch ([AdFrames.netFailHosts]). */
class AdFramesHostsTest {
    @Test fun gabunganTanpaDobelDanUrut() {
        assertEquals(listOf("a.com", "b.com", "c.com"), AdFrames.netFailHosts(setOf("c.com", "a.com"), setOf("b.com", "a.com"), emptySet()))
    }

    @Test fun daftarUnduhanIkutSampaiBatas() {
        val extra = (1..6000).map { "h$it.com" }.toSet()
        assertEquals(6001, AdFrames.netFailHosts(setOf("a.com"), emptySet(), extra).size)
    }

    @Test fun daftarUnduhanLewatBatasDilewatiSeluruhnya() {
        val extra = (1..6001).map { "h$it.com" }.toSet()
        assertEquals(listOf("a.com", "b.com"), AdFrames.netFailHosts(setOf("a.com"), setOf("b.com"), extra))
    }
}
