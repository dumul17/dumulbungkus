package app.dumulbungkus.core

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * v0.36.348 (arah dependency, batch 1a): package `app.dumulbungkus.core` = tipe dan util murni, paling bawah di graf.
 * Aturannya: `core/` tidak mengimpor package app lain sama sekali (daun), dan isinya dikunci persis supaya tidak
 * jadi tempat sampah util; berkas baru masuk core hanya lewat keputusan sengaja (perbarui [isi]).
 * v0.36.353 (batch 3b): pengenal link (LinkSource, Sources, LinkFinder, SourceRouter, dan pengenal URL tiap sumber) masuk core.
 * v0.36.363 (batch 5, sisa): tipe kontrak kecil Extractor masuk core: `ExtractScope` (pembatalan satu operasi; cuma okhttp3 + coroutines), `HlsPlaylist`, `HeadProbe`.
 */
class CorePackageBoundaryTest {
    private val isi = listOf("BodyCap.kt", "DashMark.kt", "DirectLinks.kt", "DownloadSource.kt", "DriveLinks.kt", "ExtractScope.kt", "HeadProbe.kt", "HlsMark.kt", "HlsPlaylist.kt", "LeastBusy.kt", "LinkClean.kt", "LinkFinder.kt", "LinkSource.kt", "MediaKind.kt", "PixeldrainLinks.kt", "RedirectGuard.kt", "RemoteFile.kt", "ShareInfo.kt", "Site.kt", "SizeText.kt", "SourceRouter.kt", "Sources.kt", "TeraBoxLinks.kt", "UrlFast.kt", "UrlHost.kt")

    private fun dir(): File {
        val d = listOf("src/main/java/app/dumulbungkus/core", "app/src/main/java/app/dumulbungkus/core").map { File(it) }.firstOrNull { it.isDirectory }
        return checkNotNull(d) { "sumber tidak ketemu dari ${File(".").absolutePath}" }
    }

    private fun files() = dir().walkTopDown().filter { it.extension == "kt" }.toList()

    @Test fun semuaBerkasBerpaketCore() {
        for (f in files()) assertEquals(f.name, "package app.dumulbungkus.core", f.readLines().first { it.startsWith("package ") })
    }

    @Test fun isiCoreLengkap() {
        assertEquals(isi, files().map { it.name }.sorted())
    }

    @Test fun coreDaunTidakMengimporPackageApp() {
        val pakai = files().flatMap { f -> f.readLines().filter { it.startsWith("import app.dumulbungkus.") }.map { "${f.name}: ${it.trim()}" } }
        assertEquals(emptyList<String>(), pakai)
    }
}
