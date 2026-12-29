package app.dumulbungkus.backup

import app.dumulbungkus.AkarSumber
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** v0.36.693: login hanya diterima dari cadangan terenkripsi; berkas polos tidak menanam sesi TeraBox. */
class BackupParseTest {
    @Test fun pengaturanAsingSajaDitolak() {
        val asing = """{"app":"dumulbungkus-backup","schema":1,"settings":{"asing":true}}"""
        assertTrue(runCatching { Backup.parse(asing, allowLogin = false) }.isFailure)
    }

    @Test fun pengaturanBertipeSalahDitolak() {
        val rusak = """{"app":"dumulbungkus-backup","schema":1,"settings":{"wifi_only":"ya"}}"""
        assertTrue(runCatching { Backup.parse(rusak, allowLogin = false) }.isFailure)
    }

    private fun berkas(login: String) =
        """{"app":"dumulbungkus-backup","schema":1,"settings":{"wifi_only":true},"history":[{"link":"a"},{"link":"b"},{},1]$login}"""

    private val denganLogin = berkas(""","login":{"terabox":{"cookie":"sesi=abc","snap":"snap"}}""")

    @Test fun loginPolosDibuangDanDikabarkan() {
        val p = Backup.parse(denganLogin, allowLogin = false)
        assertFalse(p.hasTera)
        assertTrue(p.loginDropped)
        // isi lain tetap diterima
        assertTrue(p.settings.optBoolean("wifi_only"))
        assertEquals(2, p.historyCount)
    }

    @Test fun loginTerenkripsiDiterima() {
        val p = Backup.parse(denganLogin, allowLogin = true)
        assertTrue(p.hasTera)
        assertEquals("sesi=abc", p.teraCookie)
        assertFalse(p.loginDropped)
    }

    @Test fun tanpaLoginTidakAdaYangDibuang() {
        val p = Backup.parse(berkas(""), allowLogin = false)
        assertFalse(p.hasTera)
        assertFalse(p.loginDropped)
        val kosong = Backup.parse(berkas(""","login":{"terabox":{"cookie":"","snap":""}}"""), allowLogin = false)
        assertFalse(kosong.loginDropped)
    }

    @Test fun cadanganKosongDitolak() {
        val kosong = """{"app":"dumulbungkus-backup","schema":1,"settings":{},"history":[]}"""
        assertTrue(runCatching { Backup.parse(kosong, allowLogin = false) }.isFailure)
    }

    @Test fun pemanggilMemilihAllowLoginSesuaiJalurnya() {
        val src = AkarSumber.berkas("ui/BackupCard.kt").readText()
        assertTrue("Backup.parse(text, allowLogin = false)" in src)
        assertTrue("Backup.parse(plain, allowLogin = true)" in src)
        assertTrue("p.loginDropped" in src)
    }
}
