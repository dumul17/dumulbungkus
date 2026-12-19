package app.dumulbungkus

import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.36.394 (password manager, batch 1): WebView bawaan menyimpan data form sendiri (`saveFormData` menyala). Karena kredensial nanti
 * hanya boleh disimpan vault, [WebFactory] harus mematikannya eksplisit. Pagar sumber (setelan WebView tidak bisa diuji di JVM):
 * baris pemadaman wajib ada dan tidak boleh ada yang menyalakannya lagi di kode produksi.
 * v0.36.397 (password manager, batch 3): berlaku untuk SEMUA berkas yang membuat `WebView(` (login TeraBox/Google, WebFetch, WebGet,
 * HeadlessFetch, popup sementara), bukan hanya WebFactory.
 */
class FormSaveTest {
    @Test fun webFactoryMematikanSaveFormData() {
        val isi = AkarSumber.berkas("browser/page/WebFactory.kt").readText()
        assertTrue("WebFactory wajib menulis settings.saveFormData = false", Regex("""settings\.saveFormData\s*=\s*false""").containsMatchIn(isi))
    }

    @Test fun tidakAdaYangMenyalakanSaveFormData() {
        val menyalakan = AkarSumber.semuaBerkas().filter { Regex("""saveFormData\s*=\s*true""").containsMatchIn(it.file.readText()) }.map { it.jalur }
        assertTrue("saveFormData dinyalakan di: $menyalakan", menyalakan.isEmpty())
    }

    private fun tanpaKomentar(t: String) = t.replace(Regex("/\\*.*?\\*/", RegexOption.DOT_MATCHES_ALL), "").replace(Regex("//.*"), "")

    @Test fun setiapBerkasPembuatWebViewMematikanSaveFormData() {
        val pembuat = AkarSumber.semuaBerkas().filter { Regex("""(?<![\w.])WebView\(""").containsMatchIn(tanpaKomentar(it.file.readText())) }
        assertTrue("pemindai tidak menemukan pembuat WebView sama sekali", pembuat.size >= 6)
        val belum = pembuat.filterNot { Regex("""saveFormData\s*=\s*false""").containsMatchIn(tanpaKomentar(it.file.readText())) }.map { it.jalur }
        assertTrue("berkas pembuat WebView tanpa saveFormData = false: $belum", belum.isEmpty())
    }
}
