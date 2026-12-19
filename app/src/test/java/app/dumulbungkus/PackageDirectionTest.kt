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
 * Susunan (atas ke bawah): root > ui, browser > vaultsession > backup, vault, download > extract, adblock > media, storage, script > core.
 * v0.36.400 (batch 5 capture): package `vaultsession` (sesi vault bersama ui+browser) di lapisan sendiri di atas `vault`;
 * angka lapisan di atasnya digeser satu supaya arah lama tidak berubah.
 * Package baru wajib diberi lapisan ([semuaPackageAdaDiLapisan]); pengecualian wajib masih ada (tidak boleh basi) dan hanya
 * tujuan Intent ([pengecualianHanyaTujuanIntent]). Nol perubahan produksi.
 * v0.36.377 (putus pengecualian Intent): daftar [pengecualian] kosong, semua tepi wajib turun menurut lapisan tanpa kecuali.
 * v0.36.373 (multi-module, langkah 1): berkas dibaca lewat [AkarSumber.semuaBerkas], yaitu SEMUA akar sumber sekaligus, jadi pindah
 * package ke modul Gradle lain tidak membuat pagar ini buta ([membacaBanyakAkarSumber] membuktikannya dengan dua akar).
 */
class PackageDirectionTest {
    /** Angka lebih besar = lebih atas. */
    private val lapisan = mapOf(
        "root" to 6,
        "ui" to 5,
        "browser" to 5,
        "vaultsession" to 4,
        "backup" to 3,
        "vault" to 3,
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
     * Pengecualian sah (diidentifikasi per berkas + nama, jadi tepi lain tidak bisa menyelinap). Sejak v0.36.377 KOSONG: empat tujuan
     * Intent lama (BrowserActivity, SniffViews, Notifications -> ComposeHostActivity; ComposeHostActivity -> BrowserActivity) kini
     * lewat nama string `core.ActivityTargets`. [tidakAdaPengecualianIntent] menguncinya kosong; menambah satu = keputusan sadar.
     */
    private val pengecualian = emptySet<Tepi>()

    private fun files() = AkarSumber.semuaBerkas()

    private val imporApp = Regex("""^import app\.dumulbungkus\.(\w+)\.(.+)$""")
    private val rujukanFq = Regex("""\bapp\.dumulbungkus\.(\w+)\.([A-Za-z_]\w*)""")

    private fun badan(b: AkarSumber.Berkas): String = b.file.readLines()
        .filterNot { it.trim().startsWith("import ") || it.trim().startsWith("package ") }.joinToString("\n")
        .replace(Regex("/\\*.*?\\*/", RegexOption.DOT_MATCHES_ALL), "")
        .replace(Regex("//.*"), "")

    private fun semuaTepi(berkas: List<AkarSumber.Berkas> = files()): Set<Tepi> {
        val hasil = mutableSetOf<Tepi>()
        for (b in berkas) {
            val dari = b.paket
            for (l in b.file.readLines()) {
                val m = imporApp.matchEntire(l.trim()) ?: continue
                val ke = m.groupValues[1]
                if (ke !in paket || ke == dari) continue
                hasil += Tepi(b.jalur, dari, ke, m.groupValues[2].substringBefore('.'), false)
            }
            for (m in rujukanFq.findAll(badan(b))) {
                val ke = m.groupValues[1]
                if (ke !in paket || ke == dari) continue
                hasil += Tepi(b.jalur, dari, ke, m.groupValues[2], true)
            }
        }
        return hasil
    }

    private fun turun(t: Tepi): Boolean = lapisan.getValue(t.dari) > lapisan.getValue(t.ke)

    @Test fun semuaPackageAdaDiLapisan() {
        assertEquals(emptySet<String>(), files().map { it.paket }.toSet() - lapisan.keys)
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

    @Test fun tidakAdaPengecualianIntent() {
        assertEquals(emptySet<Tepi>(), pengecualian)
    }

    @Test fun pengecualianHanyaTujuanIntent() {
        val salah = mutableListOf<String>()
        for (t in pengecualian) {
            val f = files().first { it.jalur == t.berkas }
            val pola = if (t.fq) """\bapp\.dumulbungkus\.${t.ke}\.${t.nama}\b""" else """\b${t.nama}\b"""
            for (m in Regex(pola + """(?!::class\.java|\.EXTRA_)""").findAll(badan(f))) {
                val b = badan(f)
                salah += "${t.berkas}: ${b.substring(m.range.first, minOf(b.length, m.range.first + 40)).substringBefore('\n')}"
            }
        }
        assertEquals(emptyList<String>(), salah)
    }

    private fun tulis(akar: File, jalur: String, isi: String) {
        val f = File(akar, jalur)
        f.parentFile.mkdirs()
        f.writeText(isi)
    }

    /** Dua akar sumber (dua "modul"): tepi dari kedua akar terbaca, jalurnya relatif ke akar masing-masing, dan tepi naik tetap ketahuan. */
    @Test fun membacaBanyakAkarSumber() {
        val tmp = java.nio.file.Files.createTempDirectory("arah").toFile()
        try {
            val a = File(tmp, "a")
            val b = File(tmp, "b")
            tulis(a, "ui/Layar.kt", "package app.dumulbungkus.ui\n\nimport app.dumulbungkus.download.Antre\n")
            tulis(b, "download/Antre.kt", "package app.dumulbungkus.download\n\nimport app.dumulbungkus.core.Model\nimport app.dumulbungkus.ui.Layar\n")
            tulis(b, "core/Model.kt", "package app.dumulbungkus.core\n")
            val tepi = semuaTepi(AkarSumber.berkasDi(listOf(a, b)))
            assertEquals(
                setOf(
                    Tepi("ui/Layar.kt", "ui", "download", "Antre", false),
                    Tepi("download/Antre.kt", "download", "core", "Model", false),
                    Tepi("download/Antre.kt", "download", "ui", "Layar", false)
                ),
                tepi
            )
            assertEquals(setOf(Tepi("download/Antre.kt", "download", "ui", "Layar", false)), tepi.filterNot { turun(it) }.toSet())
        } finally {
            tmp.deleteRecursively()
        }
    }
}
