package app.dumulbungkus.ui

import androidx.compose.ui.text.TextStyle
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.dumulbungkus.R
import kotlin.math.max
import kotlin.math.min

/** Jarak tepi dan tinggi minimum kartu Antrean (aktif, menunggu, riwayat) supaya seragam. */
internal val CardPad = 10.dp
internal val CardMin = 112.dp

/**
 * Bilah progres bergradien (v0.35.85): isinya hijau ke kuning pisang (kepala bilah paling kuning) dengan kilau tipis yang
 * lewat pelan. [progress] null = tak tentu: satu segmen meluncur bolak-balik. Semua animasi dibaca di tahap gambar saja.
 */
@Composable
fun GradientProgress(progress: Float?, modifier: Modifier = Modifier, height: Dp = 8.dp) {
    // v0.36.756: alur gelap bergaris tepi: batas bilah jelas di kartu, isinya tetap kontras
    val track = MaterialTheme.colorScheme.background
    val edge = MaterialTheme.colorScheme.outline
    val transition = rememberInfiniteTransition(label = "gp")
    val sweep by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(2400, easing = LinearEasing), RepeatMode.Restart),
        label = "gp-sweep",
    )
    val shown by animateFloatAsState(targetValue = progress?.coerceIn(0f, 1f) ?: 0f, animationSpec = tween(400), label = "gp-value")
    val info = if (progress != null) ProgressBarRangeInfo(progress.coerceIn(0f, 1f), 0f..1f) else ProgressBarRangeInfo.Indeterminate
    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .semantics { progressBarRangeInfo = info },
    ) {
        val corner = CornerRadius(size.height / 2f)
        drawRoundRect(color = track, size = size, cornerRadius = corner)
        val line = 1.dp.toPx()
        drawRoundRect(
            color = edge,
            topLeft = Offset(line / 2f, line / 2f),
            size = Size(size.width - line, size.height - line),
            cornerRadius = corner,
            style = Stroke(width = line),
        )
        if (progress == null) {
            val seg = size.width * 0.35f
            val x = -seg + (size.width + seg) * sweep
            val left = max(x, 0f)
            val right = min(x + seg, size.width)
            if (right > left) {
                drawRoundRect(
                    brush = Brush.horizontalGradient(listOf(Cyber.Green, Cyber.Warn), startX = x, endX = x + seg),
                    topLeft = Offset(left, 0f),
                    size = Size(right - left, size.height),
                    cornerRadius = corner,
                )
            }
        } else {
            val fill = size.width * shown
            if (fill > 0f) {
                drawRoundRect(
                    brush = Brush.horizontalGradient(listOf(Cyber.Green, Cyber.Warn), startX = 0f, endX = max(fill, 1f)),
                    size = Size(fill, size.height),
                    cornerRadius = corner,
                )
                // kilau: pita putih tipis yang lewat di atas bagian terisi saja
                val band = max(fill * 0.25f, size.height * 3f)
                val bx = -band + (fill + band) * sweep
                val l = max(bx, 0f)
                val r = min(bx + band, fill)
                if (r > l) {
                    drawRoundRect(
                        brush = Brush.horizontalGradient(
                            listOf(Color.Transparent, Color.White.copy(alpha = 0.22f), Color.Transparent),
                            startX = bx,
                            endX = bx + band,
                        ),
                        topLeft = Offset(l, 0f),
                        size = Size(r - l, size.height),
                        cornerRadius = corner,
                    )
                }
            }
        }
    }
}

/** Keadaan kosong: pincuk besar yang redup di lingkaran tipis, lalu satu kalimat ramah di bawahnya. */
@Composable
fun EmptyState(text: String, modifier: Modifier = Modifier, showIcon: Boolean = true) {
    val primary = MaterialTheme.colorScheme.primary
    Column(
        modifier = modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        if (showIcon) {
            Box(
                modifier = Modifier.size(112.dp).background(primary.copy(alpha = 0.08f), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_bungkus),
                    contentDescription = null,
                    tint = primary.copy(alpha = 0.55f),
                    modifier = Modifier.size(64.dp),
                )
            }
        }
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

/** Angka selebar sama (tnum): kecepatan, ukuran, dan persen tidak goyang kanan-kiri saat berubah. */
fun TextStyle.tabular(): TextStyle = copy(fontFeatureSettings = "tnum")
