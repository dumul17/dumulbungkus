package app.dumulbungkus.adblock

import app.dumulbungkus.AkarSumber
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * v0.36.232 (Fase 5): package `app.dumulbungkus.adblock`. Beda dengan `media/`, adblock masih memakai beberapa tipe dari package
 * induk. Daftar di [bolehDariRoot] adalah peta ketergantungan itu: boleh menyusut, jangan bertambah tanpa sengaja. Kalau ada yang
 * pindah package atau dicabut, perbarui daftarnya.
 * v0.36.396 (adblock adaptif, patch 1): `AdScore.kt` (skor bayangan murni, tanpa impor app) masuk daftar isi; impor root dan graf tidak berubah.
 * v0.36.358 (arah dependency, batch 5): `AdblockPanel` dan `AdServiceWorker` pindah ke `browser/`; adblock tidak lagi mengimpor `browser` sama sekali.
 */
class AdblockPackageBoundaryTest {
    private val bolehDariRoot = setOf("R", "core.CatatanDebug", "core.LinkClean", "core.Site", "core.SourceRouter", "script.ScriptEntry", "script.ScriptRegistry", "script.SyncResult", "storage.BrowserPrefs")

    private fun files() = AkarSumber.kt("adblock").toList()

    @Test fun semuaBerkasBerpaketAdblock() {
        for (f in files()) assertEquals(f.name, "package app.dumulbungkus.adblock", f.readLines().first { it.startsWith("package ") })
    }

    @Test fun isiAdblockLengkap() {
        assertEquals(listOf("AdBlock.kt", "AdCollapseScripts.kt", "AdCosmeticScripts.kt", "AdDiagScripts.kt", "AdFbScripts.kt", "AdFirstParty.kt", "AdFrames.kt", "AdMorph.kt", "AdNetScripts.kt", "AdPrefs.kt", "AdRules.kt", "AdScore.kt", "BlockPolicy.kt", "BlockedResponses.kt", "BundledHosts.kt", "CosmeticJs.kt", "ExtraLists.kt", "HostList.kt", "ListParser.kt", "NavHold.kt", "PathMatch.kt", "PickChoice.kt", "PickSidik.kt", "Privacy.kt", "Scriptlets.kt"), files().map { it.name }.sorted())
    }

    @Test fun imporRootTidakBertambah() {
        val pakai = files().flatMap { it.readLines() }
            .filter { it.startsWith("import app.dumulbungkus.") && !it.startsWith("import app.dumulbungkus.adblock.") }
            .map { it.removePrefix("import app.dumulbungkus.").trim() }.toSet()
        assertEquals(emptySet<String>(), pakai - bolehDariRoot)
    }
}
