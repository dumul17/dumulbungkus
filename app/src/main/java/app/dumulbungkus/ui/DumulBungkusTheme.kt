package app.dumulbungkus.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/**
 * Warna dasar tema (v0.36.469): hijau daun pisang yang segar sebagai latar, aksen kuning-jingga dipertahankan
 * (bilah unduhan, judul), dan permukaan (kartu, dialog, menu, toast) berupa kaca hijau tua dengan semburat ungu jantung pisang.
 * Semua teks di atas latar maupun kartu berwarna terang, jadi peran warna Material tidak berubah arti.
 */
object Cyber {
    /** Hijau muda daun untuk status berhasil dan ujung gradien progres; terbaca di atas kartu ungu. */
    val Green = Color(0xFF7DDB8A)
    val Rose = Color(0xFFFF8F8A)

    /** Aksen peringatan ringan (chip "Sebagian", zip belum lengkap). */
    val Amber = Color(0xFFE3B341)

    /** v0.36.467: aksen hangat (kuning, jingga) pendamping hijau, senada bilah unduhan. */
    val Yellow = Color(0xFFF2CC60)
    val Orange = Color(0xFFF0883E)

    /** Gradien merek untuk teks "Bungkus": hijau pucat daun, kuning, jingga lembut (terbaca di atas hijau latar). */
    val Brand = listOf(Color(0xFFE6F7BF), Yellow, Color(0xFFFFA352))

    /** Warna status: berhasil, perlu perhatian (sisa, belum lengkap), gagal. Satu sumber untuk chip, kartu, dan bilah. */
    val Ok = Green
    val Warn = Amber
    val Fail = Rose

    /** Latar hijau daun: tiga warna gradien vertikal (atas, tengah, bawah). Teks terang >= 4,5:1 di ketiganya. */
    val LeafTop = Color(0xFF2A7A35)
    val Background = Color(0xFF28733A)
    val LeafBottom = Color(0xFF1F5E2C)

    /** v0.36.470: permukaan hijau tua tembus pandang ala kaca (kartu, sheet, dialog, menu, toast); ungu jantung pisang jadi semburat di Modifier.glass. */
    val Blossom = Color(0xFF8A3F8C)
    val Surface = Color(0xF01A4A2C)
    val SurfaceVariant = Color(0xB8123F24)
    val SurfaceHigh = Color(0xF2205232)
    val SurfaceHighest = Color(0xF22A6140)
    val SurfaceLowest = Color(0xFF0F2E1B)

    /** v0.36.468: "kaca" tanpa blur: putih hangat tembus pandang di atas latar gradien, dan garis tepinya. Dipakai bilah bawah dan tombol nonaktif. */
    val Glass = Color(0x24FFFFFF)
    val GlassEdge = Color(0x33F2CC60)

    /** Garis batas komponen (kontras >= 3:1 terhadap latar hijau dan kartu ungu). Jangan diganti ke warna yang lebih gelap. */
    val Outline = Color(0xFFCFE6B0)

    /** Hanya untuk pemisah dekoratif, bukan batas komponen. */
    val OutlineVariant = Color(0xFF5E9A5F)
}

private val DumulBungkusColors = darkColorScheme(
    primary = Cyber.Yellow,
    onPrimary = Color(0xFF2B1D00),
    primaryContainer = Cyber.Orange,
    onPrimaryContainer = Color(0xFF2B1000),
    secondary = Color(0xFFD6EFA6),
    onSecondary = Color(0xFF12300F),
    secondaryContainer = Color(0xFF1F5E2C),
    onSecondaryContainer = Color(0xFFE6F7BF),
    tertiary = Cyber.Orange,
    onTertiary = Color(0xFF2B1000),
    tertiaryContainer = Color(0xFF7A3F10),
    onTertiaryContainer = Color(0xFFFFD9BF),
    error = Cyber.Rose,
    onError = Color(0xFF3A0010),
    errorContainer = Color(0xFF7A2430),
    onErrorContainer = Color(0xFFFFE1E3),
    background = Cyber.Background,
    onBackground = Color(0xFFF4FBEA),
    surface = Cyber.Surface,
    onSurface = Color(0xFFFBEFF8),
    surfaceVariant = Cyber.SurfaceVariant,
    onSurfaceVariant = Color(0xFFE3F0D2),
    outline = Cyber.Outline,
    outlineVariant = Cyber.OutlineVariant,
    // peran permukaan M3 (menu, dialog, kartu bawaan, toast): ungu jantung pisang, bukan abu-ungu bawaan Material
    surfaceTint = Cyber.Yellow,
    surfaceDim = Cyber.SurfaceLowest,
    surfaceBright = Cyber.SurfaceHighest,
    surfaceContainerLowest = Cyber.SurfaceLowest,
    surfaceContainerLow = Cyber.Surface,
    surfaceContainer = Cyber.SurfaceVariant,
    surfaceContainerHigh = Cyber.SurfaceHigh,
    surfaceContainerHighest = Cyber.SurfaceHighest,
    inverseSurface = Cyber.SurfaceHigh,
    inverseOnSurface = Color(0xFFFBEFF8),
    inversePrimary = Cyber.Orange,
)

@Composable
fun DumulBungkusTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = DumulBungkusColors, content = content)
}
