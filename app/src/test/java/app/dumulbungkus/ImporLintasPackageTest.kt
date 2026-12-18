package app.dumulbungkus

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * v0.36.346 (arah dependency, langkah 1): pagar impor lintas-package. Dua hal yang dikunci:
 * (1) tidak ada impor `app.dumulbungkus.<paket>.<nama>` ke package lain yang namanya tidak dipakai di badan berkas
 * (komentar dan KDoc tidak dihitung), karena impor mati tetap terbaca sebagai ketergantungan di ratchet per package;
 * (2) `download.UA` tidak diimpor dari luar `download/`, sebab tiap pemakai sudah punya `UA` privat sendiri yang
 * menutupi impornya.
 */
class ImporLintasPackageTest {
    private fun files() = AkarSumber.semuaBerkas()

    private val imporApp = Regex("""^import app\.dumulbungkus\.(\w+)\.(\w+)(?: as (\w+))?$""")

    @Test fun tidakAdaImporLintasPackageYangMati() {
        val mati = mutableListOf<String>()
        for (b in files()) {
            val baris = b.file.readLines()
            val badan = baris.filterNot { it.trim().startsWith("import ") || it.trim().startsWith("//") }.joinToString("\n")
                .replace(Regex("/\\*.*?\\*/", RegexOption.DOT_MATCHES_ALL), "")
                .replace(Regex("//.*"), "")
            for (l in baris) {
                val m = imporApp.matchEntire(l.trim()) ?: continue
                if (m.groupValues[1] == b.paket) continue
                val nama = m.groupValues[3].ifEmpty { m.groupValues[2] }
                if (!Regex("\\b" + Regex.escape(nama) + "\\b").containsMatchIn(badan)) mati += "${b.file.name}: ${l.trim()}"
            }
        }
        assertEquals(emptyList<String>(), mati)
    }

    @Test fun downloadUaTidakDiimporDariLuarDownload() {
        val pemakai = files().filter { it.paket != "download" }
            .filter { b -> b.file.readLines().any { it.trim() == "import app.dumulbungkus.download.UA" } }.map { it.file.name }
        assertEquals(emptyList<String>(), pemakai)
    }
}
