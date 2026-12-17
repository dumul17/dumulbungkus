package app.dumulbungkus.core

import org.junit.Assert.assertEquals
import org.junit.Test

/** v0.36.349: karakterisasi [UrlHost] dan [LinkClean] sesudah pindah ke core. */
class LinkCleanTest {
    @Test fun hostOfMembuangSkemaWwwDanSisaAlamat() {
        assertEquals("youtube.com", UrlHost.hostOf("  HTTPS://www.YouTube.com/watch?v=1#t "))
        assertEquals("example.com", UrlHost.hostOf("example.com?x=1"))
    }

    @Test fun pelacakDibuangParameterLainDanFragmenTetap() {
        assertEquals("https://a.com/p?id=1#x", LinkClean.clean("https://a.com/p?utm_source=z&id=1&fbclid=2#x"))
        assertEquals("https://a.com/p", LinkClean.clean("https://a.com/p?gclid=2"))
    }

    @Test fun siHanyaDibuangDiYoutubeDanSpotify() {
        assertEquals("https://youtu.be/abc", LinkClean.clean("https://youtu.be/abc?si=9"))
        assertEquals("https://a.com/?si=9", LinkClean.clean("https://a.com/?si=9"))
    }
}
