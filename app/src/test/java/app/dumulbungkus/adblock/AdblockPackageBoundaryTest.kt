package app.dumulbungkus.adblock

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * v0.36.232 (Fase 5): package `app.dumulbungkus.adblock`. Beda dengan `media/`, adblock masih memakai beberapa tipe dari package
 * induk. Daftar di [bolehDariRoot] adalah peta ketergantungan itu: boleh menyusut, jangan bertambah tanpa sengaja. Kalau ada yang
 * pindah package atau dicabut, perbarui daftarnya.
 * v0.36.358 (arah dependency, batch 5): `AdblockPanel` dan `AdServiceWorker` pindah ke `browser/`; adblock tidak lagi mengimpor `browser` sama sekali.
 */
class AdblockPackageBoundaryTest {
    private val bolehDariRoot = setOf("R", "core.LinkClean", "core.Site", "core.SourceRouter", "script.ScriptEntry", "script.ScriptRegistry", "script.SyncResult", "storage.BrowserPrefs")

    private fun dir(): File {
        val d = listOf("src/main/java/app/dumulbungkus/adblock", "app/src/main/java/app/dumulbungkus/adblock").map { File(it) }.firstOrNull { it.isDirectory }
        return checkNotNull(d) { "sumber tidak ketemu dari ${File(".").absolutePath}" }
    }

    private fun files() = dir().walkTopDown().filter { it.extension == "kt" }.toList()

    @Test fun semuaBerkasBerpaketAdblock() {
        for (f in files()) assertEquals(f.name, "package app.dumulbungkus.adblock", f.readLines().first { it.startsWith("package ") })
    }

    @Test fun isiAdblockLengkap() {
        assertEquals(listOf("AdBlock.kt", "AdFrames.kt", "AdPrefs.kt", "AdRules.kt", "AdScripts.kt", "BlockPolicy.kt", "BlockedResponses.kt", "BundledHosts.kt", "CosmeticJs.kt", "ExtraLists.kt", "HostList.kt", "ListParser.kt", "NavHold.kt", "PathMatch.kt", "Privacy.kt", "PrivateNet.kt"), files().map { it.name }.sorted())
    }

    @Test fun imporRootTidakBertambah() {
        val pakai = files().flatMap { it.readLines() }
            .filter { it.startsWith("import app.dumulbungkus.") && !it.startsWith("import app.dumulbungkus.adblock.") }
            .map { it.removePrefix("import app.dumulbungkus.").trim() }.toSet()
        assertEquals(emptySet<String>(), pakai - bolehDariRoot)
    }
}
