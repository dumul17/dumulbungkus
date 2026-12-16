package app.dumulbungkus.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.dumulbungkus.R
import app.dumulbungkus.storage.ReleaseNote

/** Jumlah rilis terbanyak yang ditampilkan di menu lonceng. */
private const val MAX_NOTES = 6

/**
 * Menu kecil di bawah lonceng Beranda: changelog rilis GitHub, terbaru di atas. [notes] null berarti belum termuat
 * (sedang [loading] atau gagal). Ketuk satu rilis untuk membuka seluruh catatannya.
 */
@Composable
internal fun BellMenu(
    expanded: Boolean,
    onDismiss: () -> Unit,
    notes: List<ReleaseNote>?,
    loading: Boolean,
) {
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismiss,
        modifier = Modifier.widthIn(min = 220.dp, max = 300.dp).heightIn(max = 380.dp),
    ) {
        Text(
            text = stringResource(R.string.bell_title),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        )
        when {
            notes != null && notes.isNotEmpty() -> notes.take(MAX_NOTES).forEach { BellNote(it) }
            notes == null && loading -> BellInfo(R.string.bell_loading)
            notes == null -> BellInfo(R.string.bell_fail)
            else -> BellInfo(R.string.bell_empty)
        }
    }
}

@Composable
private fun BellInfo(textRes: Int) {
    Text(
        text = stringResource(textRes),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
    )
}

@Composable
private fun BellNote(note: ReleaseNote) {
    var open by remember { mutableStateOf(false) }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { open = !open }
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(
                text = "v" + note.version + if (note.beta) " (" + stringResource(R.string.bell_beta_tag) + ")" else "",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
            )
            if (note.date.isNotEmpty()) {
                Text(
                    text = note.date,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (note.notes.isNotEmpty()) {
            Text(
                text = note.notes,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = if (open) Int.MAX_VALUE else 3,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
