package app.dumulbungkus

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * v0.36.364 (arah dependency, batch 6): kunci ARAH antar-package. [PackageGraphBoundaryTest] mengunci jumlah tepi; test ini mengunci
 * arahnya: tiap tepi (impor dan referensi fully-qualified, komentar tidak dihitung) harus turun menurut [lapisan], yaitu dari lapisan
 * lebih tinggi ke lebih rendah. Tepi ke package selapisan (termasuk antar-peer) dan tepi naik DILARANG kecuali tercatat di [pengecualian].
 * Peer selapisan sengaja tidak boleh saling impor; kalau suatu hari perlu, naikkan/turunkan lapisannya dengan sengaja di sini.
 *
 * Susunan (atas ke bawah): root > ui, browser > backup, download > extract, adblock > media, storage, script > core.
 * Package baru wajib diberi lapisan ([semuaPackageAdaDiLapisan]); pengecualian wajib masih ada (tidak boleh basi) dan hanya
 * tujuan Intent ([pengecualianHanyaTujuanIntent]). Nol perubahan produksi.
 */
class PackageDirectionTest {
    /** Angka lebih besar = lebih atas. */
    private val lapisan = mapOf(
        "root" to 5,
        "ui" to 4,
        "browser" to 4,
        "backup" to 3,
        "download" to 3,
        "extract" to 2,
        "adblock" to 2,
        "media" to 1,
        "storage" to 1,
        "script" to 1,
        "core" to 0
    )

    private val paket = lapisan.keys - "root"

    private data class Tepi(val berkas: String, val dari: String, val ke: String, val nama: String, val fq: Boolean)

    /**
     * Pengecualian sah: Intent ke Activity (wiring Android, butuh kelas tujuan, bukan dependency logika), tidak diabstraksi.
     * Diidentifikasi per berkas + nama, jadi tepi lain tidak bisa menyelinap.
     */
    private val pengecualian = setOf(
        Tepi("browser/BrowserActivity.kt", "browser", "ui", "ComposeHostActivity", false),
        Tepi("browser/SniffViews.kt", "browser", "ui", "ComposeHostActivity", false),
        Tepi("download/Notifications.kt", "download", "ui", "ComposeHostActivity", false),
        Tepi("ui/ComposeHostActivity.kt", "ui", "browser", "BrowserActivity", true)
    )

    private fun root(): File {
        val d = listOf("src/main/java/app/dumulbungkus", "app/src/main/java/app/dumulbungkus").map { File(it) }.firstOrNull { it.isDirectory }
        return checkNotNull(d) { "sumber tidak ketemu dari ${File(".").absolutePath}" }
    }

    private fun files() = root().walkTopDown().filter { it.extension == "kt" }.toList()

    private fun jalur(f: File): String = f.relativeTo(root()).path.replace(File.separatorChar, '/')

    private fun paketDari(f: File): String = jalur(f).substringBefore('/', "").ifEmpty { "root" }

    private val imporApp = Regex("""^import app\.dumulbungkus\.(\w+)\.(.+)$""")
    private val rujukanFq = Regex("""\bapp\.dumulbungkus\.(\w+)\.([A-Za-z_]\w*)""")

    private fun badan(f: File): String = f.readLines()
        .filterNot { it.trim().startsWith("import ") || it.trim().startsWith("package ") }.joinToString("\n")
        .replace(Regex("/\\*.*?\\*/", RegexOption.DOT_MATCHES_ALL), "")
        .replace(Regex("//.*"), "")

    private fun semuaTepi(): Set<Tepi> {
        val hasil = mutableSetOf<Tepi>()
        for (f in files()) {
            val dari = paketDari(f)
            for (l in f.readLines()) {
                val m = imporApp.matchEntire(l.trim()) ?: continue
                val ke = m.groupValues[1]
                if (ke !in paket || ke == dari) continue
                hasil += Tepi(jalur(f), dari, ke, m.groupValues[2].substringBefore('.'), false)
            }
            for (m in rujukanFq.findAll(badan(f))) {
                val ke = m.groupValues[1]
                if (ke !in paket || ke == dari) continue
                hasil += Tepi(jalur(f), dari, ke, m.groupValues[2], true)
            }
        }
        return hasil
    }

    private fun turun(t: Tepi): Boolean = lapisan.getValue(t.dari) > lapisan.getValue(t.ke)

    @Test fun semuaPackageAdaDiLapisan() {
        assertEquals(emptySet<String>(), files().map { paketDari(it) }.toSet() - lapisan.keys)
    }

    @Test fun tidakAdaTepiNaikAtauDatarBaru() {
        val melanggar = semuaTepi().filterNot { turun(it) }.toSet()
        assertEquals("tepi naik/datar baru (arah dependency salah)", emptySet<Tepi>(), melanggar - pengecualian)
    }

    @Test fun pengecualianTidakBasi() {
        val melanggar = semuaTepi().filterNot { turun(it) }.toSet()
        assertEquals("pengecualian yang sudah tidak ada: hapus dari daftar", emptySet<Tepi>(), pengecualian - melanggar)
    }

    @Test fun tidakAdaPackageBawahMengimporUiAtauBrowser() {
        val naik = semuaTepi().filter { (it.ke == "ui" || it.ke == "browser") && it.dari !in setOf("ui", "browser", "root") }.toSet()
        assertEquals(emptySet<Tepi>(), naik - pengecualian)
    }

    @Test fun pengecualianHanyaTujuanIntent() {
        val salah = mutableListOf<String>()
        for (t in pengecualian) {
            val f = files().first { jalur(it) == t.berkas }
            val pola = if (t.fq) """\bapp\.dumulbungkus\.${t.ke}\.${t.nama}\b""" else """\b${t.nama}\b"""
            for (m in Regex(pola + """(?!::class\.java|\.EXTRA_)""").findAll(badan(f))) {
                val b = badan(f)
                salah += "${t.berkas}: ${b.substring(m.range.first, minOf(b.length, m.range.first + 40)).substringBefore('\n')}"
            }
        }
        assertEquals(emptyList<String>(), salah)
    }
}
