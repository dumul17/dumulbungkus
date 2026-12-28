package app.dumulbungkus.core

import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress
import java.net.ServerSocket
import java.util.Collections
import java.util.concurrent.TimeUnit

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

    @Test fun browserDownloadBentukNavigasiSameSiteIdentityTetap() {
        // v0.36.687: ekspor Meta, asal accountscenter -> bigzipfiles sesama situs,
        // cookie utuh, Accept/Sec-Fetch terisi, identity tidak diganti gzip.
        val req = RequestSpec(
            "https://bigzipfiles.accountscenter.meta.com/f.zip", userAgent = "UA",
            owned = mapOf(
                "Referer" to "https://accountscenter.meta.com/",
                "Cookie" to "s=1", "Accept-Encoding" to "identity",
            ),
            range = "bytes=10-", browserDownload = true,
        ).build()
        assertEquals("text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8", req.header("Accept"))
        assertEquals("document", req.header("Sec-Fetch-Dest"))
        assertEquals("navigate", req.header("Sec-Fetch-Mode"))
        assertEquals("same-site", req.header("Sec-Fetch-Site"))
        assertEquals("?1", req.header("Sec-Fetch-User"))
        assertEquals("s=1", req.header("Cookie"))
        assertEquals("identity", req.header("Accept-Encoding"))
        assertEquals("bytes=10-", req.header("Range"))
    }

    @Test fun browserDownloadSiteJujurDanTitipanTidakDitimpa() {
        assertEquals("same-origin", RequestSpec.secFetchSite("https://a.example.com/x", "https://a.example.com/f"))
        // Port beda bukan same-origin, walau host dan skema sama.
        assertEquals("same-site", RequestSpec.secFetchSite("https://a.example.com:8443/x", "https://a.example.com/f"))
        assertEquals("same-site", RequestSpec.secFetchSite("https://a.example.com/x", "https://a.example.com:8443/f"))
        assertEquals("cross-site", RequestSpec.secFetchSite("https://a.example.com/x", "https://b.other.net/f"))
        // Skema beda dua arah adalah cross-site, termasuk http -> https sesama situs.
        assertEquals("cross-site", RequestSpec.secFetchSite("https://a.example.com/x", "http://a.example.com/f"))
        assertEquals("cross-site", RequestSpec.secFetchSite("http://a.example.com/x", "https://b.example.com/f"))
        assertEquals("cross-site", RequestSpec.secFetchSite("http://a.example.com/x", "https://a.example.com/f"))
        assertEquals("none", RequestSpec.secFetchSite(null, "https://a.example.com/f"))
        assertEquals("none", RequestSpec.secFetchSite("bukan-url", "https://a.example.com/f"))
        // Accept/Sec-Fetch titipan browser tidak ditimpa bentuk bawaan.
        val req = RequestSpec(
            "https://a.example.com/f", owned = mapOf("Accept" to "application/zip", "Sec-Fetch-Site" to "same-origin"),
            browserDownload = true,
        ).build()
        assertEquals("application/zip", req.header("Accept"))
        assertEquals("same-origin", req.header("Sec-Fetch-Site"))
        assertEquals(null, req.header("Sec-Fetch-Dest"))
        // Bawaan mati: jalur lama tidak berubah.
        val lama = RequestSpec("https://a.example.com/f", owned = hdr).build()
        assertEquals(null, lama.header("Accept"))
        assertEquals(null, lama.header("Sec-Fetch-Site"))
    }

    @Test fun redirectBedaSitusBuangCookieDanBetulkanSecFetchSite() {
        val awal = RequestSpec(
            "https://bigzipfiles.accountscenter.meta.com/f.zip",
            owned = mapOf("Referer" to "https://accountscenter.meta.com/", "Cookie" to "s=1"),
            browserDownload = true,
        ).build()
        val lintas = awal.newBuilder().url("https://cdn.other.net/f.zip").build()
        val sesudah = RedirectGuard.sesudahRedirect(lintas, "bigzipfiles.accountscenter.meta.com", true)
        assertEquals(null, sesudah.header("Cookie"))
        assertEquals("cross-site", sesudah.header("Sec-Fetch-Site"))
        assertEquals("document", sesudah.header("Sec-Fetch-Dest"))
        // Hop sesama situs tidak disentuh; turun HTTPS ke HTTP tetap berisiko.
        val aman = RedirectGuard.sesudahRedirect(awal, "bigzipfiles.accountscenter.meta.com", true)
        assertEquals("s=1", aman.header("Cookie"))
        assertEquals("same-site", aman.header("Sec-Fetch-Site"))
        val turun = awal.newBuilder().url("http://bigzipfiles.accountscenter.meta.com/f.zip").build()
        val sesudahTurun = RedirectGuard.sesudahRedirect(turun, "bigzipfiles.accountscenter.meta.com", true)
        assertEquals(null, sesudahTurun.header("Cookie"))
        assertEquals("cross-site", sesudahTurun.header("Sec-Fetch-Site"))
        // none bukan klaim kedekatan: cookie tetap dibuang lintas situs, nilainya utuh.
        val tanpaPemicu = RequestSpec(
            "https://a.example.com/f", owned = mapOf("Cookie" to "s=1"), browserDownload = true,
        ).build()
        assertEquals("none", tanpaPemicu.header("Sec-Fetch-Site"))
        val lintasNone = RedirectGuard.sesudahRedirect(
            tanpaPemicu.newBuilder().url("https://b.other.net/f").build(), "a.example.com", true,
        )
        assertEquals(null, lintasNone.header("Cookie"))
        assertEquals("none", lintasNone.header("Sec-Fetch-Site"))
    }

    @Test fun redirectKlaimTerjauhTidakHidupLagiDiTag() {
        // Rantai dua hop dengan tag yang sama, seperti OkHttp meneruskannya:
        // A (same-origin) -> B beda situs (cross-site) -> A lagi tetap cross-site,
        // walau cookie pulang karena request redirect disusun sebelum strip.
        val awal = RequestSpec(
            "https://a.example.com/f",
            owned = mapOf("Referer" to "https://a.example.com/", "Cookie" to "s=1"),
            browserDownload = true,
        ).build()
        assertEquals("same-origin", awal.header("Sec-Fetch-Site"))
        val asal = RedirectGuard.Origin("a.example.com", true, awal.url.toString())
        val hopA = RedirectGuard.terapkan(awal, asal)
        assertEquals("same-origin", hopA.header("Sec-Fetch-Site"))
        assertEquals("s=1", hopA.header("Cookie"))
        val hopB = RedirectGuard.terapkan(awal.newBuilder().url("https://b.other.net/f").build(), asal)
        assertEquals("cross-site", hopB.header("Sec-Fetch-Site"))
        assertEquals(null, hopB.header("Cookie"))
        val hopA2 = RedirectGuard.terapkan(awal, asal)
        assertEquals("cross-site", hopA2.header("Sec-Fetch-Site"))
        assertEquals("s=1", hopA2.header("Cookie"))
        // Same-origin yang redirect ke subdomain turun jadi same-site, bukan tetap mengaku.
        val asalSub = RedirectGuard.Origin("a.example.com", true, awal.url.toString())
        val sub = RedirectGuard.terapkan(awal.newBuilder().url("https://b.example.com/f").build(), asalSub)
        assertEquals("same-site", sub.header("Sec-Fetch-Site"))
        assertEquals("s=1", sub.header("Cookie"))
        // Titipan same-origin tanpa Referer pun turun ke subdomain dan lintas situs.
        val titipan = Request.Builder().url("https://a.example.com/f")
            .header("Cookie", "s=1").header("Sec-Fetch-Site", "same-origin").build()
        val asalTitipan = RedirectGuard.Origin("a.example.com", true, titipan.url.toString())
        assertEquals(
            "same-site",
            RedirectGuard.terapkan(titipan.newBuilder().url("https://b.example.com/f").build(), asalTitipan)
                .header("Sec-Fetch-Site"),
        )
        assertEquals(
            "cross-site",
            RedirectGuard.terapkan(titipan.newBuilder().url("https://b.other.net/f").build(), asalTitipan)
                .header("Sec-Fetch-Site"),
        )
        // none utuh sepanjang rantai, termasuk pulang ke asal.
        val none = RequestSpec(
            "https://a.example.com/f", owned = mapOf("Cookie" to "s=1"), browserDownload = true,
        ).build()
        val asalNone = RedirectGuard.Origin("a.example.com", true, none.url.toString())
        assertEquals(
            "none",
            RedirectGuard.terapkan(none.newBuilder().url("https://b.other.net/f").build(), asalNone)
                .header("Sec-Fetch-Site"),
        )
        assertEquals("none", RedirectGuard.terapkan(none, asalNone).header("Sec-Fetch-Site"))
    }

    @Test fun redirectABALewatOkHttpAsliKlaimTetapCrossSite() {
        // Bukti rantai asli: localhost -> 127.0.0.1 (beda situs) -> localhost.
        // Ubahan network interceptor tidak ikut ke request redirect berikutnya,
        // jadi hanya ingatan di tag yang menahan klaim same-origin hidup lagi.
        val terlihat = Collections.synchronizedList(mutableListOf<Triple<String, String?, String?>>())
        ServerSocket(0, 50, InetAddress.getLoopbackAddress()).use { server ->
            server.soTimeout = 10_000
            val port = server.localPort
            val pelayan = Thread {
                repeat(3) {
                    server.accept().use { s ->
                        s.soTimeout = 10_000
                        val masuk = s.getInputStream()
                        val kepala = StringBuilder()
                        while (!kepala.endsWith("\r\n\r\n")) {
                            val b = masuk.read()
                            if (b == -1) break
                            kepala.append(b.toChar())
                        }
                        val baris = kepala.toString().split("\r\n")
                        val path = baris[0].split(" ").getOrElse(1) { "/" }
                        fun header(nama: String): String? = baris.drop(1)
                            .firstOrNull { it.startsWith("$nama:", ignoreCase = true) }
                            ?.substringAfter(':')?.trim()
                        terlihat += Triple(path, header("Sec-Fetch-Site"), header("Cookie"))
                        val balasan = when (path) {
                            "/a" -> "HTTP/1.1 302 Found\r\nLocation: http://127.0.0.1:$port/b\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
                            "/b" -> "HTTP/1.1 302 Found\r\nLocation: http://localhost:$port/c\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
                            else -> "HTTP/1.1 200 OK\r\nContent-Length: 2\r\nConnection: close\r\n\r\nok"
                        }
                        s.getOutputStream().write(balasan.toByteArray(Charsets.ISO_8859_1))
                        s.getOutputStream().flush()
                    }
                }
            }
            pelayan.isDaemon = true
            pelayan.start()
            val client = RedirectGuard.install(OkHttpClient.Builder())
                .followRedirects(true)
                .connectTimeout(5, TimeUnit.SECONDS)
                .readTimeout(5, TimeUnit.SECONDS)
                .build()
            val req = Request.Builder().url("http://localhost:$port/a")
                .header("Referer", "http://localhost:$port/")
                .header("Cookie", "s=1")
                .header("Sec-Fetch-Site", "same-origin")
                .build()
            client.newCall(req).execute().use { r ->
                assertEquals(200, r.code)
                assertEquals("ok", r.body?.string())
            }
            pelayan.join(10_000)
            assertFalse(pelayan.isAlive)
        }
        assertEquals(
            listOf(
                Triple("/a", "same-origin", "s=1"),
                Triple("/b", "cross-site", null),
                Triple("/c", "cross-site", "s=1"),
            ),
            terlihat.toList(),
        )
    }
}
