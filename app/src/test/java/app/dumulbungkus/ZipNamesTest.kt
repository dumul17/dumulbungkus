package app.dumulbungkus

import app.dumulbungkus.download.ZipDirectory
import app.dumulbungkus.download.ZipNames
import app.dumulbungkus.extract.RemoteFile
import app.dumulbungkus.extract.ShareInfo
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

    @Test fun folderModeDoesNotReserveReportName() {
        // v0.36.109: mode folder tidak menulis laporan, jadi file asli bernama _gagal.txt memakai namanya sendiri
        val used = ZipNames.newUsed(reserveReport = false)
        assertEquals("_gagal.txt", ZipNames.unique("_gagal.txt", used))
        assertEquals("_gagal (2).txt", ZipNames.unique("_gagal.txt", used))
    }

    private fun f(path: String, name: String = path.substringAfterLast('/'), source: String = "terabox") =
        RemoteFile(path = path, name = name, size = 1, dlink = "x", source = source)

    @Test fun zipNameUsesShareTitle() {
        val info = ShareInfo("Album Foto", listOf(f("a.jpg"), f("b.jpg")))
        assertEquals("Album Foto.zip", ZipNames.fileName(info))
    }

    @Test fun zipNameSkipsTitleThatIsAFileName() {
        // v0.35: title TeraBox kadang nama salah satu file; pakai folder teratas
        val info = ShareInfo("002.mp4", listOf(f("Seri/001.mp4"), f("Seri/002.mp4")))
        assertEquals("Seri.zip", ZipNames.fileName(info))
    }

    @Test fun zipNameFallsBackToSourceId() {
        val info = ShareInfo("", listOf(f("a.jpg", source = "pixeldrain"), f("b.jpg", source = "pixeldrain")))
        assertEquals("pixeldrain.zip", ZipNames.fileName(info))
    }

    @Test fun zipNameReplacesIllegalChars() {
        val info = ShareInfo("a:b*c?d", listOf(f("x.jpg"), f("y.jpg")))
        assertEquals("a_b_c_d.zip", ZipNames.fileName(info))
    }
}
