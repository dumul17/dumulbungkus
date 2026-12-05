package app.dumulbungkus.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/** Warna dasar tema: gelap minimal dengan aksen cyberpunk. */
object Cyber {
    val Cyan = Color(0xFF00F0FF)
    val Pink = Color(0xFFFF2A6D)

    /** Aksen peringatan ringan (chip "Sebagian", zip belum lengkap). */
    val Amber = Color(0xFFFFC857)

    val Background = Color(0xFF0B0B12)
    val Surface = Color(0xFF12121C)
    val SurfaceVariant = Color(0xFF1C1C2A)

    /** Garis batas komponen (kontras >= 3:1 terhadap latar). Jangan diganti ke warna yang lebih gelap. */
    val Outline = Color(0xFF62627A)

    /** Hanya untuk pemisah dekoratif, bukan batas komponen. */
    val OutlineVariant = Color(0xFF2A2A3A)
}

private val DumulBungkusColors = darkColorScheme(
    primary = Cyber.Cyan,
    onPrimary = Color(0xFF001F23),
    primaryContainer = Color(0xFF004F57),
    onPrimaryContainer = Color(0xFF9CF8FF),
    secondary = Color(0xFF4DD9E6),
    onSecondary = Color(0xFF001F23),
    secondaryContainer = Color(0xFF004F57),
    onSecondaryContainer = Color(0xFF9CF8FF),
    error = Cyber.Pink,
    onError = Color(0xFF3A0016),
    errorContainer = Color(0xFF5C0A2B),
    onErrorContainer = Color(0xFFFFD9E2),
    background = Cyber.Background,
    onBackground = Color(0xFFE8E8F2),
    surface = Cyber.Surface,
    onSurface = Color(0xFFE8E8F2),
    surfaceVariant = Cyber.SurfaceVariant,
    onSurfaceVariant = Color(0xFFB0B0C6),
    outline = Cyber.Outline,
    outlineVariant = Cyber.OutlineVariant,
)

@Composable
fun DumulBungkusTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = DumulBungkusColors, content = content)
}
