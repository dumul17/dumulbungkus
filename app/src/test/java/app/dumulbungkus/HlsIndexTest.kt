package app.dumulbungkus

import org.junit.Assert.assertArrayEquals
import org.junit.Test

/** v0.36.109: catatan ukuran potongan di memori berbatas (LRU), tanpa SharedPreferences ([HlsIndex.init] tidak dipanggil). */
class HlsIndexTest {
    @Test fun oldestKeysAreDroppedFromMemory() {
        for (i in 0 until 60) HlsIndex.save("lru-test-$i", longArrayOf(i.toLong(), 7L))
        assertArrayEquals(longArrayOf(59L, 7L), HlsIndex.load("lru-test-59", 2))
        assertArrayEquals(longArrayOf(-1L, -1L), HlsIndex.load("lru-test-0", 2)) // sudah tersingkir
        for (i in 0 until 60) HlsIndex.clear("lru-test-$i")
    }
}
