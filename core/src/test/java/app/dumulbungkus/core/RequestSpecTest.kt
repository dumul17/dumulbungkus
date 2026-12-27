package app.dumulbungkus.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Batch refactor 6: OwnedHeaders per tujuan + urutan header RequestSpec + preset klien. */
class RequestSpecTest {
    private val hdr = mapOf(
        "User-Agent" to "UA", "Referer" to "https://www.example.com/tonton",
        "Cookie" to "s=1", "Authorization" to "Bearer x",
    )

    @Test fun ownedHeadersSaringPerTujuanTanpaMenimpaAsal() {
        val owned = OwnedHeaders(hdr, "https://www.example.com/master.m3u8")
        assertEquals("s=1", owned.forUrl("https://cdn.example.com/seg.ts")["Cookie"])
        val lintas = owned.forUrl("https://cdn.other.net/seg.ts")
        assertFalse(lintas.containsKey("Cookie"))
        assertFalse(lintas.containsKey("Authorization"))
        assertEquals("https://www.example.com/tonton", lintas["Referer"])
        // A->B->A: hasil saringan B tidak menghapus cookie untuk kembali ke A
        assertEquals("s=1", owned.forUrl("https://www.example.com/seg2.ts")["Cookie"])
        assertFalse(owned.forUrl("http://cdn.example.com/seg.ts").containsKey("Cookie"))
        assertFalse(OwnedHeaders(hdr, null).forUrl("https://cdn.example.com/seg.ts").containsKey("Cookie"))
        assertFalse(owned.forUrl("bukan-url").containsKey("Cookie"))
        assertEquals("https://www.example.com/master.m3u8", (owned + mapOf("Accept-Encoding" to "identity")).owner)
    }

    @Test fun urutanHeaderIdentitySesudahOwnedMenang() {
        val req = RequestSpec(
            "https://cdn.example.com/f.mp4", userAgent = "UA-WIN",
            owned = mapOf("User-Agent" to "UA-BROWSER", "Accept-Encoding" to "gzip", "Cookie" to "s=1"),
            identity = RequestSpec.Identity.AFTER_OWNED, range = "bytes=0-0", ifRange = "\"v1\"",
        ).build()
        assertEquals("UA-BROWSER", req.header("User-Agent"))
        assertEquals("identity", req.header("Accept-Encoding"))
        assertEquals("bytes=0-0", req.header("Range"))
        assertEquals("\"v1\"", req.header("If-Range"))
        // header() OkHttp: nilai pengganti pindah ke posisi tulisnya
        assertEquals(listOf("User-Agent", "Cookie", "Accept-Encoding", "Range", "If-Range"), req.headers.map { it.first }.distinct())
    }

    @Test fun identitySebelumOwnedBisaDitimpaPlayProxy() {
        val req = RequestSpec(
            "https://cdn.example.com/f.mp4", userAgent = "UA-WIN",
            owned = mapOf("Accept-Encoding" to "gzip"),
            identity = RequestSpec.Identity.BEFORE_OWNED, range = "bytes=10-", head = true,
        ).build()
        assertEquals("gzip", req.header("Accept-Encoding"))
        assertEquals("HEAD", req.method)
    }

    @Test fun presetKlienNilaiPersisJalurLama() {
        val download = HttpClients.of(HttpClients.Preset.DOWNLOAD)
        assertEquals(30_000, download.connectTimeoutMillis)
        assertEquals(60_000, download.readTimeoutMillis)
        assertTrue(download.followRedirects)
        val probe = HttpClients.of(HttpClients.Preset.PROBE)
        assertEquals(30_000, probe.readTimeoutMillis)
        val mini = HttpClients.of(HttpClients.Preset.PRIVATE_NET_PROBE)
        assertEquals(10_000, mini.connectTimeoutMillis)
        assertEquals(10_000, mini.readTimeoutMillis)
        // PrivateNet memasang DNS+interceptor sendiri; preset tanpa private tidak
        assertTrue(HttpClients.of(HttpClients.Preset.PLAY).interceptors.size > download.interceptors.size)
    }
}
