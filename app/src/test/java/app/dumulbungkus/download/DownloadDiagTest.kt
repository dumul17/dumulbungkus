package app.dumulbungkus.download

import app.dumulbungkus.AkarSumber
import java.io.File
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** v0.36.686: diagnosa redirect/cookie hanya metadata aman, tanpa nilai rahasia atau query. */
class DownloadDiagTest {
    private fun response(
        req: Request,
        code: Int,
        prior: Response? = null,
        contentType: String? = null,
        networkReq: Request? = null,
    ): Response {
        val b = Response.Builder()
            .request(req)
            .protocol(Protocol.HTTP_1_1)
            .code(code)
            .message("x")
        if (prior != null) b.priorResponse(prior)
        if (networkReq != null) {
            b.networkResponse(
                Response.Builder()
                    .request(networkReq)
                    .protocol(Protocol.HTTP_1_1)
                    .code(code)
                    .message("x")
                    .build(),
            )
        }
        if (contentType != null) b.header("Content-Type", contentType)
        return b.build()
    }

    @Test fun rantaiRedirectTerlihatTanpaRahasia() {
        val firstReq = Request.Builder()
            .url("https://user:pass@bigzipfiles.accountscenter.meta.com/file.php?token=rahasia#frag")
            .header("Cookie", "sesi=nilai-rahasia; sesi=kedua; lain=token")
            .header("Accept-Encoding", "identity")
            .build()
        val first = response(firstReq, 302)
        val finalReq = Request.Builder()
            .url("https://cdn.example.net/unduh?sig=rahasia")
            .header("Accept", "*/*")
            .header("Sec-Fetch-Dest", "empty")
            .header("Accept-Encoding", "gzip")
            .build()
        val final = response(finalReq, 404, first, "text/html; charset=utf-8; token=rahasia")

        val diag = DownloadDiag.ringkas(final)

        assertEquals(
            "diag686[1:bigzipfiles.accountscenter.meta.com 302 cookie=2/3 accept=0 secFetch=0 encoding=identity -> " +
                "2:cdn.example.net 404 cookie=0/0 accept=1 secFetch=1 encoding=gzip; ct=text/html]",
            diag,
        )
        for (secret in listOf("user", "pass", "file.php", "token", "rahasia", "nilai", "sesi", "lain", "sig", "charset")) {
            assertFalse("bocor: $secret di $diag", secret in diag)
        }
    }

    @Test fun requestTerkirimDibacaDariNetworkResponseBukanRequestLuar() {
        // Request luar masih membawa cookie/header sebelum interceptor jaringan; request pada
        // networkResponse adalah yang terkirim sesudah RedirectGuard membuang cookie di hop
        // lintas situs dan header jaringan ditambah. Diagnosa wajib membaca yang kedua,
        // di hop akhir maupun hop prior.
        val firstOuter = Request.Builder()
            .url("https://bigzipfiles.accountscenter.meta.com/file.php?token=rahasia")
            .header("Cookie", "sesi=rahasia; lain=rahasia")
            .header("Accept-Encoding", "identity")
            .build()
        val firstSent = Request.Builder()
            .url("https://bigzipfiles.accountscenter.meta.com/file.php?token=rahasia")
            .header("Cookie", "sesi=rahasia; lain=rahasia")
            .header("Accept-Encoding", "identity")
            .build()
        val first = response(firstOuter, 302, networkReq = firstSent)
        val finalOuter = Request.Builder()
            .url("https://cdn.example.net/unduh?sig=rahasia")
            .header("Cookie", "sesi=rahasia; sesi=kedua; lain=rahasia")
            .header("Accept", "*/*")
            .header("Sec-Fetch-Dest", "empty")
            .header("Accept-Encoding", "identity")
            .build()
        val finalSent = Request.Builder()
            .url("https://cdn.example.net/unduh?sig=rahasia")
            .header("Accept-Encoding", "gzip")
            .build()
        val final = response(finalOuter, 404, first, "text/html", networkReq = finalSent)

        assertEquals(
            "diag686[1:bigzipfiles.accountscenter.meta.com 302 cookie=2/2 " +
                "accept=0 secFetch=0 encoding=identity -> " +
                "2:cdn.example.net 404 cookie=0/0 accept=0 secFetch=0 encoding=gzip; ct=text/html]",
            DownloadDiag.ringkas(final),
        )
    }

    @Test fun cookieRusakDanContentTypeBerparameterDibersihkan() {
        val req = Request.Builder()
            .url("https://example.com/file.zip")
            .header("Cookie", "a=1; rusak; =x; b=2")
            .addHeader("Cookie", "a=3; c=")
            .header("Accept-Encoding", "nilai-rahasia")
            .build()
        val r = response(req, 403, contentType = "Application/ZIP; name=rahasia")

        assertEquals(
            "diag686[1:example.com 403 cookie=3/4 accept=0 secFetch=0 encoding=lain; ct=application/zip]",
            DownloadDiag.ringkas(r),
        )
        assertEquals("-", DownloadDiag.contentType(null))
        assertEquals("lain", DownloadDiag.contentType("text/html token-rahasia"))
        assertEquals("lain", DownloadDiag.contentType("application/" + "x".repeat(80)))
    }

    @Test fun diagnosaTerpasangDiDuaVonisGagalSekuensial() {
        val src = File(AkarSumber.folder("download"), "SequentialTransport.kt").readText()
        fun posisi(s: String): Int {
            val i = src.indexOf(s)
            assertTrue("hilang: $s", i >= 0)
            return i
        }
        assertEquals(2, src.split("DownloadDiag.ringkas(r)").size - 1)
        assertEquals(1, src.split("(r.networkResponse ?: r).request").size - 1)
        assertFalse("val req = r.request" in src)
        assertTrue(posisi("note(e, tag, why + \" \" + DownloadDiag.ringkas(r))") <
            posisi("note(e, tag, explainHtml!!(page) + \" \" + DownloadDiag.ringkas(r))"))
        // Diagnosa tidak ikut logcat ukur: hanya alasan gagal yang dibaca user di kartu/_gagal.txt.
        assertFalse(src.lines().any { "ukur(" in it && "DownloadDiag" in it })
    }
}
