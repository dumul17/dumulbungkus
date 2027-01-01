package app.dumulbungkus

import app.dumulbungkus.download.NamaPenyimpanan
import app.dumulbungkus.download.SafFinal
import app.dumulbungkus.download.ZipTargets
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** v0.36.738: nama yang beda huruf saja adalah berkas yang sama di penyimpanan bersama. */
class NamaTanpaBedaHurufTest {
    private val bersama = NamaPenyimpanan("com.android.externalstorage.documents")
    private val peka = NamaPenyimpanan("com.termux.documents")
    private fun cari(n: NamaPenyimpanan, isi: List<String>, nama: String) = n.cari(isi, nama) { it }

    @Test fun persisDuluBaruBedaHurufYangTunggal() {
        assertEquals("video.mp4", cari(bersama, listOf("Video.mp4", "video.mp4"), "video.mp4"))
        assertEquals("Video.mp4.part", cari(bersama, listOf("Video.mp4.part"), "video.mp4.part"))
        assertNull(cari(bersama, listOf("Video.mp4", "VIDEO.mp4"), "video.mp4"))
        assertNull(cari(bersama, listOf("lain.mp4"), "video.mp4"))
    }

    @Test fun kembaranGandaTerpakai() {
        assertTrue(bersama.terpakai(listOf("Film.mp4", "film.mp4"), "FILM.mp4"))
        assertFalse(peka.terpakai(listOf("Film.mp4", "film.mp4"), "FILM.mp4"))
        assertFalse(SafFinal.finalBebas(listOf("Film.mp4", "film.mp4"), "FILM.mp4", "com.android.externalstorage.documents"))
        assertTrue(SafFinal.finalBebas(listOf("Film.mp4", "film.mp4"), "FILM.mp4", "com.termux.documents"))
    }

    @Test fun finalBebasSesudahSatuFileLamaMinggir() {
        val bersama = "com.android.externalstorage.documents"
        assertTrue(SafFinal.finalBebasSesudahMinggir(listOf("Film.mp4"), "Film.mp4", "Film.mp4", bersama))
        assertTrue(SafFinal.finalBebasSesudahMinggir(listOf("film.mp4"), "Film.mp4", "film.mp4", bersama))
        assertFalse(SafFinal.finalBebasSesudahMinggir(listOf("Film.mp4", "film.mp4"), "Film.mp4", "Film.mp4", bersama))
        assertFalse(SafFinal.finalBebasSesudahMinggir(listOf("Film.mp4", "Film.mp4"), "Film.mp4", "Film.mp4", bersama))
        assertTrue(SafFinal.finalBebasSesudahMinggir(listOf("Film.mp4", "film.mp4"), "Film.mp4", "Film.mp4", "com.termux.documents"))
        assertFalse(SafFinal.finalBebasSesudahMinggir(null, "Film.mp4", "Film.mp4", bersama))
    }

    @Test fun namaFinalSimpanMenghormatiBedaHuruf() {
        assertEquals("video (2).mp4", SafFinal.freeFinalName("video.mp4", setOf("Video.mp4")))
        assertEquals("video (2).mp4", SafFinal.freeFinalName("video.mp4", setOf("VIDEO.MP4.PART")))
    }

    @Test fun penyediaPekaHurufHarusPersis() {
        assertNull(cari(peka, listOf("Video.mp4"), "video.mp4"))
        assertNull(cari(peka, listOf("Video.mp4.part"), "video.mp4.part"))
        assertNull(cari(NamaPenyimpanan(null), listOf("Video.mp4"), "video.mp4"))
        assertEquals("Video.mp4", cari(peka, listOf("Video.mp4"), "Video.mp4"))
        val folder = mapOf("Film" to true)
        assertNull(peka.cariFolder(folder, "film") { it })
        assertEquals(true, bersama.cariFolder(folder, "film") { it })
    }

    @Test fun kandidatZipTanpaBedaHurufPersisDulu() {
        fun urut(vararg isi: String) = ZipTargets.urutKandidat(isi.toList(), "share.zip") { it }
        assertEquals(listOf("Share.zip"), urut("Share.zip", "lain.zip", "share (lengkap).zip"))
        assertEquals(
            listOf("share.zip", "SHARE.ZIP", "share (1).zip", "Share (2).zip"),
            urut("Share (2).zip", "SHARE.ZIP", "share (1).zip", "share.zip"),
        )
    }

    /**
     * Pagar seluruh `download/`: tiap pencocokan longgar atau pencarian nama dihitung per berkas. Angka berubah = ada
     * aturan nama baru di luar [NamaPenyimpanan]: pakai kelas itu, atau kalau memang sah, ubah angkanya dengan sadar.
     */
    @Test fun tidakAdaAturanNamaBaruDiLuarPemiliknya() {
        val pola = Regex("""ignoreCase\s*=\s*true|IGNORE_CASE|equalsIgnoreCase|findFile\(|lowercase\(\)""")
        val nyata = AkarSumber.kt("download").associate { f ->
            val kode = f.readLines().filterNot { val t = it.trim(); t.startsWith("*") || t.startsWith("//") || t.startsWith("/*") }
            f.name to kode.sumOf { pola.findAll(it).count() }
        }.filterValues { it > 0 }
        assertEquals(IZIN.toSortedMap(), nyata.toSortedMap())
    }

    /** Tab ditahan: GET dan POST memakai satu pintu host halaman kini. */
    @Test fun tabDitahanSatuPintuHost() {
        val a = AkarSumber.berkas("browser/BrowserActivity.kt").readText()
        assertEquals(2, a.split("val pageHostLatar = heldPageHost(openerTab)").size - 1)
        assertTrue("heldWebs.of(it) }?.urlLolos = url" in a)
    }

    /** Zip baru di folder tersimpan selalu lewat nama bebas; nama mentah hanya saat tidak ada kandidat sama sekali. */
    @Test fun zipGabunganTidakMemakaiNamaMentah() {
        val flow = AkarSumber.berkas("download/AutoZipFlow.kt").readText()
        assertFalse("createFile(\"application/zip\", retryZipName(" in flow)
        assertTrue("probe.freeZipName(home, retryZipName(usable.uri))" in flow)
    }

    /** Pagar semua pintu: cek "nama sudah dipakai" tidak boleh kembali ke findFile persis. */
    @Test fun tidakAdaLagiCekNamaPersis() {
        val sink = AkarSumber.berkas("download/FolderSink.kt").readText()
        assertFalse("kembaranFolder" in sink)
        assertFalse("findFile(candidate)" in sink)
        assertFalse("findFile(parts.last())" in sink)
        assertFalse("findFile(finalName)" in sink)
        assertFalse("findFile(it) != null" in AkarSumber.berkas("download/TargetProbe.kt").readText())
        assertFalse("findFile(name) == null" in AkarSumber.berkas("download/AutoZipFlow.kt").readText())
        assertTrue("safPath(n).lowercase()" in AkarSumber.berkas("download/ZipNames.kt").readText())
    }

    private companion object {
        val IZIN = mapOf(
            "BeginGate.kt" to 1,
            "ErrorMessages.kt" to 1,
            "FolderLedger.kt" to 3,
            "FolderRemux.kt" to 6,
            "FolderSink.kt" to 11,
            "HlsTransport.kt" to 1,
            "Integrity.kt" to 3,
            "NamaPenyimpanan.kt" to 3,
            "PartNames.kt" to 10,
            "QueueDedup.kt" to 6,
            "ResumeCheck.kt" to 2,
            "SafFinal.kt" to 4,
            "SequentialTransport.kt" to 1,
            "TargetProbe.kt" to 3,
            "ZipDownloader.kt" to 3,
            "ZipNames.kt" to 7,
            "ZipTargets.kt" to 4,
        )
    }
}
