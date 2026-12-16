package app.dumulbungkus

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.36.228 (Fase 4, P4d): berkas prefs `dumulbungkus_browser` hanya dibuka [BrowserPrefs]; lima pemilik kunci (BrowserStore,
 * AdBlock, Privacy, AdRules, FrameRef) memakainya lewat `BrowserPrefs.sp(ctx)` dan kuncinya tidak boleh bentrok. Pagar sumber
 * (gaya [PrefsBoundaryTest]). Kalau kunci baru bentrok, ganti namanya; jangan ubah kunci yang sudah ada (format simpanan di HP user).
 */
class BrowserPrefsOwnerTest {
    private val owners = listOf("browser/BrowserStore.kt", "adblock/AdBlock.kt", "adblock/Privacy.kt", "adblock/AdRules.kt", "browser/FrameRef.kt")

    private fun dir(): File {
        val d = listOf("src/main/java/app/dumulbungkus", "app/src/main/java/app/dumulbungkus").map { File(it) }.firstOrNull { it.isDirectory }
        return checkNotNull(d) { "sumber tidak ketemu dari ${File(".").absolutePath}" }
    }

    private fun code(f: File): List<String> = f.readLines().filterNot {
        val t = it.trim()
        t.startsWith("*") || t.startsWith("//") || t.startsWith("/*")
    }

    @Test fun hanyaBrowserPrefsYangMenyebutNamaBerkas() {
        val users = dir().walkTopDown().filter { it.extension == "kt" }
            .filter { f -> code(f).any { "\"dumulbungkus_browser\"" in it } }.map { it.name }.toList()
        assertEquals(listOf("BrowserPrefs.kt"), users)
    }

    @Test fun limaPemilikTidakMembukaBerkasSendiri() {
        for (n in owners) {
            assertEquals(n, emptyList<String>(), code(File(dir(), n)).filter { "getSharedPreferences" in it })
            assertTrue(n, code(File(dir(), n)).any { "BrowserPrefs.sp(" in it })
        }
    }

    @Test fun kunciAntarPemilikUnikDanTidakHilang() {
        val re = Regex("""const val (KEY\w*|ZOOM_PREFIX)\s*=\s*"([^"]+)"""")
        val keys = owners.flatMap { n -> code(File(dir(), n)).mapNotNull { re.find(it)?.groupValues?.get(2) } }
        assertEquals("kunci bentrok: ${keys.groupBy { it }.filter { it.value.size > 1 }.keys}", keys.size, keys.toSet().size)
        assertTrue(keys.size >= 26)
        for (k in listOf("history", "adblock", "priv_block_3p", "hide_av1", "adrules_user", "tabs", "zoom_")) assertTrue(k, k in keys)
    }
}
