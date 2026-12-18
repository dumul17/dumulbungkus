package app.dumulbungkus

import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.36.394 (password manager, batch 1): WebView bawaan menyimpan data form sendiri (`saveFormData` menyala). Karena kredensial nanti
 * hanya boleh disimpan vault, [WebFactory] harus mematikannya eksplisit. Pagar sumber (setelan WebView tidak bisa diuji di JVM):
 * baris pemadaman wajib ada dan tidak boleh ada yang menyalakannya lagi di kode produksi.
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
}
