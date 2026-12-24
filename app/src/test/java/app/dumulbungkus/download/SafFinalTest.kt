package app.dumulbungkus.download

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** v0.36.582: rencana pengumuman berkas final SAF (path scan aman + mime final). */
class SafFinalTest {

    private val external = "com.android.externalstorage.documents"

    @Test
    fun primaryDocumentIdBecomesScanPath() {
        val plan = SafFinal.plan(external, "primary:Download/video (720p).mp4", "video (720p).mp4", null, "/storage/emulated/0")
        assertEquals("/storage/emulated/0/Download/video (720p).mp4", plan.scanPath)
        assertEquals("video/mp4", plan.mime)
    }

    @Test
    fun secondaryVolumeAndZipMime() {
        val plan = SafFinal.plan(external, "1234-ABCD:Bungkus/hasil (lengkap).zip", "hasil (lengkap).zip", null, "/storage/emulated/0")
        assertEquals("/storage/1234-ABCD/Bungkus/hasil (lengkap).zip", plan.scanPath)
        assertEquals("application/zip", plan.mime)
    }

    @Test
    fun unsafeOrForeignDocumentIdIsNeverGuessed() {
        assertNull(SafFinal.scanPath(external, "primary:Download/../rahasia.mp4", "/storage/emulated/0"))
        assertNull(SafFinal.scanPath(external, "primary:/Download/video.mp4", "/storage/emulated/0"))
        assertNull(SafFinal.scanPath(external, "primary:Download//video.mp4", "/storage/emulated/0"))
        assertNull(SafFinal.scanPath("com.example.provider", "primary:Download/video.mp4", "/storage/emulated/0"))
        assertNull(SafFinal.scanPath(external, null, "/storage/emulated/0"))
    }

    @Test
    fun mimeFinalBenarDanMimeEksplisitMenang() {
        assertEquals("video/mp2t", SafFinal.mimeOf("video.ts"))
        assertEquals("audio/mp4", SafFinal.mimeOf("suara.m4a"))
        assertNull(SafFinal.mimeOf("video.part"))
        assertEquals("video/mp4", SafFinal.plan(external, "primary:Download/x", "x", "video/mp4", "/storage/emulated/0").mime)
    }
}
