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

/**
 * v0.36.470: bahan "kaca" ala liquid glass, tanpa blur sungguhan (ringan di HP 2 GB, tanpa RenderEffect).
 * Tiga lapis statis: dasar hijau tua tembus pandang (memberi kedalaman, bukan abu-abu kusam), kilau putih
 * di atas yang memudar ke semburat ungu jantung pisang di bawah, dan garis tepi: putih di atas, kuning di bawah.
 * Semua Brush dibuat sekali di sini, tidak ada alokasi per frame.
 */
private val GlassBase = Color(0x590B2E16)
private val GlassSheen = Brush.verticalGradient(0f to Color(0x40FFFFFF), 0.5f to Color(0x0AFFFFFF), 1f to Color(0x8CA23FA8))
private val GlassRim = Brush.verticalGradient(listOf(Color(0xB3FFFFFF), Color(0x33FFFFFF), Color(0x66F2CC60)))

/** Kaca berbentuk bebas (pil, kartu, kapsul). Memotong isi sesuai [shape]. */
fun Modifier.glass(shape: Shape = RoundedCornerShape(16.dp)): Modifier = this
    .clip(shape)
    .background(GlassBase)
    .background(GlassSheen)
    .border(1.dp, GlassRim, shape)

/** Kaca untuk bilah persegi yang menempel ke tepi layar (bar unduhan, nav bawah): tanpa tepi samping, hanya garis kilau di atas. */
fun Modifier.glassBar(): Modifier = this
    .background(GlassBase)
    .background(GlassSheen)
    .drawBehind { drawRect(Color(0x80FFFFFF), size = Size(size.width, 1.dp.toPx())) }

/** Warna item nav bawah: ikon terpilih kuning di dalam kapsul kuning samar (aksen kuning-jingga), sisanya putih hijau pucat. */
@androidx.compose.runtime.Composable
fun navItemColors() = androidx.compose.material3.NavigationBarItemDefaults.colors(
    selectedIconColor = Cyber.Yellow,
    unselectedIconColor = Color(0xFFE3F0D2),
    indicatorColor = Cyber.Yellow.copy(alpha = 0.24f),
)

@androidx.compose.runtime.Composable
fun navRailItemColors() = androidx.compose.material3.NavigationRailItemDefaults.colors(
    selectedIconColor = Cyber.Yellow,
    unselectedIconColor = Color(0xFFE3F0D2),
    indicatorColor = Cyber.Yellow.copy(alpha = 0.24f),
)
