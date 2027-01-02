package app.dumulbungkus.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DownloadDnsTest {
    @Test fun pilihanDanValidasiCustom() {
        assertEquals(DownloadDns.Choice.SYSTEM, DownloadDns.Choice.of("ngawur"))
        assertEquals(DownloadDns.Choice.CLOUDFLARE, DownloadDns.Choice.of("cloudflare"))
        assertTrue(DownloadDns.validCustom("https://dns.example/dns-query"))
        assertFalse(DownloadDns.validCustom("http://dns.example/dns-query"))
        assertFalse(DownloadDns.validCustom("bukan url"))
        assertFalse(DownloadDns.validCustom("https://user:pass@dns.example/dns-query"))
    }

    @Test fun customTidakValidGagalJujur() {
        DownloadDns.choice = DownloadDns.Choice.CUSTOM
        DownloadDns.customUrl = "bukan url"
        try {
            DownloadDns.dns.lookup("example.com")
            org.junit.Assert.fail("harusnya gagal, bukan balik ke sistem")
        } catch (_: java.net.UnknownHostException) {
        } finally {
            DownloadDns.choice = DownloadDns.Choice.SYSTEM
            DownloadDns.customUrl = ""
        }
    }
}
