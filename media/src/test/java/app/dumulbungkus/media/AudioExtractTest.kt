package app.dumulbungkus.media

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

/** v0.36.153 (audit #7): salinan hasil AudioExtract ke tujuan bisa dibatalkan dan panjangnya diperiksa. */
class AudioExtractTest {
    private fun data(n: Int) = ByteArray(n) { (it % 251).toByte() }

    @Test
    fun salinanUtuhSamaDenganSumber() {
        val src = data(1000)
        val out = ByteArrayOutputStream()
        val n = AudioExtract.copyChecked(ByteArrayInputStream(src), out, 1000L, { false }, chunk = 64)
        assertEquals(1000L, n)
        assertArrayEquals(src, out.toByteArray())
    }

    @Test
    fun batalDiTengahSalinanBerhentiDanMelempar() {
        val src = data(1000)
        val out = ByteArrayOutputStream()
        var calls = 0
        try {
            // potongan pertama lolos, sesudahnya dibatalkan
            AudioExtract.copyChecked(ByteArrayInputStream(src), out, 1000L, { ++calls > 1 }, chunk = 64)
            fail("harus Cancelled")
        } catch (_: AudioExtract.Cancelled) {
        }
        assertEquals(64, out.size()) // berhenti di potongan kedua, tidak menyalin sisanya
    }

    @Test
    fun batalSebelumMulaiTidakMenulisApaPun() {
        val out = ByteArrayOutputStream()
        try {
            AudioExtract.copyChecked(ByteArrayInputStream(data(10)), out, 10L, { true })
            fail("harus Cancelled")
        } catch (_: AudioExtract.Cancelled) {
        }
        assertEquals(0, out.size())
    }

    @Test
    fun salinanPendekDilaporkanGagal() {
        val out = ByteArrayOutputStream()
        try {
            AudioExtract.copyChecked(ByteArrayInputStream(data(500)), out, 1000L, { false }, chunk = 64)
            fail("harus Fail")
        } catch (f: AudioExtract.Fail) {
            assertTrue(f.message.orEmpty().contains("500"))
        }
    }

    @Test
    fun tujuanTerpotongTermasukNolByte() {
        assertTrue(AudioExtract.destinationTruncated(0L, 1000L)) // dulu lolos: 0 dianggap "tidak dilaporkan"
        assertTrue(AudioExtract.destinationTruncated(999L, 1000L))
    }

    @Test
    fun tujuanUtuhAtauTakDilaporkanDilewati() {
        assertTrue(!AudioExtract.destinationTruncated(1000L, 1000L))
        assertTrue(!AudioExtract.destinationTruncated(1500L, 1000L))
        assertTrue(!AudioExtract.destinationTruncated(-1L, 1000L)) // statSize -1 = tidak diketahui
        assertTrue(!AudioExtract.destinationTruncated(null, 1000L)) // tidak terbaca
    }

    @Test
    fun salinanKelebihanJugaGagal() {
        try {
            AudioExtract.copyChecked(ByteArrayInputStream(data(1200)), ByteArrayOutputStream(), 1000L, { false }, chunk = 64)
            fail("harus Fail")
        } catch (_: AudioExtract.Fail) {
        }
    }
}
