package app.dumulbungkus

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * v0.36.484 (values-en): terjemahan Inggris paritas penuh lawan string Indonesia.
 * Kunci hilang/lebih, urutan beda, atau format argumen beda = merah, jadi string
 * baru tidak bisa masuk separuh bahasa diam-diam.
 */
class BahasaParityTest {
    private fun resDir(): File = AkarSumber.akarSemua()
        .map { File(it.parentFile!!.parentFile!!.parentFile!!, "res") }
        .first { File(it, "values/strings.xml").isFile }

    private fun strings(dir: String, berkas: String): List<Pair<String, String>> {
        val xml = File(resDir(), "$dir/$berkas").readText()
        return Regex("""<string name="([^"]+)"[^>]*>(.*?)</string>""", RegexOption.DOT_MATCHES_ALL)
            .findAll(xml).map { it.groupValues[1] to it.groupValues[2] }.toList()
    }

    private fun format(isi: String): List<String> =
        Regex("""%(?:\d+\$)?[-#+ 0,(]*\d*(?:\.\d+)?[a-zA-Z%]""").findAll(isi).map { it.value }.toList()

    @Test fun valuesEnParitasKunciDanFormat() {
        for (berkas in listOf("strings.xml", "strings_player.xml", "strings_vault.xml", "strings_browser.xml", "strings_errors.xml")) {
            val id = strings("values", berkas)
            val en = strings("values-en", berkas)
            assertTrue("$berkas Indonesia kosong?", id.isNotEmpty())
            assertEquals("$berkas kunci/urutan values-en beda", id.map { it.first }, en.map { it.first })
            for ((a, b) in id.zip(en)) {
                assertEquals("$berkas/${a.first} format argumen beda", format(a.second), format(b.second))
                assertTrue("$berkas/${b.first} terjemahan kosong", b.second.isNotBlank())
            }
        }
    }
}
