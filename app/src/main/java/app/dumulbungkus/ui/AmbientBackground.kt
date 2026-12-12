package app.dumulbungkus.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import kotlin.math.max

/**
 * Latar ambient: warna dasar tema + tiga kabut gradien radial redup (hijau, kuning pisang, hijau tua).
 * Statis (tanpa animasi): digambar sekali, tidak menggambar ulang tiap frame, jadi tidak berebut GPU dengan
 * perpindahan tab di HP kelas bawah.
 */
@Composable
fun AmbientBackground(modifier: Modifier = Modifier) {
    val base = Cyber.Background
    Canvas(modifier = modifier.fillMaxSize()) {
        drawRect(base)
        glow(Cyber.Green, 0.10f, 0.20f, 0.32f, 0.75f)
        glow(Cyber.Amber, 0.045f, 0.95f, 0.68f, 0.55f)
        glow(Color(0xFF2E7D32), 0.14f, 0.70f, 1.03f, 0.65f)
    }
}

/** Satu kabut: pusat (cx, cy) dan radius dalam pecahan sisi terpanjang layar, memudar ke transparan. */
private fun DrawScope.glow(color: Color, alpha: Float, cx: Float, cy: Float, radius: Float) {
    val r = max(size.width, size.height) * radius
    val c = Offset(size.width * cx, size.height * cy)
    drawRect(
        brush = Brush.radialGradient(
            colors = listOf(color.copy(alpha = alpha), Color.Transparent),
            center = c,
            radius = r,
        ),
    )
}
