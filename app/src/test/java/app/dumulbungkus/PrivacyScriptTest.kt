package app.dumulbungkus

import app.dumulbungkus.adblock.Privacy
import app.dumulbungkus.browser.ScriptHandles
import app.dumulbungkus.browser.SyncResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** v0.36.175 (Fase 1b): skrip awal dokumen Privacy sebagai entri registry yang bergantung setelan ([Privacy.entryFor], `sync`). */
class PrivacyScriptTest {
    private val handles = ScriptHandles<Any, String>(add = { _, e -> "h:" + e.js.hashCode() }, drop = { })

    private fun sync(w: Any, opt: Boolean, frb: Boolean) = handles.sync(w, Privacy.SCRIPT_NAME, Privacy.entryFor(opt, frb))

    @Test
    fun keduaSaklarMatiTidakAdaEntri() {
        assertNull(Privacy.entryFor(false, false))
        assertNull(Privacy.jsFor(false, false))
    }

    @Test
    fun entriMembawaNamaOriginDanSetelan() {
        val e = Privacy.entryFor(true, false)!!
        assertEquals("privacy", e.name)
        assertEquals(setOf("*"), e.origins)
        assertTrue(e.js.startsWith("(function(){try{if(window.__dumulPriv)return;window.__dumulPriv=1;}catch(e){}\n"))
        assertTrue(e.js.contains("var OPT=true,FARBLE=false;\n"))
        assertTrue(e.js.endsWith("})();"))
        assertTrue(e.js.contains("globalPrivacyControl")) // isi BODY_JS ikut
        assertTrue(Privacy.entryFor(false, true)!!.js.contains("var OPT=false,FARBLE=true;\n"))
        assertTrue(Privacy.entryFor(true, true)!!.js.contains("var OPT=true,FARBLE=true;\n"))
    }

    @Test
    fun setelanBerbedaIsiBerbedaSetelanSamaIsiSama() {
        assertTrue(Privacy.entryFor(true, false)!!.sameContent(Privacy.entryFor(true, false)!!))
        assertFalse(Privacy.entryFor(true, false)!!.sameContent(Privacy.entryFor(true, true)!!))
        assertFalse(Privacy.entryFor(true, false)!!.sameContent(Privacy.entryFor(false, true)!!))
    }

    @Test
    fun ubahSetelanDiWebViewYangSudahTerpasangMenggantiBukanDiabaikan() {
        // Inti celah yang ditutup sync: dulu `install` murni per nama akan membalas "sudah ada" dan membiarkan skrip basi.
        val w = Any()
        assertEquals(SyncResult.INSTALLED, sync(w, true, false))
        assertEquals(SyncResult.UNCHANGED, sync(w, true, false))
        assertEquals(SyncResult.REPLACED, sync(w, true, true)) // farble dinyalakan
        assertEquals(SyncResult.REPLACED, sync(w, false, true)) // opt-out dimatikan
        assertEquals(SyncResult.REMOVED, sync(w, false, false)) // keduanya mati: dilepas
        assertEquals(SyncResult.ABSENT, sync(w, false, false))
        assertEquals(SyncResult.INSTALLED, sync(w, true, false)) // nyala lagi
    }

    @Test
    fun webViewLainBelumDisegarkanSampaiDisinkronSendiri() {
        val tabA = Any()
        val tabB = Any()
        sync(tabA, true, false)
        sync(tabB, true, false)
        assertEquals(SyncResult.REPLACED, sync(tabA, true, true)) // saklar diubah dari tab A
        assertNotNull(handles.names(tabB).firstOrNull()) // tab B masih memegang skrip lama sampai halaman barunya memanggil install
        assertEquals(SyncResult.REPLACED, sync(tabB, true, true)) // onPageStarted tab B
    }
}
