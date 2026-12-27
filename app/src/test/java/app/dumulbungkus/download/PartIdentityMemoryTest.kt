package app.dumulbungkus.download

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** v0.36.654: identitas .part penyamaran hanya memori proses, terpisah dari catatan persisten. */
class PartIdentityMemoryTest {
    @Test
    fun simpanBacaPindahHapusMemori() {
        val key = "memori-test-${System.nanoTime()}"
        val moved = "$key-pindah"
        try {
            PartIdentity.putMemory(key, PartIdentity.Id("link-a", "folder/a.mp4", 123L, "etag", "dlink"))
            val read = PartIdentity.getMemory(key)!!
            assertEquals("link-a", read.link)
            assertEquals("folder/a.mp4", read.path)
            assertEquals(123L, read.size)
            assertEquals("etag", read.validator)
            // Salinan: mutasi hasil baca tidak mengubah catatan memori sebelum begin menulisnya.
            read.validator = "berubah"
            assertEquals("etag", PartIdentity.getMemory(key)!!.validator)

            PartIdentity.moveMemory(key, moved)
            assertNull(PartIdentity.getMemory(key))
            assertEquals("link-a", PartIdentity.getMemory(moved)!!.link)
        } finally {
            PartIdentity.removeMemory(key)
            PartIdentity.removeMemory(moved)
        }
        assertNull(PartIdentity.getMemory(moved))
    }

    @Test
    fun memoriTerbatasTidakTumbuhTanpaBatas() {
        val prefix = "memori-cap-${System.nanoTime()}-"
        try {
            repeat(301) { PartIdentity.putMemory("$prefix$it", PartIdentity.Id("link-$it", "a.mp4", 1L)) }
            assertNull(PartIdentity.getMemory(prefix + "0"))
            assertEquals("link-300", PartIdentity.getMemory(prefix + "300")!!.link)
        } finally {
            repeat(301) { PartIdentity.removeMemory("$prefix$it") }
        }
    }
}
