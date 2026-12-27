package app.dumulbungkus.ui

import app.dumulbungkus.AkarSumber
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.36.328: karakterisasi pencocokan catatan dan deteksi sisa Berkas (bedah BerkasScreen batch 7). Nama file jadi
 * diuji langsung; sisanya butuh SAF/Uri, jadi pagar sumber untuk beda `recFor` (longgar) vs `recStrict` (ketat).
 */
class BerkasSisaTest {
    private fun part(name: String) = Entry("id", name, "application/octet-stream", 1L, 0L, 0)

    @Test fun namaJadiDariPartBiasa() {
        assertEquals(listOf("a.mp4"), finalNamesFor(part("a.mp4.part")))
        assertEquals(listOf("a.mp4"), finalNamesFor(part("a.mp4.ppart")))
        // warisan .p.part ambigu: part normal a.p atau part privat lama a
        assertEquals(listOf("a.p", "a"), finalNamesFor(part("a.p.part")))
    }

    @Test fun namaJadiDariPartYangDisisihkan() {
        assertEquals(listOf("a (lama).mp4", "a.mp4"), finalNamesFor(part("a (lama).mp4.part")))
        assertEquals(listOf("a (lama 2).mp4", "a.mp4"), finalNamesFor(part("a (lama 2).mp4.part")))
    }

    @Test fun namaJadiTanpaEkstensi() {
        assertEquals(listOf("a (lama)", "a"), finalNamesFor(part("a (lama).part")))
    }

    /** v0.36.589: .part penyisihan (lama) dikenali beserta file jadi saudaranya, termasuk remux; varian bernomor tidak diakui. */
    @Test fun namaSisaDariPartPenyisihan() {
        assertEquals(
            listOf("a (lama).mp4", "a.mp4"),
            asideSisaNames(part("a (lama).mp4.part")),
        )
        assertTrue("a.mp4" in asideSisaNames(part("a (lama 2).mp4.part")))
        val hls = asideSisaNames(part("film (lama).ts.part"))
        assertTrue("film.ts" in hls && "film.mp4" in hls)
        assertFalse("film (1).mp4" in hls || "film (2).mp4" in hls)
        assertFalse("film.m4a" in hls)
        assertTrue("a" in asideSisaNames(part("a (lama).part")))
        assertEquals(listOf("a (lama).mp4", "a.mp4"), asideSisaNames(part("a (lama).mp4.ppart")))
        assertTrue("a.mp4" in asideSisaNames(part("a (lama).mp4.p.part")))
        assertTrue("a.b.mp4" in asideSisaNames(part("a.b (lama).ts.part")))
    }

    /** v0.36.589: yang bukan .part penyisihan tidak pernah ikut chip Sisa lewat jalur nama. */
    @Test fun bukanPartPenyisihanTidakIkut() {
        // file final (lama) tanpa .part: bisa salinan penyelamatan satu-satunya
        assertTrue(asideSisaNames(part("foto (lama).jpg")).isEmpty())
        assertTrue(asideSisaNames(part("foto (lama 2).jpg")).isEmpty())
        // .part biasa: bahan Lanjutkan, hanya uji awalan isi yang boleh menilainya
        assertTrue(asideSisaNames(part("a.mp4.part")).isEmpty())
        // mirip tapi bukan pola FolderSink
        assertTrue(asideSisaNames(part("a(lama).mp4.part")).isEmpty())
        assertTrue(asideSisaNames(part("keluarga (lama besar).mp4.part")).isEmpty())
        assertTrue(asideSisaNames(part("cerita (lama-lama).txt.part")).isEmpty())
        assertTrue(asideSisaNames(part("a (LAMA).mp4.part")).isEmpty())
        assertTrue(asideSisaNames(part("a (lama 1).mp4.part")).isEmpty())
        assertTrue(asideSisaNames(part("a (lama 0).mp4.part")).isEmpty())
        assertTrue(asideSisaNames(part("a (lama).mp4.part.bak")).isEmpty())
    }

    /** v0.36.589: nama saja tidak cukup; file jadi saudara harus berisi dan tidak lebih tua dari `.part`. */
    @Test fun partPenyisihanButuhFileJadiSaudaraLebihBaru() {
        val p = Entry("p", "a (lama).mp4.part", "", 10L, 100L, 0)
        fun jadi(size: Long, modified: Long) = mapOf("a.mp4" to Entry("f", "a.mp4", "", size, modified, 0))
        assertTrue(hasNewerSibling(p, jadi(5L, 200L)))
        assertFalse(hasNewerSibling(p, jadi(5L, 50L)))
        assertFalse(hasNewerSibling(p, jadi(0L, 200L)))
        assertFalse(hasNewerSibling(p, emptyMap()))
        // varian bernomor yang lebih baru bukan bukti: bisa file lain dari browser/salin manual
        assertFalse(hasNewerSibling(p, mapOf("a (1).mp4" to Entry("f", "a (1).mp4", "", 5L, 200L, 0))))
        assertFalse(hasNewerSibling(p, mapOf("a (2).mp4" to Entry("f", "a (2).mp4", "", 5L, 200L, 0))))
        assertFalse(hasNewerSibling(Entry("p", "a (lama).mp4.part", "", 10L, 0L, 0), jadi(5L, 200L)))
        val f = fn(src(), "internal suspend fun findSisaPart(")
        assertTrue("hasNewerSibling(e, files)" in f)
        assertTrue("if (folderBusy) return emptyList()" in f)
    }

    private fun src(): String {
        val d = AkarSumber.folderOrNull("ui")
        return File(checkNotNull(d) { "sumber tidak ketemu dari ${File(".").absolutePath}" }, "BerkasSisa.kt").readText()
    }

    private fun fn(text: String, sig: String): String {
        val i = text.indexOf(sig)
        assertTrue("tidak ketemu: $sig", i >= 0)
        return text.substring(i, text.indexOf("\n}\n", i))
    }

    /** Keputusan Sisa berujung menghapus file: tidak boleh menebak lewat nama zip. */
    @Test fun recStrictTidakMenebakLewatNamaZip() {
        val strict = fn(src(), "private fun recStrict(")
        assertFalse("zipName" in strict)
        assertTrue("it.zipUri == uri" in strict)
        assertTrue("DocumentsContract.getDocumentId(u) == e.docId" in strict)
    }

    @Test fun recForLonggarBolehMenebakLewatNamaZip() {
        val loose = fn(src(), "internal fun recFor(")
        assertTrue("it.zipName.isNotEmpty() && it.zipName == e.name" in loose)
    }

    @Test fun findSisaMemakaiRecStrictBukanRecFor() {
        val f = fn(src(), "internal suspend fun findSisa(")
        assertTrue("recStrict(tree, e, sessions)" in f)
        assertFalse("recFor(" in f)
    }

    @Test fun layarTidakMemilikiLagiBagianSisa() {
        val d = AkarSumber.folder("ui")
        val screen = File(d, "BerkasScreen.kt").readText()
        for (n in listOf("fun recFor(", "fun recStrict(", "fun findSisa(", "fun findSisaPart(", "fun partCandidates(", "fun SisaBar(")) {
            assertFalse(n, n in screen)
        }
    }
}
