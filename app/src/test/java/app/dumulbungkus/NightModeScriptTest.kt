package app.dumulbungkus

import app.dumulbungkus.browser.page.NightMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.36.173 (Fase 1b-awal, registry skrip JS): mengunci bentuk skrip mode malam ([NightMode.js]) dan entrinya di registry.
 * Tes JVM tidak menjalankan JS; yang dikunci: hanya dokumen utama dan sekali per dokumen, situs YouTube dilewati, penanda
 * elemen yang sama dipakai skrip pasang dan skrip lepas. Pembalikan warna sungguhan dicek tangan di HP.
 */
class NightModeScriptTest {
    private val on = NightMode.js(true)
    private val off = NightMode.js(false)

    @Test
    fun entriRegistryMembawaSkripPasangUntukSemuaOrigin() {
        assertEquals("night-mode", NightMode.ENTRY.name)
        assertEquals(setOf("*"), NightMode.ENTRY.origins)
        assertEquals(on, NightMode.ENTRY.js)
    }

    @Test
    fun skripPasangHanyaDokumenUtamaDanSekaliPerDokumen() {
        assertTrue(on.contains("if (window.top !== window || window.__dumulNightRun) return;"))
        assertTrue(on.contains("window.__dumulNightRun = true;"))
    }

    @Test
    fun situsYoutubeDilewati() {
        assertTrue(on.contains("var skip = ['youtube.com', 'youtu.be', 'youtube-nocookie.com']"))
    }

    @Test
    fun skripPasangDanLepasMemakaiPenandaYangSama() {
        assertTrue(on.contains("id = '__dumulNight', hid = '__dumulNightHide'"))
        assertTrue(off.contains("['__dumulNight', '__dumulNightHide']"))
        assertTrue(off.contains("window.__dumulNightRun = false;"))
    }

    @Test
    fun skripPasangDanLepasBerbeda() {
        assertNotEquals(on, off)
    }

    @Test
    fun keduaSkripSatuFungsiUtuhDanKurungKurawalSeimbang() {
        for (js in listOf(on, off)) {
            val t = js.trim()
            assertTrue(t.startsWith("(function () {"))
            assertTrue(t.endsWith("})();"))
            assertEquals(js.count { it == '{' }, js.count { it == '}' })
        }
    }
}
