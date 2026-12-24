package app.dumulbungkus

import app.dumulbungkus.extract.TeraBoxCookies
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TeraBoxCookiesTest {
    @Test
    fun setiapCookieDimatikanVersiDomainDanHost() {
        assertEquals(
            listOf("ndus=; Max-Age=0; Path=/; Secure; Domain=.terabox.com", "ndus=; Max-Age=0; Path=/; Secure"),
            TeraBoxCookies.expire("ndus=abc==", "terabox.com"),
        )
    }

    @Test
    fun headerKosongTidakMenghasilkanApaApa() {
        assertTrue(TeraBoxCookies.expire("", "terabox.com").isEmpty())
    }
}

/** v0.36.366: ndus dari login dioper ke domain share; hanya nilai yang aman yang dipasang ulang. */
class TeraBoxNdusBridgeTest {
    @org.junit.Test fun ndusDiambilDariCookieGabungan() {
        org.junit.Assert.assertEquals("abc-1_2==", TeraBoxCookies.ndusOf("lang=id; ndus=abc-1_2==; ndut_fmt=x"))
    }

    @org.junit.Test fun tanpaNdusAtauKosongNull() {
        org.junit.Assert.assertNull(TeraBoxCookies.ndusOf("lang=id"))
        org.junit.Assert.assertNull(TeraBoxCookies.ndusOf(""))
        org.junit.Assert.assertNull(TeraBoxCookies.ndusOf(null))
    }

    @org.junit.Test fun nilaiTidakAmanDitolak() {
        org.junit.Assert.assertNull(TeraBoxCookies.ndusOf("ndus=a b"))
        org.junit.Assert.assertNull(TeraBoxCookies.ndusOf("ndus="))
        org.junit.Assert.assertNull(TeraBoxCookies.ndusOf("ndus=" + "a".repeat(600)))
    }

    @org.junit.Test fun cookieJembatanBerdomainRoot() {
        org.junit.Assert.assertEquals("ndus=abc; Domain=.1024terabox.com; Path=/; Secure", TeraBoxCookies.bridgeCookie("abc", "1024terabox.com"))
    }
}

/** v0.36.565: M2+M14 cookie hanya keluarga TeraBox, resmi menang, snapshot whitelist. */
class TeraBoxCookieGuardTest {
    @org.junit.Test fun rootKeluargaDanAsing() {
        assertEquals("1024tera.com", TeraBoxCookies.rootOf("dm-d.1024tera.com"))
        assertEquals("terabox.com", TeraBoxCookies.rootOf("WWW.TERABOX.COM."))
        assertNull(TeraBoxCookies.rootOf("terabox.com.evil.example"))
        assertNull(TeraBoxCookies.rootOf("evilterabox.com"))
    }

    @org.junit.Test fun urlKeluargaHanyaHttpsHostKeluarga() {
        assertTrue(TeraBoxCookies.isFamilyUrl("https://dm-d.1024tera.com/file?x=1"))
        assertTrue(TeraBoxCookies.isFamilyUrl("https://user@www.terabox.com:443/x"))
        assertFalse(TeraBoxCookies.isFamilyUrl("https://penyerang.example/x"))
        assertFalse(TeraBoxCookies.isFamilyUrl("http://dm-d.1024tera.com/file"))
        assertFalse(TeraBoxCookies.isFamilyUrl("https://terabox.com@penyerang.example/x"))
        // garis miring terbalik mengakhiri host di OkHttp dan WebView
        assertFalse(TeraBoxCookies.isFamilyUrl("https://penyerang.example\\.terabox.com/x"))
        assertFalse(TeraBoxCookies.isFamilyUrl("https://penyerang.example\\@terabox.com/x"))
        assertFalse(TeraBoxCookies.isFamilyUrl(null))
    }

    @org.junit.Test fun gabunganResmiMenangHalamanTerakhirMengisi() {
        assertEquals(
            "ndus=resmi; lang=id; verify=baru",
            TeraBoxCookies.merge(listOf("ndus=resmi; lang=id", "ndus=palsu; verify=baru", null, "")),
        )
    }

    @org.junit.Test fun urutanResmiDmMenangHalamanTerakhirMengisi() {
        // urutan lama: dm.1024tera.com menang atas terabox.com, halaman terakhir hanya mengisi nama baru
        assertEquals("https://dm.1024tera.com", TeraBoxCookies.OFFICIAL_PRIORITY.first())
        assertEquals("https://www.terabox.com", TeraBoxCookies.OFFICIAL_PRIORITY.last())
        assertEquals(
            "ndus=baru; csrfToken=baru; verify=halaman",
            TeraBoxCookies.merge(listOf("ndus=baru; csrfToken=baru", "ndus=lama; csrfToken=lama", "ndus=halaman; verify=halaman")),
        )
    }

    @org.junit.Test fun duplikatSatuRawTerbaruMenangKosongTidakMemblokir() {
        // duplikat dalam satu raw: terakhir yang berlaku; kosong dilewati, sumber berikutnya mengisi
        org.junit.Assert.assertEquals(
            "ndus=baru; csrfToken=isi",
            TeraBoxCookies.merge(listOf("ndus=lama; ndus=baru; csrfToken=", "ndus=halaman; csrfToken=isi")),
        )
        org.junit.Assert.assertEquals("baru", TeraBoxCookies.ndusOf("ndus=lama; ndus=; ndus=baru"))
        org.junit.Assert.assertEquals("lama", TeraBoxCookies.ndusOf("ndus=lama; ndus="))
    }

    @org.junit.Test fun requireTeraBoxHanyaHttpsKeluarga() {
        app.dumulbungkus.extract.TeraBoxExtractor.requireTeraBox("https://dm.1024tera.com/share/list")
        for (u in listOf("http://dm.1024tera.com/share/list", "https://penyerang.example/x", "https://terabox.com@penyerang.example/x")) {
            try {
                app.dumulbungkus.extract.TeraBoxExtractor.requireTeraBox(u)
                org.junit.Assert.fail("harus ditolak: $u")
            } catch (e: java.io.IOException) {
                // ditolak sebelum cookie dikirim
            }
        }
    }

    @org.junit.Test fun dlinkAsingTanpaCookieKeluargaDenganCookie() {
        val ex = app.dumulbungkus.extract.TeraBoxExtractor(cookieProvider = { "ndus=rahasia" })
        fun file(dlink: String) = app.dumulbungkus.core.RemoteFile("/a.zip", "a.zip", 1L, dlink)
        var probeHeaders: Map<String, String>? = null
        val probe = app.dumulbungkus.core.HeadProbe { _, h -> probeHeaders = h; null }
        val asing = ex.resolveDownload(file("https://penyerang.example/a.zip"), probe).single()
        assertTrue(asing.headers.isEmpty())
        assertTrue(probeHeaders.orEmpty().isEmpty())
        val http = ex.resolveDownload(file("http://dm-d.1024tera.com/a.zip"), probe).single()
        assertTrue(http.headers.isEmpty())
        val keluarga = ex.resolveDownload(file("https://dm-d.1024tera.com/a.zip"), probe).single()
        assertEquals("ndus=rahasia", keluarga.headers["Cookie"])
        assertEquals("ndus=rahasia", probeHeaders?.get("Cookie"))
    }
}
