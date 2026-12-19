package app.dumulbungkus.vault

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** v0.36.397 (password manager, batch 3): keputusan pembersihan clipboard ([ClipGuard]), jam palsu. */
class ClipGuardTest {
    private var t = 1_000L
    private fun guard() = ClipGuard({ t })

    @Test fun tanpaCatatanTidakAdaYangDibersihkan() {
        val g = guard()
        assertFalse(g.hasPending())
        assertFalse(g.due())
        assertEquals(ClipGuard.Action.Keep, g.evaluate("apa saja", true))
        assertEquals(0L, g.remainingMs())
    }

    @Test fun tenggatTigaPuluhDetik() {
        val g = guard()
        g.placed("rahasia")
        assertEquals(30_000L, g.remainingMs())
        t += 29_999
        assertFalse(g.due())
        t += 1
        assertTrue(g.due())
        assertEquals(0L, g.remainingMs())
    }

    @Test fun hanyaIsiPersisSamaYangDibersihkan() {
        val g = guard()
        g.placed("rahasia")
        assertEquals(ClipGuard.Action.Clear, g.evaluate("rahasia", true))
        assertFalse("catatan dibuang sesudah keputusan", g.hasPending())
    }

    @Test fun isiBedaTidakDisentuh() {
        for (lain in listOf("rahasia ", "Rahasia", "rahasi", "", "hal lain")) {
            val g = guard()
            g.placed("rahasia")
            assertEquals(lain, ClipGuard.Action.Keep, g.evaluate(lain, true))
            assertFalse(g.hasPending())
        }
    }

    @Test fun clipboardKosongAtauBukanTeksDilepas() {
        val g = guard()
        g.placed("rahasia")
        assertEquals(ClipGuard.Action.Keep, g.evaluate(null, true))
        assertFalse(g.hasPending())
    }

    @Test fun tidakBisaDibacaMenungguLaluDicobaLagi() {
        val g = guard()
        g.placed("rahasia")
        assertEquals(ClipGuard.Action.Retry, g.evaluate(null, false))
        assertTrue("catatan tetap ada", g.hasPending())
        t += 40_000
        assertTrue(g.due())
        assertEquals(ClipGuard.Action.Clear, g.evaluate("rahasia", true))
    }

    @Test fun menyalinLagiMenggantikanCatatanLama() {
        val g = guard()
        g.placed("satu")
        t += 20_000
        g.placed("dua")
        assertEquals(30_000L, g.remainingMs())
        assertEquals(ClipGuard.Action.Keep, g.evaluate("satu", true))
        g.placed("dua")
        assertEquals(ClipGuard.Action.Clear, g.evaluate("dua", true))
    }

    @Test fun catatanTidakMenyimpanTeksAsli() {
        val g = guard()
        g.placed("rahasia-unik-123")
        val sumber = g.javaClass.declaredFields.filter { !java.lang.reflect.Modifier.isStatic(it.modifiers) }
        for (f in sumber) {
            f.isAccessible = true
            assertFalse(f.name, f.get(g) is String)
        }
    }
}
