package app.dumulbungkus.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * v0.36.675 (batch refactor 12): vonis unduh playlist + gerbang subtitle satu
 * pintu di HlsMedia, urutan dan string persis jalur lama.
 */
class HlsVonisTest {

    private fun media(
        live: Boolean = false,
        problem: String? = null,
        units: List<HlsUnit> = listOf(HlsUnit("https://cdn.example/s0.ts", 0L, -1L, null, null)),
    ) = HlsMedia(units, live, 0.0, problem, "ts")

    @Test fun vonisUnduhMasalahMenangAtasLive() {
        assertEquals(HlsMedia.Vonis.Masalah("DRM"), media(live = true, problem = "DRM").vonisUnduh())
        assertEquals(HlsMedia.Vonis.Live, media(live = true).vonisUnduh())
        assertNull(media().vonisUnduh())
    }

    @Test fun vttProblemKunciSebelumByterange() {
        val key = HlsKey("AES-128", "https://cdn.example/k.bin", null)
        val terenkripsi = media(units = listOf(HlsUnit("https://cdn.example/s0.vtt", 0L, 100L, key, ByteArray(16))))
        assertEquals("subtitle terenkripsi tidak bisa diunduh", terenkripsi.vttProblem())
        val byterange = media(units = listOf(HlsUnit("https://cdn.example/s0.vtt", 0L, 100L, null, null)))
        assertEquals("subtitle dengan BYTERANGE belum didukung", byterange.vttProblem())
        assertNull(media().vttProblem())
    }
}
