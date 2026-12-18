package app.dumulbungkus

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * v0.36.347 (arah dependency, batch 0): pagar graf antar-package. Memindai semua `import app.dumulbungkus.<paket>.<nama>`
 * ke package lain dan referensi fully-qualified di badan kode (komentar dan KDoc tidak dihitung), lalu mengunci jumlah
 * tepi per pasangan `dari>ke` PERSIS sama dengan [impor] dan [fq]. Aturannya:
 * - tepi bertambah = test merah (jangan menambah dependency tanpa sengaja);
 * - tepi berkurang = test juga merah sampai angkanya diturunkan di sini, jadi kemajuan batch dependency terkunci dan
 *   tiap batch wajib menghapus tepi yang diputusnya dari daftar ini.
 * `R` (generated) dan impor ke package yang sama tidak dihitung. Root (`SearchWidget`) dihitung sebagai `root`.
 * Keadaan awal = v0.36.346 (v0.36.345 + buang impor mati). v0.36.348: `core` jadi package tujuan, daftar disesuaikan dengan tepi yang pindah.
 * v0.36.349: `Site`, `RedirectGuard`, `LinkClean`, dan `UrlHost` ke core (batch 1b+1c).
 * v0.36.351: tipe kontrak download pindah dari ui ke download (batch 2).
 * v0.36.352: model data (`RemoteFile`, `ShareInfo`, `DownloadSource`, penanda media) pindah ke core (batch 3a).
 * v0.36.353: pengenal link (LinkSource, Sources, LinkFinder, SourceRouter, pengenal URL tiap sumber) pindah dari extract ke core (batch 3b).
 * v0.36.356: `Backup` keluar dari storage ke package `backup` sendiri; storage tidak lagi mengimpor extract.
 * v0.36.357 (batch 4): registry skrip JS (ScriptRegistry, ScriptHandles, ScriptBridges) keluar dari browser ke package `script` (daun baru);
 * `adblock>browser` menyusut 8 -> 3, `adblock>script` 5 dan `browser>script` 13 muncul (impor sepackage lama jadi lintas, bukan dependency baru).
 * v0.36.358 (batch 5): `AdblockPanel` dan `AdServiceWorker` pindah dari adblock ke browser (penerus `AdBlock.installServiceWorker` dihapus); `adblock>browser` 3 -> 0,
 * adblock sekarang tidak mengimpor browser sama sekali. browser>adblock tetap 26 (impor AdblockPanel hilang, impor AdBlock di AdServiceWorker muncul).
 * v0.36.359 (batch 5, sisa): `extract>browser` 4 -> 0. `WebBanner` pindah ke extract, `SniffHeaders` ke storage (browser>storage 8 -> 15, extract>storage +1),
 * `webOrigin` dari FrameRef ke core.UrlHost (browser>core +1, extract>core +1). extract tidak lagi mengimpor browser sama sekali.
 * v0.36.361 (batch 5, sisa): `extract>download` 1 -> 0. `DirectLanes.pick` pindah ke `download.DirectLanePick` (download>core +2, extract>core -1; download>extract tetap 9).
 * extract sekarang tidak mengimpor browser maupun download.
 * v0.36.362 (batch 5, sisa): `browser>ui` 3 -> 2. Impor `ui.Row` di `HitListAdapter` ternyata mati: kelas bersarang privat `Row` di berkas itu
 * menutupinya, jadi `Row(ctx)` tidak pernah menunjuk ke data class `ui.Row` (ImporLintasPackageTest tidak menangkapnya karena nama `Row` ada di badan).
 * Dua tepi sisanya (`BrowserActivity`, `SniffViews` -> `ui.ComposeHostActivity`) adalah tujuan Intent, pengecualian sah yang tidak diabstraksi:
 * identitasnya dikunci di [tepiBrowserKeUiHanyaTujuanIntentActivityHost] dan [pemakaianPengecualianHanyaTujuanIntent].
 * v0.36.363 (batch 5, sisa): `media>extract` 4 -> 0. `ExtractScope`, `HlsPlaylist`, dan `HeadProbe` (tipe kontrak kecil milik Extractor) pindah ke core;
 * `ExternalPlay.resolveAll` tidak lagi menerima `Extractor` tapi lambda `(HeadProbe) -> List<DownloadSource>` (satu-satunya pemanggil, MainViewModel,
 * meneruskan `extractor.resolveDownload`). media sekarang tidak mengimpor extract sama sekali.
 */
class PackageGraphBoundaryTest {
    /** Impor lintas-package per pasangan `dari>ke`. */
    private val impor = mapOf(
        "adblock>core" to 6,
        "adblock>script" to 5,
        "adblock>storage" to 3,
        "backup>extract" to 2,
        "backup>storage" to 2,
        "browser>adblock" to 26,
        "browser>core" to 18,
        "browser>download" to 4,
        "browser>extract" to 6,
        "browser>media" to 6,
        "browser>script" to 13,
        "browser>storage" to 15,
        "browser>ui" to 2,
        "download>core" to 49,
        "download>extract" to 7,
        "download>media" to 12,
        "download>storage" to 36,
        "download>ui" to 1,
        "extract>core" to 58,
        "extract>media" to 5,
        "extract>storage" to 4,
        "media>core" to 10,
        "root>browser" to 1,
        "storage>core" to 7,
        "ui>backup" to 1,
        "ui>core" to 28,
        "ui>download" to 64,
        "ui>extract" to 17,
        "ui>media" to 12,
        "ui>storage" to 34
    )

    /** Referensi fully-qualified di badan kode (bukan KDoc) yang lolos dari ratchet impor. */
    private val fq = mapOf(
        "ui>browser" to 1,
        "ui>core" to 1
    )

    private val paket = setOf("core", "backup", "browser", "download", "ui", "adblock", "extract", "media", "script", "storage")

    private fun root(): File {
        val d = listOf("src/main/java/app/dumulbungkus", "app/src/main/java/app/dumulbungkus").map { File(it) }.firstOrNull { it.isDirectory }
        return checkNotNull(d) { "sumber tidak ketemu dari ${File(".").absolutePath}" }
    }

    private fun files() = root().walkTopDown().filter { it.extension == "kt" }.toList()

    private fun paketDari(f: File): String = f.relativeTo(root()).path.substringBefore(File.separatorChar, "").ifEmpty { "root" }

    private val imporApp = Regex("""^import app\.dumulbungkus\.(\w+)\.(.+)$""")
    private val rujukanFq = Regex("""\bapp\.dumulbungkus\.(core|backup|browser|download|ui|adblock|extract|media|script|storage)\.[A-Za-z_]\w*""")

    private fun hitungImpor(): Map<String, Int> {
        val hasil = sortedMapOf<String, Int>()
        for (f in files()) {
            val dari = paketDari(f)
            for (l in f.readLines()) {
                val m = imporApp.matchEntire(l.trim()) ?: continue
                val ke = m.groupValues[1]
                if (ke !in paket || ke == dari) continue
                hasil.merge("$dari>$ke", 1, Int::plus)
            }
        }
        return hasil
    }

    private fun hitungFq(): Map<String, Int> {
        val hasil = sortedMapOf<String, Int>()
        for (f in files()) {
            val dari = paketDari(f)
            val badan = f.readLines().filterNot { it.trim().startsWith("import ") || it.trim().startsWith("package ") }.joinToString("\n")
                .replace(Regex("/\\*.*?\\*/", RegexOption.DOT_MATCHES_ALL), "")
                .replace(Regex("//.*"), "")
            for (m in rujukanFq.findAll(badan)) {
                val ke = m.groupValues[1]
                if (ke == dari) continue
                hasil.merge("$dari>$ke", 1, Int::plus)
            }
        }
        return hasil
    }

    private fun banding(nama: String, ada: Map<String, Int>, boleh: Map<String, Int>) {
        val naik = (ada.keys + boleh.keys).filter { (ada[it] ?: 0) > (boleh[it] ?: 0) }.map { "$it: ${boleh[it] ?: 0} -> ${ada[it]}" }
        val turun = (ada.keys + boleh.keys).filter { (ada[it] ?: 0) < (boleh[it] ?: 0) }.map { "$it: ${boleh[it]} -> ${ada[it] ?: 0}" }
        assertEquals("$nama bertambah (dependency baru, jangan ditambah tanpa sengaja)", emptyList<String>(), naik)
        assertEquals("$nama berkurang: turunkan angkanya di PackageGraphBoundaryTest", emptyList<String>(), turun)
    }

    @Test fun imporLintasPackageSamaDenganDaftar() = banding("impor", hitungImpor(), impor)

    @Test fun rujukanFullyQualifiedSamaDenganDaftar() = banding("fq", hitungFq(), fq)

    /**
     * Pengecualian sah `browser>ui`: Intent ke Activity host. Ini wiring Android (butuh kelas tujuan), bukan dependency logika,
     * jadi tidak diabstraksi. Yang dikunci identitasnya (berkas + nama), bukan cuma jumlah, supaya tepi lain tidak bisa
     * menyelinap lewat tukar angka di [impor].
     */
    private val pengecualianIntent = setOf(
        "browser/BrowserActivity.kt" to "ComposeHostActivity",
        "browser/SniffViews.kt" to "ComposeHostActivity"
    )

    private fun jalur(f: File): String = f.relativeTo(root()).path.replace(File.separatorChar, '/')

    @Test fun tepiBrowserKeUiHanyaTujuanIntentActivityHost() {
        val ada = files().filter { paketDari(it) == "browser" }.flatMap { f ->
            f.readLines().mapNotNull { imporApp.matchEntire(it.trim()) }
                .filter { it.groupValues[1] == "ui" }
                .map { jalur(f) to it.groupValues[2] }
        }.toSet()
        assertEquals(pengecualianIntent, ada)
    }

    @Test fun pemakaianPengecualianHanyaTujuanIntent() {
        val salah = mutableListOf<String>()
        for ((berkas, nama) in pengecualianIntent) {
            val f = files().first { jalur(it) == berkas }
            val badan = f.readLines().filterNot { it.trim().startsWith("import ") || it.trim().startsWith("package ") }.joinToString("\n")
                .replace(Regex("/\\*.*?\\*/", RegexOption.DOT_MATCHES_ALL), "")
                .replace(Regex("//.*"), "")
            for (m in Regex("\\b" + nama + "(?!::class\\.java|\\.EXTRA_)").findAll(badan)) {
                salah += "$berkas: ${badan.substring(m.range.first, minOf(badan.length, m.range.first + 40)).substringBefore('\n')}"
            }
        }
        assertEquals(emptyList<String>(), salah)
    }

    @Test fun tidakAdaImporBintangKePackageApp() {
        val bintang = files().flatMap { f -> f.readLines().filter { it.trim().startsWith("import app.dumulbungkus.") && it.trim().endsWith(".*") }.map { "${f.name}: ${it.trim()}" } }
        assertEquals(emptyList<String>(), bintang)
    }
}
