package app.dumulbungkus.extract

import app.dumulbungkus.core.ExtractScope

import kotlinx.coroutines.CancellationException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

/** v0.36.119: [ExtractScope] membatalkan satu operasi extractor tanpa menyentuh operasi lain. */
class ExtractScopeTest {
    @Test fun cancelMenjalankanAksiTerdaftarSekali() {
        val scope = ExtractScope()
        val n = AtomicInteger(0)
        scope.register { n.incrementAndGet() }
        scope.register { n.incrementAndGet() }
        assertFalse(scope.isCancelled)
        scope.cancel()
        scope.cancel() // kedua kali tidak mengulang aksi
        assertTrue(scope.isCancelled)
        assertEquals(2, n.get())
    }

    @Test fun daftarSesudahBatalLangsungDijalankan() {
        val scope = ExtractScope()
        scope.cancel()
        val n = AtomicInteger(0)
        scope.register { n.incrementAndGet() }
        assertEquals(1, n.get())
    }

    @Test fun cabutPendaftaranTidakDijalankan() {
        val scope = ExtractScope()
        val n = AtomicInteger(0)
        val unregister = scope.register { n.incrementAndGet() }
        unregister() // call sudah selesai sebelum dibatalkan
        scope.cancel()
        assertEquals(0, n.get())
    }

    @Test fun scopeLainTidakIkutBatal() {
        // inti desainnya: Cek dibatalkan tidak membunuh operasi tetangga (unduhan, refresh streaming, ...)
        val cek = ExtractScope()
        val tetangga = ExtractScope()
        val n = AtomicInteger(0)
        tetangga.register { n.incrementAndGet() }
        cek.cancel()
        assertEquals(0, n.get())
        tetangga.check() // tidak melempar
        assertFalse(tetangga.isCancelled)
    }

    @Test fun checkMelemparSesudahBatal() {
        val scope = ExtractScope()
        scope.check()
        scope.cancel()
        try {
            scope.check()
            fail("harusnya CancellationException")
        } catch (_: CancellationException) {
        }
    }

    @Test fun sleepSelesaiNormal() {
        val scope = ExtractScope()
        val t0 = System.nanoTime()
        scope.sleep(60)
        assertTrue((System.nanoTime() - t0) / 1_000_000 >= 40)
    }

    @Test fun sleepDibangunkanCancel() {
        val scope = ExtractScope()
        val thrown = AtomicInteger(0)
        val th = Thread {
            try {
                scope.sleep(30_000) // jeda retry panjang: tidak boleh ditunggu habis
            } catch (_: CancellationException) {
                thrown.incrementAndGet()
            }
        }
        th.start()
        Thread.sleep(100)
        val t0 = System.nanoTime()
        scope.cancel()
        th.join(5_000)
        assertFalse(th.isAlive)
        assertEquals(1, thrown.get())
        assertTrue((System.nanoTime() - t0) / 1_000_000 < 2_000)
    }
}
