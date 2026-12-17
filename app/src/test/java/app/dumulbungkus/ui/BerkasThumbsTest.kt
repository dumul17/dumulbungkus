package app.dumulbungkus.ui

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.36.326: karakterisasi gambar mini Berkas (bedah BerkasScreen batch 6). Gambar mini butuh penyedia dokumen dan
 * Bitmap, jadi ini pagar sumber (gaya CheckProgressBoundaryTest): rumahnya `BerkasThumbs.kt`, dan angka/kunci yang
 * pernah diputuskan tidak berubah diam-diam.
 */
class BerkasThumbsTest {
    private fun dir(): File {
        val d = listOf("src/main/java/app/dumulbungkus/ui", "app/src/main/java/app/dumulbungkus/ui").map { File(it) }.firstOrNull { it.isDirectory }
        return checkNotNull(d) { "sumber tidak ketemu dari ${File(".").absolutePath}" }
    }

    private fun code(name: String): List<String> = File(dir(), name).readLines().filterNot {
        val t = it.trim()
        t.startsWith("*") || t.startsWith("//") || t.startsWith("/*")
    }

    @Test fun thumbsHanyaPunyaRumahBerkasThumbs() {
        assertTrue(code("BerkasThumbs.kt").any { "internal object Thumbs" in it })
        assertTrue(code("BerkasThumbs.kt").any { "internal fun rememberThumb(" in it })
        val screen = code("BerkasScreen.kt")
        assertFalse(screen.any { "object Thumbs" in it })
        assertFalse(screen.any { "fun rememberThumb(" in it })
        // pemakainya (sel grid dan baris daftar) pindah ke BerkasCells.kt di batch 9 (v0.36.330)
        assertEquals(0, screen.count { "rememberThumb(tree, e)" in it })
        assertEquals(2, code("BerkasCells.kt").count { "rememberThumb(tree, e)" in it })
    }

    @Test fun batasCacheDanGerbangVideoTetap() {
        val t = code("BerkasThumbs.kt")
        assertTrue(t.any { "LruCache<String, Bitmap>(24 * 1024)" in it })
        assertTrue(t.any { "Semaphore(2)" in it })
        assertTrue(t.any { "Point(320, 320)" in it })
    }

    /** v0.36.65: kunci memuat ukuran dan tanggal ubah, supaya file baru bernama sama tidak memakai gambar mini lama. */
    @Test fun kunciMemuatUkuranDanTanggalUbah() {
        assertTrue(code("BerkasThumbs.kt").any { """docUri(tree, e).toString() + "|" + e.size + "|" + e.modified""" in it })
    }
}
