package app.dumulbungkus.extract

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** v0.36.108: [TeraBoxExtractor.extractSurl] hanya menghasilkan kode share, bukan potongan alamat. */
class TeraBoxSurlTest {
    @Test fun fromPathAndQuery() {
        assertEquals("AbC_d-9", TeraBoxExtractor.extractSurl("https://www.terabox.com/s/1AbC_d-9"))
        assertEquals("Abc123", TeraBoxExtractor.extractSurl("https://terabox.com/wap/share/filelist?surl=Abc123"))
    }

    @Test fun bareCode() {
        assertEquals("Abc123", TeraBoxExtractor.extractSurl("1Abc123"))
        assertEquals("Abc123", TeraBoxExtractor.extractSurl("Abc123"))
        assertEquals("Abc123", TeraBoxExtractor.extractSurl("  Abc123  "))
        assertEquals("Abc123", TeraBoxExtractor.extractSurl("1Abc123?pwd=1234"))
    }

    @Test fun addressFragmentsAreNotCodes() {
        assertNull(TeraBoxExtractor.extractSurl("https://evil.example/"))
        assertNull(TeraBoxExtractor.extractSurl("terabox.com/foo"))
        assertNull(TeraBoxExtractor.extractSurl(""))
    }
}
