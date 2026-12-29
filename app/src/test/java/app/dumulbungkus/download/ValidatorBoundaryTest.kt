package app.dumulbungkus.download

import app.dumulbungkus.AkarSumber
import java.io.File
import java.util.zip.ZipEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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
        assertEquals(emptyList<String>(), save.lines().filter { "identityPut" in it || "identityRemove" in it })
        val partial = body(src, "override fun partialValidator", "override fun saveValidator")
        assertEquals(emptyList<String>(), partial.lines().filter { "identityGet" in it })
        // begin tetap satu-satunya penulis catatan sesudah .part dibuka/disisihkan
        val begin = body(src, "override fun begin", "override fun write")
        assertTrue(begin.indexOf("setAside") in 0 until begin.indexOf("identityPut"))
        // v0.36.645 r2: izin plain-unknown hanya dari validator tags (identitas SAME di tag),
        // bukan baca prefs langsung; size=0 tidak kena cek len>size.
        val partialSize = body(src, "override fun partialSize", "private fun asideName")
        assertTrue("ResumeCheck.strongValidator(tags[name]?.validator)" in partialSize)
        assertTrue("size > 0L && len > size" in partialSize)
        assertEquals(emptyList<String>(), partialSize.lines().filter { "strongValidator(identityGet" in it })
    }

    @Test fun identitasPenyamaranHanyaMemori() {
        val src = code("FolderSink.kt")
        // Semua akses identitas lewat helper; helper memilih persisten hanya untuk ledger normal.
        assertTrue("if (ledger) PartIdentity.get(ctx, idKey(name)) else PartIdentity.getMemory(idKey(name))" in src)
        assertTrue("if (ledger) PartIdentity.put(ctx, idKey(name), id) else PartIdentity.putMemory(idKey(name), id)" in src)
        assertTrue("if (ledger) PartIdentity.remove(ctx, idKey(name)) else PartIdentity.removeMemory(idKey(name))" in src)
        assertTrue("if (ledger) PartIdentity.move(ctx, idKey(from), idKey(to)) else PartIdentity.moveMemory(idKey(from), idKey(to))" in src)
        // Di luar helper tidak ada akses persisten langsung yang bisa bocor dari jalur penyamaran.
        val outsideHelpers = src.lines().filter { "PartIdentity.get(ctx" in it || "PartIdentity.put(ctx" in it || "PartIdentity.remove(ctx" in it || "PartIdentity.move(ctx" in it }
        assertEquals(4, outsideHelpers.size)
        // .part tanpa identitas memori yang sama tidak disambung penyamaran.
        assertTrue("if (!ledger && verdict != PartIdentity.Verdict.SAME) return 0L" in src)
        // v0.36.736 (M1): batal-hapus kedua mode lewat satu gerbang identitas utuh, tanpa
        // cabang yang cuma membandingkan link.
        assertTrue("if (!PartIdentity.milikFileIni(identityGet(name), tags[name])) continue" in src)
        assertEquals(emptyList<String>(), src.lines().filter { "identityGet(name)?.link" in it })
        // r2: part penyamaran berakhiran sendiri, tidak pernah menyentuh/menyisihkan
        // .part normal bernama sama (identitas persistennya bisa tertinggal menunjuk
        // byte penyamaran dan menyambungnya sebagai milik link normal).
        assertTrue("private val suffix = PartNames.suffix(private = !ledger)" in src)
        // Nama bebas/aside menghormati part semua jalur (normal, privat, warisan).
        assertEquals(2, src.lines().count { "PartNames.reservedNames(candidate).any" in it })
        // Semua akses part jalur sendiri lewat suffix dari PartNames.
        assertTrue("val partName = parts.last() + suffix" in src)
        assertEquals(emptyList<String>(), src.lines().filter { "parts.last() + PartNames.PART" in it })
    }

    @Test fun validatorKepanjanganMembuangLabelLama() {
        // v0.36.679: entry berlabel versi A belum tertulis, validator B kepanjangan
        // tidak muat jadi label; label A wajib ikut dibuang, bukan tertinggal.
        val e = ZipEntry("a.bin")
        ZipEntryValidator.applyTo(e, "\"v1\"", "fake")
        assertTrue(e.comment != null && e.extra != null)
        ZipEntryValidator.applyTo(e, "\"" + "x".repeat(600) + "\"", "fake")
        assertNull(e.comment)
        assertNull(e.extra)
        // validator normal sesudahnya tetap bisa jadi label lagi
        ZipEntryValidator.applyTo(e, "\"v2\"", "fake")
        assertEquals("\"v2\"" to "fake", ZipEntryValidator.decode(e.extra))
    }

    @Test fun validatorDitangkapSesudahVonisBalasan() {
        // v0.36.679: balasan yang ditolak tidak boleh menyumbang validatornya.
        val chunked = code("ChunkedTransport.kt")
        val fetch = body(chunked, "private fun fetchChunk", "val buf = ByteArray(len)")
        assertTrue(fetch.indexOf("ResumeCheck.rangeProblem") in 0 until fetch.indexOf("checkValidator(chunkEtag"))
        assertTrue(fetch.indexOf("ResumeCheck.rangeProblem") in 0 until fetch.indexOf("c.sink.saveValidator"))
        val seq = code("SequentialTransport.kt")
        val pump = body(seq, "private fun pumpCall", "val input = body.byteStream()")
        // Penanda yang hilang/berganti nama harus memerahkan test, bukan lolos sebagai
        // indexOf == -1 yang selalu lebih kecil dari posisi tangkapan.
        fun posisi(s: String): Int {
            val i = pump.lastIndexOf(s)
            assertTrue("hilang: $s", i >= 0)
            return i
        }
        val capture = posisi("e.validator = ResumeCheck.validator")
        assertTrue(capture > posisi("BodyVerdict.Halaman"))
        assertTrue(capture > posisi("body.contentLength() > e.expected"))
        assertTrue(capture > posisi("ResumeCheck.freshProblem"))
    }
}
