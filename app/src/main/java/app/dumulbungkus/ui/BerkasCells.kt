package app.dumulbungkus.ui

import android.net.Uri
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.dumulbungkus.R
import java.text.DateFormat
import java.util.Date

/*
 * v0.36.330 (bedah BerkasScreen batch 9): sel grid dan baris daftar dipindah verbatim dari BerkasScreen.kt ([iconFor],
 * [TileContent], [subtitleOf], [GridCell], [ListRow], [UpRow], [UpCell]). Satu-satunya ubahan kode: `private` jadi `internal`
 * untuk [iconFor], [subtitleOf], [GridCell], [ListRow], [UpRow], [UpCell] ([iconFor] dan [subtitleOf] supaya bisa dites
 * langsung); [TileContent] tetap private. Di BerkasScreen.kt, [sizeText] ikut `internal` (dipakai sel dan InfoDialog).
 */

internal fun iconFor(e: Entry): Int = when {
    e.isDir -> R.drawable.ic_folder
    e.cat == Cat.Video -> R.drawable.ic_videocam
    e.cat == Cat.Audio -> R.drawable.ic_audiotrack
    e.cat == Cat.Foto -> R.drawable.ic_image
    e.cat == Cat.Dokumen -> R.drawable.ic_description
    else -> R.drawable.ic_insert_drive_file
}

/** Isi kotak gambar: gambar mini, atau ikon jenis file (folder besar dan hijau); video/audio diberi lencana putar. */
@Composable
private fun TileContent(e: Entry, thumb: ImageBitmap?, iconSize: Int, badge: Int) {
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        if (thumb != null) {
            Image(
                bitmap = thumb,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Icon(
                painter = painterResource(iconFor(e)),
                contentDescription = null,
                tint = if (e.isDir) Cyber.Yellow else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(iconSize.dp),
            )
        }
        if (e.isMedia) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(6.dp)
                    .size(badge.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_play_arrow),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.size((badge * 2 / 3).dp),
                )
            }
        }
    }
}

internal fun subtitleOf(e: Entry): String {
    val parts = ArrayList<String>()
    if (!e.isDir && e.size >= 0L) parts.add(sizeText(e.size))
    if (e.parentPath.isNotEmpty()) parts.add(e.parentPath)
    return parts.joinToString(" \u00b7 ")
}

/** Satu sel grid: kotak persegi + nama + ukuran. Tahan lama membuka lembar aksi lengkap. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun GridCell(
    tree: Uri,
    e: Entry,
    onClick: () -> Unit,
    onMark: () -> Unit,
    onLongClick: () -> Unit,
    selecting: Boolean = false,
    checked: Boolean = false,
    mark: ZipMark? = null,
    sorot: Boolean = false, // v0.36.795: file tujuan lompatan dari Antrean
) {
    val thumb = rememberThumb(tree, e)
    Column(modifier = Modifier.fillMaxWidth()) {
        // gambar mini = tandai (v0.35.107); teks di bawahnya = buka seperti sebelumnya
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(RoundedCornerShape(12.dp))
                .background(if (checked || sorot) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant)
                .combinedClickable(onClick = onMark, onLongClick = onLongClick),
        ) {
            TileContent(e, thumb, iconSize = if (e.isDir) 56 else 40, badge = 30)
            if (selecting) {
                Checkbox(checked = checked, onCheckedChange = null, modifier = Modifier.align(Alignment.TopStart).padding(4.dp))
            }
        }
        Column(modifier = Modifier.fillMaxWidth().combinedClickable(onClick = onClick, onLongClick = onLongClick)) {
            Text(
                text = e.name,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 6.dp),
            )
            val sub = if (e.isPart) stringResource(R.string.berkas_part_tag) else subtitleOf(e)
            if (sub.isNotEmpty()) MetaLine(sub, e.isPart)
            if (mark != null) ZipMarkText(mark)
        }
    }
}

/** Satu baris daftar: kotak 56 dp + nama + ukuran dan tanggal. Tahan lama membuka lembar aksi lengkap. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ListRow(
    tree: Uri,
    e: Entry,
    onClick: () -> Unit,
    onMark: () -> Unit,
    onLongClick: () -> Unit,
    selecting: Boolean = false,
    checked: Boolean = false,
    mark: ZipMark? = null,
    sorot: Boolean = false, // v0.36.795: file tujuan lompatan dari Antrean
) {
    val thumb = rememberThumb(tree, e)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(if (checked || sorot) MaterialTheme.colorScheme.primary.copy(alpha = 0.16f) else Color.Transparent)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (selecting) {
            Box(modifier = Modifier.clickable(onClick = onMark)) { Checkbox(checked = checked, onCheckedChange = null) }
            Spacer(Modifier.width(8.dp))
        }
        // gambar mini = tandai (v0.35.107); teks di sebelahnya = buka seperti sebelumnya
        Box(
            modifier = Modifier
                .size(56.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .combinedClickable(onClick = onMark, onLongClick = onLongClick),
        ) {
            TileContent(e, thumb, iconSize = if (e.isDir) 36 else 30, badge = 22)
        }
        Column(
            modifier = Modifier
                .weight(1f)
                .combinedClickable(onClick = onClick, onLongClick = onLongClick)
                .padding(horizontal = 12.dp, vertical = 6.dp),
        ) {
            Text(
                text = e.name,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            val parts = ArrayList<String>()
            if (!e.isDir && e.size >= 0L) parts.add(sizeText(e.size))
            if (e.modified > 0L) parts.add(DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(e.modified)))
            if (e.isPart) parts.add(stringResource(R.string.berkas_part_tag))
            if (e.parentPath.isNotEmpty()) parts.add(e.parentPath)
            if (parts.isNotEmpty()) MetaLine(parts.joinToString(" \u00B7 "), e.isPart)
            if (mark != null) ZipMarkText(mark)
        }
    }
}

/** Baris ".." di daftar: naik satu tingkat (seperti ZArchiver). */
@Composable
internal fun UpRow(onClick: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(56.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center,
        ) {
            Icon(painterResource(R.drawable.ic_folder), null, tint = Cyber.Yellow, modifier = Modifier.size(36.dp))
        }
        Text("..", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(horizontal = 12.dp))
    }
}

/** Sel ".." di grid. */
@Composable
internal fun UpCell(onClick: () -> Unit) {
    Column(modifier = Modifier.fillMaxWidth().clickable(onClick = onClick)) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center,
        ) {
            Icon(painterResource(R.drawable.ic_folder), null, tint = Cyber.Yellow, modifier = Modifier.size(56.dp))
        }
        Text("..", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 6.dp))
    }
}
