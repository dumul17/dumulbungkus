package app.dumulbungkus.download

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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

    @Test
    fun homeDocumentIdIsDocumentsOnPrimary() {
        assertEquals(
            "/storage/emulated/0/Documents/Bungkus/video.mp4",
            SafFinal.scanPath(external, "home:Bungkus/video.mp4", "/storage/emulated/0"),
        )
        assertNull(SafFinal.scanPath(external, "home:../rahasia.mp4", "/storage/emulated/0"))
    }

    @Test
    fun extensionMimeBeatsProviderOctetStream() {
        assertEquals(
            "video/mp2t",
            SafFinal.plan(external, "primary:Download/video.ts", "video.ts", null, "/storage/emulated/0", "application/octet-stream").mime,
        )
        assertEquals(
            "audio/mp4",
            SafFinal.plan(external, "primary:Download/suara.m4a", "suara.m4a", null, "/storage/emulated/0", "application/octet-stream").mime,
        )
        assertEquals(
            "application/octet-stream",
            SafFinal.plan(external, "primary:Download/data.bin", "data.bin", null, "/storage/emulated/0", "application/octet-stream").mime,
        )
    }

    @Test
    fun oldNamePathStaysInSameFolder() {
        assertEquals(
            "/storage/emulated/0/Download/video.dash",
            SafFinal.oldPath("/storage/emulated/0/Download/video.mp4", "video.dash"),
        )
        assertNull(SafFinal.oldPath("/storage/emulated/0/Download/video.mp4", "video.mp4"))
        assertNull(SafFinal.oldPath("/storage/emulated/0/Download/video.mp4", "../video.dash"))
        assertNull(SafFinal.oldPath(null, "video.dash"))
    }

    @Test
    fun namaSementaraBerakhiranPartDanTanpaMime() {
        assertEquals("video (2).mp4.part", SafFinal.partName("video (2).mp4"))
        // v0.36.681: part penyamaran .ppart, tidak alias part normal mana pun
        assertEquals("video (2).mp4.ppart", SafFinal.partName("video (2).mp4", private = true))
        assertEquals("video.p.mp4.part", SafFinal.partName("video.p.mp4"))
        assertNull(SafFinal.mimeOf(SafFinal.partName("video.mp4")))
    }

    @Test
    fun hanyaZipTerbuktiNolByteYangBolehDibuang() {
        assertTrue(SafFinal.discardableEmpty(0L))
        assertFalse(SafFinal.discardableEmpty(1L))
        assertFalse(SafFinal.discardableEmpty(null))
    }

    @Test
    fun namaFinalDanPartSamaSamaHarusBebas() {
        assertEquals("video.mp4", SafFinal.freeFinalName("video.mp4", emptySet()))
        assertEquals("video (2).mp4", SafFinal.freeFinalName("video.mp4", setOf("video.mp4")))
        assertEquals("video (2).mp4", SafFinal.freeFinalName("video.mp4", setOf("video.mp4.part")))
        assertEquals("video (2).mp4", SafFinal.freeFinalName("video.mp4", setOf("video.mp4.ppart")))
        assertEquals("video (2).mp4", SafFinal.freeFinalName("video.mp4", setOf("video.mp4.p.part")))
        assertEquals("video (3).mp4", SafFinal.freeFinalName("video.mp4", setOf("video.mp4", "video (2).mp4.part")))
        assertEquals(".hidden (2)", SafFinal.freeFinalName(".hidden", setOf(".hidden")))
        // v0.36.662: nama final bentuk sisa disaring sebelum dicari bebasnya
        assertEquals("x.ppart (berkas)", SafFinal.freeFinalName("x.ppart", emptySet()))
        assertEquals("x.part (berkas)", SafFinal.freeFinalName("x.part", emptySet()))
        assertTrue(SafFinal.writtenSizeOk(10L, 10L))
        assertTrue(SafFinal.writtenSizeOk(10L, null))
        assertFalse(SafFinal.writtenSizeOk(10L, 9L))
    }

    @Test
    fun anakTanpaNamaBerartiDaftarTidakTerbaca() {
        assertNull(SafFinal.namaUtuh(listOf(null)))
        assertNull(SafFinal.namaUtuh(listOf("a", null)))
        assertTrue(SafFinal.namaUtuh(emptyList())!!.isEmpty())
        assertTrue(SafFinal.namaUtuh(listOf("a")) == listOf("a"))
    }
}
