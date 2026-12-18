package app.dumulbungkus

import app.dumulbungkus.browser.page.PinchZoom
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.36.171 (Fase 0, pagar karakterisasi untuk registry script JS): mengunci isi skrip awal dokumen [PinchZoom.JS].
 *
 * Tes JVM tidak bisa menjalankan JS, jadi yang dikunci di sini bentuknya: hanya frame atas, daftar kunci zoom, nilai pengganti,
 * dan pemisah. Salinan Kotlin ([PinchZoom.rewriteViewport]) dan fungsi `rewrite` di JS ditulis dua kali; tes ini menjaga keduanya
 * tidak melenceng pelan-pelan. Perilaku di halaman sungguhan tetap dicek tangan di HP (cubit zoom di situs yang mengunci zoom).
 */
class PinchZoomScriptTest {
    private val js = PinchZoom.JS

    @Test
    fun skripHanyaMenyentuhFrameAtas() {
        assertTrue(js.contains("if (window.top !== window) return;"))
    }

    @Test
    fun skripBerupaSatuFungsiLangsungJalan() {
        val t = js.trim()
        assertTrue(t.startsWith("(function () {"))
        assertTrue(t.endsWith("})();"))
        assertEquals("kurung kurawal tidak seimbang", js.count { it == '{' }, js.count { it == '}' })
        assertEquals("kurung biasa tidak seimbang", js.count { it == '(' }, js.count { it == ')' })
    }

    @Test
    fun kunciZoomDiJsSamaDenganDiKotlin() {
        val body = Regex("""var LOCKS = \{([^}]*)\}""").find(js)!!.groupValues[1]
        val keys = Regex("""'([a-z-]+)'""").findAll(body).map { it.groupValues[1] }.toSet()
        assertEquals(PinchZoom.LOCKS, keys)
    }

    @Test
    fun nilaiPenggantiDiJsSamaDenganDiKotlin() {
        val args = Regex("""keep\.push\(('[^)]*)\)""").find(js)!!.groupValues[1]
        val values = Regex("""'([^']+)'""").findAll(args).map { it.groupValues[1] }.toList()
        assertEquals(PinchZoom.rewriteViewport(""), values.joinToString(","))
    }

    @Test
    fun pemisahDiJsSamaDenganDiKotlin() {
        // Kotlin memecah di ',' dan ';'
        assertTrue(js.contains("c.split(/[,;]/)"))
        assertEquals("a=1,user-scalable=yes,maximum-scale=10", PinchZoom.rewriteViewport("a=1;user-scalable=no,maximum-scale=1"))
    }

    @Test
    fun pengamatTidakMemutarTanpaAkhir() {
        // hasil yang sudah beres tidak ditulis lagi: satu-satunya setAttribute dijaga perbandingan n !== c
        assertTrue(js.contains("if (n !== c) m.setAttribute('content', n);"))
        assertEquals(1, Regex("""setAttribute\(""").findAll(js).count())
    }
}
