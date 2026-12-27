package app.dumulbungkus

import app.dumulbungkus.browser.tools.KonteksBasi
import app.dumulbungkus.browser.tools.PopupVerdict
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** v0.36.274: nasib popup dikunci, supaya pemindahan dari BrowserActivity tidak mengubah hasilnya. */
class PopupVerdictTest {
    private fun of(ad: Boolean = false, on: Boolean = true, link: Boolean = false, allowed: Boolean = false, same: Boolean = false) =
        PopupVerdict.of(ad, on, link, { allowed }, { same })

    @Test fun hostIklanSelaluDibuang() {
        assertEquals(PopupVerdict.AD, of(ad = true, on = false, link = true, allowed = true, same = true))
    }

    @Test fun popupSkripKeSitusLainDiblokir() {
        assertEquals(PopupVerdict.SCRIPT, of())
    }

    @Test fun salahSatuPengecualianMembukaTab() {
        assertEquals(PopupVerdict.TAB, of(on = false))
        assertEquals(PopupVerdict.TAB, of(link = true))
        assertEquals(PopupVerdict.TAB, of(allowed = true))
        assertEquals(PopupVerdict.TAB, of(same = true))
    }

    @Test fun labelDiagnosaTetap() {
        assertEquals(listOf("POPUP-IKLAN", "POPUP-SKRIP", "POPUP-TAB"), PopupVerdict.values().map { it.label })
    }

    // v0.36.566 (M6+M8): konteks async ditangkap saat mulai, bukan tab aktif saat jawaban tiba
    @Test fun pickerSegarHanyaKonteksYangSama() {
        assertTrue(KonteksBasi.pickerSegar(3, 3, true, "situs.id", "situs.id", false))
        assertFalse("dibatalkan", KonteksBasi.pickerSegar(3, 4, true, "situs.id", "situs.id", false))
        assertFalse("pindah tab", KonteksBasi.pickerSegar(3, 3, false, "situs.id", "situs.id", false))
        assertFalse("pindah situs", KonteksBasi.pickerSegar(3, 3, true, "situs.id", "lain.id", false))
        assertFalse("host kosong", KonteksBasi.pickerSegar(3, 3, true, "", "", false))
        assertFalse("activity mati", KonteksBasi.pickerSegar(3, 3, true, "situs.id", "situs.id", true))
    }

    // v0.36.574 (BV1): sesi penyamaran berakhir sebelum alamat popup tiba = callback basi dibuang;
    // sesi baru yang lahir sesudahnya tidak menghidupkan lagi alamat sesi lama; tab biasa tidak terpengaruh
    @Test fun sesiPenyamaranSegarHanyaGenerasiYangSama() {
        assertTrue(KonteksBasi.sesiSegar(incognito = true, generasiTangkap = 3, generasiKini = 3))
        assertFalse("wipe sesudah popup lahir", KonteksBasi.sesiSegar(incognito = true, generasiTangkap = 3, generasiKini = 4))
        assertFalse("sesi baru bukan sesi lama", KonteksBasi.sesiSegar(incognito = true, generasiTangkap = 3, generasiKini = 5))
        assertTrue("tab biasa tidak terpengaruh wipe", KonteksBasi.sesiSegar(incognito = false, generasiTangkap = 3, generasiKini = 4))
    }

    @Test fun popupDinilaiDanDibukaMenurutPembuka() {
        val s = AkarSumber.berkas("browser/shell/PopupWindows.kt").readText()
        assertTrue(s.contains("val ad = AdBlock.shouldBlock(u, openerHost)"))
        assertTrue(s.contains("page.openTab(u, openerKey, openerIncognito, openerGen)"))
        assertTrue(s.contains("page.rememberBlocked(u, openerIncognito, openerGen)"))
        assertFalse("vonis tidak lagi membaca tab aktif", s.contains("shouldBlock(u, page.pageHost)"))
        val picker = AkarSumber.berkas("browser/ads/AdPicker.kt").readText()
        assertTrue(picker.contains("KonteksBasi.pickerSegar(gen, generasi, web() === w, hostKetuk"))
        assertTrue(picker.contains("onPicked(payload, w, hostKetuk, incognito)"))
    }
}
