package app.dumulbungkus

import app.dumulbungkus.download.PartNames
import app.dumulbungkus.download.SafFinal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** v0.36.738: nama yang beda huruf saja adalah berkas yang sama di penyimpanan bersama. */
class NamaTanpaBedaHurufTest {
    private fun cari(isi: List<String>, nama: String) = PartNames.cariNama(isi, nama) { it }

    @Test fun persisDuluBaruBedaHurufYangTunggal() {
        assertEquals("video.mp4", cari(listOf("Video.mp4", "video.mp4"), "video.mp4"))
        assertEquals("Video.mp4.part", cari(listOf("Video.mp4.part"), "video.mp4.part"))
        assertNull(cari(listOf("Video.mp4", "VIDEO.mp4"), "video.mp4")) // penyedia peka huruf: jangan menebak
        assertNull(cari(listOf("lain.mp4"), "video.mp4"))
    }

    @Test fun namaFinalSimpanMenghormatiBedaHuruf() {
        assertEquals("video (2).mp4", SafFinal.freeFinalName("video.mp4", setOf("Video.mp4")))
        assertEquals("video (2).mp4", SafFinal.freeFinalName("video.mp4", setOf("VIDEO.MP4.PART")))
    }

    /** Pagar semua pintu: cek "nama sudah dipakai" tidak boleh kembali ke findFile persis. */
    @Test fun tidakAdaLagiCekNamaPersis() {
        val sink = AkarSumber.berkas("download/FolderSink.kt").readText()
        assertFalse("findFile(candidate)" in sink)
        assertFalse("findFile(parts.last())" in sink)
        assertFalse("findFile(finalName)" in sink)
        assertFalse("findFile(it) != null" in AkarSumber.berkas("download/TargetProbe.kt").readText())
        assertFalse("findFile(name) == null" in AkarSumber.berkas("download/AutoZipFlow.kt").readText())
        assertTrue("safPath(n).lowercase()" in AkarSumber.berkas("download/ZipNames.kt").readText())
    }
}
