package app.dumulbungkus

import app.dumulbungkus.storage.Sessions
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** v0.36.563 (M10): penanda terputus folder dikunci uri+folder+link, bukan uri+folder saja. */
class SessionsMarkTest {
    private val linkA = "https://www.terabox.com/s/1aaa"
    private val linkB = "https://www.terabox.com/s/1bbb"

    @Test fun folderTreeSamaLinkBedaBukanMiliknya() {
        assertFalse(Sessions.ownsMark("tree", true, linkA, "tree", true, linkB))
        assertTrue(Sessions.ownsMark("tree", true, linkA, "tree", true, linkA))
    }

    @Test fun zipKuncinyaAlamatSaja() {
        assertTrue(Sessions.ownsMark("zip", false, linkA, "zip", false, linkB))
        assertFalse(Sessions.ownsMark("zip", false, linkA, "zip2", false, linkA))
        assertFalse(Sessions.ownsMark("tree", true, linkA, "tree", false, linkA))
    }
}
