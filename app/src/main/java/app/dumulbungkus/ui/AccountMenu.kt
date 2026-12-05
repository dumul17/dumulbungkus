package app.dumulbungkus.ui

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.dumulbungkus.R

/**
 * Menu akun yang terbuka dari lonceng di pill Beranda: seksi AKUN (TeraBox dan Google Drive, tiap baris dengan status;
 * ketuk = Login kalau belum, Keluar kalau sudah) dan baris Kelola akun (pindah ke tab Lainnya).
 * Baris akun nonaktif selama [actionsEnabled] salah (ada unduhan berjalan).
 */
@Composable
fun AccountMenu(
    expanded: Boolean,
    onDismiss: () -> Unit,
    teraIn: Boolean,
    googleIn: Boolean,
    actionsEnabled: Boolean,
    onTera: () -> Unit,
    onGoogle: () -> Unit,
    onManage: () -> Unit,
) {
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismiss,
        modifier = Modifier.width(250.dp),
        shape = RoundedCornerShape(24.dp),
        containerColor = MaterialTheme.colorScheme.surfaceVariant,
    ) {
        Text(
            text = stringResource(R.string.account_menu_header),
            style = MaterialTheme.typography.labelSmall,
            letterSpacing = 1.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 16.dp, top = 8.dp, end = 16.dp, bottom = 4.dp),
        )
        MenuRow(
            icon = R.drawable.ic_account_circle,
            active = teraIn,
            title = R.string.account_terabox_title,
            status = if (teraIn) R.string.account_status_ok else R.string.account_status_no,
            enabled = actionsEnabled,
            onClick = onTera,
        )
        MenuRow(
            icon = R.drawable.ic_account_circle,
            active = googleIn,
            title = R.string.account_google_title,
            status = if (googleIn) R.string.account_status_ok else R.string.account_status_no,
            enabled = actionsEnabled,
            onClick = onGoogle,
        )
        MenuRow(
            icon = R.drawable.ic_tune,
            active = false,
            title = R.string.account_menu_manage,
            status = null,
            enabled = true,
            onClick = onManage,
        )
    }
}

@Composable
private fun MenuRow(
    @DrawableRes icon: Int,
    active: Boolean,
    @StringRes title: Int,
    @StringRes status: Int?,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    DropdownMenuItem(
        text = {
            Column {
                Text(text = stringResource(title), style = MaterialTheme.typography.bodyLarge)
                if (status != null) {
                    Text(
                        text = stringResource(status),
                        style = MaterialTheme.typography.bodySmall,
                        color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        leadingIcon = {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painter = painterResource(icon),
                    contentDescription = null,
                    tint = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(22.dp),
                )
            }
        },
        onClick = onClick,
        enabled = enabled,
    )
}
