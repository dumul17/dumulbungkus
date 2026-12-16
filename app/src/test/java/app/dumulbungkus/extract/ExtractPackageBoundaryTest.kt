package app.dumulbungkus.extract

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * v0.36.234 (Fase 5): package `app.dumulbungkus.extract` (pengenal link dan ekstraktor sumber). Impor dari luar package dikunci di
 * [bolehDariLuar]: boleh menyusut, jangan bertambah tanpa sengaja.
 */
class ExtractPackageBoundaryTest {
    private val bolehDariLuar = setOf("BODY_PARSE_MAX", "CookieStore", "DownloadHub", "HlsChoice", "HlsMark", "MediaKind", "RedirectGuard", "SniffHeaders", "UA", "leastBusyLane", "textCapped", "media.DashMark", "media.HlsIo", "media.HlsMedia", "media.HlsParser", "media.HlsVariant", "storage.AppPrefs", "storage.Prefs")

    private fun dir(): File {
        val d = listOf("src/main/java/app/dumulbungkus/extract", "app/src/main/java/app/dumulbungkus/extract").map { File(it) }.firstOrNull { it.isDirectory }
        return checkNotNull(d) { "sumber tidak ketemu dari ${File(".").absolutePath}" }
    }

    private fun files() = dir().walkTopDown().filter { it.extension == "kt" }.toList()

    @Test fun semuaBerkasBerpaketExtract() {
        for (f in files()) assertEquals(f.name, "package app.dumulbungkus.extract", f.readLines().first { it.startsWith("package ") })
    }

    @Test fun isiExtractLengkap() {
        assertEquals(listOf("DirectExtractor.kt", "DriveAuth.kt", "DriveExtractor.kt", "ExtractCancel.kt", "Extractor.kt", "LinkFinder.kt", "PixeldrainExtractor.kt", "SourceRouter.kt", "TeraBoxExtractor.kt"), files().map { it.name }.sorted())
    }

    @Test fun imporRootTidakBertambah() {
        val pakai = files().flatMap { it.readLines() }
            .filter { it.startsWith("import app.dumulbungkus.") && !it.startsWith("import app.dumulbungkus.extract.") }
            .map { it.removePrefix("import app.dumulbungkus.").trim() }.toSet()
        assertEquals(emptySet<String>(), pakai - bolehDariLuar)
    }
}
