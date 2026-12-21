package app.dumulbungkus.ui

import android.widget.Toast
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import app.dumulbungkus.R

/**
 * v0.36.475 (tema ekspor-impor, patch 2): kartu Tema di tab Lainnya, sejajar [BackupCard]. Untuk sekarang hanya nama tema aktif dan
 * "Kembali ke bawaan"; Ekspor dan Impor berkas menyusul di patch berikutnya. Membaca [TemaAktif], jadi ikut berubah begitu tema diganti.
 */
@Composable
internal fun TemaCard() {
    val ctx = LocalContext.current
    val aktif = when {
        TemaAktif.bawaan -> stringResource(R.string.tema_bawaan)
        TemaAktif.nama.isEmpty() -> stringResource(R.string.tema_tanpa_nama)
        else -> TemaAktif.nama
    }
    Section {
        Text(text = stringResource(R.string.tema_title), style = MaterialTheme.typography.titleMedium)
        Text(
            text = stringResource(R.string.tema_desc),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(text = stringResource(R.string.tema_aktif, aktif), style = MaterialTheme.typography.bodyMedium)
        OutlinedButton(
            onClick = {
                TemaAktif.kembaliKeBawaan(ctx)
                GlassToast.makeText(ctx, R.string.tema_reset_done, Toast.LENGTH_SHORT).show()
            },
            enabled = !TemaAktif.bawaan,
        ) { Text(stringResource(R.string.tema_reset)) }
    }
}
