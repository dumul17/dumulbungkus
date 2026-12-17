package app.dumulbungkus

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.36.304: penutup bedah adblock. AdBlock.kt tinggal fasad.
 * Kalau merah: taruh logikanya di berkas pemiliknya dan beri penerus di AdBlock.
 */
class AdBlockFacadeBoundaryTest {
    @Test fun adBlockTinggalFasad() {
        val d = listOf("src/main/java/app/dumulbungkus/adblock", "app/src/main/java/app/dumulbungkus/adblock").map { File(it) }.firstOrNull { it.isDirectory }
        val src = File(checkNotNull(d), "AdBlock.kt").readLines().filterNot {
            val t = it.trim()
            t.isEmpty() || t.startsWith("*") || t.startsWith("//") || t.startsWith("/*")
        }
        for (k in listOf("R.raw.", "ByteArrayInputStream", "ServiceWorker" + "Compat", "ServiceWorkerClientCompat", "MEDIA_EXT", "NetLog.add")) {
            assertTrue("AdBlock masih memuat $k", src.none { k in it })
        }
    }
}
