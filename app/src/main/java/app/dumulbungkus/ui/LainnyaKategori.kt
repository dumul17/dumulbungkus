package app.dumulbungkus.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.dumulbungkus.R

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

/**
 * Baris ikon (dalam lingkaran aksen samar), judul, keterangan, dan isi kanan; seluruh baris bisa diketuk (minimal 48dp).
 * [onClick] null = baris tanpa aksi. [enabled] false meredupkan isi dan mematikan ketukan.
 */
@Composable
internal fun LainnyaBaris(
    @androidx.annotation.DrawableRes icon: Int,
    title: String,
    desc: String,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    kanan: @Composable () -> Unit,
) {
    val ketuk = if (onClick != null) Modifier.clickable(enabled = enabled, onClick = onClick) else Modifier
    Row(
        modifier = Modifier.fillMaxWidth().then(ketuk).then(modifier).heightIn(min = 48.dp).padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier.padding(end = 12.dp).size(40.dp)
                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painter = painterResource(icon),
                contentDescription = null,
                tint = if (enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                modifier = Modifier.size(24.dp),
            )
        }
        Column(modifier = Modifier.weight(1f).alpha(if (enabled) 1f else 0.5f)) {
            Text(text = title, style = MaterialTheme.typography.bodyLarge)
            Text(
                text = desc,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        kanan()
    }
}

/** Chevron rincian: berputar saat terbuka. */
@Composable
internal fun LainnyaPanah(terbuka: Boolean) {
    Icon(
        painter = painterResource(R.drawable.ic_expand_more),
        contentDescription = stringResource(if (terbuka) R.string.lainnya_tutup_rincian else R.string.lainnya_buka_rincian),
        tint = MaterialTheme.colorScheme.outline,
        modifier = Modifier.padding(start = 8.dp).size(20.dp).rotate(if (terbuka) 180f else 0f),
    )
}

/**
 * Rincian di dalam kartu yang sama, latar sedikit beda. Hanya tampilan: state dan launcher harus dipegang pemanggil,
 * supaya menutup rincian tidak membuang apa pun yang sedang menunggu hasil.
 */
@Composable
internal fun LainnyaRincian(terbuka: Boolean, content: @Composable ColumnScope.() -> Unit) {
    if (!terbuka) return
    Column(
        modifier = Modifier.fillMaxWidth()
            .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.05f))
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        content = content,
    )
}
