package app.dumulbungkus.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp

/** v0.36.479: true di dalam [LainnyaKategori]; [Section] di sana tidak membuat kartu sendiri (tanpa kartu dalam kartu). */
internal val LocalDalamKategori = compositionLocalOf { false }

/** v0.36.479: satu kategori tab Lainnya: judul kecil aksen, satu kartu kaca, catatan opsional di bawah kartu. */
@Composable
internal fun LainnyaKategori(
    @androidx.annotation.StringRes judul: Int,
    catatan: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = stringResource(judul),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(start = 4.dp),
        )
        Card(
            modifier = Modifier.fillMaxWidth().glass(RoundedCornerShape(16.dp)),
            colors = CardDefaults.cardColors(containerColor = Color.Transparent),
        ) {
            CompositionLocalProvider(LocalDalamKategori provides true) {
                Column(modifier = Modifier.padding(vertical = 4.dp), content = content)
            }
        }
        if (catatan != null) {
            Text(
                text = catatan,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
        }
    }
}

/** Pemisah tipis antarbaris di dalam satu kategori. */
@Composable
internal fun LainnyaGaris() {
    HorizontalDivider(
        modifier = Modifier.padding(horizontal = 16.dp),
        color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f),
    )
}

/** Baris ikon, judul, keterangan, dan isi kanan; seluruh baris bisa diketuk (tinggi minimal 48dp). */
@Composable
internal fun LainnyaBaris(
    @androidx.annotation.DrawableRes icon: Int,
    @androidx.annotation.StringRes title: Int,
    @androidx.annotation.StringRes desc: Int,
    onClick: () -> Unit,
    kanan: @Composable () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 48.dp).padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            painter = painterResource(icon),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(end = 16.dp).size(24.dp),
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(text = stringResource(title), style = MaterialTheme.typography.bodyLarge)
            Text(
                text = stringResource(desc),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        kanan()
    }
}
