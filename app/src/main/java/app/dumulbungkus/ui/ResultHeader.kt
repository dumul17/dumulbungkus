package app.dumulbungkus.ui

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TriStateCheckbox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.dumulbungkus.download.Bandwidth
import app.dumulbungkus.download.formatEta
import app.dumulbungkus.media.FileKind
import app.dumulbungkus.ui.HomeSort
import app.dumulbungkus.ui.MainViewModel
import app.dumulbungkus.R
import app.dumulbungkus.download.ScanUi
import app.dumulbungkus.ui.TreeUi
import app.dumulbungkus.download.ZipKind
import app.dumulbungkus.core.formatSize
import app.dumulbungkus.core.ShareInfo
import app.dumulbungkus.core.formatSizePartial
import kotlinx.coroutines.delay

// v0.36.307: kepala hasil (cari, chip, Pilih cepat, tampilan/urutan), dipindah verbatim dari UnduhScreen.kt (batch 3).

@StringRes
private fun kindLabel(kind: FileKind): Int = when (kind) {
    FileKind.VIDEO -> R.string.kind_video
    FileKind.PHOTO -> R.string.kind_photo
    FileKind.AUDIO -> R.string.kind_audio
    FileKind.DOC -> R.string.kind_doc
}

/**
 * Bagian atas hasil Cek yang ikut menempel saat daftar digulir: nama share, ringkasan terpilih, Pilih semua,
 * chip pilih-cepat per jenis (hanya jenis yang ada), dan kolom cari yang melipat jadi tombol ikon cari.
 * Kolom cari terbuka otomatis kalau sudah ada kata kunci; menutupnya (ikon tutup) juga mengosongkan kata kunci,
 * supaya tidak ada penyaring tersembunyi.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun ResultHeader(vm: MainViewModel, tree: TreeUi, title: String, scan: ScanUi, warnings: List<ShareInfo.Warning> = emptyList()) {
    val focus = LocalFocusManager.current
    var searchOpen by rememberSaveable { mutableStateOf(vm.searchText.isNotEmpty()) }
    // Naik tiap kali user membuka kolom cari (bukan saat layar dibuat ulang), jadi hanya itu yang meminta fokus + keyboard.
    // Kuncinya sengaja tidak diubah dari dalam efek: efek yang mengubah kuncinya sendiri ikut dibatalkan sebelum sempat
    // meminta fokus (inilah sebabnya kolom dulu terbuka tanpa fokus).
    var focusTick by remember { mutableIntStateOf(0) }
    var fieldFocused by remember { mutableStateOf(false) }
    val requester = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(focusTick) {
        if (focusTick == 0) return@LaunchedEffect
        // kolomnya baru terpasang setelah animasi buka berjalan, jadi permintaan pertama bisa gagal: ulangi sampai fokus
        repeat(20) {
            delay(50)
            runCatching { requester.requestFocus() }
            if (fieldFocused) {
                keyboard?.show()
                return@LaunchedEffect
            }
        }
    }
    val name = title.trim('/').substringAfterLast('/').ifEmpty { stringResource(R.string.untitled) }
    val summary = stringResource(
        R.string.selected_fmt,
        tree.selectedCount,
        tree.totalCount,
        formatSizePartial(tree.selectedBytes, tree.selectedUnknown > 0),
        formatSizePartial(tree.totalBytes, tree.totalUnknown > 0),
    )
    val sizing by vm.sizing.collectAsStateWithLifecycle()
    var quick by remember { mutableStateOf(false) } // popup Pilih cepat (ikon chip)
    var viewMenu by remember { mutableStateOf(false) } // popup Jenis tampilan + Urutan (ikon tampilan, v0.35.10)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.background)
            .padding(bottom = 8.dp),
    ) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            // menempel (sticky) di atas daftar, jadi harus pekat
            colors = CardDefaults.cardColors(containerColor = Cyber.SurfaceVariant),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(start = 16.dp, top = 4.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = name,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (tree.path.isNotEmpty() && !tree.searching) {
                        Text(
                            text = tree.path.trim('/').replace("/", " / "),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Text(
                        text = if (tree.searching) stringResource(R.string.summary_match, summary, tree.visibleCount) else summary,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    sizing?.let { sz ->
                        Text(
                            text = stringResource(R.string.sizing_progress, sz.done, sz.total),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    WarningLines(warnings)
                    ScanLine(scan)
                    LimitLine(tree, onDrop = { vm.dropLimited() })
                }
                // ikon tampilan (v0.35.10): popup Daftar/Grid + Urutan; menutup hanya lewat ketuk di luar, pilihan langsung berlaku
                Box {
                    IconButton(modifier = Modifier.size(36.dp), onClick = { viewMenu = true }) {
                        Icon(
                            painter = painterResource(if (vm.homeGrid) R.drawable.ic_grid_view else R.drawable.ic_view_list),
                            contentDescription = stringResource(R.string.berkas_view_title),
                            modifier = Modifier.size(20.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    DropdownMenu(expanded = viewMenu, onDismissRequest = { viewMenu = false }) {
                        HomeViewPanel(
                            grid = vm.homeGrid,
                            sort = tree.sort,
                            desc = tree.desc,
                            onGrid = { vm.selectHomeGrid(it) },
                            onSort = { vm.setSort(it) },
                            onDesc = { vm.toggleDesc() },
                        )
                    }
                }
                IconButton(
                    modifier = Modifier.size(36.dp),
                    onClick = {
                        if (searchOpen) {
                            vm.onSearch("")
                            focus.clearFocus()
                            searchOpen = false
                        } else {
                            searchOpen = true
                            focusTick++
                        }
                    },
                ) {
                    Icon(
                        painter = painterResource(if (searchOpen) R.drawable.ic_close else R.drawable.ic_search),
                        contentDescription = stringResource(
                            if (searchOpen) R.string.compose_search_close else R.string.compose_search_open,
                        ),
                        modifier = Modifier.size(20.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.size(4.dp))
            }
            AnimatedVisibility(visible = searchOpen) {
                Column {
                    CompactField(
                        value = vm.searchText,
                        onValueChange = { vm.onSearch(it) },
                        placeholder = stringResource(R.string.search_hint),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 12.dp, end = 12.dp, bottom = 4.dp)
                            .focusRequester(requester)
                            .onFocusChanged { fieldFocused = it.isFocused },
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
                    )
                    // chip jenis (v0.35.8): pindah ke mode cari, seperti tab Berkas; pilih cepat per jenis dari file yang terlihat
                    if (FileKind.values().any { (tree.kindCounts[it] ?: 0) > 0 }) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState())
                                .padding(start = 12.dp, end = 12.dp, bottom = 6.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            for (kind in FileKind.values()) {
                                val n = tree.kindCounts[kind] ?: 0
                                if (n > 0) {
                                    FilterChip(
                                        selected = kind in tree.kindAllSelected,
                                        onClick = { vm.selectKind(kind) },
                                        label = { Text(stringResource(R.string.kind_chip_fmt, stringResource(kindLabel(kind)), n)) },
                                    )
                                }
                            }
                        }
                    }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    modifier = Modifier.clickable { vm.toggleAll() }.padding(end = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TriStateCheckbox(state = checkState(tree.allState), onClick = { vm.toggleAll() })
                    Text(
                        text = stringResource(R.string.select_all),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
                Spacer(Modifier.weight(1f))
                // ikon chip (v0.35.8): chip "< 50 MB" dan "Belum utuh" dipindah ke popup; ikon hanya ada kalau ada isinya
                val showSmall = tree.smallCount > 0 && tree.bigVisibleCount > 0
                val showTodo = tree.doneVisibleCount > 0 && tree.todoCount > 0
                val showPart = tree.partCount > 0
                // v0.35.63: di dalam folder (tidak sedang cari) chip "< 50 MB" dan "Sebagian" punya mode kedua: hanya folder ini
                val inFolder = !tree.searching && tree.path.isNotEmpty()
                val showSmallF = inFolder && tree.smallFolderCount > 0 && tree.bigFolderCount > 0
                val showPartF = inFolder && tree.partFolderCount > 0
                if (showSmall || showTodo || showPart || showSmallF || showPartF) {
                    Box {
                        IconButton(modifier = Modifier.size(36.dp), onClick = { quick = true }) {
                            BadgedBox(
                                badge = {
                                    if (tree.smallOnlySelected || tree.todoOnlySelected || tree.partOnlySelected ||
                                        (inFolder && (tree.smallFolderOnlySelected || tree.partFolderOnlySelected))
                                    ) {
                                        Badge()
                                    }
                                },
                            ) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_memory),
                                    contentDescription = stringResource(R.string.quick_title),
                                    modifier = Modifier.size(22.dp),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        // menutup hanya lewat ketuk di luar popup (seperti popup tampilan di Berkas); pilihan langsung berlaku
                        DropdownMenu(expanded = quick, onDismissRequest = { quick = false }) {
                            Column(modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)) {
                                Text(
                                    text = stringResource(R.string.quick_title),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(start = 8.dp, top = 8.dp, bottom = 4.dp),
                                )
                                // seluruh link (di akar: satu-satunya cakupan, sama seperti sebelum v0.35.63)
                                if (inFolder && (showSmall || showPart)) ViewTitle(R.string.quick_scope_link)
                                Row {
                                    if (showSmall) {
                                        QuickCell(stringResource(R.string.size_chip_small_fmt, tree.smallCount), tree.smallOnlySelected) { vm.selectSmall() }
                                    }
                                    if (showTodo && !inFolder) {
                                        QuickCell(stringResource(R.string.todo_chip_fmt, tree.todoCount), tree.todoOnlySelected) { vm.selectTodo() }
                                    }
                                }
                                if (showPart) {
                                    Row {
                                        QuickCell(stringResource(R.string.part_chip_fmt, tree.partCount), tree.partOnlySelected) { vm.selectPart() }
                                    }
                                }
                                // hanya folder yang sedang dibuka ("Belum utuh" memang berlaku untuk yang terlihat)
                                if (inFolder && (showSmallF || showTodo || showPartF)) {
                                    ViewTitle(R.string.quick_scope_folder)
                                    Row {
                                        if (showSmallF) {
                                            QuickCell(stringResource(R.string.size_chip_small_fmt, tree.smallFolderCount), tree.smallFolderOnlySelected) { vm.selectSmall(folderOnly = true) }
                                        }
                                        if (showTodo) {
                                            QuickCell(stringResource(R.string.todo_chip_fmt, tree.todoCount), tree.todoOnlySelected) { vm.selectTodo() }
                                        }
                                    }
                                    if (showPartF) {
                                        Row {
                                            QuickCell(stringResource(R.string.part_chip_fmt, tree.partFolderCount), tree.partFolderOnlySelected) { vm.selectPart(folderOnly = true) }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** v0.36.683: daftar hasil Cek tidak lengkap wajib terlihat, bukan hanya hidup di debug extractor. */
@Composable
private fun WarningLines(warnings: List<ShareInfo.Warning>) {
    if (warnings.isEmpty()) return
    Column(modifier = Modifier.padding(top = 4.dp, bottom = 2.dp)) {
        Text(
            text = stringResource(R.string.share_warn_title),
            style = MaterialTheme.typography.bodySmall,
            color = Cyber.Warn,
        )
        for (w in warnings) {
            val line = when (w.kind) {
                ShareInfo.Warning.Kind.TRUNCATED ->
                    if (w.count > 0) stringResource(R.string.share_warn_truncated_fmt, w.count)
                    else stringResource(R.string.share_warn_truncated)
                ShareInfo.Warning.Kind.FOLDER_FAILED -> stringResource(R.string.share_warn_folder_failed_fmt, w.count)
                ShareInfo.Warning.Kind.SKIPPED -> stringResource(R.string.share_warn_skipped_fmt, w.count)
                ShareInfo.Warning.Kind.BLOCKED -> stringResource(R.string.share_warn_blocked_fmt, w.count)
                ShareInfo.Warning.Kind.NO_LINK -> stringResource(R.string.share_warn_no_link_fmt, w.count)
                ShareInfo.Warning.Kind.NATIVE -> stringResource(R.string.share_warn_native_fmt, w.count)
            }
            Text(text = line, style = MaterialTheme.typography.bodySmall, color = Cyber.Warn)
        }
    }
}

/** Popup ikon tampilan (gaya tab Berkas): Jenis tampilan (Daftar, Grid) dan Urutan (Asli, Nama, Ukuran, Menurun). */
@Composable
private fun HomeViewPanel(
    grid: Boolean,
    sort: HomeSort,
    desc: Boolean,
    onGrid: (Boolean) -> Unit,
    onSort: (HomeSort) -> Unit,
    onDesc: () -> Unit,
) {
    Column(modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)) {
        ViewTitle(R.string.berkas_view_title)
        Row {
            ViewCell(R.drawable.ic_view_list, R.string.berkas_opt_list, !grid) { onGrid(false) }
            ViewCell(R.drawable.ic_grid_view, R.string.berkas_opt_grid, grid) { onGrid(true) }
        }
        ViewTitle(R.string.berkas_sort_title)
        Row {
            ViewCell(null, R.string.home_sort_orig, sort == HomeSort.ASLI) { onSort(HomeSort.ASLI) }
            ViewCell(null, R.string.berkas_sort_name, sort == HomeSort.NAMA) { onSort(HomeSort.NAMA) }
            ViewCell(null, R.string.berkas_sort_size, sort == HomeSort.UKURAN) { onSort(HomeSort.UKURAN) }
            ViewCell(null, R.string.berkas_sort_desc, desc, onDesc)
        }
    }
}

@Composable
private fun ViewTitle(@StringRes label: Int) {
    Text(
        text = stringResource(label),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 8.dp, top = 8.dp, bottom = 4.dp),
    )
}

/** Satu pilihan di popup tampilan: ikon (opsional) di atas, label di bawah, garis bawah berwarna kalau aktif. */
@Composable
private fun ViewCell(@DrawableRes icon: Int?, @StringRes label: Int, on: Boolean, onClick: () -> Unit) {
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

/** Satu pilihan di popup Pilih cepat: label di atas, garis bawah berwarna kalau aktif (gaya sel popup di tab Berkas). */
@Composable
private fun QuickCell(label: String, on: Boolean, onClick: () -> Unit) {
    val tint = if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
    Column(
        modifier = Modifier.width(104.dp).clip(RoundedCornerShape(8.dp)).clickable(onClick = onClick).padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(text = label, style = MaterialTheme.typography.labelMedium, color = tint, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.size(4.dp))
        Box(modifier = Modifier.size(28.dp, 3.dp).background(if (on) tint else Color.Transparent))
    }
}

/**
 * Catatan v0.31.2: file terpilih yang di atas ambang batas akun gratis TeraBox, dengan perkiraan waktu dari ukuran
 * (bukan dari kecepatan yang belum ada). Teksnya sengaja "kemungkinan": ambangnya hipotesis (lihat [Bandwidth]).
 */
@Composable
private fun LimitLine(tree: TreeUi, onDrop: () -> Unit) {
    if (tree.limitedCount <= 0) return
    val ctx = LocalContext.current
    val eta = formatEta(ctx, tree.limitedBytes / Bandwidth.LIMITED_BPS)
    Text(
        text = stringResource(R.string.limit_cek, tree.limitedCount, formatSize(tree.limitedBytes), eta),
        style = MaterialTheme.typography.bodySmall,
        color = Cyber.Warn,
        modifier = Modifier.padding(top = 2.dp, bottom = 2.dp),
    )
    // v0.35.6: satu ketukan melepas file yang di atas ambang dari centangan
    Text(
        text = stringResource(R.string.limit_drop),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.clickable(onClick = onDrop).padding(vertical = 4.dp),
    )
}

/**
 * Chip status zip/folder di bawah ringkasan terpilih (v0.31.1), tampil sendiri setelah Cek link. Teksnya sengaja
 * jujur: cocok berarti nama dan ukuran sama, bukan isi file dijamin benar.
 */
@Composable
private fun ScanLine(scan: ScanUi) {
    val primary = MaterialTheme.colorScheme.primary
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    var note = false
    val chip: Triple<String, Color, Boolean>? = when (scan) {
        is ScanUi.None -> null
        is ScanUi.Busy -> Triple(stringResource(R.string.scan_busy), muted, false)
        is ScanUi.Writing -> Triple(stringResource(R.string.scan_zip_writing), Cyber.Warn, true)
        is ScanUi.Zip -> when (scan.kind) {
            ZipKind.COMPLETE -> {
                note = true
                Triple(stringResource(R.string.scan_zip_complete, scan.total), primary, true)
            }
            ZipKind.PARTIAL -> Triple(stringResource(R.string.scan_zip_partial, scan.matched, scan.total), Cyber.Warn, true)
            ZipKind.UNFINISHED -> Triple(stringResource(R.string.scan_zip_unfinished), Cyber.Warn, true)
            ZipKind.UNREADABLE -> Triple(stringResource(R.string.scan_zip_unreadable), muted, false)
        }
        is ScanUi.Folder -> when {
            scan.total > 0 && scan.done == scan.total -> {
                note = true
                Triple(stringResource(R.string.scan_folder_all, scan.total), primary, true)
            }
            !scan.started -> Triple(stringResource(R.string.scan_folder_none), muted, false)
            scan.part > 0 -> Triple(stringResource(R.string.scan_folder_some_part, scan.done, scan.total, scan.part), Cyber.Warn, true)
            else -> Triple(stringResource(R.string.scan_folder_some, scan.done, scan.total), primary, true)
        }
    }
    if (chip == null) return
    Column(modifier = Modifier.padding(top = 4.dp, bottom = 4.dp)) {
        Pill(chip.first, chip.second, chip.third)
        if (note) {
            Text(
                text = stringResource(R.string.scan_match_note),
                style = MaterialTheme.typography.bodySmall,
                color = muted,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
    }
}

/** Label kecil berbentuk pil: [filled] = berlatar tipis (status ada), tidak = hanya garis (status kosong atau netral). */
@Composable
private fun Pill(text: String, color: Color, filled: Boolean) {
    val shape = RoundedCornerShape(50)
    Text(
        text = text,
        style = MaterialTheme.typography.labelSmall,
        color = color,
        maxLines = 1,
        modifier = Modifier
            .clip(shape)
            .background(if (filled) color.copy(alpha = 0.16f) else Color.Transparent)
            .border(1.dp, color.copy(alpha = 0.55f), shape)
            .padding(horizontal = 8.dp, vertical = 1.dp),
    )
}
