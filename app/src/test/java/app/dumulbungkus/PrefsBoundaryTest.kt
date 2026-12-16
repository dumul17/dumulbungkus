package app.dumulbungkus

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.36.223 (Fase 4, P4a): `Prefs` (penyimpanan) tidak boleh tahu tipe kebijakan unduhan `DirectLanes`/`NameClash`; penjepit dan
 * arti kuncinya dibaca di pinggir (`DirectLanes.chosen`, `NameClashSetting.chosen`) dan diteruskan sebagai nilai.
 * Pagar sumber (gaya [DownloadFlowVmTest]): kalau merah, pindahkan logikanya ke pembaca, jangan balikkan impor ke `Prefs`.
 */
class PrefsBoundaryTest {
    private fun dir(): File {
        val d = listOf("src/main/java/app/dumulbungkus", "app/src/main/java/app/dumulbungkus").map { File(it) }.firstOrNull { it.isDirectory }
        return checkNotNull(d) { "sumber tidak ketemu dari ${File(".").absolutePath}" }
    }

    private fun code(name: String): List<String> = File(dir(), name).readLines().filterNot {
        val t = it.trim()
        t.startsWith("*") || t.startsWith("//") || t.startsWith("/*")
    }

    @Test fun prefsTidakTahuKebijakanUnduhan() {
        assertEquals(emptyList<String>(), code("storage/Prefs.kt").filter { "DirectLanes" in it || "NameClash" in it })
    }

    @Test fun pembacaMemegangPenjepitDanArtiKunci() {
        assertTrue(code("extract/DirectExtractor.kt").any { "Prefs.lanesStored(" in it && "coerceIn(1, MAX)" in it })
        assertTrue(code("download/NameClashSetting.kt").any { "NameClash.of(Prefs.clashStored(" in it })
    }

    @Test fun pemanggilTidakMembacaKebijakanLewatPrefs() {
        val bad = listOf("Prefs.directLanes", "Prefs.setDirectLanes", "Prefs.nameClash", "Prefs.setNameClash")
        val hit = dir().walkTopDown().filter { it.extension == "kt" }
            .flatMap { f -> f.readLines().filterNot { it.trim().startsWith("*") || it.trim().startsWith("//") }.filter { l -> bad.any { it in l } }.asSequence() }
            .toList()
        assertEquals(emptyList<String>(), hit)
    }
}
