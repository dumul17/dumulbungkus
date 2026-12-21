package app.dumulbungkus

import app.dumulbungkus.adblock.HostList
import app.dumulbungkus.core.Site
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.IOException

/** v0.36.107: [HostList] dan [Site.isBroad]. */
class HostListTest {
    @Test fun normalAdHostsAreValid() {
        assertTrue(HostList.valid("doubleclick.net"))
        assertTrue(HostList.valid("ads.example.com"))
        assertTrue(HostList.valid("pgl.yoyo.org"))
        assertTrue(HostList.valid("xn--80ak6aa92e.com"))
    }

    @Test fun publicSuffixesAreRejected() {
        assertFalse(HostList.valid("co.id"))
        assertFalse(HostList.valid("co.uk"))
        assertFalse(HostList.valid("com"))
        assertTrue(HostList.valid("ads.co.id")) // domain utuh di bawah akhiran dua label
        assertTrue(HostList.valid("track.co.uk"))
    }

    @Test fun platformsAreRejectedButSpecificTenantsAreNot() {
        assertFalse(HostList.valid("github.io"))
        assertFalse(HostList.valid("blogspot.com"))
        assertFalse(HostList.valid("s3.amazonaws.com"))
        assertFalse(HostList.valid("pages.dev"))
        assertTrue(HostList.valid("iklan.blogspot.com"))
        assertTrue(HostList.valid("spam.github.io"))
    }

    @Test fun malformedHostsAreRejected() {
        assertFalse(HostList.valid(""))
        assertFalse(HostList.valid("localhost"))
        assertFalse(HostList.valid("bad_host.com"))
        assertFalse(HostList.valid("-x.com"))
        assertFalse(HostList.valid("a..b.com"))
        assertFalse(HostList.valid(".example.com"))
        assertFalse(HostList.valid("example.com."))
        assertFalse(HostList.valid("Example.com")) // pemanggil sudah menurunkan huruf
        assertFalse(HostList.valid("a".repeat(250) + ".com"))
    }

    @Test fun isBroadIgnoresIpsAndSingleLabels() {
        assertFalse(Site.isBroad("10.0.0.1"))
        assertFalse(Site.isBroad("localhost"))
        assertFalse(Site.isBroad(""))
        assertTrue(Site.isBroad("CO.ID."))
        assertFalse(Site.isBroad("example.com"))
    }

    @Test fun cappedStreamPassesWithinLimit() {
        val data = ByteArray(10) { it.toByte() }
        val out = HostList.capped(ByteArrayInputStream(data), 10, "daftar terlalu besar").readBytes()
        assertEquals(10, out.size)
    }

    @Test fun cappedStreamStopsBeyondLimit() {
        try {
            HostList.capped(ByteArrayInputStream(ByteArray(11)), 10, "daftar terlalu besar").readBytes()
            fail("seharusnya melempar IOException")
        } catch (e: IOException) {
            assertTrue(e.message!!.contains("terlalu besar"))
        }
    }

    @Test fun cappedStreamCountsSingleByteReads() {
        val s = HostList.capped(ByteArrayInputStream(ByteArray(3)), 2, "daftar terlalu besar")
        s.read()
        s.read()
        try {
            s.read()
            fail("seharusnya melempar IOException")
        } catch (e: IOException) {
            assertTrue(e.message!!.contains("terlalu besar"))
        }
    }
}
