package app.dumulbungkus.adblock

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PickChoiceTest {
    @Test
    fun kembaranDikenaliLintasDomain() {
        assertTrue(PickChoice.isTwin("assets.kingbokep.video", "kingbokep.tv"))
        assertTrue(PickChoice.isTwin("cdn-kingbokep.com", "kingbokep.tv"))
        assertFalse(PickChoice.isTwin("adserver.example.com", "kingbokep.tv"))
    }

    @Test
    fun hanyaPathGambar() {
        assertEquals("/img/banner.gif", PickChoice.imagePath("https://a.example.com/img/Banner.gif?x=1"))
        assertNull(PickChoice.imagePath("https://a.example.com/frame.html"))
        assertNull(PickChoice.imagePath("https://a.example.com/a.js"))
    }
}
