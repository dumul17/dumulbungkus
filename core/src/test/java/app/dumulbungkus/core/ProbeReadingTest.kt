package app.dumulbungkus.core

import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** v0.36.664 (refactor jalur kembar batch 2): karakterisasi satu penafsir probe/konstanta request. */
class ProbeReadingTest {
    @Test fun total206BentukContentRange() {
        assertEquals(12345L, ProbeReading.total206("bytes 0-0/12345"))
        assertEquals(12345L, ProbeReading.total206("bytes 0-0/ 12345 "))
        assertEquals(0L, ProbeReading.total206("bytes 0-0/*"))
        assertEquals(-1L, ProbeReading.total206("bytes 0-0/*", unknown = -1L))
        assertEquals(0L, ProbeReading.total206(null))
        assertEquals(0L, ProbeReading.total206(""))
        assertEquals(0L, ProbeReading.total206("bytes 0-0/abc"))
    }

    @Test fun probeSize206VsBadan() {
        assertEquals(999L, ProbeReading.probeSize(206, "bytes 0-0/999", 1L))
        assertEquals(500L, ProbeReading.probeSize(200, null, 500L))
        assertEquals(0L, ProbeReading.probeSize(200, null, -1L))
        assertEquals(0L, ProbeReading.probeSize(200, null, null))
        assertEquals(0L, ProbeReading.probeSize(206, null, 500L))
    }

    @Test fun dispositionSatuParserSemuaJalur() {
        assertEquals("a b.zip", ProbeReading.dispositionName("attachment; filename=\"a b.zip\""))
        assertEquals("a.zip", ProbeReading.dispositionName("attachment; filename=a.zip; size=3"))
        assertEquals(
            "lagu baru.m4a",
            ProbeReading.dispositionName("attachment; filename*=UTF-8''lagu%20baru.m4a; filename=\"x.bin\""),
        )
        assertEquals("a+b.zip", ProbeReading.dispositionName("attachment; filename*=UTF-8''a+b.zip"))
        // nama berpath dipertahankan apa adanya (cleanName hilir yang membersihkan); hanya MediaSniffer yang memotong
        assertEquals("../../etc/passwd", ProbeReading.dispositionName("attachment; filename=\"../../etc/passwd\""))
        assertEquals("AC/DC - Thunder.mp3", ProbeReading.dispositionName("attachment; filename=\"AC/DC - Thunder.mp3\""))
        // sel berubah dinyatakan sengaja batch 2: charset filename* dihormati, gagal decode kembali apa adanya, kosong jadi null
        assertEquals("café.zip", ProbeReading.dispositionName("attachment; filename*=ISO-8859-1''caf%E9.zip"))
        assertEquals("a%ZZ.zip", ProbeReading.dispositionName("attachment; filename*=UTF-8''a%ZZ.zip"))
        assertNull(ProbeReading.dispositionName("attachment; filename=\"\""))
        assertNull(ProbeReading.dispositionName("attachment"))
        assertNull(ProbeReading.dispositionName(null))
        assertNull(ProbeReading.dispositionName("  "))
    }

    @Test fun resolveLocationRelatifJadiMutlak() {
        val base = "https://contoh.com/dl/awal?x=1".toHttpUrl()
        assertEquals("https://contoh.com/dl/abc", ProbeReading.resolveLocation(base, "/dl/abc"))
        assertEquals("https://cdn.contoh.com/f.zip", ProbeReading.resolveLocation(base, "https://cdn.contoh.com/f.zip"))
        assertNull(ProbeReading.resolveLocation(base, ""))
        assertNull(ProbeReading.resolveLocation(base, null))
    }

    @Test fun uaWindowsSatuSumber() {
        assertEquals(
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36",
            ProbeReading.UA_WINDOWS,
        )
    }

    @Test fun total206NegatifDianggapTakTerbaca() {
        assertEquals(0L, ProbeReading.total206("bytes 0-0/-5"))
    }
}
