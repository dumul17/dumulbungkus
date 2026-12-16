package app.dumulbungkus

import app.dumulbungkus.download.ChunkFatal
import app.dumulbungkus.download.ParallelCooldown
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Cooldown paralel untuk sumber opt-in ([ParallelCooldown]): per sumber, kedaluwarsa, dan bisa dihapus. */
class ParallelCooldownTest {
    @Test fun belumDitandaiTidakAktif() {
        assertFalse(ParallelCooldown.active("uji-kosong", now = 1_000L))
    }

    @Test fun aktifSelamaBatasLaluHabis() {
        ParallelCooldown.mark("uji-a", now = 1_000L)
        assertTrue(ParallelCooldown.active("uji-a", now = 1_000L + ParallelCooldown.MS - 1))
        assertFalse(ParallelCooldown.active("uji-a", now = 1_000L + ParallelCooldown.MS))
    }

    @Test fun terpisahPerSumber() {
        ParallelCooldown.mark("uji-b", now = 5_000L)
        assertTrue(ParallelCooldown.active("uji-b", now = 5_001L))
        assertFalse(ParallelCooldown.active("uji-c", now = 5_001L))
    }

    @Test fun hanyaBalasanSalahYangDianggapSinyal() {
        assertTrue(ParallelCooldown.isSignal(ChunkFatal("HTTP 403")))
        assertFalse(ParallelCooldown.isSignal(java.io.IOException("timeout")))
        assertFalse(ParallelCooldown.isSignal(java.net.SocketTimeoutException("read timed out")))
        assertFalse(ParallelCooldown.isSignal(null))
    }

    @Test fun clearMenghapus() {
        ParallelCooldown.mark("uji-d", now = 9_000L)
        ParallelCooldown.clear("uji-d")
        assertFalse(ParallelCooldown.active("uji-d", now = 9_001L))
    }
}
