package app.dumulbungkus.ui

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.dumulbungkus.R

private const val REPO_URL = "https://github.com/dumul17/dumulbungkus"
private const val LICENSE_URL = "$REPO_URL/blob/main/LICENSE"

/**
 * Tab Lainnya (Fase 2, langkah pertama): Tentang (nama, versi, sumber yang didukung), Lisensi (GPL-3.0), dan
 * pustaka yang dipakai. Pengaturan, status akun Google, dan donasi menyusul di patch berikutnya.
 * Teks yang dicek tes: `versi X.Y.Z` dan `GPL-3.0` (`tes lihat Lainnya "versi" "GPL-3.0"`).
 */
@Composable
fun LainnyaScreen(versionName: String, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    fun open(url: String) {
        try {
            ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (e: Exception) {
            Toast.makeText(ctx, R.string.about_open_fail, Toast.LENGTH_SHORT).show()
        }
    }
    Column(
        modifier = modifier.verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Section {
            Text(
                text = stringResource(R.string.app_name),
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.primary,
            )
            Text(
                text = stringResource(R.string.version_fmt, versionName),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(text = stringResource(R.string.about_desc), style = MaterialTheme.typography.bodyMedium)
            Text(
                text = stringResource(R.string.about_sources),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            TextButton(onClick = { open(REPO_URL) }) { Text(stringResource(R.string.about_source_code)) }
        }
        Section {
            Text(text = stringResource(R.string.about_license_title), style = MaterialTheme.typography.titleMedium)
            Text(
                text = stringResource(R.string.about_license_name),
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.primary,
            )
            Text(text = stringResource(R.string.about_license_desc), style = MaterialTheme.typography.bodyMedium)
            TextButton(onClick = { open(LICENSE_URL) }) { Text(stringResource(R.string.about_license_read)) }
        }
        Section {
            Text(text = stringResource(R.string.about_libs_title), style = MaterialTheme.typography.titleMedium)
            Text(
                text = stringResource(R.string.about_libs_desc),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun Section(content: @Composable ColumnScope.() -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            content = content,
        )
    }
}
