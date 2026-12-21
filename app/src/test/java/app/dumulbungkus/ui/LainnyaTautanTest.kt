package app.dumulbungkus.ui

import app.dumulbungkus.AkarSumber
import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.36.393: pagar sumber tautan legal di tab Lainnya. URL Kebijakan Privasi dan Ketentuan Layanan
 * harus persis halaman situs dumul.web.id (yang didaftarkan buat verifikasi Google), dan kedua
 * baris Tentang harus membuka konstanta itu, bukan alamat lain yang mirip.
 */
class LainnyaTautanTest {
    private fun sumber(): String {
        val d = AkarSumber.folderOrNull("ui")
        return File(checkNotNull(d) { "sumber ui tidak ketemu dari ${File(".").absolutePath}" }, "LainnyaScreen.kt").readText()
    }

    @Test fun urlPrivasiDanKetentuanPersisSitusResmi() {
        val src = sumber()
        // SITE_URL + akhiran di bawah = https://dumul.web.id/privacy.html dan https://dumul.web.id/terms.html
        for (k in listOf(
            "private const val SITE_URL = \"https://dumul.web.id\"",
            "private const val PRIVACY_URL = \"\$SITE_URL/privacy.html\"",
            "private const val TERMS_URL = \"\$SITE_URL/terms.html\"",
        )) {
            assertTrue("LainnyaScreen tidak memuat $k", k in src)
        }
    }

    @Test fun barisTentangMembukaUrlLegalItu() {
        val src = sumber()
        for (k in listOf(
            "LinkRow(R.drawable.ic_shield, R.string.about_privacy_title, R.string.about_privacy_desc) { open(PRIVACY_URL) }",
            "LinkRow(R.drawable.ic_description, R.string.about_terms_title, R.string.about_terms_desc) { open(TERMS_URL) }",
        )) {
            assertTrue("LainnyaScreen tidak memuat $k", k in src)
        }
    }

    /** v0.36.483: bentuk final tab: enam kategori dengan urutan tetap, dan semua baris tautan keluar. */
    @Test fun kategoriDanBarisTautanBentukFinal() {
        val src = sumber()
        val kategori = Regex("""LainnyaKategori\(R\.string\.lainnya_kat_(\w+)""").findAll(src).map { it.groupValues[1] }.toList()
        assertTrue("urutan kategori: $kategori", kategori == listOf("akun", "tampilan", "unduhan", "browser", "data", "tentang"))
        for (url in listOf("TRAKTEER_URL", "REPO_URL", "TELEGRAM_URL", "ISSUES_URL", "PRIVACY_URL", "TERMS_URL", "LICENSE_URL")) {
            assertTrue("tidak ada baris yang membuka $url", "open($url)" in src)
        }
    }
}
