package app.dumulbungkus.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.dumulbungkus.R
import androidx.compose.foundation.BorderStroke

/**
 * Pill di top bar: lonceng, Riwayat, lalu ikon Browser mini di ujung kanan, dipisah garis tipis. v0.36.13: pill selalu tampil di semua tab
 * dan ikon Browser (urutannya dituker dengan lonceng) tidak ikut hilang; [showExtras] (true di Beranda) menampilkan lonceng dan Riwayat,
 * di tab lain pill menciut jadi ikon Browser saja. [onBrowser] membuka pelacak video/audio. Lonceng membuka menu changelog rilis:
 * ketuk memanggil [onBell], dan [bellMenu] (lihat [BellMenu]) ditaruh di Box yang sama supaya muncul di bawahnya.
 * [bellBadge] menyalakan titik penanda di lonceng. Akun (status, Login, Keluar) hanya dikelola di tab Lainnya.
 */
@Composable
fun HomePill(
    historyEnabled: Boolean,
    onHistory: () -> Unit,
    onBrowser: () -> Unit,
    modifier: Modifier = Modifier,
    showExtras: Boolean = true,
    bellBadge: Boolean = false,
    onBell: () -> Unit = {},
    bellMenu: @Composable () -> Unit = {},
) {
    Surface(shape = CircleShape, color = Color.Transparent, modifier = modifier.glass(CircleShape)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            AnimatedVisibility(
                visible = showExtras,
                enter = fadeIn() + expandHorizontally(),
                exit = fadeOut() + shrinkHorizontally(),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box {
                        IconButton(onClick = onBell, modifier = Modifier.size(44.dp)) {
                            BadgedBox(badge = { if (bellBadge) Badge() }) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_notifications),
                                    contentDescription = stringResource(R.string.btn_announcements),
                                    modifier = Modifier.size(22.dp),
                                )
                            }
                        }
                        bellMenu()
                    }
                    Box(Modifier.width(1.dp).height(20.dp).background(MaterialTheme.colorScheme.outlineVariant))
                    IconButton(onClick = onHistory, enabled = historyEnabled, modifier = Modifier.size(44.dp)) {
                        Icon(
                            painter = painterResource(R.drawable.ic_history),
                            contentDescription = stringResource(R.string.btn_history),
                            modifier = Modifier.size(22.dp),
                        )
                    }
                    Box(Modifier.width(1.dp).height(20.dp).background(MaterialTheme.colorScheme.outlineVariant))
                }
            }
            IconButton(onClick = onBrowser, modifier = Modifier.size(44.dp)) {
                Icon(
                    painter = painterResource(R.drawable.ic_browser),
                    contentDescription = stringResource(R.string.btn_browser),
                    modifier = Modifier.size(22.dp),
                )
            }
        }
    }
}
