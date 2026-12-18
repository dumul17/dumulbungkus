package app.dumulbungkus.media

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

/** v0.36.109: catatan ukuran potongan di memori berbatas (LRU), tanpa SharedPreferences ([HlsIndex.init] tidak dipanggil). */
class HlsIndexTest {
    @Test fun oldestKeysAreDroppedFromMemory() {
        for (i in 0 until 60) HlsIndex.save("lru-test-$i", longArrayOf(i.toLong(), 7L))
        assertArrayEquals(longArrayOf(59L, 7L), HlsIndex.load("lru-test-59", 2))
        assertArrayEquals(longArrayOf(-1L, -1L), HlsIndex.load("lru-test-0", 2)) // sudah tersingkir
        for (i in 0 until 60) HlsIndex.clear("lru-test-$i")
    }

    private fun unit(url: String, start: Long = -1L, len: Long = -1L) = HlsUnit(url, start, len, null, null)

    /** v0.36.116: kunci memperhitungkan seluruh potongan, bukan hanya yang pertama. */
    @Test fun keyDiffersWhenLaterUnitsDiffer() {
        val a = listOf(unit("https://x/a/1.ts"), unit("https://x/a/2.ts"))
        val b = listOf(unit("https://x/a/1.ts"), unit("https://x/b/2.ts"))
        assertNotEquals(HlsIndex.keyOf("v.ts", a), HlsIndex.keyOf("v.ts", b))
        assertNotEquals(HlsIndex.keyOf("v.ts", a), HlsIndex.keyOf("w.ts", a))
        assertNotEquals(
            HlsIndex.keyOf("v.ts", listOf(unit("https://x/m.mp4", 0, 100))),
            HlsIndex.keyOf("v.ts", listOf(unit("https://x/m.mp4", 100, 100))),
        )
    }

    /** Token di query berganti tiap sesi: kunci harus tetap sama supaya Lanjutkan menemukan catatannya. */
    @Test fun keyIgnoresQuery() {
        val a = listOf(unit("https://x/1.ts?token=aaa"), unit("https://x/2.ts?token=aaa"))
        val b = listOf(unit("https://x/1.ts?token=bbb"), unit("https://x/2.ts?token=bbb"))
        assertEquals(HlsIndex.keyOf("v.ts", a), HlsIndex.keyOf("v.ts", b))
    }
}
