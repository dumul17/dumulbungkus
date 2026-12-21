package app.dumulbungkus

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.36.475 (tema ekspor-impor, patch 2): pagar sumber untuk tema aktif (gaya [PrefsBoundaryTest]).
 * - `ActivePalette.current` hanya ditulis `storage.TemaStore` (v0.36.476; di 475 masih `ui.TemaAktif`), yang dipanggil `ui.TemaAktif` untuk state Compose,
 *   supaya state Compose dan palet sisi View tidak pernah berselisih.
 * - Kode Compose di ui membaca palet lewat `TemaAktif.palet` (state, jadi layar ikut tersusun ulang), bukan `ActivePalette` langsung;
 *   satu-satunya pengecualian `GlassToast` (View, dibangun saat tampil).
 * - Kunci tema di prefs hanya dibaca/ditulis lewat `Prefs.temaJson/setTema/hapusTema`, bukan dengan nama kunci di tempat lain.
 */
class TemaAktifBoundaryTest {
    private fun code(f: java.io.File): List<String> = f.readLines().filterNot {
        val t = it.trim()
        t.startsWith("*") || t.startsWith("//") || t.startsWith("/*")
    }

    @Test fun hanyaTemaAktifMenulisPaletAktif() {
        val tulis = Regex("""ActivePalette\.current\s*=[^=]""")
        val pemakai = AkarSumber.kt().filter { f -> code(f).any { tulis.containsMatchIn(it) } }.map { it.name }.toList()
        assertEquals(listOf("TemaStore.kt"), pemakai)
    }

    @Test fun composeMembacaPaletLewatTemaAktif() {
        val salah = AkarSumber.kt("ui").filter { it.name != "TemaAktif.kt" && it.name != "GlassToast.kt" }
            .filter { f -> code(f).any { "ActivePalette" in it } }.map { it.name }.toList()
        assertEquals(emptyList<String>(), salah)
    }

    @Test fun kunciTemaHanyaDiPrefs() {
        val pemakai = AkarSumber.kt().filter { f -> code(f).any { "\"tema_json\"" in it || "\"tema_nama\"" in it } }.map { it.name }.toList()
        assertEquals(listOf("Prefs.kt"), pemakai)
        // v0.36.477: kunci mode juga hanya di Prefs
        val mode = AkarSumber.kt().filter { f -> code(f).any { "\"tema_mode\"" in it } }.map { it.name }.toList()
        assertEquals(listOf("Prefs.kt"), mode)
    }

    @Test fun semuaPintuMasukProsesMemuatTema() {
        // layar yang bisa jadi pertama di proses baru memuat tema tersimpan sendiri (v0.36.476); muat idempoten
        for (n in listOf("browser/BrowserActivity.kt", "browser/SearchWidgetActivity.kt", "extract/LoginActivity.kt", "ui/GlassToast.kt")) {
            assertTrue(n, code(AkarSumber.berkas(n)).any { "TemaStore.muat(" in it })
        }
    }

    @Test fun browserDanLoginMenyelaraskanUiModeKePalet() {
        // v0.36.478: navbar pucat lahir dari uiMode sistem vs palet paksa; kedua activity View wajib menyelaraskan.
        for (n in listOf("browser/BrowserActivity.kt", "extract/LoginActivity.kt")) {
            assertTrue(n, code(AkarSumber.berkas(n)).any { "TemaStore.konteksIkutPalet(" in it })
        }
    }

    @Test fun hostMemuatTemaDanMenyelaraskanBilahSistem() {
        val host = code(AkarSumber.berkas("ui/ComposeHostActivity.kt"))
        assertTrue(host.any { "TemaAktif.muat(this)" in it })
        assertTrue(host.any { "BilahSistemMengikutiTema(window)" in it })
    }
}
