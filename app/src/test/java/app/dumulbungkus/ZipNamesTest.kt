package app.dumulbungkus

import org.junit.Assert.assertEquals
import org.junit.Test

/** v0.36.106: [ZipNames]. */
class ZipNamesTest {
    @Test fun reportNameIsReserved() {
        val used = ZipNames.newUsed()
        assertEquals("_gagal (2).txt", ZipNames.unique("_gagal.txt", used))
        assertEquals("_gagal (3).txt", ZipNames.unique("_gagal.txt", used))
    }

    @Test fun reportNameInsideFolderIsNotACollision() {
        val used = ZipNames.newUsed()
        assertEquals("Album/_gagal.txt", ZipNames.unique("Album/_gagal.txt", used))
    }

    @Test fun duplicatesGetNumbered() {
        val used = ZipNames.newUsed()
        assertEquals("a.mp4", ZipNames.unique("a.mp4", used))
        assertEquals("a (2).mp4", ZipNames.unique("a.mp4", used))
        assertEquals("a (3).mp4", ZipNames.unique("a.mp4", used))
        assertEquals("Dir/b.v2.txt", ZipNames.unique("Dir/b.v2.txt", used))
        assertEquals("Dir/b.v2 (2).txt", ZipNames.unique("Dir/b.v2.txt", used))
    }

    @Test fun dotInFolderIsNotAnExtension() {
        val used = ZipNames.newUsed()
        assertEquals("v1.2/data", ZipNames.unique("v1.2/data", used))
        assertEquals("v1.2/data (2)", ZipNames.unique("v1.2/data", used))
    }

    @Test fun reportNameMatchesZipDirectory() {
        assertEquals(ZipDirectory.REPORT_NAME, "_gagal.txt")
    }
}
