package app.dumulbungkus.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import app.dumulbungkus.PlayerActivity
import app.dumulbungkus.R

/**
 * Kartu Berkas dan Pemutar di tab Lainnya (Fase 6, versi pertama): telusuri folder unduhan lalu putar
 * (`BerkasActivity`), atau pilih satu file media langsung. Berdiri sendiri: tidak membaca unduhan, antrean, atau
 * catatan, jadi aman dari perubahan Fase 5.
 */
@Composable
internal fun PlayerCard() {
    val ctx = LocalContext.current
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) PlayerActivity.open(ctx, uri)
    }
    Section {
        Text(text = stringResource(R.string.player_title), style = MaterialTheme.typography.titleMedium)
        Text(text = stringResource(R.string.player_desc), style = MaterialTheme.typography.bodyMedium)
        Button(onClick = { BerkasActivity.open(ctx) }) {
            Text(stringResource(R.string.berkas_open))
        }
        OutlinedButton(onClick = { picker.launch(arrayOf("video/*", "audio/*")) }) {
            Text(stringResource(R.string.player_open))
        }
    }
}
