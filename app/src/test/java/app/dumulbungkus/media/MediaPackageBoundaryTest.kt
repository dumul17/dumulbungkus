package app.dumulbungkus.media

import app.dumulbungkus.AkarSumber
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Fase 5: package `app.dumulbungkus.media`. Sejak v236 `FileKind`/`HlsMark`/`ExternalPlay`/`PlayProxy` ikut masuk dan memang memakai
 * tipe luar (mis. `RemoteFile`), jadi impor dari luar package dikunci sebagai daftar: boleh menyusut, jangan bertambah tanpa sengaja.
 * v0.36.363 (batch 5, sisa): media tidak lagi mengimpor extract sama sekali (`ExtractScope`/`HlsPlaylist`/`HeadProbe` ke core, `ExternalPlay.resolveAll` memakai lambda).
 * v0.36.383 (multi-module, media): ketiga belas berkas pindah verbatim ke modul Gradle `:media` (`media/src/main/java/...`). Satu-satunya perubahan
 * produksi: yang tadinya `internal` demi test di :app (`TsMp4` + `nextStart`/`spsSize`/companion, `AudioExtract.copyChecked`/`destinationTruncated`)
 * jadi public, karena `internal` tidak tembus modul. `HlsBudget.Lease` tetap `internal constructor` (hanya dibuat HlsBudget sendiri).
 * v0.36.386: test subjek media sudah pindah ke `:media` (v0.36.385), jadi kelima anggota di atas kembali `internal`.
 * v0.36.664 (batch refactor 2): ExternalPlay/PlayProxy memakai `core.ProbeReading` (UA + Location satu pintu).
 * v0.36.669 (batch refactor 6): HlsIo/PlayProxy/ExternalPlay memakai OwnedHeaders/RequestSpec/HttpClients.
 * v0.36.672 (batch refactor 9): PlayProxy memakai core.SourcePlan (refresh putar satu pintu).
 */
class MediaPackageBoundaryTest {
    private fun files() = AkarSumber.kt("media").toList()

    @Test fun semuaBerkasBerpaketMedia() {
        assertTrue(files().isNotEmpty())
        for (f in files()) assertEquals(f.name, "package app.dumulbungkus.media", f.readLines().first { it.startsWith("package ") })
    }

    @Test fun imporRootTidakBertambah() {
        val boleh = setOf("core.RedirectGuard", "core.PrivateNet", "core.BODY_PARSE_MAX", "core.BodyVerdict", "core.ExtractScope", "core.HeadProbe", "core.HlsPlaylist", "core.formatSize", "core.textCapped", "core.DownloadSource", "core.DriveLinks", "core.RemoteFile", "core.ProbeReading", "core.OwnedHeaders", "core.RequestSpec", "core.HttpClients", "core.SourcePlan")
        val pakai = files().flatMap { it.readLines() }
            .filter { it.startsWith("import app.dumulbungkus.") && !it.startsWith("import app.dumulbungkus.media.") }
            .map { it.removePrefix("import app.dumulbungkus.").trim() }.toSet()
        assertEquals(emptySet<String>(), pakai - boleh)
    }

    @Test fun isiMediaLengkap() {
        assertEquals(listOf("AudioExtract.kt", "ExternalPlay.kt", "FbDash.kt", "FileKind.kt", "HlsBudget.kt", "HlsChoice.kt", "HlsIndex.kt", "HlsIo.kt", "HlsParser.kt", "PlayProxy.kt", "PlaylistSession.kt", "RemuxCheck.kt", "TsMp4.kt", "TsRemux.kt"), files().map { it.name }.sorted())
    }

    /** Akar modul = tujuh tingkat di atas berkas (`<modul>/src/main/java/app/dumulbungkus/media/X.kt`). */
    private fun modul(): java.io.File {
        var d = AkarSumber.berkas("media/TsMp4.kt")
        repeat(7) { d = d.parentFile }
        return d
    }

    @Test fun berkasMediaHidupDiModulMedia() {
        assertEquals("media", modul().name)
        for (f in files()) assertTrue(f.path, f.absoluteFile.startsWith(modul().absoluteFile))
    }

    @Test fun modulMediaHanyaBergantungCore() {
        val build = java.io.File(modul(), "build.gradle.kts").readLines().filterNot { it.trim().startsWith("//") }.joinToString("\n")
        val proyek = Regex("""project\s*\(\s*"([^"]+)"\s*\)""").findAll(build).map { it.groupValues[1] }.toList()
        assertEquals(listOf(":core"), proyek)
        // v0.36.384: wajib `api`, bukan `implementation` — tipe core bocor di tanda tangan publik modul ini.
        assertTrue("dependensi :core harus api(project(\":core\"))", build.contains("api(project(\":core\"))"))
        val settings = java.io.File(modul().parentFile, "settings.gradle.kts").readText()
        assertTrue(settings.contains("\":media\""))
    }
}
