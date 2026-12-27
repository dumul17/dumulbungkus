package app.dumulbungkus.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** v0.36.667 (refactor jalur kembar batch 4): matriks isi x label x konteks, ketegasan lama dipertahankan. */
class BodyVerdictTest {
    private fun v(
        konteks: BodyVerdict.Konteks,
        type: String?,
        head: String? = null,
        explainAda: Boolean = false,
        peekDipanggil: BooleanArray? = null,
    ): BodyVerdict = BodyVerdict.classify(
        200, type,
        peek = head?.let { h -> { peekDipanggil?.set(0, true); h.toByteArray() } },
        konteks = konteks, explainAda = explainAda,
    )

    @Test fun plainLabelAwalanHanyaBilaSumberMemeriksa() {
        // kuirk lama: awalan text/htmlx ikut halaman di jalur label-saja
        assertEquals(BodyVerdict.Halaman, v(BodyVerdict.Konteks.PLAIN, "text/htmlx", explainAda = true))
        assertEquals(BodyVerdict.Halaman, v(BodyVerdict.Konteks.PLAIN, "TEXT/HTML; charset=utf-8", explainAda = true))
        // TeraBox / file .html asli: tanpa penjelas lolos walau label html
        assertEquals(BodyVerdict.Lolos, v(BodyVerdict.Konteks.PLAIN, "text/html"))
        assertEquals(BodyVerdict.Lolos, v(BodyVerdict.Konteks.PLAIN, "application/octet-stream", explainAda = true))
        assertEquals(BodyVerdict.Lolos, v(BodyVerdict.Konteks.PLAIN, null, explainAda = true))
        // spasi di depan label tidak ditrim jalur lama
        assertEquals(BodyVerdict.Lolos, v(BodyVerdict.Konteks.PLAIN, " text/html", explainAda = true))
    }

    @Test fun hlsSamaranBinerLolosHalamanDitolak() {
        val dipanggil = BooleanArray(1)
        assertEquals(BodyVerdict.Halaman, v(BodyVerdict.Konteks.HLS, "text/html", "<html><body>login</body></html>"))
        assertEquals(BodyVerdict.Halaman, v(BodyVerdict.Konteks.HLS, "text/html; charset=utf-8", "Access denied"))
        assertEquals(BodyVerdict.Halaman, v(BodyVerdict.Konteks.HLS, "text/html", "{\"error\":\"login\"}"))
        assertEquals(BodyVerdict.Lolos, v(BodyVerdict.Konteks.HLS, "text/html", "\u0000\u0001\u0002\u0003binary\u00ff\u00fe"))
        // label bukan persis: peek tidak dipanggil, isi tidak dinilai
        assertEquals(BodyVerdict.Lolos, v(BodyVerdict.Konteks.HLS, "text/htmlx", "<html>", peekDipanggil = dipanggil))
        assertTrue(!dipanggil[0])
        assertEquals(BodyVerdict.Lolos, v(BodyVerdict.Konteks.HLS, "application/json", "{\"error\":\"x\"}"))
    }

    @Test fun vttWebvttLolosTeksGalatDitolak() {
        assertEquals(BodyVerdict.Lolos, v(BodyVerdict.Konteks.VTT, "text/html", "WEBVTT\n\n00:00.000 --> 00:01.000\nHalo\n"))
        assertEquals(BodyVerdict.Lolos, v(BodyVerdict.Konteks.VTT, "text/html", "00:04.000 --> 00:05.000\nLanjutan\n"))
        assertEquals(BodyVerdict.Halaman, v(BodyVerdict.Konteks.VTT, "text/html", "Access denied"))
    }

    @Test fun dashTailPeekSelaluDipanggil() {
        val dipanggil = BooleanArray(1)
        assertEquals(BodyVerdict.Lolos, v(BodyVerdict.Konteks.DASH_TAIL, "video/mp4", "xxxx", peekDipanggil = dipanggil))
        assertTrue(dipanggil[0]) // jalur lama mengintip walau label bukan html
        assertEquals(BodyVerdict.Halaman, v(BodyVerdict.Konteks.DASH_TAIL, "text/html", "<html>login</html>"))
    }

    @Test fun playLonggarTeksPolosLolosTagDitolak() {
        assertEquals(BodyVerdict.Halaman, v(BodyVerdict.Konteks.PLAY, "text/html", "<html>login</html>"))
        assertEquals(BodyVerdict.Halaman, v(BodyVerdict.Konteks.PLAY, "text/html", ""))
        // kunci AES ASCII / teks polos diteruskan pemutar
        assertEquals(BodyVerdict.Lolos, v(BodyVerdict.Konteks.PLAY, "text/html", "0123456789abcdef"))
        assertEquals(BodyVerdict.Lolos, v(BodyVerdict.Konteks.PLAY, "text/html", "Access denied"))
        // pemilihan sumber plain: label awalan saja, samaran pun ditolak di pintu itu
        assertEquals(BodyVerdict.Halaman, v(BodyVerdict.Konteks.PLAY_PLAIN, "text/htmlx"))
        assertEquals(BodyVerdict.Lolos, v(BodyVerdict.Konteks.PLAY_PLAIN, "video/mp4"))
    }

    @Test fun probeThumbCekLabelSajaBedaKetegasan() {
        assertEquals(BodyVerdict.Halaman, v(BodyVerdict.Konteks.PROBE, "TEXT/HTML"))
        assertEquals(BodyVerdict.Halaman, v(BodyVerdict.Konteks.THUMB, "text/html; charset=utf-8"))
        assertEquals(BodyVerdict.Lolos, v(BodyVerdict.Konteks.THUMB, " text/html"))
        // Cek Direct persis: text/htmlx bukan halaman, parameter charset dibuang
        assertEquals(BodyVerdict.Lolos, v(BodyVerdict.Konteks.CEK_PERSIS, "text/htmlx"))
        assertEquals(BodyVerdict.Halaman, v(BodyVerdict.Konteks.CEK_PERSIS, " Text/HTML ; charset=utf-8"))
        // Cek Drive awalan
        assertEquals(BodyVerdict.Halaman, v(BodyVerdict.Konteks.CEK_AWALAN, "text/htmlx"))
        assertEquals(BodyVerdict.Lolos, v(BodyVerdict.Konteks.CEK_AWALAN, null))
    }
}
