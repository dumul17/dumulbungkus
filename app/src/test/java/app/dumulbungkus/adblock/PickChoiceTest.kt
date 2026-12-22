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
    @Test
    fun awalanBersamaKeluargaBanner() {
        val page = listOf("https://www.gambar123.com/pic/o/logo_001.png") +
            listOf("maluku", "penta", "diva11", "holy").map { "https://www.gambar123.com/xf/tramp/xyz_$it.gif" }
        assertEquals("/xf/tramp/" to 5, PickChoice.prefixPath(page[1], page))
    }

    @Test
    fun awalanGenerikDanSendirianDitolak() {
        val thumbs = listOf("nov_1.jpg", "nov_2.jpg", "nov_3.jpg", "nov_4.jpg", "konten_1.jpg")
            .map { "https://assets.example.video/thumbs/$it" }
        assertEquals("/thumbs/nov_" to 4, PickChoice.prefixPath(thumbs[0], thumbs))
        assertNull(PickChoice.prefixPath(thumbs[4], thumbs))
    }
}
