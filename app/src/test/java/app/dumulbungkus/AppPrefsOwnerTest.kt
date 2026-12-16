package app.dumulbungkus

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.36.229 (Fase 4, P4e): berkas prefs `dumulbungkus_prefs` hanya dibuka [AppPrefs]; empat pemilik kunci (Prefs, History,
 * Sessions, DriveAuth) memakainya lewat `AppPrefs.sp(ctx)` dan kuncinya tidak boleh bentrok. Pagar sumber (gaya
 * [BrowserPrefsOwnerTest]). Berkas `dumulbungkus_active` milik Sessions sendiri (penanda unduhan aktif) memang terpisah.
 */
class AppPrefsOwnerTest {
    private val owners = listOf("storage/Prefs.kt", "storage/History.kt", "storage/Sessions.kt", "extract/DriveAuth.kt")

    private fun dir(): File {
        val d = listOf("src/main/java/app/dumulbungkus", "app/src/main/java/app/dumulbungkus").map { File(it) }.firstOrNull { it.isDirectory }
        return checkNotNull(d) { "sumber tidak ketemu dari ${File(".").absolutePath}" }
    }

    private fun code(f: File): List<String> = f.readLines().filterNot {
        val t = it.trim()
        t.startsWith("*") || t.startsWith("//") || t.startsWith("/*")
    }

    @Test fun hanyaAppPrefsYangMenyebutNamaBerkas() {
        val users = dir().walkTopDown().filter { it.extension == "kt" }
            .filter { f -> code(f).any { "\"dumulbungkus_prefs\"" in it } }.map { it.name }.toList()
        assertEquals(listOf("AppPrefs.kt"), users)
    }

    @Test fun empatPemilikTidakMembukaBerkasSendiri() {
        for (n in owners) {
            // Sessions masih membuka berkas penanda aktifnya sendiri (ACTIVE_FILE); itu berkas lain
            val direct = code(File(dir(), n)).filter { "getSharedPreferences" in it && "ACTIVE_FILE" !in it }
            assertEquals(n, emptyList<String>(), direct)
            assertTrue(n, code(File(dir(), n)).any { "AppPrefs.sp(" in it })
        }
    }

    @Test fun kunciAntarPemilikUnikDanTidakHilang() {
        val re = Regex("""const val (KEY\w*)\s*=\s*"([^"]+)"""")
        val keys = owners.flatMap { n -> code(File(dir(), n)).mapNotNull { re.find(it)?.groupValues?.get(2) } }
        assertEquals("kunci bentrok: ${keys.groupBy { it }.filter { it.value.size > 1 }.keys}", keys.size, keys.toSet().size)
        assertTrue(keys.size >= 40)
        for (k in listOf("wifi_only", "history", "sessions", "actives", "google_refresh", "name_clash", "direct_lanes")) assertTrue(k, k in keys)
    }
}
