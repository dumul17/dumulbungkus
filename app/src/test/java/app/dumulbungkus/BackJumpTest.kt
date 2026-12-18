package app.dumulbungkus

import app.dumulbungkus.browser.tools.BackJump
import org.junit.Assert.assertEquals
import org.junit.Test

/** v0.36.371: Kembali dari rangkaian reel langsung ke beranda (SPA, tanpa muat ulang), bukan reel demi reel. */
class BackJumpTest {
    private val home = "https://m.facebook.com/"
    private fun reel(n: Int) = "https://m.facebook.com/reel/$n"

    @Test fun dariReelKeBerandaSatuLompatan() {
        val u = listOf(home, reel(1), reel(2), reel(3))
        assertEquals(3, BackJump.stepsOutOfVertical(u, 3))
        assertEquals(1, BackJump.stepsOutOfVertical(u, 1))
    }

    @Test fun halamanBiasaSatuLangkah() {
        val u = listOf(home, "https://m.facebook.com/groups/1")
        assertEquals(1, BackJump.stepsOutOfVertical(u, 1))
    }

    @Test fun seluruhRiwayatReelSatuLangkah() {
        val u = listOf(reel(1), reel(2), reel(3))
        assertEquals(1, BackJump.stepsOutOfVertical(u, 2))
    }

    @Test fun indeksAneh() {
        assertEquals(1, BackJump.stepsOutOfVertical(emptyList(), 0))
        assertEquals(1, BackJump.stepsOutOfVertical(listOf(home), 5))
        assertEquals(2, BackJump.stepsOutOfVertical(listOf(home, null.let { reel(1) }, reel(2)), 2))
    }

    @Test fun shortsYoutubeIkut() {
        val u = listOf("https://m.youtube.com/", "https://m.youtube.com/shorts/a", "https://m.youtube.com/shorts/b")
        assertEquals(2, BackJump.stepsOutOfVertical(u, 2))
    }
}
