package app.dumulbungkus

import app.dumulbungkus.browser.ScriptEntry
import app.dumulbungkus.browser.ScriptHandles
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** v0.36.180 (Fase 1c): [ScriptHandles.matches] tanpa efek samping. [ScriptHandlesTest] dan [ScriptSyncTest] tidak disentuh. */
class ScriptMatchesTest {
    private var adds = 0
    private var drops = 0
    private val handles = ScriptHandles<Any, String>(add = { _, e -> adds++; "h-" + e.name }, drop = { drops++ })
    private val w = Any()

    private fun entry(js: String, vararg origins: String) =
        ScriptEntry("s", js, if (origins.isEmpty()) setOf("*") else origins.toSet())

    @Test
    fun kosongCocokDenganNullSajaDanTidakMenyentuhApaPun() {
        assertTrue(handles.matches(w, "s", null))
        assertFalse(handles.matches(w, "s", entry("a")))
        assertTrue(adds == 0 && drops == 0)
    }

    @Test
    fun terpasangCocokKalauIsiDanOriginSama() {
        handles.install(w, entry("a", "x", "y"))
        assertTrue(handles.matches(w, "s", entry("a", "y", "x")))
        assertFalse(handles.matches(w, "s", entry("b", "x", "y")))
        assertFalse(handles.matches(w, "s", entry("a", "x")))
        assertFalse(handles.matches(w, "s", null))
        assertTrue(adds == 1 && drops == 0)
    }

    @Test
    fun setelahDilepasCocokDenganNullLagi() {
        handles.install(w, entry("a"))
        handles.remove(w, "s")
        assertTrue(handles.matches(w, "s", null))
        assertFalse(handles.matches(w, "s", entry("a")))
    }

    @Test
    fun webViewLainTidakSaling() {
        handles.install(w, entry("a"))
        assertFalse(handles.matches(Any(), "s", entry("a")))
    }

    @Test
    fun entryOfMengembalikanEntriTerpasangBesertaStopJs() {
        assertTrue(handles.entryOf(w, "s") == null)
        val e = ScriptEntry("s", "a", setOf("*"), "stop()")
        handles.install(w, e)
        assertTrue(handles.entryOf(w, "s")?.stopJs == "stop()")
        handles.remove(w, "s")
        assertTrue(handles.entryOf(w, "s") == null)
    }

    @Test
    fun stopJsKosongDitolak() {
        val r = runCatching { ScriptEntry("s", "a", setOf("*"), " ") }
        assertTrue(r.isFailure)
    }
}
