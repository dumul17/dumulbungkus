package app.dumulbungkus.download

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FolderRetryCardTest {
    private fun match(target: String, items: List<String>) =
        DownloadHub.isFolderRetryOf("content://tree/a", listOf("1.mp4", "2.mp4"), target, items)

    @Test
    fun folderDanFileSamaDianggapCobaUlang() {
        assertTrue(match("content://tree/a", listOf("2.mp4", "1.mp4")))
    }

    @Test
    fun folderAtauFileBedaTidakMembuangKartu() {
        assertFalse(match("content://tree/b", listOf("1.mp4", "2.mp4")))
        assertFalse(match("content://tree/a", listOf("1.mp4")))
        assertFalse(match("content://tree/a", listOf("3.mp4", "4.mp4")))
    }
}
