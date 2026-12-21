package app.dumulbungkus.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush

/** v0.36.469: latar gradien vertikal statis, hijau daun pisang (agak cerah di atas, makin pekat ke bawah). Tetap satu Brush, tanpa animasi. */
@Composable
fun VerticalBackground(modifier: Modifier = Modifier) {
    Box(
        modifier.fillMaxSize().background(
            Brush.verticalGradient(0f to Cyber.LeafTop, 0.5f to Cyber.Background, 1f to Cyber.LeafBottom),
        ),
    )
}
