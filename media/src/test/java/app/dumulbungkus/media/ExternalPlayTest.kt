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

    @Test fun pemutarLuarTidakMenerimaCookieAtauAuthorization() {
        val out = ExternalPlay.externalHeaders("https://drive.usercontent.google.com/download?id=abc", hdr + ("cookie" to "s=2") + ("AUTHORIZATION" to "Bearer <redacted>"))
        assertEquals(mapOf("Referer" to "https://a.example/tonton", "User-Agent" to "UA"), out)
    }

    @Test fun hostGoogleBentukLainTetapDisaring() {
        // r3: allowlist kirim cookieAllowed menolak bentuk ini, tapi cookie .google.com tetap terbawa
        // hasil endus di sana; predikat saring harus mengenalnya sesudah normalisasi
        val secret = hdr + ("Proxy-Authorization" to "Basic <redacted>")
        val safe = mapOf("Referer" to "https://a.example/tonton", "User-Agent" to "UA")
        for (url in listOf(
            "https://drive.google.com./download?id=abc",
            "https://accounts.google.com/ServiceLogin",
            "https://drive.google.com:443/download?id=abc",
            "https://user@drive.google.com/download?id=abc",
            "http://docs.google.com/file/d/abc",
            "https://GOOGLE.COM/",
        )) {
            assertEquals(url, safe, ExternalPlay.externalHeaders(url, secret))
        }
        // host mirip bukan Google: cookie sumber lain tetap utuh (TeraBox/hasil endus tidak rusak)
        assertEquals(secret, ExternalPlay.externalHeaders("https://drive.google.com.evil.example/v.mp4", secret))
        assertEquals(secret, ExternalPlay.externalHeaders("https://evilgoogle.com/v.mp4", secret))
    }

    @Test fun sumberSelainDriveTetapMembawaCookie() {
        assertEquals(hdr, ExternalPlay.externalHeaders("https://cdn.a.example/v.mp4", hdr))
    }
}
