package app.dumulbungkus.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.IOException

/** v0.36.145 (audit #16): [HlsIo.readLimited] melempar tipe khusus saat balasan melebihi batas. */
class HlsIoTest {
    @Test fun dalamBatasDibacaUtuh() {
        val data = ByteArray(1000) { it.toByte() }
        assertEquals(data.toList(), HlsIo.readLimited(ByteArrayInputStream(data), 1000L).toList())
    }

    @Test fun lebihDariBatasMelemparTipeKhusus() {
        try {
            HlsIo.readLimited(ByteArrayInputStream(ByteArray(1001)), 1000L)
            fail("harus gagal")
        } catch (e: ResponseTooLargeException) {
            assertEquals("balasan terlalu besar", e.message)
        }
    }

    @Test fun tetapIOExceptionSupayaPemanggilLamaTidakBerubah() {
        val e: IOException = ResponseTooLargeException()
        assertTrue(e is IOException)
    }
}
