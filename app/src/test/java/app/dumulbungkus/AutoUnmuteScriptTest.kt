package app.dumulbungkus

import app.dumulbungkus.browser.page.AutoUnmute
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** v0.36.168 (audit #1): skrip AutoUnmute mengenali teks tombol beberapa bahasa dan tetap JS yang utuh. */
class AutoUnmuteScriptTest {
    // v0.36.169: pakai pencocok yang sama dengan skrip (batas kata ikut), bukan regex polos
    private val loose = object {
        fun containsMatchIn(t: String) = AutoUnmute.looseHit(t)
    }

    @Test
    fun daftarFrasaAmanDiselipkanKeJs() {
        for (p in AutoUnmute.LOOSE_PHRASES) {
            assertTrue("kosong: '$p'", p.isNotBlank())
            assertTrue("karakter yang merusak literal regex JS: '$p'", p.none { it in "/\\'\"$|()[]{}*+?.^\n" })
        }
    }

    @Test
    fun skripTidakMenyisakanPenandaDanMemuatSemuaFrasa() {
        val js = AutoUnmute.script()
        assertFalse(js.contains("__LOOSE__"))
        assertTrue(js.contains("ytp-unmute"))
        for (p in AutoUnmute.LOOSE_PHRASES) assertTrue("frasa hilang: $p", js.contains(p))
        assertFalse(js.contains("__WORD__"))
        assertTrue(js.contains("function looseHit")) // v0.36.169: batas kata ada di skrip yang berjalan
    }

    @Test
    fun frasaYangMenempelPadaKataLainTidakCocok() {
        // v0.36.169 (audit #1): lawan kata tidak boleh dikira tombol unmute
        assertFalse(loose.containsMatchIn("Desativar som"))
        assertFalse(loose.containsMatchIn("desactivar sonido"))
        assertFalse(loose.containsMatchIn("Unmuted"))
        assertTrue(loose.containsMatchIn("Ativar som"))
        assertTrue(loose.containsMatchIn("Toque para ativar som."))
        assertTrue(loose.containsMatchIn("(unmute)"))
        assertTrue(loose.containsMatchIn("Нажмите, чтобы включить звук"))
    }

    @Test
    fun masaMencariCepatDibatasi() {
        // v0.36.169 (audit #1): tidak ada lagi penjadwalan 800 md tanpa batas di halaman tonton
        val js = AutoUnmute.script()
        assertTrue(js.contains("hrefAt"))
        assertTrue(js.contains("< 20000"))
    }

    @Test
    fun teksTombolBeberapaBahasaCocok() {
        assertTrue(loose.containsMatchIn("TAP TO UNMUTE"))
        assertTrue(loose.containsMatchIn("Click to unmute"))
        assertTrue(loose.containsMatchIn("Ketuk untuk menyalakan suara"))
        assertTrue(loose.containsMatchIn("Ketuk untuk mengaktifkan suara"))
        assertTrue(loose.containsMatchIn("Toca para activar el sonido"))
        assertTrue(loose.containsMatchIn("Appuyez pour activer le son"))
        assertTrue(loose.containsMatchIn("Zum Aktivieren: Ton aktivieren"))
    }

    @Test
    fun teksBiasaTidakCocok() {
        assertFalse(loose.containsMatchIn("Subscribe"))
        assertFalse(loose.containsMatchIn("Tonton lagi"))
        assertFalse(loose.containsMatchIn("Komentar"))
        assertFalse(loose.containsMatchIn("Share"))
    }
}
