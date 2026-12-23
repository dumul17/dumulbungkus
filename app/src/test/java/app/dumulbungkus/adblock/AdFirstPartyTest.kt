package app.dumulbungkus.adblock

import org.junit.Assert.assertEquals
import org.junit.Test

class AdFirstPartyTest {
    @Test fun segmenDanLabelUtuh() {
        assertEquals("path:ads", AdFirstParty.signal("https://a.test/ads/x.png?v=1"))
        assertEquals("path:banner", AdFirstParty.signal("https://a.test/img/banner.jpg"))
        assertEquals("label:track", AdFirstParty.signal("https://track.a.test/p"))
        assertEquals("path:promo label:ads", AdFirstParty.signal("https://ads.a.test/promo/1"))
    }

    @Test fun cocokLonggarDanSubdomainDalam() {
        assertEquals("path:~assets_ads label:~adsimg", AdFirstParty.signal("https://adsimg.a.test/html5/assets_ads/x.html"))
        assertEquals("label:ads", AdFirstParty.signal("https://x.ads.a.test/p"))
    }

    @Test fun contohLawan() {
        for (u in listOf(
            "https://a.test/downloads/x.js", "https://a.test/uploads/banner-kemerdekaan.jpg", "https://a.test/adsense-tips/",
            "https://ads.com/x.js", "https://ads.co.id/x.js", "https://www.ads.com/x.js", "https://a.test/x.js?from=/ads/", "data:text/html,/ads/",
        )) assertEquals(u, "", AdFirstParty.signal(u))
    }

    @Test fun alamatDikutipAman() {
        val js = AdFirstParty.slotJs(listOf("https://a.test/ads/\"x"))
        assertEquals(true, js.contains("[\"https://a.test/ads/\\\"x\"]"))
    }
}
