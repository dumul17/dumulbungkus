package app.dumulbungkus.media

import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream

/** v0.36.105: [RemuxCheck]. */
class RemuxCheckTest {
    @Test fun tmpMustMatchPlannedBytes() {
        assertNull(RemuxCheck.tmpProblem(1000, 1000))
        assertNotNull(RemuxCheck.tmpProblem(999, 1000)) // terpotong (disk penuh)
        assertNotNull(RemuxCheck.tmpProblem(0, 1000))
        assertNotNull(RemuxCheck.tmpProblem(1001, 1000))
    }

    /** v0.36.562 (M12): suara saja tidak cukup; wajib ada sampel video tertulis. */
    @Test fun videoSamplesAreRequired() {
        assertNull(RemuxCheck.videoProblem(1, 100))
        assertNull(RemuxCheck.videoProblem(500, 500))
        assertNotNull(RemuxCheck.videoProblem(0, 100)) // MP4 suara saja: sumber tidak boleh dihapus
        assertNotNull(RemuxCheck.videoProblem(0, 0))
    }

    /** v0.36.762: hanya isi video yang boleh masuk remux. */
    @Test fun sourceMustLookLikeVideo() {
        fun ts(junk: Int, step: Int) = ByteArray(junk + step * 8) { i -> if (i >= junk && (i - junk) % step == 0) 0x47 else 0 }
        assertNull(RemuxCheck.sourceProblem(ts(0, 188)))
        assertNull(RemuxCheck.sourceProblem(ts(500, 188))) // sampah di depan (samaran gambar)
        assertNull(RemuxCheck.sourceProblem(ts(0, 192)))
        assertNull(RemuxCheck.sourceProblem("\u0000\u0000\u0000 ftypisom".toByteArray()))
        assertNotNull(RemuxCheck.sourceProblem("export const a: number = 1\n".repeat(100).toByteArray()))
        assertNotNull(RemuxCheck.sourceProblem("<html>G</html>".repeat(200).toByteArray()))
        assertNotNull(RemuxCheck.sourceProblem(ByteArray(0)))
    }

    @Test fun copyMustBeComplete() {
        assertNull(RemuxCheck.copyProblem(10, 10))
        assertNotNull(RemuxCheck.copyProblem(9, 10))
        assertNotNull(RemuxCheck.copyProblem(11, 10))
    }

    @Test fun outputMustMatchWhenProviderReportsSize() {
        assertNull(RemuxCheck.outputProblem(5000, 5000))
        assertNotNull(RemuxCheck.outputProblem(4999, 5000))
        assertNotNull(RemuxCheck.outputProblem(0, 5000)) // tujuan kosong
        assertNotNull(RemuxCheck.outputProblem(5001, 5000)) // sisa byte lama di ekor
    }

    @Test fun unknownSizesAreNotChecked() {
        assertNull(RemuxCheck.outputProblem(-1, 5000)) // penyedia tidak melaporkan ukuran
        assertNull(RemuxCheck.outputProblem(5000, -1))
    }

    // ---- v0.36.457: beberapa bacaan ukuran ----

    private fun r(vararg v: Long) = listOf("stat", "channel", "query", "isi").zip(v.toList())

    @Test fun staleStatButCorrectOtherReadingPasses() {
        assertNull(RemuxCheck.outputProblem(r(0, 5000), 5000)) // kasus 103931034: stat basi 0, bacaan lain utuh
        assertNull(RemuxCheck.outputProblem(r(0, 0, 5000), 5000))
        assertNull(RemuxCheck.outputProblem(r(0, 0, 0, 5000), 5000)) // hanya isi yang cocok
    }

    @Test fun allReadingsWrongStillFails() {
        assertNotNull(RemuxCheck.outputProblem(r(0, 0), 5000)) // memang kosong
        assertNotNull(RemuxCheck.outputProblem(r(4000, 4000), 5000)) // terpotong
        assertNotNull(RemuxCheck.outputProblem(r(0, 4999), 5000))
        assertNotNull(RemuxCheck.outputProblem(r(5001, 5001), 5000)) // sisa byte lama di ekor
    }

    @Test fun unknownReadingsAreIgnored() {
        assertNull(RemuxCheck.outputProblem(r(-1, 5000), 5000))
        assertNull(RemuxCheck.outputProblem(r(-1, -1), 5000)) // tidak ada yang melaporkan: tidak bisa diperiksa
        assertNotNull(RemuxCheck.outputProblem(r(-1, 0), 5000)) // yang menjawab bilang 0
        assertNull(RemuxCheck.outputProblem(r(0, 0), -1)) // yang diharapkan tidak diketahui
        assertNull(RemuxCheck.outputProblem(emptyList(), 5000))
    }

    @Test fun messageCarriesEveryReading() {
        val m = RemuxCheck.outputProblem(r(0, 0, 0, 0), 103931034)!!
        assertTrue(m, m.startsWith("MP4 hasil 0 byte, seharusnya 103931034"))
        for (n in listOf("stat=0", "channel=0", "query=0", "isi=0")) assertTrue(n, n in m)
    }

    // ---- v0.36.109: kerangka MP4 jalur cadangan ----

    private fun box(type: String, payload: Int): ByteArray {
        val n = 8 + payload
        val o = ByteArrayOutputStream()
        o.write(byteArrayOf((n ushr 24).toByte(), (n ushr 16).toByte(), (n ushr 8).toByte(), n.toByte()))
        o.write(type.toByteArray(Charsets.ISO_8859_1))
        o.write(ByteArray(payload))
        return o.toByteArray()
    }

    private fun problem(d: ByteArray): String? = RemuxCheck.mp4Problem(d.size.toLong()) { pos, n ->
        if (pos + n <= d.size) d.copyOfRange(pos.toInt(), (pos + n).toInt()) else null
    }

    @Test fun wholeMp4IsAccepted() {
        assertNull(problem(box("ftyp", 8) + box("mdat", 100) + box("moov", 40)))
        assertNull(problem(box("ftyp", 8) + box("moov", 40) + box("mdat", 100)))
    }

    @Test fun truncatedMp4IsRejected() {
        val whole = box("ftyp", 8) + box("mdat", 100) + box("moov", 40)
        assertNotNull(problem(whole.copyOf(whole.size - 5))) // moov terpotong
        assertNotNull(problem(whole.copyOf(whole.size - 40))) // moov hilang sebagian besar
        assertNotNull(problem(whole.copyOf(30))) // berhenti di tengah mdat
        assertNotNull(problem(whole + ByteArray(3))) // sisa kurang dari satu header
    }

    @Test fun missingBoxesAreRejected() {
        assertNotNull(problem(box("ftyp", 8) + box("mdat", 100))) // tanpa moov
        assertNotNull(problem(box("ftyp", 8) + box("moov", 40))) // tanpa mdat
        assertNotNull(problem(ByteArray(0)))
    }

    @Test fun zeroSizeLastBoxRunsToEnd() {
        val mdat = box("mdat", 50)
        mdat[0] = 0; mdat[1] = 0; mdat[2] = 0; mdat[3] = 0 // ukuran 0 = sampai akhir file
        assertNull(problem(box("ftyp", 8) + box("moov", 40) + mdat))
    }

    @Test fun largeSizeBoxIsRead() {
        val total = 16 + 30
        val o = ByteArrayOutputStream()
        o.write(byteArrayOf(0, 0, 0, 1))
        o.write("mdat".toByteArray(Charsets.ISO_8859_1))
        o.write(byteArrayOf(0, 0, 0, 0, 0, 0, 0, total.toByte()))
        o.write(ByteArray(30))
        assertNull(problem(box("ftyp", 8) + o.toByteArray() + box("moov", 40)))
        // ukuran 64-bit lebih besar dari file
        val bad = o.toByteArray()
        bad[15] = 100
        assertNotNull(problem(box("ftyp", 8) + bad + box("moov", 40)))
    }

    @Test
    fun satuVolumeButuhDuaKaliUkuranSumber() {
        org.junit.Assert.assertNotNull(RemuxCheck.spaceProblem(150, 150, true, 100))
        org.junit.Assert.assertNull(RemuxCheck.spaceProblem(200, 200, true, 100))
        org.junit.Assert.assertNull(RemuxCheck.spaceProblem(150, -1, false, 100))
        org.junit.Assert.assertNotNull(RemuxCheck.spaceProblem(150, 50, false, 100))
    }

    /** v0.36.367: [RemuxCheck.shortage] harus sependapat dengan [RemuxCheck.spaceProblem] untuk semua kombinasi, dan membawa angkanya. */
    @Test
    fun shortageSependapatDenganSpaceProblem() {
        for (cache in listOf(0L, 99L, 100L, 150L, 199L, 200L, 1000L)) {
            for (dst in listOf(-1L, 0L, 50L, 99L, 100L, 1000L)) {
                for (same in listOf(true, false)) {
                    val p = RemuxCheck.spaceProblem(cache, dst, same, 100)
                    val s = RemuxCheck.shortage(cache, dst, same, 100)
                    org.junit.Assert.assertEquals("cache=$cache dst=$dst same=$same", p == null, s == null)
                }
            }
        }
        val a = RemuxCheck.shortage(150, 150, true, 100)!!
        org.junit.Assert.assertEquals(200L, a.needed)
        org.junit.Assert.assertEquals(150L, a.free)
        val b = RemuxCheck.shortage(150, 50, false, 100)!!
        org.junit.Assert.assertEquals(100L, b.needed)
        org.junit.Assert.assertEquals(50L, b.free)
        org.junit.Assert.assertNull(RemuxCheck.shortage(0, 0, true, 0))
    }
}
