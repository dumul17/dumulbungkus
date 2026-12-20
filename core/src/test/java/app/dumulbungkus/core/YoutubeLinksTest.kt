package app.dumulbungkus.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Batch 1 YouTube (branch): vektor pengenal videoId. */
class YoutubeLinksTest {
    private val id = "dQw4w9WgXcQ"

    @Test fun bentukYangDikenal() {
        assertEquals(id, YoutubeLinks.videoId("https://www.youtube.com/watch?v=$id"))
        assertEquals(id, YoutubeLinks.videoId("https://www.youtube.com/watch?t=42&v=$id&list=PLx"))
        assertEquals(id, YoutubeLinks.videoId("https://m.youtube.com/watch?v=$id"))
        assertEquals(id, YoutubeLinks.videoId("https://music.youtube.com/watch?v=$id"))
        assertEquals(id, YoutubeLinks.videoId("https://www.youtube.com/shorts/$id"))
        assertEquals(id, YoutubeLinks.videoId("https://www.youtube.com/live/$id?si=abc"))
        assertEquals(id, YoutubeLinks.videoId("https://www.youtube-nocookie.com/embed/$id"))
        assertEquals(id, YoutubeLinks.videoId("https://youtu.be/$id?t=9"))
    }

    @Test fun hostMiripDitolak() {
        assertNull(YoutubeLinks.videoId("https://youtube.com.evil.example/watch?v=$id"))
        assertNull(YoutubeLinks.videoId("https://notyoutube.com/watch?v=$id"))
        assertNull(YoutubeLinks.videoId("https://evil.example/watch?v=$id"))
        assertNull(YoutubeLinks.videoId("https://youtu.be.evil.example/$id"))
    }

    @Test fun idRusakDanJalurLainDitolak() {
        assertNull(YoutubeLinks.videoId("https://www.youtube.com/watch?v=pendek"))
        assertNull(YoutubeLinks.videoId("https://www.youtube.com/watch"))
        assertNull(YoutubeLinks.videoId("https://www.youtube.com/feed/subscriptions"))
        assertNull(YoutubeLinks.videoId("https://www.youtube.com/clip/Ugkx1234567890"))
        assertNull(YoutubeLinks.videoId("bukan alamat"))
        assertNull(YoutubeLinks.videoId(""))
    }
}
