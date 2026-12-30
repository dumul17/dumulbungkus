package app.dumulbungkus.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.dumulbungkus.R
import app.dumulbungkus.core.formatSize
import app.dumulbungkus.download.DownloadHub
import app.dumulbungkus.download.formatEta
import app.dumulbungkus.download.totalSpeed

/**
 * v0.36.758: laju gabungan semua unduhan paralel di atas tab Antrean. State tiap slot dibaca di sini, jadi
 * progres yang berubah terus hanya menyusun ulang kartu ini, bukan seluruh layar.
 */
@Composable
internal fun TotalSpeedCard(sourceIds: Collection<String>) {
    val ctx = LocalContext.current
    val states = sourceIds.map { id ->
        key(id) {
            val state by DownloadHub.slotFor(id).state.collectAsStateWithLifecycle()
            state
        }
    }
    val sum = totalSpeed(states)
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Column(modifier = Modifier.padding(CardPad), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = stringResource(R.string.antrean_speed_title),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = formatSize(sum.speedBps) + "/s",
                style = MaterialTheme.typography.headlineMedium.tabular(),
                color = MaterialTheme.colorScheme.primary,
            )
            if (sum.total > 0) GradientProgress(progress = (sum.bytes.toFloat() / sum.total).coerceIn(0f, 1f))
            val count = stringResource(R.string.antrean_speed_jobs, sum.jobs)
            val info = if (sum.total > 0) {
                count + " · " + stringResource(R.string.antrean_speed_bytes, formatSize(sum.bytes), formatSize(sum.total))
            } else {
                count
            }
            val eta = sum.etaSeconds
            Text(
                text = if (eta != null) stringResource(R.string.speed_eta, info, formatEta(ctx, eta)) else info,
                style = MaterialTheme.typography.bodySmall.tabular(),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
