package app.dumulbungkus.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TriStateCheckbox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.dumulbungkus.ui.CHECK_ALL
import app.dumulbungkus.ui.CHECK_SOME
import app.dumulbungkus.media.FileKind
import app.dumulbungkus.media.PlayMode
import app.dumulbungkus.download.FileState
import app.dumulbungkus.storage.Prefs
import app.dumulbungkus.R
import app.dumulbungkus.ui.Row as TreeRow
import app.dumulbungkus.core.formatSizePartial
import coil.compose.AsyncImage
import coil.request.CachePolicy
import coil.request.ImageRequest

// v0.36.308: baris dan sel grid daftar file Beranda, dipindah verbatim dari UnduhScreen.kt (batch 4).

internal fun checkState(check: Int): ToggleableState = when (check) {
    CHECK_ALL -> ToggleableState.On
    CHECK_SOME -> ToggleableState.Indeterminate
    else -> ToggleableState.Off
}

/** Ikon jenis untuk baris Beranda: sama dengan ikon di tab Berkas (folder, video, audio, foto, dokumen, file lain). */
@DrawableRes
private fun iconForRow(row: TreeRow): Int {
    if (row.isFolder) return R.drawable.ic_folder
    return when (FileKind.of(row.name)) {
        FileKind.VIDEO -> R.drawable.ic_videocam
        FileKind.AUDIO -> R.drawable.ic_audiotrack
        FileKind.PHOTO -> R.drawable.ic_image
        FileKind.DOC -> R.drawable.ic_description
        null -> R.drawable.ic_insert_drive_file
    }
}

/** Isi kotak gambar: ikon jenis (folder hijau), ditimpa thumbnail kalau sumbernya menyediakan. */
@Composable
private fun HomeTile(row: TreeRow, iconSize: Int, incognito: Boolean = false) {
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Icon(
            painter = painterResource(iconForRow(row)),
            contentDescription = null,
            tint = if (row.isFolder) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(iconSize.dp),
        )
        if (!row.isFolder && row.thumb.isNotEmpty()) {
            AsyncImage(
                // v0.36.658: thumbnail Grab penyamaran tidak dibaca/ditulis cache Coil (disk maupun memori)
                model = ImageRequest.Builder(LocalContext.current)
                    .data(row.thumb)
                    .diskCachePolicy(if (incognito) CachePolicy.DISABLED else CachePolicy.ENABLED)
                    .memoryCachePolicy(if (incognito) CachePolicy.DISABLED else CachePolicy.ENABLED)
                    .build(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

/**
 * Subjudul baris atau sel: folder = jumlah file dan ukuran; file = ukuran; hasil cari = folder induk di depan. Status file
 * di folder tujuan (Utuh, Sebagian, Belum; hanya kalau [state] ada) ditambahkan sebagai teks berwarna.
 */
@Composable
private fun rowSubtitle(row: TreeRow, state: FileState?): AnnotatedString {
    val size = remember(row.sizeBytes, row.unknownFiles) { formatSizePartial(row.sizeBytes, row.unknownFiles > 0) }
    val meta = if (row.isFolder) stringResource(R.string.folder_meta, row.fileCount, size) else size
    val base = if (row.sub.isNotEmpty()) row.sub + " \u00B7 " + meta else meta
    val stateLabel: String? = when (state) {
        FileState.DONE -> stringResource(R.string.scan_state_done)
        FileState.PART -> stringResource(R.string.scan_state_part)
        FileState.NONE -> stringResource(R.string.scan_state_none)
        null -> null
    }
    val stateColor = when (state) {
        FileState.DONE -> MaterialTheme.colorScheme.primary
        FileState.PART -> Cyber.Warn
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    return buildAnnotatedString {
        append(base)
        if (stateLabel != null) {
            append(" \u00B7 ")
            withStyle(SpanStyle(color = stateColor)) { append(stateLabel) }
        }
    }
}

/**
 * Baris daftar bergaya tab Berkas (v0.35.9): checkbox tri-state di kiri, kotak 56 dp berisi ikon jenis atau thumbnail,
 * nama, lalu subjudul (folder: jumlah file dan ukuran; file: ukuran; hasil cari: folder induk di depan). Status file di
 * folder tujuan (Utuh, Sebagian, Belum) ikut di subjudul sebagai teks berwarna, bukan pil. Ketuk baris: folder dimasuki,
 * file dicentang. Ketuk checkbox: centang (folder = semua isinya).
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun TreeRowItem(
    row: TreeRow,
    onClick: (TreeRow) -> Unit,
    onCheck: (TreeRow) -> Unit,
    state: FileState? = null,
    onPlay: ((TreeRow, PlayMode) -> Unit)? = null,
    incognito: Boolean = false,
) {
    val subtitle = rowSubtitle(row, state)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick(row) }
            .padding(horizontal = 4.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TriStateCheckbox(state = checkState(row.check), onClick = { onCheck(row) })
        Box(
            modifier = Modifier
                .size(56.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant),
        ) {
            HomeTile(row, iconSize = if (row.isFolder) 36 else 30, incognito = incognito)
        }
        Column(modifier = Modifier.weight(1f).padding(horizontal = 12.dp, vertical = 6.dp)) {
            Text(
                text = row.name,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        // v0.35.97: video bisa langsung diputar dari link lewat pemutar luar (tanpa unduh)
        if (onPlay != null && !row.isFolder && FileKind.of(row.name) == FileKind.VIDEO) {
            // v0.35.99: ketuk membuka pilihan cara memutar (HLS 480p, file asli lewat proxy, file asli langsung)
            var playMenu by remember { mutableStateOf(false) }
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(24.dp))
                    .clickable { playMenu = true },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painterResource(R.drawable.ic_play_arrow),
                    contentDescription = stringResource(R.string.play_external),
                    tint = MaterialTheme.colorScheme.primary,
                )
                DropdownMenu(expanded = playMenu, onDismissRequest = { playMenu = false }) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.play_mode_hls, Prefs.hlsQuality(LocalContext.current))) },
                        onClick = { playMenu = false; onPlay(row, PlayMode.HLS) },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.play_mode_proxy)) },
                        onClick = { playMenu = false; onPlay(row, PlayMode.PROXY) },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.play_mode_direct)) },
                        onClick = { playMenu = false; onPlay(row, PlayMode.DIRECT) },
                    )
                }
            }
        }
    }
}

/** Baris ".." di atas daftar sub-folder: naik satu tingkat (seperti di tab Berkas); sejajar dengan baris lain. */
@Composable
internal fun HomeUpRow(onClick: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 4.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Spacer(Modifier.width(48.dp)) // selebar checkbox baris lain
        Box(
            modifier = Modifier
                .size(56.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center,
        ) {
            Icon(painterResource(R.drawable.ic_folder), null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(36.dp))
        }
        Text("..", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(horizontal = 12.dp))
    }
}

/** Jumlah kolom mode Grid (dipakai juga tab Berkas): 3 di potret, bertambah di landscape supaya sel tidak membesar. */
@Composable
internal fun gridColumns(): Int {
    val w = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp
    return ((w - 32) / 110).coerceIn(3, 8)
}

/**
 * Sel grid (v0.35.10): kotak persegi berisi ikon jenis atau thumbnail dengan checkbox di pojok kiri atas, lalu nama dan
 * subjudul (sama dengan baris daftar). Ketuk sel: folder dimasuki, file dicentang; ketuk checkbox: centang.
 */
@Composable
internal fun TreeCellItem(row: TreeRow, onClick: (TreeRow) -> Unit, onCheck: (TreeRow) -> Unit, state: FileState? = null, incognito: Boolean = false) {
    val subtitle = rowSubtitle(row, state)
    Column(modifier = Modifier.fillMaxWidth().clickable { onClick(row) }) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant),
        ) {
            HomeTile(row, iconSize = if (row.isFolder) 56 else 40, incognito = incognito)
            // alas tipis di belakang checkbox supaya tetap terlihat di atas thumbnail terang
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(2.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.6f)),
            ) {
                TriStateCheckbox(state = checkState(row.check), onClick = { onCheck(row) })
            }
        }
        Text(
            text = row.name,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onBackground,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 6.dp),
        )
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** Sel ".." di grid: naik satu tingkat. */
@Composable
internal fun HomeUpCell(onClick: () -> Unit) {
    Column(modifier = Modifier.fillMaxWidth().clickable(onClick = onClick)) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center,
        ) {
            Icon(painterResource(R.drawable.ic_folder), null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(56.dp))
        }
        Text("..", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 6.dp))
    }
}
