package app.dumulbungkus.ui

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.dumulbungkus.R
import kotlinx.coroutines.delay

/*
 * v0.36.334: bilah atas dan bilah-bilah kecil tab Berkas (bedah BerkasScreen batch 11), pindah verbatim dari BerkasScreen.kt.
 * Isinya: [BerkasBar] (+ [ViewPanel], `PanelTitle`, `OptCell`, popup tampilan dan urutan), [SelectBar], [PasteBar], [SearchBar],
 * dan [shortPath]. Hanya visibilitas yang berubah: yang dipanggil layar jadi `internal`, `PanelTitle`/`OptCell` tetap private;
 * [shortPath] ikut `internal` supaya bagian murninya bisa dites langsung. Perilaku tidak berubah.
 */

/** Jalur panjang dipotong dari depan: "\u2026" + ujung jalur. */
internal fun shortPath(p: String, max: Int = 34): String = if (p.length <= max) p else "\u2026" + p.takeLast(max - 1)

/**
 * Bilah atas: panah naik (hanya di dalam subfolder), judul folder + jalur induk (ketuk = lompat ke folder induk),
 * ikon cari, ikon jenis tampilan (popup tampilan + urutan), dan menu titik tiga (Ganti folder). [parents] = nama dari folder utama
 * sampai induk langsung folder yang terbuka (kosong = sedang di folder utama).
 */
@Composable
internal fun BerkasBar(
    title: String,
    parents: List<String>,
    grid: Boolean,
    flat: Boolean,
    sort: Sort,
    desc: Boolean,
    onUp: () -> Unit,
    onJump: (Int) -> Unit,
    onSearch: () -> Unit,
    onGrid: (Boolean) -> Unit,
    onFlat: () -> Unit,
    onSort: (Sort) -> Unit,
    onDesc: () -> Unit,
    onChangeFolder: () -> Unit,
    onSelect: () -> Unit,
    canCreate: Boolean,
    onCreate: () -> Unit,
) {
    var jump by remember { mutableStateOf(false) }
    var view by remember { mutableStateOf(false) }
    var more by remember { mutableStateOf(false) }
    val canUp = parents.isNotEmpty()
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (canUp) {
            IconButton(onClick = onUp) { Icon(painterResource(R.drawable.ic_arrow_back), stringResource(R.string.berkas_back)) }
        } else {
            Spacer(Modifier.width(12.dp))
        }
        Column(modifier = Modifier.weight(1f).padding(vertical = 4.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (canUp) {
                Box {
                    Row(
                        modifier = Modifier.clickable { jump = true },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = shortPath(parents.joinToString(" / ")),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        Icon(
                            painterResource(R.drawable.ic_arrow_drop_down),
                            stringResource(R.string.berkas_parents),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    DropdownMenu(expanded = jump, onDismissRequest = { jump = false }) {
                        parents.forEachIndexed { i, n ->
                            DropdownMenuItem(
                                text = { Text(n, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                onClick = {
                                    jump = false
                                    onJump(i)
                                },
                            )
                        }
                    }
                }
            }
        }
        IconButton(onClick = onSearch) { Icon(painterResource(R.drawable.ic_search), stringResource(R.string.berkas_search_open)) }
        Box {
            IconButton(onClick = { view = true }) {
                Icon(
                    painterResource(if (grid) R.drawable.ic_grid_view else R.drawable.ic_view_list),
                    stringResource(R.string.berkas_view_title),
                )
            }
            // menutup hanya lewat ketuk di luar popup; pilihan langsung tersimpan oleh pemanggil
            DropdownMenu(expanded = view, onDismissRequest = { view = false }) {
                ViewPanel(grid = grid, flat = flat, sort = sort, desc = desc, onGrid = onGrid, onFlat = onFlat, onSort = onSort, onDesc = onDesc)
            }
        }
        Box {
            IconButton(onClick = { more = true }) {
                Icon(painterResource(R.drawable.ic_more_vert), stringResource(R.string.berkas_menu_more))
            }
            DropdownMenu(expanded = more, onDismissRequest = { more = false }) {
                if (canCreate) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.berkas_create)) },
                        onClick = {
                            more = false
                            onCreate()
                        },
                    )
                }
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.berkas_select)) },
                    onClick = {
                        more = false
                        onSelect()
                    },
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.berkas_change)) },
                    onClick = {
                        more = false
                        onChangeFolder()
                    },
                )
            }
        }
    }
}

/** Popup ikon tampilan ala ZArchiver: bagian Jenis tampilan (Daftar, Grid, saklar Subfolder) dan bagian Urutan. */
@Composable
internal fun ViewPanel(
    grid: Boolean,
    flat: Boolean,
    sort: Sort,
    desc: Boolean,
    onGrid: (Boolean) -> Unit,
    onFlat: () -> Unit,
    onSort: (Sort) -> Unit,
    onDesc: () -> Unit,
) {
    Column(modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)) {
        PanelTitle(R.string.berkas_view_title)
        Row {
            OptCell(R.drawable.ic_view_list, R.string.berkas_opt_list, !grid) { onGrid(false) }
            OptCell(R.drawable.ic_grid_view, R.string.berkas_opt_grid, grid) { onGrid(true) }
            OptCell(R.drawable.ic_folder, R.string.berkas_subfolder, flat, onFlat)
        }
        PanelTitle(R.string.berkas_sort_title)
        Row {
            Sort.values().forEach { o -> OptCell(null, o.label, sort == o) { onSort(o) } }
            OptCell(null, R.string.berkas_sort_desc, desc, onDesc)
        }
    }
}

@Composable
private fun PanelTitle(@StringRes label: Int) {
    Text(
        text = stringResource(label),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 8.dp, top = 8.dp, bottom = 4.dp),
    )
}

/** Satu pilihan di popup: ikon (opsional) di atas, label di bawah, garis bawah berwarna kalau aktif. */
@Composable
private fun OptCell(@DrawableRes icon: Int?, @StringRes label: Int, on: Boolean, onClick: () -> Unit) {
    val tint = if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
    Column(
        modifier = Modifier.width(64.dp).clip(RoundedCornerShape(8.dp)).clickable(onClick = onClick).padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (icon != null) {
            Icon(painterResource(icon), null, tint = tint, modifier = Modifier.size(24.dp))
            Spacer(Modifier.size(2.dp))
        }
        Text(
            text = stringResource(label),
            style = MaterialTheme.typography.labelMedium,
            color = tint,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.size(4.dp))
        Box(modifier = Modifier.size(28.dp, 3.dp).background(if (on) tint else Color.Transparent))
    }
}

/** Bilah atas mode Pilih-Banyak dua baris: keluar/jumlah/Pilih semua di atas, aksi ikon di bawah. */
@Composable
internal fun SelectBar(
    count: Int,
    allPicked: Boolean,
    onExit: () -> Unit,
    onAll: () -> Unit,
    canShare: Boolean,
    onShare: () -> Unit,
    onCopy: () -> Unit,
    onCut: () -> Unit,
    onDelete: () -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onExit) { Icon(painterResource(R.drawable.ic_close), stringResource(R.string.berkas_select_exit)) }
            Text(
                text = stringResource(R.string.berkas_selected, count),
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = onAll) {
                Icon(
                    painterResource(if (allPicked) R.drawable.ic_deselect else R.drawable.ic_select_all),
                    stringResource(if (allPicked) R.string.berkas_select_none else R.string.berkas_select_all),
                )
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onShare, enabled = canShare) { Icon(painterResource(R.drawable.ic_share), stringResource(R.string.berkas_menu_share)) }
            IconButton(onClick = onCopy, enabled = count > 0) { Icon(painterResource(R.drawable.ic_content_copy), stringResource(R.string.berkas_copy)) }
            IconButton(onClick = onCut, enabled = count > 0) { Icon(painterResource(R.drawable.ic_content_cut), stringResource(R.string.berkas_cut)) }
            IconButton(onClick = onDelete, enabled = count > 0) { Icon(painterResource(R.drawable.ic_delete), stringResource(R.string.berkas_delete)) }
        }
    }
}

/** Bilah Tempel: muncul di atas daftar selama papan klip berisi (Salin atau Potong); tujuannya folder yang sedang terbuka. */
@Composable
internal fun PasteBar(cut: Boolean, count: Int, canPaste: Boolean, onPaste: () -> Unit, onClear: () -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
    ) {
        Row(modifier = Modifier.padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = stringResource(if (cut) R.string.berkas_clip_cut else R.string.berkas_clip_copy, count),
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onPaste, enabled = canPaste) { Text(stringResource(R.string.berkas_paste)) }
            IconButton(onClick = onClear) { Icon(painterResource(R.drawable.ic_close), stringResource(R.string.berkas_clip_clear)) }
        }
    }
}

/** Mode cari: kolom penelusuran dengan X (menutup mode cari) dan baris chip kategori berwarna di bawahnya. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SearchBar(query: String, cat: Cat, onQuery: (String) -> Unit, onCat: (Cat) -> Unit, onClose: () -> Unit) {
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(Unit) {
        // fokus baru bisa diminta setelah kolom terpasang: ulangi sebentar (pola yang sama dengan kolom cari lama)
        repeat(20) {
            try {
                focus.requestFocus()
                keyboard?.show()
                return@LaunchedEffect
            } catch (_: Exception) {
                delay(50L)
            }
        }
    }
    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
        CompactField(
            value = query,
            onValueChange = onQuery,
            placeholder = stringResource(R.string.berkas_search),
            modifier = Modifier.fillMaxWidth().focusRequester(focus),
            trailingIcon = {
                IconButton(onClick = onClose, modifier = Modifier.size(36.dp)) {
                    Icon(
                        painter = painterResource(R.drawable.ic_close),
                        contentDescription = stringResource(R.string.berkas_search_close),
                        modifier = Modifier.size(20.dp),
                    )
                }
            },
        )
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Cat.values().forEach { c ->
                FilterChip(
                    selected = cat == c,
                    onClick = { onCat(c) },
                    label = { Text(stringResource(c.label)) },
                    colors = FilterChipDefaults.filterChipColors(
                        labelColor = c.color,
                        selectedContainerColor = c.color.copy(alpha = 0.25f),
                        selectedLabelColor = c.color,
                    ),
                )
            }
        }
    }
}
