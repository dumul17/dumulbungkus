package app.dumulbungkus.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.annotation.StringRes
import androidx.compose.ui.unit.dp
import app.dumulbungkus.R

/**
 * Pill di top bar Beranda (1b-5): ikon Riwayat dan Login TeraBox dipisah garis tipis. Titik di ikon login:
 * cyan = login tersimpan, abu = belum. Ikon login (dan garis pemisahnya) hanya ada kalau [showLogin], yaitu kalau
 * sumber link yang sedang dipakai butuh login ([app.dumulbungkus.LinkSource.needsLogin]). Nama ikon ada di contentDescription (`Riwayat`, `Login TeraBox, tersimpan`
 * atau `Login TeraBox, belum login`), itu juga yang dibaca tes.
 */
@Composable
fun HomePill(
    showLogin: Boolean,
    loggedIn: Boolean,
    historyEnabled: Boolean,
    loginEnabled: Boolean,
    onHistory: () -> Unit,
    onLogin: () -> Unit,
    modifier: Modifier = Modifier,
    /** Label ikon login; bawaan TeraBox, link Drive memakai label Google. */
    @StringRes loginCdOk: Int = R.string.login_cd_ok,
    @StringRes loginCdNo: Int = R.string.login_cd_no,
) {
    val pillColor = MaterialTheme.colorScheme.surfaceVariant
    Surface(shape = CircleShape, color = pillColor, modifier = modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onHistory, enabled = historyEnabled, modifier = Modifier.size(44.dp)) {
                Icon(
                    painter = painterResource(R.drawable.ic_history),
                    contentDescription = stringResource(R.string.btn_history),
                    modifier = Modifier.size(22.dp),
                )
            }
            if (!showLogin) return@Row
            Box(Modifier.width(1.dp).height(20.dp).background(MaterialTheme.colorScheme.outlineVariant))
            IconButton(onClick = onLogin, enabled = loginEnabled, modifier = Modifier.size(44.dp)) {
                Box {
                    Icon(
                        painter = painterResource(R.drawable.ic_account_circle),
                        contentDescription = stringResource(if (loggedIn) loginCdOk else loginCdNo),
                        modifier = Modifier.size(22.dp),
                    )
                    // titik status: cincin warna pill di luar supaya terpisah dari ikon, isinya warna status
                    Box(
                        Modifier
                            .align(Alignment.BottomEnd)
                            .size(10.dp)
                            .background(pillColor, CircleShape)
                            .padding(1.5.dp)
                            .background(
                                if (loggedIn) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                                CircleShape,
                            ),
                    )
                }
            }
        }
    }
}
