package app.dumulbungkus

import app.dumulbungkus.download.PartIdentity
import app.dumulbungkus.download.PartNames
import app.dumulbungkus.download.SafFinal
import app.dumulbungkus.ui.freePasteName
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.36.736: pagar empat Medium sweep v735. Keempatnya lolos sebelumnya karena jalur
 * kembarnya tidak dipagari, jadi pagar di sini memindai seluruh sumber, bukan satu baris.
 */
class SweepMedium735Test {
    private fun baca(jalur: String) = AkarSumber.berkas(jalur).readText()

    /** Berkas (jalur relatif) yang punya baris kode cocok [pola]; baris komentar dilewati. */
    private fun pemakai(pola: Regex): List<String> = AkarSumber.semuaBerkas().filter { b ->
        b.file.readLines().any { val t = it.trim(); !t.startsWith("//") && !t.startsWith("*") && !t.startsWith("/*") && pola.containsMatchIn(t) }
    }.map { it.jalur }

    /** v0.36.769: rename final hanya kalau daftar terbaca dan nama belum dipakai. */
    @Test fun renameFinalHanyaKeNamaYangTerbuktiBebas() {
        val bersama = "com.android.externalstorage.documents"
        assertTrue(SafFinal.finalBebas(listOf("a.mp4.part"), "a.mp4", bersama))
        assertFalse(SafFinal.finalBebas(listOf("a.mp4"), "a.mp4", bersama))
        assertFalse(SafFinal.finalBebas(listOf("A.MP4"), "a.mp4", bersama))
        assertTrue(SafFinal.finalBebas(listOf("A.MP4"), "a.mp4", "com.termux.documents"))
        assertFalse("daftar gagal dibaca", SafFinal.finalBebas(null, "a.mp4", bersama))
    }

    // M1
    @Test fun hanyaFileYangSamaBolehDihapus() {
        val sisaA = PartIdentity.Id("L", "/a/x", 100L)
        assertTrue(PartIdentity.milikFileIni(sisaA, PartIdentity.Id("L", "/a/x", 100L)))
        assertFalse(PartIdentity.milikFileIni(sisaA, PartIdentity.Id("L", "/b/x", 100L)))
        assertFalse(PartIdentity.milikFileIni(sisaA, PartIdentity.Id("L", "/a/x", 200L)))
        assertFalse(PartIdentity.milikFileIni(sisaA, PartIdentity.Id("M", "/a/x", 100L)))
        assertFalse(PartIdentity.milikFileIni(null, PartIdentity.Id("L", "/a/x", 100L)))
        assertFalse(PartIdentity.milikFileIni(sisaA, null))
    }

    // M2
    @Test fun antreanTemuanMemakaiHalamanTemuan() {
        val src = baca("browser/sniff/HitDownloads.kt")
        assertTrue("val halaman = h.halaman.ifEmpty { asalUrl }" in src)
        assertTrue("page.headersFor(h.url, h.referer.ifEmpty { halaman }, halaman)" in src)
    }

    // M3
    @Test fun cekRuangTidakMembukaModeTulis() {
        val src = baca("download/TargetProbe.kt")
        assertFalse(Regex("""openFileDescriptor\([^)]*"[rw]*w[at]*"""").containsMatchIn(src))
        assertTrue("\".dumulbungkus-probe-\" + UUID.randomUUID()" in src)
    }

    // M4
    @Test fun sisaUnduhanMemesanNamaFinal() {
        for (sisa in listOf("v.mp4.part", "v.mp4.ppart", "v.mp4.p.part", "V.MP4.PART")) {
            val used = setOf(sisa.lowercase())
            assertTrue(sisa, PartNames.dipakai("v.mp4", used))
            assertEquals(sisa, "v (1).mp4", freePasteName("v.mp4", used))
        }
        assertFalse(PartNames.dipakai("v (1).mp4", setOf("v.mp4.part")))
        assertEquals("v (2).mp4", freePasteName("v.mp4", setOf("v.mp4", "v (1).mp4.part")))
    }

    @Test fun semuaPemilihNamaLewatGerbangYangSama() {
        assertTrue("PartNames.dipakai(it, used)" in baca("ui/BerkasConvert.kt"))
        assertTrue("PartNames.dipakai(it, used)" in baca("download/FolderRemux.kt"))
        assertTrue("PartNames.dipakai(it, usedLower)" in baca("ui/BerkasClip.kt"))
    }

    /** Penulis `.part` baru harus sengaja didaftarkan di sini, sesudah nama finalnya dipastikan bebas. */
    @Test fun daftarPenulisPartDikunci() {
        assertEquals(
            listOf("browser/sniff/SaveFolder.kt", "download/FolderRemux.kt", "ui/BerkasClip.kt", "ui/BerkasConvert.kt"),
            pemakai(Regex("""SafFinal\.partName\(""")),
        )
    }
}
