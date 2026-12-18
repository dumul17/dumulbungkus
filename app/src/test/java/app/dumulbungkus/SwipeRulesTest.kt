package app.dumulbungkus

import app.dumulbungkus.browser.shell.SwipeRules
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** v0.36.256: ambang geser bar bawah dikunci. */
class SwipeRulesTest {
    @Test fun mendatarHarusMelewatiSlopDanLebihBesarDariTegak() {
        assertTrue(SwipeRules.isHorizontal(-30f, 10f, 24))
        assertFalse(SwipeRules.isHorizontal(24f, 0f, 24))
        assertFalse(SwipeRules.isHorizontal(30f, 30f, 24))
    }

    @Test fun jauhLewat64dp() {
        assertTrue(SwipeRules.isFar(129f, 0f, 2f))
        assertFalse(SwipeRules.isFar(128f, 0f, 2f))
    }

    @Test fun ngebutHarusSearahDanMinimal16dp() {
        assertTrue(SwipeRules.isFar(-40f, -900f, 2f))
        assertFalse(SwipeRules.isFar(-40f, 900f, 2f))
        assertFalse(SwipeRules.isFar(-32f, -900f, 2f))
        assertFalse(SwipeRules.isFar(-40f, -700f, 2f))
    }
}
