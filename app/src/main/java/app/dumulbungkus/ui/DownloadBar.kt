package app.dumulbungkus.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedIconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.dumulbungkus.R
import app.dumulbungkus.core.formatSizePartial
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

// v0.36.309: bar Opsi/Download di bawah Beranda, dipindah verbatim dari UnduhScreen.kt (batch 5, penutup).

/**
 * Palang bawah: Opsi (bottom sheet) dan tombol Download dengan jumlah dan ukuran file terpilih. Selama ada unduhan
 * berjalan ([running]) muncul keterangan yang membuka Antrean; Download tetap bisa ditekan dan masuk antrean (v0.35.14).
 */
@Composable
internal fun DownloadBar(
    count: Int,
    bytes: Long,
    hasUnknown: Boolean,
    hasLink: Boolean,
    enabled: Boolean,
    running: Boolean,
    onOptions: () -> Unit,
    onDownload: () -> Unit,
    onOpenAntrean: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .glassBar()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (running) {
            Text(
                text = stringResource(R.string.home_running_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.clickable(onClick = onOpenAntrean),
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedIconButton(onClick = onOptions) {
                Icon(
                    painter = painterResource(R.drawable.ic_tune),
                    contentDescription = stringResource(R.string.compose_btn_options),
                )
            }
            // v0.36.468: aktif = isi gradien kuning ke jingga; nonaktif = kaca
            Button(
                enabled = enabled,
                onClick = onDownload,
                colors = ButtonDefaults.buttonColors(
                    containerColor = Color.Transparent,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                    disabledContainerColor = Color.Transparent,
                    disabledContentColor = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.75f),
                ),
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .then(
                        if (enabled) {
                            Modifier.background(Brush.horizontalGradient(listOf(Cyber.Yellow, Cyber.Orange)), CircleShape)
                        } else {
                            Modifier.glass(CircleShape)
                        },
                    ),
            ) {
                Text(
                    text = when {
                        !hasLink -> stringResource(R.string.compose_btn_download_nolink)
                        count > 0 -> stringResource(R.string.compose_btn_download_sel, count, formatSizePartial(bytes, hasUnknown))
                        else -> stringResource(R.string.compose_btn_download_none)
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
