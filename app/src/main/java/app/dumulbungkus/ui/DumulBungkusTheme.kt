package app.dumulbungkus.ui

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import app.dumulbungkus.core.ThemePalette

/**
 * Warna dasar tema (v0.36.469): hijau daun pisang yang segar sebagai latar, aksen kuning-jingga dipertahankan
 * (bilah unduhan, judul), dan permukaan (kartu, dialog, menu, toast) berupa kaca hijau tua dengan semburat ungu jantung pisang.
 * Semua teks di atas latar maupun kartu berwarna terang, jadi peran warna Material tidak berubah arti.
 *
 * v0.36.474: nilainya tidak lagi literal di sini. Setiap properti membaca palet aktif ([ActivePalette], `core/ThemePalette.kt`), jadi
 * rujukan `Cyber.*` lama tidak berubah; nilai bawaannya sama persis dengan literal sebelumnya (dikunci `ThemePaletteTest`).
 * Token mati `Blossom`, `Glass`, `GlassEdge` (nol pemakai; semburatnya sudah ditulis di kaca) dibuang.
 * v0.36.475: palet dibaca dari [TemaAktif.palet] (state Compose), bukan langsung dari [ActivePalette], supaya ganti tema menyusun ulang layar.
 */
object Cyber {
    private val p: ThemePalette get() = TemaAktif.palet

    /** Hijau muda daun untuk status berhasil dan ujung gradien progres; terbaca di atas kartu ungu. */
    val Green: Color get() = Color(p.ok)
    val Rose: Color get() = Color(p.fail)

    /** Aksen peringatan ringan (chip "Sebagian", zip belum lengkap). */
    val Amber: Color get() = Color(p.warn)

    /** v0.36.467: aksen hangat (kuning, jingga) pendamping hijau, senada bilah unduhan. */
    val Yellow: Color get() = Color(p.accentA)
    val Orange: Color get() = Color(p.accentB)

    private class BrandCache(val src: ThemePalette, val warna: List<Color>)

    @Volatile
    private var brandCache: BrandCache? = null

    /** Gradien merek untuk teks "Bungkus": hijau pucat daun, kuning, jingga lembut (terbaca di atas hijau latar). Daftar dipakai ulang selama palet sama. */
    val Brand: List<Color>
        get() {
            val q = p
            brandCache?.let { if (it.src === q) return it.warna }
            val baru = BrandCache(q, listOf(Color(q.brandSoft), Color(q.accentA), Color(q.brandEnd)))
            brandCache = baru
            return baru.warna
        }

    /** Warna status: berhasil, perlu perhatian (sisa, belum lengkap), gagal. Satu sumber untuk chip, kartu, dan bilah. */
    val Ok: Color get() = Green
    val Warn: Color get() = Amber
    val Fail: Color get() = Rose

    /** Latar hijau daun: tiga warna gradien vertikal (atas, tengah, bawah). Teks terang >= 4,5:1 di ketiganya. */
    val LeafTop: Color get() = Color(p.backgroundTop)
    val Background: Color get() = Color(p.background)
    val LeafBottom: Color get() = Color(p.backgroundBottom)

    /** v0.36.470: permukaan hijau tua tembus pandang ala kaca (kartu, sheet, dialog, menu, toast); ungu jantung pisang jadi semburat di Modifier.glass. */
    val Surface: Color get() = Color(p.surface)
    val SurfaceVariant: Color get() = Color(p.surfaceVariant)
    val SurfaceHigh: Color get() = Color(p.surfaceHigh)
    val SurfaceHighest: Color get() = Color(p.surfaceHighest)
    val SurfaceLowest: Color get() = Color(p.surfaceLowest)

    /** Garis batas komponen (kontras >= 3:1 terhadap latar hijau dan kartu ungu). Jangan diganti ke warna yang lebih gelap. */
    val Outline: Color get() = Color(p.outline)

    /** Hanya untuk pemisah dekoratif, bukan batas komponen. */
    val OutlineVariant: Color get() = Color(p.outlineVariant)
}

/** Skema Material dari satu palet. Peran permukaan M3 (menu, dialog, kartu bawaan, toast): ungu jantung pisang, bukan abu-ungu bawaan Material. */
internal fun colorSchemeOf(p: ThemePalette): ColorScheme {
    // v0.36.477: palet terang memakai skema terang supaya peran turunan yang tidak ditulis eksplisit ikut terang.
    return if (Color(p.background).luminance() > 0.5f) lightColorScheme(
        primary = Color(p.primary),
        onPrimary = Color(p.onPrimary),
        primaryContainer = Color(p.primaryContainer),
        onPrimaryContainer = Color(p.onPrimaryContainer),
        secondary = Color(p.secondary),
        onSecondary = Color(p.onSecondary),
        secondaryContainer = Color(p.secondaryContainer),
        onSecondaryContainer = Color(p.onSecondaryContainer),
        tertiary = Color(p.tertiary),
        onTertiary = Color(p.onTertiary),
        tertiaryContainer = Color(p.tertiaryContainer),
        onTertiaryContainer = Color(p.onTertiaryContainer),
        error = Color(p.error),
        onError = Color(p.onError),
        errorContainer = Color(p.errorContainer),
        onErrorContainer = Color(p.onErrorContainer),
        background = Color(p.background),
        onBackground = Color(p.onBackground),
        surface = Color(p.surface),
        onSurface = Color(p.onSurface),
        surfaceVariant = Color(p.surfaceVariant),
        onSurfaceVariant = Color(p.onSurfaceVariant),
        outline = Color(p.outline),
        outlineVariant = Color(p.outlineVariant),
        // peran turunan yang memang sama persis dengan token lain (tidak jadi token sendiri)
        surfaceTint = Color(p.primary),
        surfaceDim = Color(p.surfaceLowest),
        surfaceBright = Color(p.surfaceHighest),
        surfaceContainerLowest = Color(p.surfaceLowest),
        surfaceContainerLow = Color(p.surface),
        surfaceContainer = Color(p.surfaceVariant),
        surfaceContainerHigh = Color(p.surfaceHigh),
        surfaceContainerHighest = Color(p.surfaceHighest),
        inverseSurface = Color(p.surfaceHigh),
        inverseOnSurface = Color(p.onSurface),
            inversePrimary = Color(p.accentB),
    ) else darkColorScheme(
        primary = Color(p.primary),
        onPrimary = Color(p.onPrimary),
        primaryContainer = Color(p.primaryContainer),
        onPrimaryContainer = Color(p.onPrimaryContainer),
        secondary = Color(p.secondary),
        onSecondary = Color(p.onSecondary),
        secondaryContainer = Color(p.secondaryContainer),
        onSecondaryContainer = Color(p.onSecondaryContainer),
        tertiary = Color(p.tertiary),
        onTertiary = Color(p.onTertiary),
        tertiaryContainer = Color(p.tertiaryContainer),
        onTertiaryContainer = Color(p.onTertiaryContainer),
        error = Color(p.error),
        onError = Color(p.onError),
        errorContainer = Color(p.errorContainer),
        onErrorContainer = Color(p.onErrorContainer),
        background = Color(p.background),
        onBackground = Color(p.onBackground),
        surface = Color(p.surface),
        onSurface = Color(p.onSurface),
        surfaceVariant = Color(p.surfaceVariant),
        onSurfaceVariant = Color(p.onSurfaceVariant),
        outline = Color(p.outline),
        outlineVariant = Color(p.outlineVariant),
        // peran turunan yang memang sama persis dengan token lain (tidak jadi token sendiri)
        surfaceTint = Color(p.primary),
        surfaceDim = Color(p.surfaceLowest),
        surfaceBright = Color(p.surfaceHighest),
        surfaceContainerLowest = Color(p.surfaceLowest),
        surfaceContainerLow = Color(p.surface),
        surfaceContainer = Color(p.surfaceVariant),
        surfaceContainerHigh = Color(p.surfaceHigh),
        surfaceContainerHighest = Color(p.surfaceHighest),
        inverseSurface = Color(p.surfaceHigh),
        inverseOnSurface = Color(p.onSurface),
            inversePrimary = Color(p.accentB),
    )
}

private class SchemeCache(val src: ThemePalette, val skema: ColorScheme)

@Volatile
private var schemeCache: SchemeCache? = null

/** Skema untuk palet aktif; dibangun sekali per palet (identitas objek), bukan per recomposition. */
private fun skemaAktif(): ColorScheme {
    val q = TemaAktif.palet
    schemeCache?.let { if (it.src === q) return it.skema }
    val baru = SchemeCache(q, colorSchemeOf(q))
    schemeCache = baru
    return baru.skema
}

@Composable
fun DumulBungkusTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = skemaAktif(), content = content)
}
