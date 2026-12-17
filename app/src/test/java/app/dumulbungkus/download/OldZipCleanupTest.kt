package app.dumulbungkus.download

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** v0.36.310: karakterisasi ambang "zip baru masuk akal". */
class OldZipCleanupTest {
    @Test fun zipBaruKosongTidakAman() {
        assertFalse(OldZipCleanup.safeSize(0, 0))
    }

    @Test fun kelonggaran64KbPersisDiBatas() {
        assertTrue(OldZipCleanup.safeSize(1_000_000 - 65_536, 1_000_000))
        assertFalse(OldZipCleanup.safeSize(1_000_000 - 65_537, 1_000_000))
    }
}
