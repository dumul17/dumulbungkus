package app.dumulbungkus.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** v0.36.813: parser form "Download anyway". Fixture ini tiruan bentuk yang dikenal umum, bukan tangkapan asli. */
class DriveConfirmTest {
    private val id = "1234567890abcdef"
    private val diminta = DriveLinks.downloadUrl(id)

    private fun halaman(
        action: String = "https://drive.usercontent.google.com/download",
        fileId: String = id,
        extra: String = "",
    ) = """<html><head><title>Google Drive - Virus scan warning</title></head><body>
        <form id="download-form" action="$action" method="get">
        <input type="submit" id="uc-download-link" value="Download anyway"/>
        <input type="hidden" name="id" value="$fileId">
        <input type="hidden" name="export" value="download">
        <input type="hidden" name="confirm" value="t">
        <input type="hidden" name="uuid" value="aaaa-bbbb">
        $extra</form></body></html>"""

    @Test fun formDikenalJadiAlamat() {
        assertEquals(
            "https://drive.usercontent.google.com/download?id=$id&export=download&confirm=t&uuid=aaaa-bbbb",
            DriveConfirm.confirmUrl(halaman(), diminta),
        )
    }

    @Test fun fieldAsingDibuangDanResourceKeyDipertahankan() {
        val url = DriveConfirm.confirmUrl(
            halaman(extra = """<input type="hidden" name="jahat" value="1">"""),
            DriveLinks.downloadUrl(id, "0-kunci"),
        )
        assertEquals(
            "https://drive.usercontent.google.com/download?id=$id&export=download&confirm=t&uuid=aaaa-bbbb&resourcekey=0-kunci",
            url,
        )
    }

    @Test fun tujuanAtauFileLainDitolak() {
        for (a in listOf(
            "https://evil.example/download",
            "http://drive.usercontent.google.com/download",
            "https://drive.usercontent.google.com.evil.example/download",
            "https://drive.usercontent.google.com/lain",
            "https://user@drive.usercontent.google.com/download",
            "/download",
        )) assertNull(a, DriveConfirm.confirmUrl(halaman(action = a), diminta))
        assertNull(DriveConfirm.confirmUrl(halaman(fileId = "fileLain12345"), diminta))
        assertNull(DriveConfirm.confirmUrl("<html>Sign in</html>", diminta))
    }
}
