package app.dumulbungkus.adblock

import org.junit.Assert.assertEquals
import org.junit.Test

class AdMorphTest {
    @Test
    fun habisTerpecahDenganInti() {
        assertEquals("ad+server", AdMorph.match("x.adserver.com"))
        assertEquals("track+net", AdMorph.match("tracknet.io"))
    }

    @Test
    fun awalAtauAkhirSajaTidakCukup() {
        for (h in listOf("admin.example.com", "adobe.com", "download.com", "ads.example.com", "network.com", "cdnmedia.net")) {
            assertEquals(h, "", AdMorph.match(h))
        }
    }
}
