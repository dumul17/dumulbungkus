package app.dumulbungkus.download

import app.dumulbungkus.AkarSumber
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.36.587 (M11): pagar kontrak validator FolderSink. FolderSink sendiri butuh SAF/Context,
 * jadi yang dikunci di sini urutan tulisnya: saveValidator hanya memori, catatan disk ditulis
 * begin() sesudah .part dibuka (setAside sudah memindahkan catatan lama). Kalau saveValidator
 * menulis prefs sebelum begin, request yang gagal sebelum begin menimpa identitas .part lama
 * milik link lain bernama sama, dan sesi berikutnya menyambung byte link lain.
 */
class ValidatorBoundaryTest {
    private fun code(name: String): String {
        val d = AkarSumber.folderOrNull("download")
        return File(checkNotNull(d) { "sumber tidak ketemu dari ${File(".").absolutePath}" }, name).readText()
    }

    private fun body(src: String, start: String, end: String): String {
        val a = src.indexOf(start)
        assertTrue("tidak ketemu: $start", a >= 0)
        val b = src.indexOf(end, a)
        assertTrue("tidak ketemu akhir: $end", b > a)
        return src.substring(a, b)
    }

    @Test fun saveValidatorMemoryOnlyBeginPersists() {
        val src = code("FolderSink.kt")
        val save = body(src, "override fun saveValidator", "override fun validResume")
        assertEquals(emptyList<String>(), save.lines().filter { "PartIdentity.put" in it || "PartIdentity.remove" in it })
        val partial = body(src, "override fun partialValidator", "override fun saveValidator")
        assertEquals(emptyList<String>(), partial.lines().filter { "PartIdentity.get" in it })
        // begin tetap satu-satunya penulis catatan sesudah .part dibuka/disisihkan
        val begin = body(src, "override fun begin", "override fun write")
        assertTrue(begin.indexOf("setAside") in 0 until begin.indexOf("PartIdentity.put"))
        // v0.36.645 r2: izin plain-unknown hanya dari validator tags (identitas SAME di tag),
        // bukan baca prefs langsung; size=0 tidak kena cek len>size.
        val partialSize = body(src, "override fun partialSize", "private fun asideName")
        assertTrue("ResumeCheck.strongValidator(tags[name]?.validator)" in partialSize)
        assertTrue("size > 0L && len > size" in partialSize)
        assertEquals(emptyList<String>(), partialSize.lines().filter { "strongValidator(PartIdentity.get" in it })
    }
}
