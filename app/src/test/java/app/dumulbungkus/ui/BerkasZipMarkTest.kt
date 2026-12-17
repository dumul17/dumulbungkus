package app.dumulbungkus.ui

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.36.329: karakterisasi penanda zip Berkas (bedah BerkasScreen batch 8). Pembacaan zip butuh fd/SAF, jadi bagian
 * murni diuji langsung dan sisanya pagar sumber (gaya CheckProgressBoundaryTest) untuk angka dan aturan yang pernah diputuskan.
 */
class BerkasZipMarkTest {
    private fun dir(): File {
        val d = listOf("src/main/java/app/dumulbungkus/ui", "app/src/main/java/app/dumulbungkus/ui").map { File(it) }.firstOrNull { it.isDirectory }
        return checkNotNull(d) { "sumber tidak ketemu dari ${File(".").absolutePath}" }
    }

    private fun mark(): String = File(dir(), "BerkasZipMark.kt").readText()

    private fun fn(text: String, sig: String): String {
        val i = text.indexOf(sig)
        assertTrue("tidak ketemu: $sig", i >= 0)
        return text.substring(i, text.indexOf("\n}\n", i))
    }

    @Test fun jenisPenandaTetap() {
        assertEquals(listOf("OK", "INCOMPLETE", "TRUNCATED", "UNCHECKED", "SISA", "SISA_PART"), Mark.values().map { it.name })
    }

    @Test fun zipMarkMembawaJumlah() {
        val m = ZipMark(Mark.INCOMPLETE, 3, 10)
        assertEquals(Mark.INCOMPLETE, m.kind)
        assertEquals(3, m.done)
        assertEquals(10, m.total)
    }

    @Test fun angkaBacaanTetap() {
        val t = mark()
        assertTrue("private const val BERKAS_MAX_CEN = 4L * 1024 * 1024" in t)
        assertTrue("private const val ZIP_BARU_MS = 15L * 60 * 1000" in t)
        assertTrue("longArrayOf(2_000L, 4_000L, 9_000L)" in t)
        assertTrue("LruCache<String, ZipMark>(256)" in t)
        assertTrue("val gate = Semaphore(2)" in t)
    }

    /** Terpotong dan Tidak bisa dicek tidak pernah masuk cache (v0.35.34): satu bacaan keliru tidak boleh menempel. */
    @Test fun terpotongDanTakBisaDicekTidakDicache() {
        val load = fn(mark(), "fun load(")
        assertTrue("m.kind == Mark.TRUNCATED || m.kind == Mark.UNCHECKED" in load)
        assertTrue("if (!sementara) cache.put(key, m)" in load)
    }

    /** Selama ada unduhan berjalan, zip yang sedang ditulis belum bertutup: Terpotong disembunyikan. */
    @Test fun terpotongDisembunyikanSaatSibuk() {
        val r = fn(mark(), "internal fun rememberZipMark(")
        assertTrue("mark?.takeUnless { busy && it.kind == Mark.TRUNCATED }" in r)
        assertTrue("busy" in r.substringAfter("produceState"))
    }

    @Test fun kunciMemuatUkuranTanggalDanCatatan() {
        val k = fn(mark(), "internal fun zipKey(").let { it + "\n}" }
        assertTrue("""e.size + "|" + e.modified + "|" + (rec?.paths?.size ?: -1) + "|" + (rec?.time ?: 0L)""" in mark())
        assertFalse(k.isEmpty())
    }

    @Test fun layarTidakMemilikiLagiBagianPenanda() {
        val screen = File(dir(), "BerkasScreen.kt").readText()
        for (n in listOf("object ZipMarks", "fun checkZip(", "fun rememberZipMark(", "fun MetaLine(", "fun ZipMarkText(", "enum class Mark", "class ZipMark(")) {
            assertFalse(n, n in screen)
        }
    }
}
