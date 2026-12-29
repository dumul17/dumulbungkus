package app.dumulbungkus

import app.dumulbungkus.download.PartNames
import app.dumulbungkus.download.SafFinal
import app.dumulbungkus.download.ZipTargets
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

    @Test fun longgarHanyaDiPenyimpananBersama() {
        fun berkas(nama: String, authority: String?) = PartNames.cariBerkas(listOf("Video.mp4"), nama, authority) { it }
        assertEquals("Video.mp4", berkas("video.mp4", "com.android.externalstorage.documents"))
        assertNull(berkas("video.mp4", "com.termux.documents"))
        assertNull(berkas("video.mp4", null))
        assertEquals("Video.mp4", berkas("Video.mp4", "com.termux.documents"))
    }

    @Test fun kandidatZipTanpaBedaHurufPersisDulu() {
        fun urut(vararg isi: String) = ZipTargets.urutKandidat(isi.toList(), "share.zip") { it }
        assertEquals(listOf("Share.zip"), urut("Share.zip", "lain.zip", "share (lengkap).zip"))
        assertEquals(
            listOf("share.zip", "SHARE.ZIP", "share (1).zip", "Share (2).zip"),
            urut("Share (2).zip", "SHARE.ZIP", "share (1).zip", "share.zip"),
        )
    }

    /** Pencari berkas orang harus lewat gerbang authority; satu-satunya cariNama langsung = penyisihan .part kembar. */
    @Test fun pencarianBerkasLewatGerbangAuthority() {
        val sink = AkarSumber.berkas("download/FolderSink.kt").readText()
        val probe = AkarSumber.berkas("download/TargetProbe.kt").readText()
        assertEquals(1, sink.split("PartNames.cariNama(").size - 1)
        assertTrue("PartNames.cariBerkas(" in sink)
        assertFalse("PartNames.cariNama(" in probe)
        assertTrue("PartNames.cariBerkas(" in probe)
    }

    /** Zip baru di folder tersimpan selalu lewat nama bebas; nama mentah hanya saat tidak ada kandidat sama sekali. */
    @Test fun zipGabunganTidakMemakaiNamaMentah() {
        val flow = AkarSumber.berkas("download/AutoZipFlow.kt").readText()
        assertFalse("createFile(\"application/zip\", retryZipName(" in flow)
        assertTrue("probe.freeZipName(dir, retryZipName(usable.uri))" in flow)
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
