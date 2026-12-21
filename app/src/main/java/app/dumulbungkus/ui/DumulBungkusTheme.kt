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

    val Background = Color(0xFF17140F)
    val Surface = Color(0xFF1F1B14)
    val SurfaceVariant = Color(0xFF2A251C)

    /** v0.36.468: "kaca" tanpa blur: putih hangat tembus pandang di atas latar gradien, dan garis tepinya. */
    val Glass = Color(0x17FFE7B0)
    val GlassEdge = Color(0x33F2CC60)

    /** Garis batas komponen (kontras >= 3:1 terhadap latar). Jangan diganti ke warna yang lebih gelap. */
    val Outline = Color(0xFF7D766A)

    /** Hanya untuk pemisah dekoratif, bukan batas komponen. */
    val OutlineVariant = Color(0xFF4A4336)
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
    surfaceVariant = Cyber.Glass,
    onSurfaceVariant = Color(0xFFB3AA9A),
    outline = Cyber.Outline,
    outlineVariant = Cyber.OutlineVariant,
    // peran permukaan M3 (menu, dialog, kartu bawaan): tanpa ini jatuh ke abu-ungu bawaan Material
    surfaceTint = Cyber.Green,
    surfaceDim = Cyber.Background,
    surfaceBright = Color(0xFF3A3428),
    surfaceContainerLowest = Color(0xFF0C0A07),
    surfaceContainerLow = Cyber.Surface,
    surfaceContainer = Cyber.SurfaceVariant,
    surfaceContainerHigh = Color(0xFF322C21),
    surfaceContainerHighest = Color(0xFF3A3428),
    inverseSurface = Color(0xFFE6EDF3),
    inverseOnSurface = Cyber.Background,
    inversePrimary = Color(0xFF238636),
)

@Composable
fun DumulBungkusTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = DumulBungkusColors, content = content)
}
