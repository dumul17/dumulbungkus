package app.dumulbungkus

import app.dumulbungkus.browser.tab.TabPlan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** v0.36.285: angka dan label keputusan tab dikunci, supaya pemindahan pengelolaan tab dari BrowserActivity tidak mengubah hasilnya. */
class TabPlanTest {
    // ---------- dicatat untuk Urungkan ----------
    @Test fun tabBiasaBerhalamanDicatat() {
        assertTrue(TabPlan.recordsUndo(undoable = true, incognito = false, hasUrl = true, hasState = false))
        assertTrue(TabPlan.recordsUndo(undoable = true, incognito = false, hasUrl = false, hasState = true))
    }

    @Test fun penyamaranTidakPernahDicatat() {
        assertFalse(TabPlan.recordsUndo(undoable = true, incognito = true, hasUrl = true, hasState = true))
    }

    @Test fun tidakUndoableAtauKosongTidakDicatat() {
        assertFalse(TabPlan.recordsUndo(undoable = false, incognito = false, hasUrl = true, hasState = true)) // Kembali menutup tab dari link
        assertFalse(TabPlan.recordsUndo(undoable = true, incognito = false, hasUrl = false, hasState = false)) // tab kosong
    }

    // ---------- indeks aktif sesudah menutup ----------
    @Test fun tutupAktifBiasaDiGantiTabDiPosisiSama() {
        assertEquals(1, TabPlan.curAfterCloseActive(1, wasLink = false, lastIndex = 3))
    }

    @Test fun tutupAktifTerakhirMundurSatu() {
        assertEquals(2, TabPlan.curAfterCloseActive(3, wasLink = false, lastIndex = 2))
    }

    @Test fun tutupAktifDariLinkKembaliKePembuka() {
        assertEquals(1, TabPlan.curAfterCloseActive(2, wasLink = true, lastIndex = 3))
    }

    @Test fun tutupAktifDariLinkDiPosisiNolTetapDiNol() {
        assertEquals(0, TabPlan.curAfterCloseActive(0, wasLink = true, lastIndex = 2))
    }

    @Test fun tutupSatuSatunyaMenyisakanTabBaruDiNol() {
        assertEquals(0, TabPlan.curAfterCloseActive(0, wasLink = false, lastIndex = 0))
    }

    @Test fun tutupTabDiDepanAktifMenurunkanIndeks() {
        assertEquals(1, TabPlan.curAfterCloseOther(0, 2))
        assertEquals(2, TabPlan.curAfterCloseOther(3, 2))
    }

    // ---------- urungkan ----------
    @Test fun posisiUrungkanDipagari() {
        assertEquals(1, TabPlan.undoAt(1, 3))
        assertEquals(3, TabPlan.undoAt(5, 3))
        assertEquals(0, TabPlan.undoAt(-1, 3))
    }

    @Test fun sisipanDiDepanAtauDiTempatAktifMenaikkanIndeks() {
        assertEquals(3, TabPlan.curAfterUndoOther(0, 2))
        assertEquals(3, TabPlan.curAfterUndoOther(2, 2))
        assertEquals(2, TabPlan.curAfterUndoOther(3, 2))
    }

    // ---------- geser ----------
    @Test fun geserBerhentiDiUjung() {
        assertEquals(2, TabPlan.swipeTarget(1, 1, 3))
        assertEquals(0, TabPlan.swipeTarget(1, -1, 3))
        assertNull(TabPlan.swipeTarget(2, 1, 3))
        assertNull(TabPlan.swipeTarget(0, -1, 3))
    }

    @Test fun labelGeserPakaiJudulLaluHostLaluTabBaru() {
        assertEquals("2/3 · Judul", TabPlan.swipeLabel(1, 3, "Judul", "https://example.com/a", "Tab baru"))
        assertEquals("2/3 · example.com", TabPlan.swipeLabel(1, 3, "", "https://example.com/a", "Tab baru"))
        assertEquals("1/2 · Tab baru", TabPlan.swipeLabel(0, 2, "", "", "Tab baru"))
    }

    @Test fun labelUrungkanPakaiJudulLaluHostLaluTab() {
        assertEquals("Judul", TabPlan.undoLabel("Judul", "https://example.com/a", "Tab"))
        assertEquals("example.com", TabPlan.undoLabel("", "https://example.com/a", "Tab"))
        assertEquals("Tab", TabPlan.undoLabel("", "", "Tab"))
    }
}
