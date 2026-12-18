package app.dumulbungkus.media

import app.dumulbungkus.AkarSumber
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Fase 5: package `app.dumulbungkus.media`. Sejak v236 `FileKind`/`HlsMark`/`ExternalPlay`/`PlayProxy` ikut masuk dan memang memakai
 * tipe luar (mis. `RemoteFile`), jadi impor dari luar package dikunci sebagai daftar: boleh menyusut, jangan bertambah tanpa sengaja.
 * v0.36.363 (batch 5, sisa): media tidak lagi mengimpor extract sama sekali (`ExtractScope`/`HlsPlaylist`/`HeadProbe` ke core, `ExternalPlay.resolveAll` memakai lambda).
 */
class MediaPackageBoundaryTest {
    private fun files() = AkarSumber.kt("media").toList()

    @Test fun semuaBerkasBerpaketMedia() {
        assertTrue(files().isNotEmpty())
        for (f in files()) assertEquals(f.name, "package app.dumulbungkus.media", f.readLines().first { it.startsWith("package ") })
    }

    @Test fun imporRootTidakBertambah() {
        val boleh = setOf("core.RedirectGuard", "core.BODY_PARSE_MAX", "core.ExtractScope", "core.HeadProbe", "core.HlsPlaylist", "core.formatSize", "core.textCapped", "core.DownloadSource", "core.RemoteFile")
        val pakai = files().flatMap { it.readLines() }
            .filter { it.startsWith("import app.dumulbungkus.") && !it.startsWith("import app.dumulbungkus.media.") }
            .map { it.removePrefix("import app.dumulbungkus.").trim() }.toSet()
        assertEquals(emptySet<String>(), pakai - boleh)
    }

    @Test fun isiMediaLengkap() {
        assertEquals(listOf("AudioExtract.kt", "ExternalPlay.kt", "FbDash.kt", "FileKind.kt", "HlsBudget.kt", "HlsChoice.kt", "HlsIndex.kt", "HlsIo.kt", "HlsParser.kt", "PlayProxy.kt", "RemuxCheck.kt", "TsMp4.kt", "TsRemux.kt"), files().map { it.name }.sorted())
    }
}
