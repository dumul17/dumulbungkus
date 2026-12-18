package app.dumulbungkus.extract

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * v0.36.234 (Fase 5): package `app.dumulbungkus.extract` (pengenal link dan ekstraktor sumber). Impor dari luar package dikunci di
 * [bolehDariLuar]: boleh menyusut, jangan bertambah tanpa sengaja.
 * v0.36.353 (batch 3b): LinkFinder dan SourceRouter pindah ke core; pengenal link tiap sumber diimpor dari core.
 * v0.36.359 (batch 5): extract tidak lagi mengimpor browser; `WebBanner` pindah ke extract (pemakainya cuma Login/WebFetch), `SniffHeaders` ke storage,
 * `webOrigin` ke core.UrlHost.
 * v0.36.361 (batch 5, sisa): `DirectLanes.pick` (membaca antrean DownloadHub) pindah ke `download.DirectLanePick`; extract tidak lagi mengimpor download.
 * v0.36.363 (batch 5, sisa): `ExtractCancel.kt` (ExtractScope), `HlsPlaylist`, dan `HeadProbe` pindah ke core; Extractor.kt tinggal antarmuka, pabrik, dan pengecualian.
 */
class ExtractPackageBoundaryTest {
    private val bolehDariLuar = setOf("R", "core.BODY_PARSE_MAX", "core.DashMark", "core.DirectLaneSet", "core.DirectLaneSource", "core.DirectLinks", "core.DirectSource", "core.DownloadSource", "core.DriveLinks", "core.DriveRef", "core.DriveSource", "core.ExtractScope", "core.HeadProbe", "core.HlsMark", "core.HlsPlaylist", "core.LinkSource", "core.MediaKind", "core.PixeldrainLinks", "core.PixeldrainSource", "core.RedirectGuard", "core.RemoteFile", "core.ShareInfo", "core.Sources", "core.TeraBoxLinks", "core.TeraBoxSource", "core.UrlFast", "core.UrlHost", "core.textCapped", "media.HlsChoice", "media.HlsIo", "media.HlsMedia", "media.HlsParser", "media.HlsVariant", "storage.AppPrefs", "storage.Prefs", "storage.SniffHeaders")

    private fun dir(): File {
        val d = listOf("src/main/java/app/dumulbungkus/extract", "app/src/main/java/app/dumulbungkus/extract").map { File(it) }.firstOrNull { it.isDirectory }
        return checkNotNull(d) { "sumber tidak ketemu dari ${File(".").absolutePath}" }
    }

    private fun files() = dir().walkTopDown().filter { it.extension == "kt" }.toList()

    @Test fun semuaBerkasBerpaketExtract() {
        for (f in files()) assertEquals(f.name, "package app.dumulbungkus.extract", f.readLines().first { it.startsWith("package ") })
    }

    @Test fun isiExtractLengkap() {
        assertEquals(listOf("DirectExtractor.kt", "DisguisedHls.kt", "DriveAuth.kt", "DriveExtractor.kt", "Extractor.kt", "HeadlessFetch.kt", "LoginActivity.kt", "PixeldrainExtractor.kt", "TeraBoxCookies.kt", "TeraBoxExtractor.kt", "WebBanner.kt", "WebFetchActivity.kt", "WebGet.kt"), files().map { it.name }.sorted())
    }

    @Test fun imporRootTidakBertambah() {
        val pakai = files().flatMap { it.readLines() }
            .filter { it.startsWith("import app.dumulbungkus.") && !it.startsWith("import app.dumulbungkus.extract.") }
            .map { it.removePrefix("import app.dumulbungkus.").trim() }.toSet()
        assertEquals(emptySet<String>(), pakai - bolehDariLuar)
    }
}
