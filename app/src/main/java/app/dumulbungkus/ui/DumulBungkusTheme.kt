package app.dumulbungkus.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/** Warna dasar tema: gelap hijau hutan dengan aksen kuning pisang. */
object Cyber {
    val Green = Color(0xFF7BC67E)
    val Rose = Color(0xFFFF6B7A)

    /** Aksen peringatan ringan (chip "Sebagian", zip belum lengkap). */
    val Amber = Color(0xFFFFD54F)

    /** Warna status: berhasil, perlu perhatian (sisa, belum lengkap), gagal. Satu sumber untuk chip, kartu, dan bilah. */
    val Ok = Green
    val Warn = Amber
    val Fail = Rose

    val Background = Color(0xFF0E1510)
    val Surface = Color(0xFF151D17)
    val SurfaceVariant = Color(0xFF1F2A21)

    /** Garis batas komponen (kontras >= 3:1 terhadap latar). Jangan diganti ke warna yang lebih gelap. */
    val Outline = Color(0xFF5F7A64)

    /** Hanya untuk pemisah dekoratif, bukan batas komponen. */
    val OutlineVariant = Color(0xFF2A382D)
}

private val DumulBungkusColors = darkColorScheme(
    primary = Cyber.Green,
    onPrimary = Color(0xFF0A2A10),
    primaryContainer = Color(0xFF2E5A33),
    onPrimaryContainer = Color(0xFFC8F0CA),
    secondary = Color(0xFFA5D6A7),
    onSecondary = Color(0xFF0A2A10),
    secondaryContainer = Color(0xFF2E5A33),
    onSecondaryContainer = Color(0xFFC8F0CA),
    error = Cyber.Rose,
    onError = Color(0xFF3A0010),
    errorContainer = Color(0xFF5C1A26),
    onErrorContainer = Color(0xFFFFD9DE),
    background = Cyber.Background,
    onBackground = Color(0xFFE6EDE7),
    surface = Cyber.Surface,
    onSurface = Color(0xFFE6EDE7),
    surfaceVariant = Cyber.SurfaceVariant,
    onSurfaceVariant = Color(0xFFB3C2B6),
    outline = Cyber.Outline,
    outlineVariant = Cyber.OutlineVariant,
    // peran permukaan M3 (menu, dialog, kartu bawaan): tanpa ini jatuh ke abu-ungu bawaan Material
    surfaceTint = Cyber.Green,
    surfaceDim = Cyber.Background,
    surfaceBright = Color(0xFF2D3B31),
    surfaceContainerLowest = Color(0xFF0A100C),
    surfaceContainerLow = Cyber.Surface,
    surfaceContainer = Cyber.SurfaceVariant,
    surfaceContainerHigh = Color(0xFF263329),
    surfaceContainerHighest = Color(0xFF2D3B31),
    inverseSurface = Color(0xFFE6EDE7),
    inverseOnSurface = Cyber.Background,
    inversePrimary = Color(0xFF2E7D32),
)

@Composable
fun DumulBungkusTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = DumulBungkusColors, content = content)
}
