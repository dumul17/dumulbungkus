package app.dumulbungkus.adblock

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.36.296: kunci isi skrip JS adblock sesudah dipindah dari AdBlock ke [AdScripts]. Yang dijaga: penanda yang diganti AdBlock
 * (`__HOSTS__`/`__HP__`/`__TAILS__`/`__CSS__`) tetap ada tepat sekali, penjaga ulang-pasang tiap skrip tetap ada, dan tiap
 * skrip berupa satu fungsi yang langsung dipanggil dengan kurung/kurawal seimbang.
 */
class AdScriptsTest {
    private val all = mapOf(
        "DIAGNET_JS" to AdScripts.DIAGNET_JS,
        "NETFAIL_JS" to AdScripts.NETFAIL_JS,
        "FB_APPBAR_JS" to AdScripts.FB_APPBAR_JS,
        "COSMETIC_JS" to AdScripts.COSMETIC_JS,
        "SWEEP_JS" to AdScripts.SWEEP_JS,
        "FB_BOX_JS" to AdScripts.FB_BOX_JS,
        "PUSH_JS" to AdScripts.PUSH_JS,
        "DIAG_JS" to AdScripts.DIAG_JS,
    )

    private fun count(s: String, sub: String) = s.split(sub).size - 1

    @Test fun penandaGantiMasihAdaTepatSekali() {
        assertEquals(1, count(AdScripts.NETFAIL_JS, "__HOSTS__"))
        assertEquals(1, count(AdScripts.NETFAIL_JS, "__HP__"))
        assertEquals(1, count(AdScripts.NETFAIL_JS, "__TAILS__"))
        assertEquals(1, count(AdScripts.NETFAIL_JS, "__RULES__")) // v0.36.402
        assertEquals(1, count(AdScripts.NETFAIL_JS, "__RPATHS__")) // v0.36.408
        assertEquals(1, count(AdScripts.COSMETIC_JS, "__CSS__"))
    }

    @Test fun penandaTidakBocorKeSkripLain() {
        for ((n, s) in all) {
            if (n != "NETFAIL_JS") for (k in listOf("__HOSTS__", "__HP__", "__TAILS__", "__RULES__", "__RPATHS__")) assertEquals("$n memuat $k", 0, count(s, k))
            if (n != "COSMETIC_JS") assertEquals("$n memuat __CSS__", 0, count(s, "__CSS__"))
        }
    }

    @Test fun penjagaUlangPasangMasihAda() {
        val guard = mapOf(
            "DIAGNET_JS" to "__dumulDiagNet", "COSMETIC_JS" to "__dumulAdCss", "SWEEP_JS" to "__dumulSweep",
            "FB_BOX_JS" to "__dumulFbBox", "FB_APPBAR_JS" to "__dumulFbApp", "PUSH_JS" to "__dumulAdPush",
        )
        for ((n, g) in guard) assertTrue("$n tanpa $g", g in all.getValue(n))
    }

    // v0.36.341: Diagnosa harus mencetak transform elemen melayang + keadaan banner/moved spanduk FB,
    // supaya kegagalan settle() bisa dibedakan dari laporan HP tanpa menebak.
    @Test fun diagMencetakTransformDanBanner() {
        val d = AdScripts.DIAG_JS
        assertTrue("transform elemen melayang", "transform=' + p2.transform" in d)
        assertTrue("keadaan __dumulFbApp", "__dumulFbApp" in d)
        assertTrue("tinggi banner", "banner h=" in d)
        assertTrue("banner tidak tercatat", "banner=null" in d)
        assertTrue("geseran moved", "moved=" in d)
    }

    // v0.36.345: bar "Bergabung grup" disembunyikan hanya kalau teks/aria-label-nya persis ajakan gabung;
    // kandidat geometri lain tetap digeser. Pagar sumber: pola JOIN + penanda dbg + cetakan Diagnosa bar tersembunyi.
    @Test fun fbAppBarMenyembunyikanBarGabung() {
        val s = AdScripts.FB_APPBAR_JS
        assertTrue("pola ajakan gabung", "(bergabung|gabung)( ke)? grup" in s)
        assertTrue("varian Inggris", "join( this)? group" in s)
        assertTrue("bar disembunyikan", "sembunyi-gabung" in s)
        assertTrue("bukan gabung tetap digeser", "geser-bukan-gabung" in s)
        assertTrue("diagnosa bar tersembunyi", "barGabungTersembunyi=" in AdScripts.DIAG_JS)
    }

    @Test fun tiapSkripSatuFungsiLangsungDipanggil() {
        for ((n, s) in all) {
            val t = s.trim()
            assertTrue("$n tidak diawali (function", t.startsWith("(function"))
            assertTrue("$n tidak ditutup })()", t.endsWith("})();") || t.endsWith("})()"))
            assertEquals("$n kurung kurawal", count(t, "{"), count(t, "}"))
        }
    }
}
