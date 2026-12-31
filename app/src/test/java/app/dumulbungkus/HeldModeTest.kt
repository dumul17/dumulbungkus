package app.dumulbungkus
class HeldModeTest {
    @org.junit.Test fun capModeDikunci() {
        val a = AkarSumber.berkas("browser/BrowserActivity.kt").readText()
        val h = AkarSumber.berkas("browser/page/HeldWebs.kt").readText()
        org.junit.Assert.assertEquals(1, a.lines().count { it.trim() == "if (reuse != null && (reuse.dead || url != null || reuse.listTest != AdBlock.listTest)) {" })
        org.junit.Assert.assertEquals(1, a.lines().count { it.trim() == "val keepAlive = reuse?.takeIf { !it.dead && url == null && it.listTest == AdBlock.listTest }" })
        org.junit.Assert.assertEquals(1, h.split("Held(t, w, listTest)").size - 1)
        org.junit.Assert.assertEquals(1, h.split("val listTest: Boolean)").size - 1)
        org.junit.Assert.assertEquals(0, h.split("val listTest: Boolean =").size - 1)
        org.junit.Assert.assertEquals(1, a.split("heldWebs.hold(t, web, pageListTest,").size - 1)
        org.junit.Assert.assertEquals(1, a.lines().count { it.trim() == "override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) { pageListTest = AdBlock.listTest; pageEvents.started(view, url) }" })
        org.junit.Assert.assertEquals(1, a.lines().count { it.trim() == "if (keepAlive != null) pageListTest = keepAlive.listTest" })
        org.junit.Assert.assertEquals(1, a.split("""    @Volatile
    private var pageUrl = ""
        set(value) {
            field = value
            pageHost = AdBlock.hostOf(value)
        }
    private var pageListTest = false""").size - 1)
    }
}
