package app.dumulbungkus.media

import app.dumulbungkus.core.DownloadSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/** v0.36.646: jalur Putar (Proxy/Langsung) menyaring header pemilik asal ke alamat tujuan. */
class ExternalPlayTest {
    private val hdr = mapOf(
        "Cookie" to "s=1", "Authorization" to "Bearer x",
        "Referer" to "https://a.example/tonton", "User-Agent" to "UA",
    )

    @Test fun varianCdnLainTidakMembawaCookieMaster() {
        val out = ExternalPlay.resolveAll {
            listOf(
                DownloadSource("hls", "https://cdn.other.net/variant.m3u8", hdr, null, hls = true, headerOwner = "https://a.example/master.m3u8"),
                DownloadSource("hls", "https://cdn.a.example/variant.m3u8", hdr, null, hls = true, headerOwner = "https://a.example/master.m3u8"),
                DownloadSource("langsung", "https://a.example/f.mp4", hdr),
                DownloadSource("aneh", "file:///tmp/f.mp4", hdr),
            )
        }
        assertEquals(3, out.size)
        // varian CDN lain: rahasia dibuang, Referer/UA tetap (pemutar luar tidak menerima cookie master)
        assertFalse(out[0].headers.containsKey("Cookie"))
        assertFalse(out[0].headers.containsKey("Authorization"))
        assertEquals("https://a.example/tonton", out[0].headers["Referer"])
        assertEquals("UA", out[0].headers["User-Agent"])
        // varian se-situs pemilik dan file biasa tanpa pemilik beda: header utuh
        assertEquals(hdr, out[1].headers)
        assertEquals(hdr, out[2].headers)
    }
}
