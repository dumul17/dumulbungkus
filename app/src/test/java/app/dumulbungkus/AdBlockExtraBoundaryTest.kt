package app.dumulbungkus

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.36.302: pagar sumber (gaya [AdBlockCosmeticBoundaryTest]). Daftar unduhan ada di ExtraLists.kt.
 * Kalau merah: jangan unduh/baca/simpan daftar host di AdBlock, taruh di ExtraLists.kt.
 */
class AdBlockExtraBoundaryTest {
    private fun lines(name: String): List<String> {
        val d = listOf("src/main/java/app/dumulbungkus/adblock", "app/src/main/java/app/dumulbungkus/adblock").map { File(it) }.firstOrNull { it.isDirectory }
        return checkNotNull(d) { "sumber tidak ketemu dari ${File(".").absolutePath}" }.let { File(it, name) }.readLines().filterNot {
            val t = it.trim()
            t.isEmpty() || t.startsWith("*") || t.startsWith("//") || t.startsWith("/*")
        }
    }

    @Test fun adBlockTidakMemegangDaftarUnduhan() {
        val src = lines("AdBlock.kt")
        for (k in listOf("OkHttpClient", "adhosts-extra.txt", "adhosts-abpindo.txt", "fun fetchHosts(", "fun saveHosts(", "fun readExtra(", "extraTried")) {
            assertTrue("AdBlock masih memuat $k", src.none { k in it })
        }
        assertTrue(src.any { "fun updateExtra(ctx: Context, onDone: (Int?, String?) -> Unit) = ExtraLists.update(ctx, onDone)" in it })
    }
}
