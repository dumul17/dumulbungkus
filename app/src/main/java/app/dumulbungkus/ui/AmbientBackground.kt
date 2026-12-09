package app.dumulbungkus.ui

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import kotlinx.coroutines.delay
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

/** Satu putaran penuh gerak latar (detik). Semua gerak berkelipatan bulat, jadi putarannya mulus tanpa loncatan. */
private const val PERIOD_SEC = 48f

/** Selang antar pembaruan (ms): ~15 fps cukup untuk gerak sepelan ini dan jauh lebih hemat GPU HP kelas bawah. */
private const val STEP_MS = 66L

/**
 * Latar ambient (v0.35.84): warna dasar tema + tiga kabut gradien radial redup (hijau, kuning pisang, hijau tua) yang
 * melayang pelan. Hanya gradien (tanpa blur, tanpa partikel). Fase waktu dibaca di tahap gambar, jadi tidak ada
 * recompose; loopnya ikut berhenti sendiri kalau layar tidak digambar (app di belakang).
 */
@Composable
fun AmbientBackground(modifier: Modifier = Modifier, animate: Boolean = true) {
    val base = Cyber.Background
    var phase by remember { mutableFloatStateOf(0f) }
    if (animate) {
        LaunchedEffect(Unit) {
            val start = androidx.compose.runtime.withFrameNanos { it }
            while (true) {
                delay(STEP_MS)
                val now = androidx.compose.runtime.withFrameNanos { it }
                phase = (((now - start) / 1_000_000_000f) % PERIOD_SEC) / PERIOD_SEC
            }
        }
    }
    Canvas(modifier = modifier.fillMaxSize()) {
        drawRect(base)
        val a = phase * 2f * Math.PI.toFloat()
        glow(Cyber.Green, 0.10f, 0.20f + 0.14f * sin(a), 0.22f + 0.10f * cos(a), 0.75f)
        glow(Cyber.Amber, 0.045f, 0.85f + 0.10f * cos(a), 0.68f + 0.12f * sin(2 * a), 0.55f)
        glow(Color(0xFF2E7D32), 0.14f, 0.50f + 0.22f * sin(a + 2f), 0.98f + 0.05f * cos(a), 0.65f)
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
