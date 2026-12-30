package app.dumulbungkus

import app.dumulbungkus.download.DownloadUi
import app.dumulbungkus.download.ZipProgress
import app.dumulbungkus.download.totalSpeed
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TotalSpeedTest {
    private fun job(speed: Long, done: Long, total: Long, paused: Boolean = false) =
        DownloadUi.Running(ZipProgress(1, 2, "a", done, total, done, total), speed, paused)

    @Test
    fun jumlahkanYangJalanSaja() {
        val s = totalSpeed(listOf(job(100, 200, 1000), job(300, 0, 1000), job(999, 1, 2, paused = true), DownloadUi.Idle))
        assertEquals(2, s.jobs)
        assertEquals(400L, s.speedBps)
        assertEquals(200L, s.bytes)
        assertEquals(2000L, s.total)
        assertEquals(4L, s.etaSeconds)
    }

    @Test
    fun ukuranTidakPastiTanpaSisaWaktu() {
        val s = totalSpeed(listOf(job(100, 200, 1000), job(100, 50, 0)))
        assertEquals(200L, s.speedBps)
        assertEquals(0L, s.total)
        assertNull(s.etaSeconds)
    }
}
