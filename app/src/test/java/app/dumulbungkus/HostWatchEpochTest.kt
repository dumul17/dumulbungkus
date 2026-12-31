package app.dumulbungkus

class HostWatchEpochTest {
    @org.junit.Before @org.junit.After fun bersih() = app.dumulbungkus.browser.tools.HostWatch.clear()
    @org.junit.Test fun epochLamaDitolak() {
        val e = app.dumulbungkus.browser.tools.HostWatch.epoch
        app.dumulbungkus.browser.tools.HostWatch.clear()
        org.junit.Assert.assertTrue(app.dumulbungkus.browser.tools.HostWatch.epoch > e)
        app.dumulbungkus.browser.tools.HostWatch.note("ads.example", "a.example", "js", "GET", true, 90, e)
        org.junit.Assert.assertTrue(app.dumulbungkus.browser.tools.HostWatch.snapshot().none { it.host == "ads.example" })
        app.dumulbungkus.browser.tools.HostWatch.note("ads.example", "a.example", "js", "GET", true, 90, app.dumulbungkus.browser.tools.HostWatch.epoch)
        org.junit.Assert.assertTrue(app.dumulbungkus.browser.tools.HostWatch.snapshot().any { it.host == "ads.example" })
    }
}
class HostWatchNoteTapEpochTest {
    @org.junit.Before @org.junit.After fun bersih() = app.dumulbungkus.browser.tools.HostWatch.clear()
    @org.junit.Test fun noteTapEpochLamaDitolak() {
        val e = app.dumulbungkus.browser.tools.HostWatch.epoch
        app.dumulbungkus.browser.tools.HostWatch.clear()
        app.dumulbungkus.browser.tools.HostWatch.noteTap("a.example", e)
        app.dumulbungkus.browser.tools.HostWatch.note("cdn.a.example", "b.example", "js", "GET", true, 90, app.dumulbungkus.browser.tools.HostWatch.epoch)
        org.junit.Assert.assertFalse(app.dumulbungkus.browser.tools.HostWatch.snapshot().first { it.host == "cdn.a.example" }.tapped)
        app.dumulbungkus.browser.tools.HostWatch.noteTap("a.example", app.dumulbungkus.browser.tools.HostWatch.epoch)
        org.junit.Assert.assertTrue(app.dumulbungkus.browser.tools.HostWatch.snapshot().first { it.host == "cdn.a.example" }.tapped)
    }
}
