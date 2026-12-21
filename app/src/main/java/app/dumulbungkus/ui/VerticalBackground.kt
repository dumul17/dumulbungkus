package app.dumulbungkus.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

/** v0.36.467: latar gradien vertikal statis (semburat kuning di atas, warna dasar di tengah, jingga di bawah). */
@Composable
fun VerticalBackground(modifier: Modifier = Modifier) {
    Box(
        modifier.fillMaxSize().background(
            Brush.verticalGradient(0f to Color(0xFF1A180F), 0.45f to Cyber.Background, 1f to Color(0xFF1F150D)),
        ),
    )
}
