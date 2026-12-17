package app.dumulbungkus.ui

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
    }

    @Test fun namaJadiDariPartYangDisisihkan() {
        assertEquals(listOf("a (lama).mp4", "a.mp4"), finalNamesFor(part("a (lama).mp4.part")))
        assertEquals(listOf("a (lama 2).mp4", "a.mp4"), finalNamesFor(part("a (lama 2).mp4.part")))
    }

    @Test fun namaJadiTanpaEkstensi() {
        assertEquals(listOf("a (lama)", "a"), finalNamesFor(part("a (lama).part")))
    }

    private fun src(): String {
        val d = listOf("src/main/java/app/dumulbungkus/ui", "app/src/main/java/app/dumulbungkus/ui").map { File(it) }.firstOrNull { it.isDirectory }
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
        val d = listOf("src/main/java/app/dumulbungkus/ui", "app/src/main/java/app/dumulbungkus/ui").map { File(it) }.first { it.isDirectory }
        val screen = File(d, "BerkasScreen.kt").readText()
        for (n in listOf("fun recFor(", "fun recStrict(", "fun findSisa(", "fun findSisaPart(", "fun partCandidates(", "fun SisaBar(")) {
            assertFalse(n, n in screen)
        }
    }
}
