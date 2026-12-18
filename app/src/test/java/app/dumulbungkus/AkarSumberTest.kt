package app.dumulbungkus

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.36.373 (multi-module, langkah 1): uji [AkarSumber], helper path sumber yang dipakai semua test pemindai sumber.
 * Bagian yang bergantung pada repo sungguhan (akar ketemu, `SearchWidget.kt` ada) menjaga pencarian dari direktori kerja Gradle;
 * sisanya memakai repo palsu di folder sementara supaya tidak bergantung pada bentuk repo ini.
 */
class AkarSumberTest {
    private val rel = "src/main/java/app/dumulbungkus"

    private inline fun denganTmp(blok: (File) -> Unit) {
        val tmp = java.nio.file.Files.createTempDirectory("akar").toFile()
        try {
            blok(tmp)
        } finally {
            tmp.deleteRecursively()
        }
    }

    private fun tulis(dasar: File, jalur: String, isi: String = "") {
        val f = File(dasar, jalur)
        f.parentFile.mkdirs()
        f.writeText(isi)
    }

    @Test fun akarRepoIniKetemuDanBerisiSearchWidget() {
        assertTrue(AkarSumber.akarSemua().isNotEmpty())
        assertTrue(AkarSumber.akarSemua().all { it.isDirectory })
        assertTrue(AkarSumber.berkas("SearchWidget.kt").isFile)
        assertEquals(AkarSumber.akarSemua().first(), AkarSumber.akar())
    }

    @Test fun folderPackageAdaDanYangTidakAdaNull() {
        for (p in listOf("core", "download", "ui", "browser", "adblock", "extract", "media", "script", "storage", "backup", "vault")) {
            assertTrue(p, AkarSumber.folder(p).isDirectory)
        }
        assertNull(AkarSumber.folderOrNull("tidak-ada-folder-ini"))
        assertEquals(AkarSumber.akar(), AkarSumber.folder())
    }

    @Test fun berkasPunyaJalurDanPaket() {
        val semua = AkarSumber.semuaBerkas()
        assertTrue(semua.isNotEmpty())
        assertTrue(semua.all { '\\' !in it.jalur && it.jalur.endsWith(".kt") })
        assertEquals("root", semua.first { it.jalur == "SearchWidget.kt" }.paket)
        assertEquals("ui", semua.first { it.jalur == "ui/ComposeHostActivity.kt" }.paket)
        assertEquals(semua.map { it.jalur }, semua.map { it.jalur }.sorted())
    }

    @Test fun ktSamaDenganSemuaBerkasPolos() {
        assertEquals(AkarSumber.semuaBerkas("ui").map { it.file }, AkarSumber.kt("ui").toList())
        assertTrue(AkarSumber.kt("ui").all { it.parentFile.name == "ui" || it.path.contains("${File.separator}ui${File.separator}") })
        assertTrue(AkarSumber.kt().count() > AkarSumber.kt("ui").count())
    }

    @Test fun propertiMenimpaPencarianOtomatis() = denganTmp { tmp ->
        val a = File(tmp, "a").apply { mkdirs() }
        val b = File(tmp, "b").apply { mkdirs() }
        val hilang = File(tmp, "hilang")
        val hasil = AkarSumber.cari(listOf(a, hilang, b).joinToString(File.pathSeparator), tmp)
        assertEquals(listOf(a.absoluteFile, b.absoluteFile), hasil)
        assertEquals(emptyList<File>(), AkarSumber.cari(hilang.path, tmp))
    }

    @Test fun pencarianNaikKeAkarRepoDanMengumpulkanSemuaModul() = denganTmp { tmp ->
        tulis(tmp, "settings.gradle.kts")
        tulis(tmp, "app/$rel/Satu.kt")
        tulis(tmp, "core/$rel/core/Dua.kt")
        tulis(tmp, "docs/catatan.md")
        val hasil = AkarSumber.cari(null, File(tmp, "app"))
        assertEquals(listOf(File(tmp, "app/$rel"), File(tmp, "core/$rel")), hasil)
    }

    @Test fun akarDiRepoJugaDipakaiBilaSumberLangsungDiRepo() = denganTmp { tmp ->
        tulis(tmp, "settings.gradle.kts")
        tulis(tmp, "$rel/Satu.kt")
        tulis(tmp, "modul/$rel/Dua.kt")
        val hasil = AkarSumber.cari(null, tmp)
        assertEquals(listOf(File(tmp, rel), File(tmp, "modul/$rel")), hasil)
    }

    @Test fun repoTanpaSumberHasilnyaKosong() = denganTmp { tmp ->
        tulis(tmp, "settings.gradle.kts")
        assertEquals(emptyList<File>(), AkarSumber.cari(null, tmp))
    }

    @Test fun berkasDiMenggabungAkarDanMengabaikanBukanKt() = denganTmp { tmp ->
        val a = File(tmp, "a")
        val b = File(tmp, "b")
        tulis(a, "ui/A.kt")
        tulis(a, "Top.kt")
        tulis(a, "ui/Catatan.txt")
        tulis(b, "core/B.kt")
        val hasil = AkarSumber.berkasDi(listOf(a, b))
        assertEquals(listOf("Top.kt", "core/B.kt", "ui/A.kt"), hasil.map { it.jalur })
        assertEquals(listOf("root", "core", "ui"), hasil.map { it.paket })
        assertEquals(listOf(a, b, a), hasil.map { it.akar })
        assertEquals(listOf("core/B.kt"), AkarSumber.berkasDi(listOf(a, b), "core").map { it.jalur })
        assertFalse(AkarSumber.berkasDi(listOf(a, b), "tidak-ada").isNotEmpty())
        assertNotNull(hasil.firstOrNull())
    }
}
