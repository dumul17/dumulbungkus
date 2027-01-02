package app.dumulbungkus.core

import app.dumulbungkus.AkarSumber
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * v0.36.348 (arah dependency, batch 1a): package `app.dumulbungkus.core` = tipe dan util murni, paling bawah di graf.
 * Aturannya: `core/` tidak mengimpor package app lain sama sekali (daun), dan isinya dikunci persis supaya tidak
 * jadi tempat sampah util; berkas baru masuk core hanya lewat keputusan sengaja (perbarui [isi]).
 * v0.36.353 (batch 3b): pengenal link (LinkSource, Sources, LinkFinder, SourceRouter, dan pengenal URL tiap sumber) masuk core.
 * v0.36.363 (batch 5, sisa): tipe kontrak kecil Extractor masuk core: `ExtractScope` (pembatalan satu operasi; cuma okhttp3 + coroutines), `HlsPlaylist`, `HeadProbe`.
 * v0.36.476 (tema ekspor-impor, patch 3): `ThemeContrast` (kontras teks-latar buat peringatan pratinjau impor tema, murni) masuk core.
 * v0.36.699 (log debug): `CatatanDebug` (ring buffer kejadian aman-bagikan, murni) masuk core.
 * v0.36.474 (tema ekspor-impor, patch 1): `ThemePalette` (token warna tema sebagai ARGB Long + palet aktif) dan `ThemeJson` (baca/tulis berkas tema, murni Kotlin) masuk core.
 */
class CorePackageBoundaryTest {
    private val isi = listOf("ActivityTargets.kt", "BodyCap.kt", "BodyVerdict.kt", "CatatanDebug.kt", "CompletionProof.kt", "DashMark.kt", "DirectLinks.kt", "DownloadDns.kt", "DownloadSource.kt", "DriveConfirm.kt", "DriveLinks.kt", "ExternalEntry.kt", "ExtractScope.kt", "FailureKind.kt", "FreeName.kt", "HeadProbe.kt", "HlsMark.kt", "HlsPlaylist.kt", "LeastBusy.kt", "LinkClean.kt", "LinkFinder.kt", "LinkSource.kt", "MediaKind.kt", "OwnedHeaders.kt", "PixeldrainLinks.kt", "PrivateNet.kt", "ProbeReading.kt", "RedirectGuard.kt", "RemoteFile.kt", "RequestSpec.kt", "ShareInfo.kt", "Site.kt", "SizeText.kt", "SourcePlan.kt", "SourceRouter.kt", "Sources.kt", "SubfolderLane.kt", "TeraBoxLinks.kt", "ThemeContrast.kt", "ThemeJson.kt", "ThemePalette.kt", "UnitValidator.kt", "UrlFast.kt", "UrlHost.kt")

    private fun files() = AkarSumber.kt("core").toList()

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
