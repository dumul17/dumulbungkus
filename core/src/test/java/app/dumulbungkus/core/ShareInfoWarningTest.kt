package app.dumulbungkus.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** v0.36.683: peringatan daftar sebagian digabung jujur, nol berjumlah tidak jadi peringatan palsu. */
class ShareInfoWarningTest {
    @Test fun nolBerjumlahDibuangDanSejenisDigabung() {
        val w = ShareInfo.warningsOf(
            ShareInfo.Warning(ShareInfo.Warning.Kind.SKIPPED, 0),
            ShareInfo.Warning(ShareInfo.Warning.Kind.FOLDER_FAILED, 2),
            ShareInfo.Warning(ShareInfo.Warning.Kind.FOLDER_FAILED, 3),
            null,
        )
        assertEquals(listOf(ShareInfo.Warning(ShareInfo.Warning.Kind.FOLDER_FAILED, 5)), w)
    }

    @Test fun truncasiTakDiketahuiTidakMengakuTotal() {
        val w = ShareInfo.warningsOf(
            ShareInfo.Warning(ShareInfo.Warning.Kind.TRUNCATED, 7),
            ShareInfo.Warning(ShareInfo.Warning.Kind.TRUNCATED),
        )
        assertEquals(listOf(ShareInfo.Warning(ShareInfo.Warning.Kind.TRUNCATED, 0)), w)
        assertTrue(ShareInfo("t", emptyList()).warnings.isEmpty())
    }
}
