package app.dumulbungkus.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp
import app.dumulbungkus.core.ThemePalette

/**
 * v0.36.470: bahan "kaca" ala liquid glass, tanpa blur sungguhan (ringan di HP 2 GB, tanpa RenderEffect).
 * Tiga lapis statis: dasar hijau tua tembus pandang (memberi kedalaman, bukan abu-abu kusam), kilau putih
 * di atas yang memudar ke semburat ungu jantung pisang di bawah, dan garis tepi: putih di atas, kuning di bawah.
 * Semua Brush dibuat sekali di sini, tidak ada alokasi per frame.
 */
private class GlassKit(val src: ThemePalette) {
    val base = Color(src.glassBase)
    // v0.36.478: kilau/tepi dari onSurface palet, bukan putih tetap (pucat di palet terang).
    val sheen = Brush.verticalGradient(
        0f to Color(ThemePalette.withAlpha(src.onSurface, 0x26)),
        0.5f to Color(ThemePalette.withAlpha(src.onSurface, 0x0A)),
        1f to Color(src.glassSheen),
    )
    val rim = Brush.verticalGradient(
        listOf(
            Color(ThemePalette.withAlpha(src.onSurface, 0x59)),
            Color(ThemePalette.withAlpha(src.onSurface, 0x26)),
            Color(src.rimBottomInt),
        ),
    )
}

@Volatile
private var glassKit: GlassKit? = null

/** v0.36.474: warna kaca dari palet aktif (v0.36.475: [TemaAktif.palet], state Compose); dibangun sekali per palet, jadi tetap tanpa alokasi per frame. */
private fun kit(): GlassKit {
    val q = TemaAktif.palet
    glassKit?.let { if (it.src === q) return it }
    val baru = GlassKit(q)
    glassKit = baru
    return baru
}

/** Kaca berbentuk bebas (pil, kartu, kapsul). Memotong isi sesuai [shape]. */
fun Modifier.glass(shape: Shape = RoundedCornerShape(16.dp)): Modifier {
    val k = kit()
    return this
        .clip(shape)
        .background(k.base)
        .background(k.sheen)
        .border(1.dp, k.rim, shape)
}

/** Kaca untuk bilah persegi yang menempel ke tepi layar (bar unduhan, nav bawah): tanpa tepi samping, hanya garis kilau di atas. */
fun Modifier.glassBar(): Modifier {
    val k = kit()
    return this
        .background(k.base)
        .background(k.sheen)
        .drawBehind { drawRect(Color(ThemePalette.withAlpha(k.src.onSurface, 0x40)), size = Size(size.width, 1.dp.toPx())) }
}

/** Warna item nav bawah: ikon terpilih kuning di dalam kapsul kuning samar (aksen kuning-jingga), sisanya putih hijau pucat. */
@androidx.compose.runtime.Composable
fun navItemColors() = androidx.compose.material3.NavigationBarItemDefaults.colors(
    selectedIconColor = Cyber.Yellow,
    unselectedIconColor = Color(TemaAktif.palet.onSurfaceVariant),
    indicatorColor = Cyber.Yellow.copy(alpha = 0.24f),
)

@androidx.compose.runtime.Composable
fun navRailItemColors() = androidx.compose.material3.NavigationRailItemDefaults.colors(
    selectedIconColor = Cyber.Yellow,
    unselectedIconColor = Color(TemaAktif.palet.onSurfaceVariant),
    indicatorColor = Cyber.Yellow.copy(alpha = 0.24f),
)
