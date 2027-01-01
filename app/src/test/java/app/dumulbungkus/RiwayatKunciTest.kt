package app.dumulbungkus

import app.dumulbungkus.storage.DlSession
import app.dumulbungkus.storage.Sessions
import org.junit.Assert.assertEquals
import org.junit.Test

/** v0.36.806: kunci baris Riwayat ikut catatannya, bukan posisinya. */
class RiwayatKunciTest {
    private fun s(uri: String, time: Long = 1L, folder: Boolean = false, link: String = "https://1024terabox.com/s/1abc") =
        DlSession(uri, "a.zip", link, "a", listOf("/a.mp4"), true, time, folder = folder)

    private fun key(x: DlSession) = Sessions.rowKeys(listOf(x)).single()

    @Test
    fun `kunci tetap walau daftar bergeser`() {
        val a = s("content://a")
        val b = s("content://b")
        assertEquals(listOf(key(a), key(b)), Sessions.rowKeys(listOf(a, b)))
        assertEquals(listOf(key(b), key(a)), Sessions.rowKeys(listOf(b, a)))
    }

    @Test
    fun `waktu dan status berubah tidak mengganti kunci`() {
        val a = s("content://a")
        assertEquals(key(a), key(a.copy(time = 99L, status = "done")))
    }

    @Test
    fun `identitas kembar tetap dapat kunci unik`() {
        val keys = Sessions.rowKeys(listOf(s("content://a"), s("content://a", time = 2L), s("content://a")))
        assertEquals(3, keys.distinct().size)
    }

    @Test
    fun `folder sama beda link beda kunci`() {
        val keys = Sessions.rowKeys(
            listOf(
                s("content://t", folder = true),
                s("content://t", folder = true, link = "https://1024terabox.com/s/1xyz"),
            ),
        )
        assertEquals(2, keys.distinct().size)
    }
}
