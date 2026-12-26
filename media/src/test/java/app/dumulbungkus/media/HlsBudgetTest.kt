package app.dumulbungkus.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/** v0.36.111: anggaran memori HLS paralel ([HlsBudget]). */
class HlsBudgetTest {
    @Test
    fun menolakYangTidakMuat() {
        val b = HlsBudget(10)
        val a = b.open(6, force = false)
        assertNotNull(a)
        assertNull(b.open(5, force = false))
        assertNotNull(b.open(4, force = false))
        assertEquals(10L, b.used())
    }

    @Test
    fun forceSelaluLolosDanTerhitung() {
        val b = HlsBudget(10)
        b.open(10, force = false)
        val f = b.open(8, force = true)
        assertNotNull(f)
        assertEquals(18L, b.used())
        assertNull(b.open(1, force = false))
    }

    @Test
    fun closeMelepasDanBerulangAman() {
        val b = HlsBudget(10)
        val a = b.open(7, force = false)!!
        a.close()
        a.close()
        assertEquals(0L, b.used())
        assertNotNull(b.open(10, force = false))
    }

    @Test
    fun atLeastHanyaMenaikkan() {
        val b = HlsBudget(100)
        val a = b.open(10, force = false)!!
        a.atLeast(5)
        assertEquals(10L, b.used())
        a.atLeast(30)
        assertEquals(30L, b.used())
        a.settle(12)
        assertEquals(12L, b.used())
        a.close()
        a.atLeast(50) // sudah ditutup: tidak menghidupkan lagi
        assertEquals(0L, b.used())
    }

    @Test
    fun pesananKosongTetapDihitung() {
        val b = HlsBudget(3)
        assertNotNull(b.open(0, force = false))
        assertNotNull(b.open(-5, force = false))
        assertEquals(2L, b.used())
    }

    /** v0.36.642: pertumbuhan bukan prioritas menunggu anggaran, bukan menembus cap. */
    @Test
    fun growToBukanPrioritasMenungguSampaiMuat() {
        val b = HlsBudget(10)
        val a = b.open(6, force = false)!!
        val c = b.open(2, force = false)!!
        val done = CountDownLatch(1)
        val ok = AtomicInteger(0)
        val t = Thread {
            if (c.growTo(5, priority = { false }, abort = { false })) ok.incrementAndGet()
            done.countDown()
        }
        t.isDaemon = true
        t.start()
        Thread.sleep(150)
        assertEquals(1L, done.count) // 6 + 5 > 10: masih menunggu, used belum naik
        assertEquals(8L, b.used())
        a.close()
        done.await()
        assertEquals(1, ok.get())
        assertEquals(5L, b.used())
    }

    /** v0.36.642: prioritas penulis boleh melewati cap; tanpa itu penulis kelaparan dan semua saling menunggu. */
    @Test
    fun growToPrioritasBolehMelewatiCap() {
        val b = HlsBudget(10)
        b.open(10, force = false)
        val c = b.open(2, force = true)!!
        assertTrue(c.growTo(24, priority = { true }, abort = { false }))
        assertEquals(34L, b.used())
    }

    /** v0.36.642: menunggu pertumbuhan bisa dibatalkan (jeda/batal), tidak menggantung pekerja. */
    @Test
    fun growToAbortBerhentiMenunggu() {
        val b = HlsBudget(10)
        b.open(10, force = false)
        val c = b.open(2, force = true)!!
        assertFalse(c.growTo(24, priority = { false }, abort = { true }))
        assertEquals(12L, b.used()) // tidak naik selagi menunggu
    }

    @Test
    fun banyakPekerjaTidakMelewatiBatas() {
        val b = HlsBudget(50)
        val ok = AtomicInteger(0)
        val pool = Executors.newFixedThreadPool(16)
        val start = CountDownLatch(1)
        val done = CountDownLatch(64)
        repeat(64) {
            pool.execute {
                start.await()
                if (b.open(10, force = false) != null) ok.incrementAndGet()
                done.countDown()
            }
        }
        start.countDown()
        done.await()
        pool.shutdown()
        assertEquals(5, ok.get()) // 50 / 10: tidak lebih walau berebut bersamaan
        assertTrue(b.used() <= 50L)
    }
}
