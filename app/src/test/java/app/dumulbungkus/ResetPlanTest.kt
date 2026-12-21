package app.dumulbungkus

import app.dumulbungkus.browser.ads.AdblockPanel
import org.junit.Assert.assertEquals
import org.junit.Test

/** v0.36.465: rencana reset hanya memuat yang menyimpang. */
class ResetPlanTest {
    private fun s(title: String, now: String, def: String) = AdblockPanel.Setting(title, now, def) {}

    @Test fun hanyaYangBerbeda() {
        val plan = AdblockPanel.resetPlan(listOf(s("A", "nyala", "nyala"), s("B", "nyala", "mati"), s("C", "404", "Mati")))
        assertEquals(listOf("B", "C"), plan.map { it.title })
        assertEquals("• B: nyala → mati\n• C: 404 → Mati", AdblockPanel.resetLines(plan))
    }

    @Test fun semuaBawaanBerartiKosong() {
        assertEquals(0, AdblockPanel.resetPlan(listOf(s("A", "mati", "mati"))).size)
    }
}
