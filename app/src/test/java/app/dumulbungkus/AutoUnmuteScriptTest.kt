package app.dumulbungkus

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** v0.36.168 (audit #1): skrip AutoUnmute mengenali teks tombol beberapa bahasa dan tetap JS yang utuh. */
class AutoUnmuteScriptTest {
    private val loose = Regex("(?:" + AutoUnmute.LOOSE_PHRASES.joinToString("|") + ")", RegexOption.IGNORE_CASE)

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
