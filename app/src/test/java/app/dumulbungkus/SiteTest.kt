package app.dumulbungkus

import app.dumulbungkus.adblock.RedirectGuard
import app.dumulbungkus.adblock.Site
import app.dumulbungkus.extract.TeraBoxExtractor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SiteTest {
    @Test fun subdomainSiblingsAreOneSite() {
        assertEquals("example.com", Site.of("app.example.com"))
        assertTrue(Site.same("app.example.com", "analytics.example.com"))
        assertTrue(Site.same("example.com", "analytics.example.com"))
        assertTrue(Site.same("analytics.example.com", "example.com")) // simetris
    }

    @Test fun differentRegistrableDomainsAreDifferentSites() {
        assertFalse(Site.same("example.com", "example.org"))
        assertFalse(Site.same("example.com", "notexample.com"))
        assertFalse(Site.same("terabox.com", "terabox.com.evil.example")) // nama TeraBox di depan domain lain tidak menjadikannya situs TeraBox
        assertTrue(Site.same("evil.example", "terabox.com.evil.example")) // tapi itu subdomain evil.example sendiri: satu situs dengannya
    }

    @Test fun twoLabelPublicSuffix() {
        assertEquals("ads.co.id", Site.of("ads.co.id"))
        assertEquals("track.co.uk", Site.of("track.co.uk"))
        assertEquals("shop.co.id", Site.of("www.shop.co.id"))
        assertFalse(Site.same("a.co.id", "b.co.id"))
        assertFalse(Site.isSub("ads.co.id"))
        assertTrue(Site.isSub("ads.x.com"))
        assertTrue(Site.isSub("ads.x.co.id"))
        assertFalse(Site.isSub("x.com"))
    }

    @Test fun platformTenantsAreSeparateSites() {
        assertEquals("a.github.io", Site.of("a.github.io"))
        assertEquals("b.github.io", Site.of("x.b.github.io"))
        assertFalse(Site.same("a.github.io", "b.github.io"))
        assertTrue(Site.same("a.github.io", "www.a.github.io"))
        assertFalse(Site.same("a.blogspot.com", "b.blogspot.com"))
        assertFalse(Site.isSub("a.github.io"))
    }

    @Test fun ipAndSingleLabelHosts() {
        assertEquals("10.0.0.1", Site.of("10.0.0.1"))
        assertFalse(Site.same("192.168.1.5", "192.168.2.5")) // bukan "situs" yang sama hanya karena dua oktet akhir mirip
        assertFalse(Site.same("10.0.0.1", "10.0.0.2"))
        assertEquals("localhost", Site.of("localhost"))
        assertEquals("::1", Site.of("::1"))
    }

    @Test fun normalization() {
        assertEquals("example.com", Site.of("Example.COM."))
        assertEquals("", Site.of(""))
        assertFalse(Site.same("", "example.com"))
        assertTrue(Site.same("", ""))
    }

    @Test fun redirectGuardUsesSameDefinition() {
        assertTrue(RedirectGuard.sameSite("d.terabox.com", "data.terabox.com"))
        assertFalse(RedirectGuard.sameSite("terabox.com", "terabox.com.evil.example"))
        assertFalse(RedirectGuard.sameSite("a.github.io", "b.github.io"))
        assertFalse(RedirectGuard.sameSite("192.168.1.5", "192.168.2.5"))
    }

    @Test fun teraBoxHostMustBeExactOrSubdomain() {
        assertTrue(TeraBoxExtractor.isTeraBoxHost("dm.terabox.app"))
        assertTrue(TeraBoxExtractor.isTeraBoxHost("terabox.com"))
        assertFalse(TeraBoxExtractor.isTeraBoxHost("terabox.com.evil.example"))
        assertFalse(TeraBoxExtractor.isTeraBoxHost("evil.example"))
        assertTrue(TeraBoxExtractor.isValidTeraBoxUrl("https://www.terabox.com/s/1abc"))
        assertTrue(TeraBoxExtractor.isValidTeraBoxUrl("terabox.com/s/1abc"))
        assertFalse(TeraBoxExtractor.isValidTeraBoxUrl("https://evil.example/?x=terabox.com"))
        assertFalse(TeraBoxExtractor.isValidTeraBoxUrl("https://terabox.com.evil.example/s/1abc"))
        assertFalse(TeraBoxExtractor.isValidTeraBoxUrl(""))
    }
}
