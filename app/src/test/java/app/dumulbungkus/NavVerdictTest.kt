package app.dumulbungkus

import app.dumulbungkus.browser.tools.NavVerdict
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * v0.36.670 (batch refactor 7): urutan vonis navigasi satu pintu. Yang dikunci: urutan per jalur
 * (GET aktif BLOK dulu, POST/latar bajak dulu, fallback tanpa BLOK), kemalasan cek (cek sesudah
 * vonis pertama tidak dipanggil — cek berstate tidak boleh dievaluasi spekulatif), sebelumBajak
 * hanya dipanggil bila langkah bajak tercapai tepat sebelum cek bajak, dan pemasangan urutan ke
 * tiap jalur pemanggil (isi urutan benar saja tidak cukup kalau argumennya salah pasang).
 */
class NavVerdictTest {
    @Test fun getAktifBlokDuluLaluTahanPolaBajakRantaiSusulan() {
        val urutan = ArrayList<String>()
        fun cek(nama: String, kena: Boolean): () -> Boolean = { urutan.add(nama); kena }
        val hasil = NavVerdict.decide(
            NavVerdict.Urutan.GET_AKTIF,
            blok = cek("blok", false), tahan = cek("tahan", false), pola = cek("pola", false),
            bajak = cek("bajak", false), rantai = cek("rantai", false), susulan = cek("susulan", true),
        )
        assertEquals(NavVerdict.Hasil.SUSULAN, hasil)
        assertEquals(listOf("blok", "tahan", "pola", "bajak", "rantai", "susulan"), urutan)
        // BLOK kena: tidak ada cek lain yang dipanggil, sebelumBajak juga tidak
        urutan.clear()
        val blok = NavVerdict.decide(
            NavVerdict.Urutan.GET_AKTIF,
            blok = cek("blok", true), tahan = cek("tahan", true), bajak = cek("bajak", true),
            sebelumBajak = { urutan.add("sebelumBajak") },
        )
        assertEquals(NavVerdict.Hasil.BLOK, blok)
        assertEquals(listOf("blok"), urutan)
    }

    @Test fun bajakDuluUntukPostDanLatarBlokPolaTerakhir() {
        val urutan = ArrayList<String>()
        fun cek(nama: String, kena: Boolean): () -> Boolean = { urutan.add(nama); kena }
        // tujuan host iklan yang juga bajakan: bajak menang, BLOK tidak pernah dinilai
        val hasil = NavVerdict.decide(
            NavVerdict.Urutan.BAJAK_DULU,
            blok = cek("blok", true), pola = cek("pola", true),
            bajak = cek("bajak", true), rantai = cek("rantai", true), susulan = cek("susulan", true),
        )
        assertEquals(NavVerdict.Hasil.BAJAK, hasil)
        assertEquals(listOf("bajak"), urutan)
        urutan.clear()
        val pola = NavVerdict.decide(
            NavVerdict.Urutan.BAJAK_DULU,
            blok = cek("blok", false), pola = cek("pola", true),
            bajak = cek("bajak", false), rantai = cek("rantai", false), susulan = cek("susulan", false),
        )
        assertEquals(NavVerdict.Hasil.POLA, pola)
        assertEquals(listOf("bajak", "rantai", "susulan", "blok", "pola"), urutan)
    }

    @Test fun fallbackTanpaBlokDanSebelumBajakTepatSebelumBajak() {
        val urutan = ArrayList<String>()
        fun cek(nama: String, kena: Boolean): () -> Boolean = { urutan.add(nama); kena }
        val hasil = NavVerdict.decide(
            NavVerdict.Urutan.FALLBACK,
            blok = cek("blok", true), tahan = cek("tahan", false), pola = cek("pola", false),
            bajak = cek("bajak", true),
            sebelumBajak = { urutan.add("sebelumBajak") },
        )
        assertEquals(NavVerdict.Hasil.BAJAK, hasil)
        assertEquals(listOf("tahan", "pola", "sebelumBajak", "bajak"), urutan)
        // ditahan TAHAN: sebelumBajak tidak dipanggil (pengawasan tidak dibatalkan)
        urutan.clear()
        val tahan = NavVerdict.decide(
            NavVerdict.Urutan.FALLBACK,
            tahan = cek("tahan", true), bajak = cek("bajak", true),
            sebelumBajak = { urutan.add("sebelumBajak") },
        )
        assertEquals(NavVerdict.Hasil.TAHAN, tahan)
        assertEquals(listOf("tahan"), urutan)
    }

    @Test fun lolosDanLabelDiagnosaTetap() {
        assertEquals(NavVerdict.Hasil.LOLOS, NavVerdict.decide(NavVerdict.Urutan.GET_AKTIF))
        assertEquals(NavVerdict.Hasil.LOLOS, NavVerdict.decide(NavVerdict.Urutan.BAJAK_DULU))
        assertEquals("BLOK", NavVerdict.Hasil.BLOK.label)
        assertEquals("TAHAN", NavVerdict.Hasil.TAHAN.label)
        assertEquals("TAHAN-POLA", NavVerdict.Hasil.POLA.label)
        assertEquals("TAHAN-BAJAK", NavVerdict.Hasil.BAJAK.label)
        assertEquals("TAHAN-RANTAI", NavVerdict.Hasil.RANTAI.label)
        assertEquals("TAHAN-SUSULAN", NavVerdict.Hasil.SUSULAN.label)
        assertEquals("ok", NavVerdict.Hasil.LOLOS.label)
    }

    @Test fun tiapJalurMemakaiUrutannya() {
        // Hanya baris argumen kode yang dihitung; nama urutan di komentar tidak ikut.
        fun urutanDi(sumber: String): List<String> =
            Regex("""(?m)^\s*NavVerdict\.Urutan\.(GET_AKTIF|FALLBACK|BAJAK_DULU),""")
                .findAll(sumber).map { it.groupValues[1] }.toList()
        fun urutanBerkas(jalur: String) = urutanDi(AkarSumber.berkas(jalur).readText())

        // NavGuard memuat dua jalur: GET aktif sebelum fallbackHeld, fallback intent di dalamnya.
        // Dipisah per segmen supaya tertukar di berkas yang sama tetap merah, bukan cuma hitungan total.
        val navGuard = AkarSumber.berkas("browser/page/NavGuard.kt").readText()
        val batasFallback = navGuard.indexOf("private fun fallbackHeld")
        assertEquals(true, batasFallback > 0)
        assertEquals(listOf("GET_AKTIF"), urutanDi(navGuard.substring(0, batasFallback)))
        assertEquals(listOf("FALLBACK"), urutanDi(navGuard.substring(batasFallback)))
        // POST tab aktif (PageEvents) dan GET/POST tab latar (BrowserActivity): bajak dulu,
        // supaya penutupan tab asal tetap jalan walau tujuan host iklan (perbaikan v621).
        assertEquals(listOf("BAJAK_DULU"), urutanBerkas("browser/page/PageEvents.kt"))
        assertEquals(listOf("BAJAK_DULU", "BAJAK_DULU"), urutanBerkas("browser/BrowserActivity.kt"))
    }
}
