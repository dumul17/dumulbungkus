package app.dumulbungkus.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/** Warna dasar tema (v0.36.120): gelap ala GitHub, latar biru-hitam #0D1117 dengan aksen hijau #3FB950 (tombol #238636). */
object Cyber {
    val Green = Color(0xFF3FB950)
    val Rose = Color(0xFFF85149)

    /** Aksen peringatan ringan (chip "Sebagian", zip belum lengkap). */
    val Amber = Color(0xFFE3B341)

    /** v0.36.467: aksen hangat (kuning, jingga) pendamping hijau, senada bilah unduhan. */
    val Yellow = Color(0xFFF2CC60)
    val Orange = Color(0xFFF0883E)

    /** Gradien merek untuk teks "Bungkus". */
    val Brand = listOf(Green, Yellow, Orange)

    /** Warna status: berhasil, perlu perhatian (sisa, belum lengkap), gagal. Satu sumber untuk chip, kartu, dan bilah. */
    val Ok = Green
    val Warn = Amber
    val Fail = Rose

    val Background = Color(0xFF0D1117)
    val Surface = Color(0xFF151B23)
    val SurfaceVariant = Color(0xFF212830)

    /** Garis batas komponen (kontras >= 3:1 terhadap latar). Jangan diganti ke warna yang lebih gelap. */
    val Outline = Color(0xFF6E7681)

    /** Hanya untuk pemisah dekoratif, bukan batas komponen. */
    val OutlineVariant = Color(0xFF3D444D)
}

private val DumulBungkusColors = darkColorScheme(
    primary = Cyber.Green,
    onPrimary = Color(0xFF04260F),
    primaryContainer = Color(0xFF238636),
    onPrimaryContainer = Color(0xFFFFFFFF),
    secondary = Cyber.Yellow,
    onSecondary = Color(0xFF2B1D00),
    secondaryContainer = Color(0xFF4A3410),
    onSecondaryContainer = Color(0xFFFFDF9E),
    tertiary = Cyber.Orange,
    onTertiary = Color(0xFF2B1000),
    tertiaryContainer = Color(0xFF522A0E),
    onTertiaryContainer = Color(0xFFFFD9BF),
    error = Cyber.Rose,
    onError = Color(0xFF3A0010),
    errorContainer = Color(0xFF5C1A26),
    onErrorContainer = Color(0xFFFFD9DE),
    background = Cyber.Background,
    onBackground = Color(0xFFE6EDF3),
    surface = Cyber.Surface,
    onSurface = Color(0xFFE6EDF3),
    surfaceVariant = Cyber.SurfaceVariant,
    onSurfaceVariant = Color(0xFF9198A1),
    outline = Cyber.Outline,
    outlineVariant = Cyber.OutlineVariant,
    // peran permukaan M3 (menu, dialog, kartu bawaan): tanpa ini jatuh ke abu-ungu bawaan Material
    surfaceTint = Cyber.Green,
    surfaceDim = Cyber.Background,
    surfaceBright = Color(0xFF2D3541),
    surfaceContainerLowest = Color(0xFF010409),
    surfaceContainerLow = Cyber.Surface,
    surfaceContainer = Cyber.SurfaceVariant,
    surfaceContainerHigh = Color(0xFF262D37),
    surfaceContainerHighest = Color(0xFF2D3541),
    inverseSurface = Color(0xFFE6EDF3),
    inverseOnSurface = Cyber.Background,
    inversePrimary = Color(0xFF238636),
)

@Composable
fun DumulBungkusTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = DumulBungkusColors, content = content)
}
