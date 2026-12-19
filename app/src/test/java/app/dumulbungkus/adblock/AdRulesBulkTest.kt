package app.dumulbungkus.adblock

import org.junit.Assert.assertEquals
import org.junit.Test

/** v0.36.423: tempel banyak host sekaligus di "Tambah aturan iklan" (pemisah koma, titik koma, spasi, baris). Pemecahan baris diuji murni, tanpa Context. */
class AdRulesBulkTest {
    @Test fun koma_dan_kata_sambung() {
        val l = AdRules.hostTokens("go.greentrafsa.com, creative.greentrafsa.com, go.myavlive.com, go.mayzaent.com, dan img.doppiocdn.com")
        assertEquals(listOf("go.greentrafsa.com", "creative.greentrafsa.com", "go.myavlive.com", "go.mayzaent.com", "img.doppiocdn.com"), l)
    }

    @Test fun spasiTitikKomaDanTepiKosong() {
        assertEquals(listOf("a.com", "b.com", "c.com"), AdRules.hostTokens("  a.com  b.com;c.com,, "))
        assertEquals(listOf("https://a.com/x"), AdRules.hostTokens("https://a.com/x"))
        assertEquals(emptyList<String>(), AdRules.hostTokens(" , ; "))
    }

    @Test fun hostTunggalTetapSatu() {
        assertEquals(listOf("iklan.com"), AdRules.hostTokens("iklan.com"))
    }
}
