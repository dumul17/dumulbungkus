package app.dumulbungkus.download

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChunkBytes833Test {
    @Test fun potonganMengecilSampaiLantaiSatuMb() {
        val mb = 1024L * 1024
        assertEquals(4 * mb, chunkBytesFor(3, 4, 64 * mb))
        assertEquals(1 * mb, chunkBytesFor(32, 4, 64 * mb))
        assertEquals(1 * mb, chunkBytesFor(32, 16, 16 * mb))
        assertTrue((32 + 1) * chunkBytesFor(32, 4, 64 * mb) <= 64 * mb)
    }

    @Test fun plafonMemoriTidakRuntuhKeSatu() {
        val mb = 1024L * 1024
        assertEquals(15, maxConnsByMemory(16 * mb))
        assertEquals(32, maxConnsByMemory(64 * mb))
    }
}
