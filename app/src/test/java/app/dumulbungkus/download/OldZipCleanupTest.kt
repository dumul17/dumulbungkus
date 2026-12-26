package app.dumulbungkus.download

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** v0.36.310: karakterisasi ambang "zip baru masuk akal". */
class OldZipCleanupTest {
    @Test fun zipBaruKosongTidakAman() {
        assertFalse(OldZipCleanup.safeSize(0, 0))
    }

    @Test fun kelonggaran64KbPersisDiBatas() {
        assertTrue(OldZipCleanup.safeSize(1_000_000 - 65_536, 1_000_000))
        assertFalse(OldZipCleanup.safeSize(1_000_000 - 65_537, 1_000_000))
    }

    /** v0.36.562 (H4): hapus otomatis mensyaratkan gabungan lengkap; belum lengkap tidak pernah otomatis. */
    @Test fun hapusOtomatisHanyaKalauLengkap() {
        assertTrue(OldZipCleanup.autoDeleteAllowed(pref = true, safe = true, allOk = true))
        assertFalse(OldZipCleanup.autoDeleteAllowed(pref = true, safe = true, allOk = false))
        assertFalse(OldZipCleanup.autoDeleteAllowed(pref = true, safe = false, allOk = true))
        assertFalse(OldZipCleanup.autoDeleteAllowed(pref = false, safe = true, allOk = true))
    }
    /** v0.36.630: dialog tidak boleh mengklaim tercakup bila ukuran tidak masuk akal atau ada file gagal. */
    @Test fun dialogHanyaLengkapKalauAmanDanSemuaBerhasil() {
        assertTrue(OldZipCleanup.dialogComplete(safe = true, allOk = true))
        assertFalse(OldZipCleanup.dialogComplete(safe = true, allOk = false))
        assertFalse(OldZipCleanup.dialogComplete(safe = false, allOk = true))
        assertFalse(OldZipCleanup.dialogComplete(safe = false, allOk = false))
    }
}
