package app.dumulbungkus

import app.dumulbungkus.browser.tools.PopupBurst
import app.dumulbungkus.browser.tools.PopupTrail
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** v0.36.440: satu ketukan satu tab, popup susulan dari pembuka yang sama dalam jendela singkat ditahan. */
class PopupBurstTest {
    private val w = PopupBurst.WINDOW_MS

    @Test fun popupPertamaLolos() {
        assertTrue(PopupBurst().admit(1, 10_000))
    }

    @Test fun susulanDalamJendelaDitahan() {
        val b = PopupBurst()
        assertTrue(b.admit(1, 10_000))
        assertFalse(b.admit(1, 10_000))
        assertFalse(b.admit(1, 10_000 + 500))
        assertFalse(b.admit(1, 10_000 + w))
    }

    @Test fun lewatJendelaJadiPopupBaru() {
        val b = PopupBurst()
        assertTrue(b.admit(1, 10_000))
        assertTrue(b.admit(1, 10_000 + w + 1))
        assertFalse(b.admit(1, 10_000 + w + 2))
    }

    @Test fun popupYangDitahanTidakMemperpanjangJendela() {
        val b = PopupBurst()
        assertTrue(b.admit(1, 0))
        assertFalse(b.admit(1, w - 100))
        assertTrue(b.admit(1, w + 100))
    }

    @Test fun pembukaLainAdalahPopupBaru() {
        val b = PopupBurst()
        assertTrue(b.admit(1, 0))
        assertTrue(b.admit(2, 100))
        assertFalse(b.admit(2, 200))
        assertTrue(b.admit(1, 300))
    }

    @Test fun jamMundurDianggapPopupBaru() {
        val b = PopupBurst()
        assertTrue(b.admit(1, 50_000))
        assertTrue(b.admit(1, 1_000))
    }

    @Test fun jendelaPendekDanLabelDiagnosaTetap() {
        val b = PopupBurst(windowMs = 100)
        assertTrue(b.admit(1, 0))
        assertFalse(b.admit(1, 100))
        assertTrue(b.admit(1, 101))
        assertEquals("POPUP-SUSULAN", PopupBurst.LABEL)
        assertEquals(3_000L, PopupBurst.WINDOW_MS)
    }

    // ---------- v0.36.447: PopupTrail (bukti kelebihan popup untuk menandai situs WOD adaptif) ----------

    private val s = "sfile.mobi"

    @Test fun trailSusulanDitahanMenandaiLangsung() {
        val t = PopupTrail()
        assertFalse(t.note(s, bad = false, held = false, marked = false, nowMs = 1_000)) // popup pertama (TAB biasa)
        assertTrue(t.note(s, bad = false, held = true, marked = false, nowMs = 1_100)) // susulan 440 = kelebihan terbukti
    }

    @Test fun trailPasanganSalahSatuBurukMenandai() {
        val a = PopupTrail()
        assertFalse(a.note(s, bad = false, held = false, marked = false, nowMs = 0)) // unduhan sah
        assertTrue(a.note(s, bad = true, held = false, marked = false, nowMs = 2_000)) // lalu iklan susulan
        val b = PopupTrail()
        assertFalse(b.note(s, bad = true, held = false, marked = false, nowMs = 0)) // iklan dulu
        assertTrue(b.note(s, bad = false, held = false, marked = false, nowMs = 1_500)) // lalu popup biasa: prev.buruk
    }

    @Test fun trailBurukSendirianTidakMenandai() {
        val t = PopupTrail()
        assertFalse(t.note(s, bad = true, held = false, marked = false, nowMs = 0))
        assertFalse(t.note(s, bad = true, held = false, marked = false, nowMs = PopupBurst.WINDOW_MS + 1)) // jauh: bukan pasangan
    }

    @Test fun trailDuaPopupBiasaTanpaSusulanTidakMenandai() {
        val t = PopupTrail()
        assertFalse(t.note(s, bad = false, held = false, marked = false, nowMs = 0))
        assertFalse(t.note(s, bad = false, held = false, marked = false, nowMs = 500))
    }

    @Test fun trailJendelaTigaDetikBatasInklusif() {
        val t = PopupTrail()
        assertFalse(t.note(s, bad = true, held = false, marked = false, nowMs = 10_000))
        assertTrue(t.note(s, bad = true, held = false, marked = false, nowMs = 10_000 + PopupBurst.WINDOW_MS))
        val u = PopupTrail()
        assertFalse(u.note(s, bad = true, held = false, marked = false, nowMs = 10_000))
        assertFalse(u.note(s, bad = true, held = false, marked = false, nowMs = 10_000 + PopupBurst.WINDOW_MS + 1))
    }

    @Test fun trailSitusBedaBukanPasangan() {
        val t = PopupTrail()
        assertFalse(t.note("a.com", bad = true, held = false, marked = false, nowMs = 0))
        assertFalse(t.note("b.com", bad = true, held = false, marked = false, nowMs = 100))
    }

    @Test fun trailPerpanjanganCukupSatuVonisBuruk() {
        val t = PopupTrail()
        assertTrue(t.note(s, bad = true, held = false, marked = true, nowMs = 0)) // sudah bertanda, satu buruk sendirian
        val u = PopupTrail()
        assertTrue(u.note(s, bad = false, held = true, marked = true, nowMs = 0))
        val v = PopupTrail()
        assertFalse(v.note(s, bad = false, held = false, marked = true, nowMs = 0)) // popup TAB tunggal tidak memperpanjang
    }

    @Test fun trailPeristiwaTerakhirSelaluDiganti() {
        val t = PopupTrail()
        assertFalse(t.note(s, bad = true, held = false, marked = false, nowMs = 0))
        assertFalse(t.note("", bad = false, held = false, marked = false, nowMs = 100)) // gerbang tertutup: kunci kosong, tidak pernah menandai
        assertFalse(t.note(s, bad = false, held = false, marked = false, nowMs = 200)) // pasangan dengan peristiwa kosong bukan pasangan
    }

    @Test fun trailJamMundurBukanPasangan() {
        val t = PopupTrail()
        assertFalse(t.note(s, bad = true, held = false, marked = false, nowMs = 50_000))
        assertFalse(t.note(s, bad = true, held = false, marked = false, nowMs = 1_000))
    }
}
