package app.dumulbungkus

import app.dumulbungkus.browser.StartRoute
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** v0.36.291: urutan pilihan rute awal dikunci, supaya pemindahan dari BrowserActivity tidak mengubah hasilnya. */
class StartRouteTest {
    private fun pick(
        state: Boolean = false,
        given: String? = null,
        tabUrl: String = "",
        tabCount: Int = 1,
        tabsRestored: Boolean = false,
        last: String = "",
    ): String = when (val r = StartRoute.pick({ state }, given, tabUrl, tabCount, 6, tabsRestored, { last })) {
        is StartRoute.Restored -> "pulih"
        is StartRoute.Given -> "luar ${r.url} ${r.newTab}"
        is StartRoute.Load -> "muat ${r.url}"
        is StartRoute.Blank -> "kosong"
    }

    @Test fun keadaanTersimpanMenangAtasAlamatLuar() = assertEquals("pulih", pick(state = true, given = "https://a", tabUrl = "https://b"))

    @Test fun alamatLuarTidakMenimpaTabBerisi() {
        assertEquals("luar https://a true", pick(given = "https://a", tabUrl = "https://b"))
        assertEquals("luar https://a false", pick(given = "https://a"))
        assertEquals("luar https://a false", pick(given = "https://a", tabUrl = "https://b", tabCount = 6))
    }

    @Test fun tabTersimpanDimuat() = assertEquals("muat https://b", pick(tabUrl = "https://b", last = "https://c"))

    @Test fun keadaanPenyamaranTidakDisimpanKeBundleSistem() {
        assertTrue(StartRoute.canSave(StartRoute.Wadah.BUNDLE_SISTEM, incognito = false))
        assertFalse(StartRoute.canSave(StartRoute.Wadah.BUNDLE_SISTEM, incognito = true))
        // beku memori menempel tab pemiliknya: penyamaran boleh; undo tidak pernah mencatat penyamaran
        assertTrue(StartRoute.canSave(StartRoute.Wadah.BEKU_MEMORI, incognito = true))
        assertFalse(StartRoute.canSave(StartRoute.Wadah.UNDO, incognito = true))
        assertTrue(StartRoute.canSave(StartRoute.Wadah.UNDO, incognito = false))
    }

    @Test fun bundleHanyaDipulihkanUntukTabBiasaBerpenanda() {
        assertTrue(StartRoute.canRestore(StartRoute.Wadah.BUNDLE_SISTEM, normalMarker = true, incognito = false))
        assertFalse(StartRoute.canRestore(StartRoute.Wadah.BUNDLE_SISTEM, normalMarker = false, incognito = false))
        assertFalse(StartRoute.canRestore(StartRoute.Wadah.BUNDLE_SISTEM, normalMarker = true, incognito = true))
        assertFalse(StartRoute.canRestore(StartRoute.Wadah.BUNDLE_SISTEM, normalMarker = false, incognito = true))
        assertTrue(StartRoute.canRestore(StartRoute.Wadah.BEKU_MEMORI, normalMarker = false, incognito = true))
        assertFalse(StartRoute.canRestore(StartRoute.Wadah.UNDO, normalMarker = true, incognito = true))
    }

    @Test fun halamanTerakhirHanyaTanpaTabTersimpan() {
        assertEquals("muat https://c", pick(last = "https://c"))
        assertEquals("kosong", pick(last = "https://c", tabsRestored = true))
        assertEquals("kosong", pick())
    }
}
