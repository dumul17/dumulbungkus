package app.dumulbungkus

import app.dumulbungkus.storage.Updater
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.36.448 (updater opt-in): app tanpa server tidak menghubungi GitHub sebelum pengguna bilang ya.
 * Gerbang cek otomatis ([Updater.shouldAutoCheck]) dan pagar sumber: bawaan [Prefs.updateAuto] mati, dan pintu otomatis lewat gerbang itu.
 */
class UpdaterOptInTest {
    private val enamJam = Updater.AUTO_EVERY_MS

    @Test fun matiTidakPernahMengecekWalauSudahLama() {
        assertFalse(Updater.shouldAutoCheck(auto = false, now = 10 * enamJam, lastCheck = 0L))
        assertFalse(Updater.shouldAutoCheck(auto = false, now = Long.MAX_VALUE / 2, lastCheck = 0L))
    }

    @Test fun nyalaMengecekHanyaSetelahJeda() {
        assertTrue(Updater.shouldAutoCheck(auto = true, now = enamJam, lastCheck = 0L))
        assertFalse(Updater.shouldAutoCheck(auto = true, now = enamJam - 1, lastCheck = 0L))
        assertFalse(Updater.shouldAutoCheck(auto = true, now = 5000L, lastCheck = 5000L))
    }

    private fun prefsKode() = AkarSumber.berkas("storage/Prefs.kt").readText()

    @Test fun bawaanCekOtomatisMati() {
        assertTrue(prefsKode().contains("getBoolean(KEY_UPDATE_AUTO, false)"))
        assertFalse(prefsKode().contains("getBoolean(KEY_UPDATE_AUTO, true)"))
    }

    @Test fun pemasangLamaYangSudahMemilihTidakDitanyaLagi() {
        val kode = prefsKode()
        assertTrue(kode.contains("sp.contains(KEY_UPDATE_AUTO)"))
        assertTrue(kode.contains("KEY_UPDATE_ASKED"))
    }

    private fun stringsId() = AkarSumber.akarSemua()
        .map { java.io.File(it.parentFile.parentFile.parentFile, "res/values/strings.xml") }
        .first { it.isFile }.readText()

    /** v0.36.459: gerbang F-Droid, teks persetujuan jujur bahwa APK pembaruan datang dari GitHub, di luar pemeriksaan F-Droid. */
    @Test fun teksPersetujuanMenyebutUnduhanDiLuarPemeriksaanFDroid() {
        val xml = stringsId()
        for (nama in listOf("update_ask_body", "update_opt_auto_desc")) {
            val isi = Regex("""<string name="$nama">(.*?)</string>""", RegexOption.DOT_MATCHES_ALL).find(xml)!!.groupValues[1]
            assertTrue("$nama harus menyebut GitHub", isi.contains("GitHub"))
            assertTrue("$nama harus menyebut di luar pemeriksaan F-Droid", isi.contains("di luar pemeriksaan F-Droid"))
        }
    }

    /** v0.36.460: permukaan ketiga, dialog "Update tersedia" menampilkan baris sumber unduhan. */
    @Test fun dialogUpdateTersediaMenampilkanBarisSumber() {
        val isi = Regex("""<string name="update_source">(.*?)</string>""").find(stringsId())!!.groupValues[1]
        assertTrue(isi.contains("GitHub") && isi.contains("di luar pemeriksaan F-Droid"))
        assertTrue(AkarSumber.berkas("ui/UpdateDialog.kt").readText().contains("R.string.update_source"))
    }

    @Test fun cekOtomatisDiActivityLewatGerbang() {
        val host = AkarSumber.berkas("ui/ComposeHostActivity.kt").readText()
        assertEquals(1, Regex("""Updater\.shouldAutoCheck\(""").findAll(host).count())
        // lonceng dimuat otomatis hanya kalau cek otomatis menyala; ketukan lonceng sendiri adalah tindakan pengguna
        assertTrue(host.contains("LaunchedEffect(Unit) { if (Prefs.updateAuto(ctx)) loadNotes() }"))
    }

    @Test fun tagTraversalDitolak() {
        // v0.36.616: parseVersion awalan saja meloloskan v1.0/../../x jadi nama berkas.
        assertEquals("0.36.616", Updater.versionFromTag("v0.36.616"))
        assertEquals("0.36.616-beta.1", Updater.versionFromTag("v0.36.616-beta.1"))
        for (jahat in listOf("v1.0/../../x", "v1.0/..", "1.0.0", "v1", "v1.0 ", " v1.0.0", "v1.0.0/x", "v1..0", "v1.0.0-")) {
            assertNull("tag $jahat harus ditolak", Updater.versionFromTag(jahat))
        }
    }

    @Test fun urlAssetTraversalDitolak() {
        val awalan = "https://github.com/dumul17/dumulbungkus/releases/download/"
        assertTrue(Updater.apkUrlSah(awalan + "v0.36.616/Bungkus-v0.36.616.apk"))
        for (jahat in listOf(
            awalan + "../v0.36.616/Bungkus.apk",
            awalan + "v0.36.616/../../Bungkus.apk",
            awalan + "v0.36.616/%2e%2e/Bungkus.apk",
            awalan + "v0.36.616/%2E%2E%2fBungkus.apk",
            awalan + "v0.36.616\\Bungkus.apk",
            "https://github.com/dumul17/lain/releases/download/v1/Bungkus.apk",
            awalan,
        )) {
            assertFalse("URL $jahat harus ditolak", Updater.apkUrlSah(jahat))
        }
    }
}
