package app.dumulbungkus

import app.dumulbungkus.ui.DialogQueue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** v0.36.156 (audit #8): dialog async tidak saling timpa; yang datang belakangan menunggu giliran, urut. */
class DialogQueueTest {
    @Test
    fun tanpaDialogTerbukaLangsungTampil() {
        val q = DialogQueue<String>()
        assertEquals("clash", q.offer(null, "clash"))
        assertEquals(0, q.size)
    }

    @Test
    fun dialogTerbukaTidakDitimpa() {
        val q = DialogQueue<String>()
        assertNull(q.offer("cancel", "clash")) // dialog Batal sedang dijawab user
        assertEquals(1, q.size)
        assertNull(q.next("cancel")) // masih terbuka: belum boleh tampil
        assertEquals(1, q.size)
        assertEquals("clash", q.next(null)) // sudah ditutup: giliran berikutnya
        assertEquals(0, q.size)
    }

    @Test
    fun tawaranHapusZipLamaTidakHilang() {
        val q = DialogQueue<String>()
        assertNull(q.offer("clash", "oldzip"))
        assertEquals("oldzip", q.next(null))
        assertNull(q.next(null)) // habis
    }

    @Test
    fun urutDatangBerlaku() {
        val q = DialogQueue<String>()
        assertNull(q.offer("a", "b"))
        assertNull(q.offer("a", "c"))
        assertEquals("b", q.next(null))
        assertEquals("c", q.next(null))
    }

    @Test
    fun dialogBaruTidakMelompatiAntrean() {
        val q = DialogQueue<String>()
        q.offer("a", "b") // b menunggu
        // a ditutup, tapi sebelum b dikuras ada dialog baru: c ikut di belakang b, tidak langsung tampil
        assertNull(q.offer(null, "c"))
        assertEquals("b", q.next(null))
        assertEquals("c", q.next(null))
    }
}
