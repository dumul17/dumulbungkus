package app.dumulbungkus.extract

import app.dumulbungkus.core.DriveLinks
import app.dumulbungkus.core.HeadProbe
import app.dumulbungkus.core.RemoteFile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** v0.36.647: Drive privat memakai cookie browser mini, tanpa Drive API/OAuth. */
class DriveExtractorTest {
    @Test fun cookieHanyaHttpsHostDrivePersis() {
        assertTrue(DriveLinks.cookieAllowed("https://drive.google.com/embeddedfolderview?id=abc"))
        assertTrue(DriveLinks.cookieAllowed("https://drive.usercontent.google.com/download?id=abc"))
        assertTrue(DriveLinks.cookieAllowed("https://docs.google.com/file/d/abc"))
        assertFalse(DriveLinks.cookieAllowed("http://drive.google.com/embeddedfolderview?id=abc"))
        assertFalse(DriveLinks.cookieAllowed("https://drive.google.com.evil.example/embeddedfolderview?id=abc"))
        assertFalse(DriveLinks.cookieAllowed("https://evil.drive.google.com/embeddedfolderview?id=abc"))
        assertFalse(DriveLinks.cookieAllowed("https://drive.google.com@evil.example/embeddedfolderview?id=abc"))
        assertFalse(DriveLinks.cookieAllowed("https://accounts.google.com/"))
        assertFalse(DriveLinks.cookieAllowed("https://drive.google.com./embeddedfolderview?id=abc"))
        assertFalse(DriveLinks.cookieAllowed("https://drive.google.com:443/embeddedfolderview?id=abc"))
    }

    @Test fun googleHostDinormalisasiBuatSaring() {
        assertTrue(DriveLinks.googleHost("https://drive.google.com./x"))
        assertTrue(DriveLinks.googleHost("https://accounts.google.com/"))
        assertTrue(DriveLinks.googleHost("https://user@drive.google.com:443/x"))
        assertTrue(DriveLinks.googleHost("http://google.com/"))
        assertFalse(DriveLinks.googleHost("https://drive.google.com.evil.example/x"))
        assertFalse(DriveLinks.googleHost("https://evilgoogle.com/x"))
        assertFalse(DriveLinks.googleHost("https://drive.google.com@evil.example/x"))
        assertFalse(DriveLinks.googleHost("bukan url"))
    }

    @Test fun unduhanMembawaCookieBrowserKeDuaAlamatDrive() {
        val seen = mutableListOf<String>()
        val extractor = DriveExtractor(cookieFor = { url -> seen += url; "SID=rahasia" })
        val file = RemoteFile(
            path = "/a.bin",
            name = "a.bin",
            size = 1L,
            dlink = DriveLinks.downloadUrl("1234567890abcdef"),
            source = "drive",
        )
        val sources = extractor.resolveDownload(file, HeadProbe { _, _ -> null })
        assertEquals(listOf("drive", "drive-uc"), sources.map { it.tag })
        assertTrue(sources.all { it.headers["Cookie"] == "SID=rahasia" })
        assertEquals(sources.map { it.url }, seen)
    }

    @Test fun dlinkApiLamaDiterjemahkanTanpaCookieKeGoogleapis() {
        val extractor = DriveExtractor(cookieFor = { "SID=rahasia" })
        val file = RemoteFile(
            path = "/a.bin", name = "a.bin", size = 1L,
            dlink = "https://www.googleapis.com/drive/v3/files/1234567890abcdef?alt=media#rk=kunci",
            source = "drive",
        )
        val sources = extractor.resolveDownload(file, HeadProbe { _, _ -> null })
        assertEquals(DriveLinks.downloadUrl("1234567890abcdef", "kunci"), sources[0].url)
        assertTrue(sources.none { "googleapis.com" in it.url })
        assertTrue(sources.all { it.headers["Cookie"] == "SID=rahasia" })
    }
}
