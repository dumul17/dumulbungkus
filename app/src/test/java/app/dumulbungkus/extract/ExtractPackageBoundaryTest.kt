package app.dumulbungkus.extract

import app.dumulbungkus.AkarSumber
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
 * v0.36.474 (tema): `LoginActivity` membaca palet aktif untuk toast kaca (`core.ActivePalette`).
 * v0.36.476 (tema): `LoginActivity` memuat tema tersimpan lewat `storage.TemaStore` (bisa jadi layar pertama proses).
 * v0.36.664 (batch refactor 2): Direct/Drive memakai `core.ProbeReading` satu penafsir probe.
 * v0.36.669 (batch refactor 6): Direct/DisguisedHls/Drive/TeraBox memakai OwnedHeaders/RequestSpec/HttpClients.
 * v0.36.672 (batch refactor 9): Direct/Pixeldrain/Drive/TeraBox memakai core.FailureKind (taksonomi gagal + tangga jeda).
 * v0.36.673 (batch refactor 10): Drive/Pixeldrain memakai core.FreeName (nama unik daftar satu pintu).
 * v0.36.765: DirectExtractor memakai core.MediaName (nama file dari judul halaman di penanda alamat).
 */
class ExtractPackageBoundaryTest {
    private val bolehDariLuar = setOf("R", "core.ActivePalette", "core.BODY_PARSE_MAX", "core.BodyVerdict", "core.DashMark", "core.DirectLaneSet", "core.DirectLaneSource", "core.DirectLinks", "core.DownloadDns", "core.DirectSource", "core.DownloadSource", "core.DriveConfirm", "core.DriveLinks", "core.DriveRef", "core.DriveSource", "core.ExtractScope", "core.FailureKind", "core.FreeName", "core.HeadProbe", "core.HlsMark", "core.HttpClients", "core.HlsPlaylist", "core.LinkSource", "core.MediaKind", "core.MediaName", "core.OwnedHeaders", "core.PixeldrainLinks", "core.PixeldrainSource", "core.ProbeReading", "core.RedirectGuard", "core.RemoteFile", "core.RequestSpec", "core.ShareInfo", "core.Sources", "core.TeraBoxLinks", "core.TeraBoxSource", "core.UrlFast", "core.UrlHost", "core.textCapped", "media.HlsChoice", "media.HlsIo", "media.HlsMedia", "media.HlsParser", "media.HlsVariant", "media.PlaylistSession", "storage.Prefs", "storage.SniffHeaders", "storage.TemaStore")

    private fun files() = AkarSumber.kt("extract").toList()

    @Test fun semuaBerkasBerpaketExtract() {
        for (f in files()) assertEquals(f.name, "package app.dumulbungkus.extract", f.readLines().first { it.startsWith("package ") })
    }

    @Test fun isiExtractLengkap() {
        assertEquals(listOf("DirectExtractor.kt", "DisguisedHls.kt", "DriveExtractor.kt", "Extractor.kt", "HeadlessFetch.kt", "LoginActivity.kt", "PixeldrainExtractor.kt", "TeraBoxCookies.kt", "TeraBoxExtractor.kt", "WebBanner.kt", "WebFetchActivity.kt", "WebGet.kt"), files().map { it.name }.sorted())
    }

    @Test fun imporRootTidakBertambah() {
        val pakai = files().flatMap { it.readLines() }
            .filter { it.startsWith("import app.dumulbungkus.") && !it.startsWith("import app.dumulbungkus.extract.") }
            .map { it.removePrefix("import app.dumulbungkus.").trim() }.toSet()
        assertEquals(emptySet<String>(), pakai - bolehDariLuar)
    }
}
