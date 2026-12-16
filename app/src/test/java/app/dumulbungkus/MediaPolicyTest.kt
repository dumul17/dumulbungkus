package app.dumulbungkus

import app.dumulbungkus.browser.MediaPolicy
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** v0.36.158/v0.36.239: autoplay hanya di host YouTube dan rute feed vertikal. */
class MediaPolicyTest {
    @Test fun youtubeHostsAutoplay() {
        for (h in listOf("youtube.com", "m.youtube.com", "www.youtube.com", "music.youtube.com", "youtu.be", "www.youtube-nocookie.com", "YouTube.com", "youtube.com."))
            assertTrue(h, MediaPolicy.autoplayHost(h))
    }

    @Test fun otherHostsNeedGesture() {
        for (h in listOf("", "example.com", "news.example", "notyoutube.com", "youtube.com.evil.example", "evilyoutu.be", "youtube.co", "fakeyoutube-nocookie.com"))
            assertFalse(h, MediaPolicy.autoplayHost(h))
        assertTrue(MediaPolicy.requiresGesture("example.com"))
        assertFalse(MediaPolicy.requiresGesture("m.youtube.com"))
    }

    @Test fun verticalFeedRouteNeedsNoGesture() {
        assertFalse(MediaPolicy.requiresGesture("www.facebook.com", "https://www.facebook.com/reel/1"))
        assertFalse(MediaPolicy.requiresGesture("www.instagram.com", "https://www.instagram.com/reels/"))
        assertFalse(MediaPolicy.requiresGesture("m.youtube.com", "https://m.youtube.com/shorts/1"))
    }

    @Test fun feedOutsideVerticalRouteStillNeedsGesture() {
        assertTrue(MediaPolicy.requiresGesture("www.facebook.com", "https://www.facebook.com/"))
        assertTrue(MediaPolicy.requiresGesture("www.instagram.com", "https://www.instagram.com/explore/"))
        assertTrue(MediaPolicy.requiresGesture("www.facebook.com", null))
    }
}
