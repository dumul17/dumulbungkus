package app.dumulbungkus.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.IOException

/** v0.36.145 (audit #16): [HlsIo.readLimited] melempar tipe khusus saat balasan melebihi batas. */
class HlsIoTest {
    @Test fun dalamBatasDibacaUtuh() {
        val data = ByteArray(1000) { it.toByte() }
        assertEquals(data.toList(), HlsIo.readLimited(ByteArrayInputStream(data), 1000L).toList())
    }

    @Test fun lebihDariBatasMelemparTipeKhusus() {
        try {
            HlsIo.readLimited(ByteArrayInputStream(ByteArray(1001)), 1000L)
            fail("harus gagal")
        } catch (e: ResponseTooLargeException) {
            assertEquals("balasan terlalu besar", e.message)
        }
    }

    @Test fun tetapIOExceptionSupayaPemanggilLamaTidakBerubah() {
        val e: IOException = ResponseTooLargeException()
        assertTrue(e is IOException)
    }

    // v0.36.643: kebijakan header redirect/lintas host
    private val hdr = mapOf(
        "Cookie" to "s=1", "Authorization" to "Bearer x", "Proxy-Authorization" to "Basic y",
        "Referer" to "https://site.example/watch", "User-Agent" to "UA",
    )

    @Test fun subdomainSeSitusTetapDapatRahasia() {
        val out = HlsIo.headersFor(hdr, "https://www.example.com/master.m3u8", "https://cdn.example.com/seg.ts")
        assertEquals(hdr, out)
    }

    @Test fun lintasSitusRahasiaDibuangRefererTetap() {
        val out = HlsIo.headersFor(hdr, "https://www.example.com/master.m3u8", "https://cdn.other.net/seg.ts")
        assertFalse(out.containsKey("Cookie"))
        assertFalse(out.containsKey("Authorization"))
        assertFalse(out.containsKey("Proxy-Authorization"))
        assertEquals("https://site.example/watch", out["Referer"])
        assertEquals("UA", out["User-Agent"])
    }

    @Test fun tenantPlatformLainBedaSitus() {
        val out = HlsIo.headersFor(hdr, "https://a.github.io/master.m3u8", "https://b.github.io/seg.ts")
        assertFalse(out.containsKey("Cookie"))
    }

    @Test fun turunHttpsKeHttpRahasiaDibuang() {
        val out = HlsIo.headersFor(hdr, "https://www.example.com/master.m3u8", "http://cdn.example.com/seg.ts")
        assertFalse(out.containsKey("Cookie"))
        assertEquals("https://site.example/watch", out["Referer"])
    }

    @Test fun baseTidakDikenalRahasiaDibuang() {
        assertFalse(HlsIo.headersFor(hdr, null, "https://cdn.example.com/seg.ts").containsKey("Cookie"))
        assertFalse(HlsIo.headersFor(hdr, "https://www.example.com/m.m3u8", "bukan-url").containsKey("Cookie"))
    }

    @Test fun jalurAbaCookieHanyaDiSitusPemilik() {
        // v0.36.646: saring per tujuan dari pemilik asal yang sama; lompatan ke B tidak
        // menghapus cookie untuk tujuan berikutnya yang kembali ke A.
        val owner = "https://www.example.com/master.m3u8"
        assertEquals("s=1", HlsIo.headersFor(hdr, owner, "https://cdn.example.com/variant.m3u8")["Cookie"])
        assertFalse(HlsIo.headersFor(hdr, owner, "https://cdn.other.net/variant.m3u8").containsKey("Cookie"))
        assertEquals("s=1", HlsIo.headersFor(hdr, owner, "https://www.example.com/seg.ts")["Cookie"])
        assertEquals("s=1", HlsIo.headersFor(hdr, owner, "https://www.example.com/key.bin")["Cookie"])
        // turun HTTPS->HTTP di situs sama tetap tanpa rahasia, kembali HTTPS dapat lagi
        assertFalse(HlsIo.headersFor(hdr, owner, "http://www.example.com/seg.ts").containsKey("Cookie"))
        assertEquals("s=1", HlsIo.headersFor(hdr, owner, "https://www.example.com/seg2.ts")["Cookie"])
    }

    @Test fun loaderRelatifDariAlamatFinalRedirect() {
        val loaded = HlsLoader.load("https://a.example/master.m3u8") { u ->
            if (u.contains("master")) {
                HlsLoader.Fetched(
                    "#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=1000,RESOLUTION=640x360\n720/index.m3u8\n",
                    "https://b.example/final/master.m3u8",
                )
            } else {
                assertEquals("https://b.example/final/720/index.m3u8", u)
                HlsLoader.Fetched(
                    "#EXTM3U\n#EXTINF:6,\nseg1.ts\n#EXT-X-ENDLIST\n",
                    "https://c.example/media/index.m3u8",
                )
            }
        }
        assertEquals("https://c.example/media/seg1.ts", loaded.media.units[0].url)
        assertEquals("https://b.example/final/master.m3u8", loaded.headerBase)
        assertEquals("https://c.example/media/index.m3u8", loaded.mediaUrl)
    }

    // v0.36.650 r2: label text/html saja tidak menolak segmen samaran berisi byte media
    @Test fun halamanWebDikenaliDariAwalIsi() {
        val html = "text/html; charset=utf-8"
        assertTrue(HlsIo.isHtmlPage(html, "<html><body>login</body></html>".toByteArray()))
        assertTrue(HlsIo.isHtmlPage(html, "\uFEFF  <!DOCTYPE html><html>".toByteArray()))
        assertTrue(HlsIo.isHtmlPage(html, "<div class=\"x\">challenge</div>".toByteArray()))
        assertTrue(HlsIo.isHtmlPage(html, "Access denied".toByteArray()))
        assertTrue(HlsIo.isHtmlPage(html, "{\"error\":\"login dulu\"}".toByteArray()))
        assertTrue(HlsIo.isHtmlPage(html, ByteArray(0)))
        assertTrue(HlsIo.isHtmlPage(html, "   \n".toByteArray()))
    }

    @Test fun segmenSamaranBinerTetapJalan() {
        val html = "text/html"
        val ts = ByteArray(512) { i -> if (i % 188 == 0) 0x47 else (i * 37 % 256).toByte() }
        assertFalse(HlsIo.isHtmlPage(html, ts))
        val fmp4 = byteArrayOf(0, 0, 0, 24) + "ftypisom".toByteArray() + ByteArray(64) { (it * 91 % 256).toByte() }
        assertFalse(HlsIo.isHtmlPage(html, fmp4))
        // label bukan text/html tidak pernah dinilai, walau isinya halaman
        assertFalse(HlsIo.isHtmlPage("application/octet-stream", "<html>".toByteArray()))
        assertFalse(HlsIo.isHtmlPage("text/htmlx", "<html>".toByteArray()))
        assertFalse(HlsIo.isHtmlPage(null, "<html>".toByteArray()))
    }

    @Test fun subtitleWebVttBukanHalaman() {
        val html = "text/html; charset=utf-8"
        assertFalse(HlsIo.isHtmlPage(html, "WEBVTT\n\n00:00.000 --> 00:01.000\nHalo\n".toByteArray(), subtitle = true))
        assertFalse(HlsIo.isHtmlPage(html, "00:04.000 --> 00:05.000\nLanjutan cue\n".toByteArray(), subtitle = true))
        assertTrue(HlsIo.isHtmlPage(html, "Access denied".toByteArray(), subtitle = true))
    }

    @Test fun pemutarOnlineHanyaTagYangDitolak() {
        val html = "text/html"
        assertTrue(HlsIo.isHtmlPage(html, "<html>login</html>".toByteArray(), strictText = false))
        // kunci AES ASCII / teks polos diteruskan di jalur pemutar (Low sadar)
        assertFalse(HlsIo.isHtmlPage(html, "0123456789abcdef".toByteArray(), strictText = false))
        assertFalse(HlsIo.isHtmlPage(html, "Access denied".toByteArray(), strictText = false))
    }

    // v0.36.651: kepala acak ciphertext/BYTERANGE bukan vonis halaman
    @Test fun kepalaAcakTagBinerBukanHalaman() {
        val html = "text/html; charset=utf-8"
        // deterministik quasi-acak: byte kontrol dan byte tinggi tersebar seperti ciphertext
        fun acak(awal: String): ByteArray {
            val out = ByteArray(512) { i -> ((i * 137 + 61) % 256).toByte() }
            awal.toByteArray().copyInto(out)
            return out
        }
        for (awal in listOf("<a", "<p", "</p", "<!x", "<?x", "<Z")) {
            assertFalse(awal, HlsIo.isHtmlPage(html, acak(awal)))
            assertFalse(awal, HlsIo.isHtmlPage(html, acak(awal), strictText = false))
        }
        // kunci 16 byte yang kebetulan mulai <a + byte biner juga bukan halaman
        val kunci = byteArrayOf('<'.code.toByte(), 'a'.code.toByte(), 0, 1, -1, 2, -2, 3, 0, 4, -3, 5, 6, 0, 7, -4)
        assertFalse(HlsIo.isHtmlPage(html, kunci, strictText = false))
        // BOM UTF-16 acak di kepala ciphertext bukan vonis
        val bomAcak = acak("")
        bomAcak[0] = 0xFF.toByte(); bomAcak[1] = 0xFE.toByte()
        assertFalse(HlsIo.isHtmlPage(html, bomAcak))
        assertFalse(HlsIo.isHtmlPage(html, bomAcak, strictText = false))
        val bomAcakBe = acak("")
        bomAcakBe[0] = 0xFE.toByte(); bomAcakBe[1] = 0xFF.toByte()
        assertFalse(HlsIo.isHtmlPage(html, bomAcakBe))
    }

    @Test fun halamanAsliTetapDitolakSesudahPengetatan() {
        val html = "text/html; charset=utf-8"
        // tag kuat persis dan tag generik berteks tetap halaman di kedua jalur
        for (page in listOf(
            "<!DOCTYPE html><html><body>login</body></html>",
            "<!-- challenge --><html><body>cek</body></html>",
            "<html lang=\"id\"><head><title>Login</title></head></html>",
            "<body>cookie kedaluwarsa, login lagi</body>",
            "<div class=\"x\">challenge, tunggu sebentar</div>",
            "<x-custom>login dulu ya</x-custom>",
            "</div>halaman galat",
            "<script>location.href='/login'</script>",
        )) {
            assertTrue(page, HlsIo.isHtmlPage(html, page.toByteArray()))
            assertTrue(page, HlsIo.isHtmlPage(html, page.toByteArray(), strictText = false))
        }
        // halaman UTF-16 asli (LE dan BE) tetap tertangkap, teks polos UTF-16 juga
        val utf16Le = byteArrayOf(0xFF.toByte(), 0xFE.toByte()) +
            "<html><body>login</body></html>".toByteArray(Charsets.UTF_16LE)
        assertTrue(HlsIo.isHtmlPage(html, utf16Le))
        assertTrue(HlsIo.isHtmlPage(html, utf16Le, strictText = false))
        val utf16Be = byteArrayOf(0xFE.toByte(), 0xFF.toByte()) +
            "<html><body>login</body></html>".toByteArray(Charsets.UTF_16BE)
        assertTrue(HlsIo.isHtmlPage(html, utf16Be))
        val utf16Teks = byteArrayOf(0xFF.toByte(), 0xFE.toByte()) +
            "Access denied, login dulu".toByteArray(Charsets.UTF_16LE)
        assertTrue(HlsIo.isHtmlPage(html, utf16Teks))
        // tag kuat persis tetap vonis walau sisa kepalanya biner
        val htmlBiner = ByteArray(512) { i -> ((i * 137 + 61) % 256).toByte() }
        "<html>".toByteArray().copyInto(htmlBiner)
        assertTrue(HlsIo.isHtmlPage(html, htmlBiner))
        assertTrue(HlsIo.isHtmlPage(html, htmlBiner, strictText = false))
    }

    @Test fun blokWebVttPanjangBukanHalaman() {
        val html = "text/html; charset=utf-8"
        // NOTE/STYLE lebih panjang dari kepala yang diintip, cue belum terlihat
        val note = ("NOTE " + "komentar panjang ".repeat(60)).toByteArray()
        assertFalse(HlsIo.isHtmlPage(html, note.copyOf(512), subtitle = true))
        val style = ("STYLE\n" + "::cue { color: white } ".repeat(40)).toByteArray()
        assertFalse(HlsIo.isHtmlPage(html, style.copyOf(512), subtitle = true))
        val region = ("REGION id=fred width=40%\n" + "baris ".repeat(100)).toByteArray()
        assertFalse(HlsIo.isHtmlPage(html, region.copyOf(512), subtitle = true))
        // kata yang hanya mirip blok bukan pengecualian
        assertTrue(HlsIo.isHtmlPage(html, "NOTEXYZ login dulu".toByteArray(), subtitle = true))
    }
}
