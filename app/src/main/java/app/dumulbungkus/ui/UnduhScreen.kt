package app.dumulbungkus.ui

import android.content.ClipboardManager
import android.net.Uri
import android.text.format.DateUtils
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.documentfile.provider.DocumentFile
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedIconButton
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.dumulbungkus.download.Bandwidth
import app.dumulbungkus.ui.CHECK_ALL
import app.dumulbungkus.ui.CHECK_SOME
import app.dumulbungkus.download.DownloadHub
import app.dumulbungkus.extract.Sources
import app.dumulbungkus.download.DownloadUi
import app.dumulbungkus.media.FileKind
import app.dumulbungkus.media.PlayMode
import app.dumulbungkus.download.FileState
import app.dumulbungkus.storage.History
import app.dumulbungkus.ui.HomeSort
import app.dumulbungkus.extract.LinkFinder
import app.dumulbungkus.ui.MainViewModel
import app.dumulbungkus.download.NameClash
import app.dumulbungkus.download.NameClashSetting
import app.dumulbungkus.storage.Prefs
import app.dumulbungkus.R
import app.dumulbungkus.download.ScanUi
import app.dumulbungkus.ui.Row as TreeRow
import app.dumulbungkus.ui.TreeUi
import app.dumulbungkus.download.ZipKind
import app.dumulbungkus.ui.formatEta
import app.dumulbungkus.ui.formatSize
import app.dumulbungkus.ui.formatSizePartial
import kotlinx.coroutines.delay
import coil.compose.AsyncImage

/**
 * Layar Unduh versi Compose (Fase 1): status login, kolom link, Tempel, Cek, galat, ringkasan hasil, dan daftar file
 * (v0.35.9: baris bergaya tab Berkas, yaitu ikon jenis, nama, subjudul ukuran dan status; folder di atas dan dimasuki
 * lewat ketuk, baris ".." atau tombol Kembali untuk naik; file dengan thumbnail, checkbox tri-state, Pilih semua untuk isi folder
 * yang sedang dibuka, jumlah dan ukuran terpilih; v0.35.10: tampilan Daftar atau Grid dan urutan lewat ikon di kartu ringkasan,
 * pilihannya diingat antar sesi),
 * kolom cari dan chip jenis (menempel di atas saat daftar digulir), tombol Download dengan Opsi (bottom sheet), serta
 * Riwayat link, dan tawaran link dari clipboard (link dari menu Bagikan ditangani [ComposeHostActivity]).
 *
 * Ini tab Beranda (Fase 1b-1). Progres unduhan, hasil, Coba ulang, dan Lanjutkan dari zip lama pindah ke
 * [AntreanScreen]. Selama ada unduhan berjalan, Beranda tetap bisa dilihat tapi Opsi dan Download dinonaktifkan
 * dengan keterangan yang membuka Antrean ([onOpenAntrean]); kolom link dan Cek tetap terkunci.
 * Status gulir daftar ([listState]) dipegang tab induk, jadi tidak hilang waktu pindah ke tab lain.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun UnduhScreen(
    vm: MainViewModel,
    listState: LazyListState,
    showHistory: Boolean,
    onHistoryDismiss: () -> Unit,
    onDownload: () -> Unit,
    onOpenAntrean: () -> Unit,
    modifier: Modifier = Modifier,
    onRelogin: () -> Unit = {},
) {
    val ctx = LocalContext.current
    val chk by vm.check.collectAsStateWithLifecycle()
    val tree by vm.tree.collectAsStateWithLifecycle()
    // sengaja di-remember: fungsi yang sama tiap recompose + data baris yang stabil = baris tak berubah dilewati
    val onRowClick = remember(vm) { { row: TreeRow -> vm.onRowClick(row) } }
    val onRowCheck = remember(vm) { { row: TreeRow -> vm.onCheck(row) } }
    val onRowPlay = remember(vm) { { row: TreeRow, mode: PlayMode -> vm.playExternal(row, mode) } }
    val running by DownloadHub.anyRunning.collectAsStateWithLifecycle() // v0.35.72: tidak lagi lewat pintu lama
    val scan by vm.scan.collectAsStateWithLifecycle()
    // chip per file hanya kalau di folder tujuan sudah ada yang utuh atau sebagian (kalau tidak, semua baris "Belum" = bising)
    val fileStates = (scan as? ScanUi.Folder)?.takeIf { it.started }?.states
    // pindai zip/folder saat layar tampil, dan lagi tiap unduhan mulai atau selesai, antrean berubah, atau catatan
    // unduhan berubah (v0.35.30: juga selagi unduhan jalan; zip yang sedang dipakai diberi label, tidak dibaca)
    val actives by DownloadHub.activeItems.collectAsStateWithLifecycle()
    val queuedCount by DownloadHub.queue.collectAsStateWithLifecycle()
    LaunchedEffect(running, actives.values.map { it.id }, queuedCount.size, vm.sessionsRev) {
        vm.rescan()
    }
    var emptyError by rememberSaveable { mutableStateOf(false) }
    var showOptions by rememberSaveable { mutableStateOf(false) }

    val doCheck: () -> Unit = {
        val url = vm.linkText.trim()
        if (url.isEmpty()) {
            emptyError = true
        } else {
            emptyError = false
            vm.check(url)
        }
    }
    val doPaste: () -> Unit = {
        val clip = ctx.getSystemService(ClipboardManager::class.java).primaryClip
        val text = clip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(ctx)?.toString()?.trim()
        if (text.isNullOrEmpty()) {
            Toast.makeText(ctx, R.string.paste_empty, Toast.LENGTH_SHORT).show()
        } else {
            vm.linkText = LinkFinder.findAny(text) ?: text
            emptyError = false
        }
    }

    // link dari Riwayat atau tawaran clipboard: isi kolom lalu langsung Cek
    val useLink: (String) -> Unit = { link ->
        if (vm.useLink(link)) {
            emptyError = false
        } else {
            Toast.makeText(ctx, R.string.busy_check, Toast.LENGTH_SHORT).show()
        }
    }
    // pesan "link kosong" hanya selama kolomnya memang masih kosong
    val showEmptyError = emptyError && vm.linkText.isBlank()

    // Kembali saat ada file tercentang (mis. semua otomatis tercentang setelah Cek) = batal pilih semua, bukan keluar app.
    // Didaftarkan SEBELUM handler naik-folder di bawah, jadi di dalam sub-folder Kembali tetap naik dulu
    BackHandler(enabled = tree.selectedCount > 0) { vm.clearSelection() }

    // v0.35.9: Kembali di dalam sub-folder = naik satu tingkat (didaftarkan di sini, jadi menang atas Kembali tab induk)
    BackHandler(enabled = tree.path.isNotEmpty() && !tree.searching) { vm.goUp() }

    val offer = vm.clipOffer?.takeIf { it != vm.linkText.trim() && !chk.loading }
    // needsWeb: galat ditahan, halaman web sedang/akan dibuka; baru tampil kalau halaman web ditutup tanpa hasil
    val error = chk.error?.takeIf { !chk.needsWeb }
    // jumlah item sebelum toolbar yang menempel: spacer, tawaran clipboard, kolom link, galat
    val toolbarIndex = 2 + (if (offer != null) 1 else 0) + (if (error != null) 1 else 0)
    // masuk atau keluar folder: kalau daftar sedang digulir melewati toolbar, balik ke baris pertama folder itu
    // (dikunci ke path yang pernah ditampilkan, jadi kembali dari tab lain tidak menggeser posisi gulir)
    var shownPath by remember { mutableStateOf(tree.path) }
    LaunchedEffect(tree.path) {
        if (tree.path == shownPath) return@LaunchedEffect
        shownPath = tree.path
        if (listState.firstVisibleItemIndex >= toolbarIndex) listState.scrollToItem(toolbarIndex)
    }

    // v0.35.10: mode Grid menaruh tiga sel per item daftar (LazyColumn tetap satu, supaya toolbar tetap menempel); null = sel ".."
    val grid = vm.homeGrid
    val showUp = tree.path.isNotEmpty() && !tree.searching
    val gridCols = gridColumns()
    val gridChunks = remember(tree.rows, grid, showUp, gridCols) {
        if (!grid) emptyList() else ((if (showUp) listOf<TreeRow?>(null) else emptyList<TreeRow?>()) + tree.rows).chunked(gridCols)
    }

    Column(modifier = modifier) {
        LazyColumn(
            state = listState,
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 16.dp),
        ) {
            item { Spacer(Modifier.height(16.dp)) }
            if (offer != null) {
                headerItem { ClipOfferCard(link = offer, onUse = { useLink(offer) }, onDismiss = { vm.clipOffer = null }) }
            }
            headerItem {
                Column {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        CompactField(
                            value = vm.linkText,
                            onValueChange = {
                                vm.linkText = it
                                emptyError = false
                            },
                            placeholder = stringResource(R.string.link_hint),
                            modifier = Modifier.weight(1f),
                            isError = showEmptyError,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
                            keyboardActions = KeyboardActions(onGo = { doCheck() }),
                            // kolom kosong: ikon Tempel; ada teks: ikon Hapus (bergantian, tempat sama)
                            trailingIcon = {
                                if (vm.linkText.isEmpty()) {
                                    IconButton(onClick = doPaste, modifier = Modifier.size(36.dp)) {
                                        Icon(
                                            painter = painterResource(R.drawable.ic_paste),
                                            contentDescription = stringResource(R.string.btn_paste),
                                            modifier = Modifier.size(20.dp),
                                        )
                                    }
                                } else {
                                    IconButton(onClick = { vm.linkText = "" }, modifier = Modifier.size(36.dp)) {
                                        Icon(
                                            painter = painterResource(R.drawable.ic_delete),
                                            contentDescription = stringResource(R.string.link_clear),
                                            modifier = Modifier.size(20.dp),
                                        )
                                    }
                                }
                            },
                        )
                        // Cek: ikon rantai di luar kolom, aktif hanya kalau ada teks dan tidak sedang Cek
                        FilledIconButton(
                            enabled = vm.linkText.isNotBlank() && !chk.loading,
                            onClick = doCheck,
                            modifier = Modifier.size(FIELD_HEIGHT),
                        ) {
                            if (chk.loading) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onPrimary,
                                )
                            } else {
                                Icon(
                                    painter = painterResource(R.drawable.ic_link),
                                    contentDescription = stringResource(R.string.btn_check),
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                    }
                    if (showEmptyError) {
                        Text(
                            text = stringResource(R.string.err_empty_link),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(start = 16.dp, top = 4.dp),
                        )
                    }
                    // Cek yang lama (folder Drive besar): tunjukkan sedang apa, supaya tidak terlihat macet
                    val checkProgress by vm.checkProgress.collectAsStateWithLifecycle()
                    if (chk.loading && checkProgress.isNotEmpty()) {
                        Text(
                            text = checkProgress,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(start = 16.dp, top = 4.dp),
                        )
                    }
                }
            }

            if (error != null) {
                headerItem {
                    ErrorCard(
                        message = error,
                        detail = chk.detail,
                        onRelogin = if (chk.relogin) {
                            { vm.reloginFor = null; onRelogin() }
                        } else {
                            null
                        },
                    )
                }
            }

            // ringkasan terpilih, Pilih semua, chip jenis, dan kolom cari menempel di atas saat daftar digulir
            if (chk.info != null) {
                stickyHeader(key = "toolbar") { ResultHeader(vm = vm, tree = tree, title = chk.info?.title.orEmpty(), scan = scan) }
            }

            // daftar isi folder yang sedang dibuka: folder di atas, lalu file; ketuk folder = masuk, ".." = naik
            if (grid) {
                items(gridChunks, key = { it.first()?.id ?: ".." }, contentType = { 2 }) { chunk ->
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(bottom = 14.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        for (cell in chunk) {
                            Box(modifier = Modifier.weight(1f)) {
                                if (cell == null) {
                                    HomeUpCell(onClick = { vm.goUp() })
                                } else {
                                    TreeCellItem(
                                        row = cell,
                                        onClick = onRowClick,
                                        onCheck = onRowCheck,
                                        state = if (cell.isFolder) null else fileStates?.get(cell.key),
                                    )
                                }
                            }
                        }
                        repeat(gridCols - chunk.size) { Spacer(modifier = Modifier.weight(1f)) }
                    }
                }
            } else {
                if (showUp) item(key = "..") { HomeUpRow(onClick = { vm.goUp() }) }
                items(tree.rows, key = { it.id }, contentType = { if (it.isFolder) 0 else 1 }) { row ->
                    TreeRowItem(
                        row = row,
                        onClick = onRowClick,
                        onCheck = onRowCheck,
                        onPlay = onRowPlay,
                        state = if (row.isFolder) null else fileStates?.get(row.key),
                    )
                }
            }
            item { Spacer(Modifier.height(16.dp)) }
        }
        // v0.35.62: Opsi dan Download tampil sejak sebelum Cek link supaya Opsi gampang diutak-atik; Download abu-abu
        // (nonaktif) sampai ada file terpilih
        DownloadBar(
            count = tree.selectedCount,
            bytes = tree.selectedBytes,
            hasUnknown = tree.selectedUnknown > 0,
            hasLink = chk.info != null,
            enabled = chk.info != null && !chk.loading && tree.selectedCount > 0,
            running = running,
            onOptions = { showOptions = true },
            onDownload = onDownload,
            onOpenAntrean = onOpenAntrean,
        )
    }
    if (showOptions) {
        OptionsSheet(onDismiss = {
            showOptions = false
            vm.rescan() // mode zip/folder, struktur folder, atau folder tujuan bisa berubah di Opsi
        })
    }
    // dibuka dari ikon Riwayat di pill top bar (ComposeHostActivity); keadaannya dipegang di sana
    if (showHistory) {
        HistoryDialog(
            onDismiss = onHistoryDismiss,
            onPick = { link ->
                onHistoryDismiss()
                useLink(link)
            },
        )
    }
}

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
private fun ResultHeader(vm: MainViewModel, tree: TreeUi, title: String, scan: ScanUi) {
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
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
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

private val FIELD_HEIGHT = 44.dp

/** Kolom teks outline ringkas (tinggi 44dp, hint sebagai placeholder) supaya hasil Cek dapat ruang lebih. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CompactField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    isError: Boolean = false,
    trailingIcon: (@Composable () -> Unit)? = null,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
) {
    val interaction = remember { MutableInteractionSource() }
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier.height(FIELD_HEIGHT),
        enabled = enabled,
        singleLine = true,
        textStyle = MaterialTheme.typography.bodyMedium.copy(color = MaterialTheme.colorScheme.onSurface),
        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
        keyboardOptions = keyboardOptions,
        keyboardActions = keyboardActions,
        interactionSource = interaction,
        decorationBox = { inner ->
            OutlinedTextFieldDefaults.DecorationBox(
                value = value,
                innerTextField = inner,
                enabled = enabled,
                singleLine = true,
                visualTransformation = VisualTransformation.None,
                interactionSource = interaction,
                isError = isError,
                placeholder = { Text(placeholder, style = MaterialTheme.typography.bodyMedium) },
                trailingIcon = trailingIcon,
                contentPadding = OutlinedTextFieldDefaults.contentPadding(start = 12.dp, top = 0.dp, end = 4.dp, bottom = 0.dp),
            )
        },
    )
}

/** Satu item di bagian atas daftar, dengan jarak 12dp ke bawah (baris file sendiri dibuat rapat). */
private fun LazyListScope.headerItem(content: @Composable () -> Unit) {
    item { Box(Modifier.padding(bottom = 12.dp)) { content() } }
}

private fun checkState(check: Int): ToggleableState = when (check) {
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
private fun HomeTile(row: TreeRow, iconSize: Int) {
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Icon(
            painter = painterResource(iconForRow(row)),
            contentDescription = null,
            tint = if (row.isFolder) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(iconSize.dp),
        )
        if (!row.isFolder && row.thumb.isNotEmpty()) {
            AsyncImage(
                model = row.thumb,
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
private fun TreeRowItem(
    row: TreeRow,
    onClick: (TreeRow) -> Unit,
    onCheck: (TreeRow) -> Unit,
    state: FileState? = null,
    onPlay: ((TreeRow, PlayMode) -> Unit)? = null,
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
            HomeTile(row, iconSize = if (row.isFolder) 36 else 30)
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
private fun HomeUpRow(onClick: () -> Unit) {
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
private fun TreeCellItem(row: TreeRow, onClick: (TreeRow) -> Unit, onCheck: (TreeRow) -> Unit, state: FileState? = null) {
    val subtitle = rowSubtitle(row, state)
    Column(modifier = Modifier.fillMaxWidth().clickable { onClick(row) }) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant),
        ) {
            HomeTile(row, iconSize = if (row.isFolder) 56 else 40)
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
private fun HomeUpCell(onClick: () -> Unit) {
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

/**
 * Palang bawah: Opsi (bottom sheet) dan tombol Download dengan jumlah dan ukuran file terpilih. Selama ada unduhan
 * berjalan ([running]) muncul keterangan yang membuka Antrean; Download tetap bisa ditekan dan masuk antrean (v0.35.14).
 */
@Composable
private fun DownloadBar(
    count: Int,
    bytes: Long,
    hasUnknown: Boolean,
    hasLink: Boolean,
    enabled: Boolean,
    running: Boolean,
    onOptions: () -> Unit,
    onDownload: () -> Unit,
    onOpenAntrean: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surface)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (running) {
            Text(
                text = stringResource(R.string.home_running_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.clickable(onClick = onOpenAntrean),
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedIconButton(onClick = onOptions) {
                Icon(
                    painter = painterResource(R.drawable.ic_tune),
                    contentDescription = stringResource(R.string.compose_btn_options),
                )
            }
            Button(enabled = enabled, onClick = onDownload, modifier = Modifier.weight(1f)) {
                Text(
                    text = when {
                        !hasLink -> stringResource(R.string.compose_btn_download_nolink)
                        count > 0 -> stringResource(R.string.compose_btn_download_sel, count, formatSizePartial(bytes, hasUnknown))
                        else -> stringResource(R.string.compose_btn_download_none)
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/**
 * Opsi unduhan di bottom sheet. Nilainya langsung disimpan ke [Prefs] (sumber yang sama dengan UI lama), jadi
 * tidak ada tombol Simpan. Hanya bisa dibuka saat tidak ada unduhan berjalan.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun OptionsSheet(onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    var keep by remember { mutableStateOf(Prefs.keepFolders(ctx)) }
    var smallFirst by remember { mutableStateOf(Prefs.smallFirst(ctx)) }
    var autoMp4 by remember { mutableStateOf(Prefs.autoMp4(ctx)) }
    var clash by remember { mutableStateOf(NameClashSetting.chosen(ctx)) }
    var toFolder by remember { mutableStateOf(Prefs.toFolder(ctx)) }
    var askZip by remember { mutableStateOf(Prefs.askZipLocation(ctx)) }
    var askFolder by remember { mutableStateOf(Prefs.askFolderLocation(ctx)) }
    var wifi by remember { mutableStateOf(Prefs.wifiOnly(ctx)) }
    var autoDelete by remember { mutableStateOf(Prefs.autoDeleteOldZip(ctx)) }
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = MaterialTheme.colorScheme.surface) {
        // digulir: baris Wi-Fi dan Hapus zip lama ada paling bawah dan terpotong di layar kecil kalau kolom tidak bisa digulir
        Column(modifier = Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).navigationBarsPadding().padding(bottom = 16.dp)) {
            Text(
                text = stringResource(R.string.compose_options_title),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(bottom = 8.dp),
            )
            OptionRow(R.string.keep_folders, keep) {
                keep = it
                Prefs.setKeepFolders(ctx, it)
            }
            OptionRow(R.string.small_first, smallFirst) {
                smallFirst = it
                Prefs.setSmallFirst(ctx, it)
            }
            OptionRow(R.string.to_folder, toFolder) {
                toFolder = it
                Prefs.setToFolder(ctx, it)
            }
            // v0.35.62: tanya folder tiap kali (mode folder), setara "Tanya lokasi zip tiap kali" di mode zip
            if (toFolder) {
                OptionRow(R.string.ask_folder_location, askFolder) {
                    askFolder = it
                    Prefs.setAskFolderLocation(ctx, it)
                }
                OptionRow(R.string.auto_mp4, autoMp4) {
                    autoMp4 = it
                    Prefs.setAutoMp4(ctx, it)
                }
                // v0.36.124: file hasil unduhan bernama sama dengan file lain yang isinya beda
                Text(
                    text = stringResource(R.string.clash_title),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(top = 8.dp),
                )
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    NameClash.values().forEach { c ->
                        FilterChip(
                            selected = clash == c,
                            onClick = {
                                clash = c
                                NameClashSetting.choose(ctx, c)
                            },
                            label = { Text(stringResource(clashLabel(c))) },
                        )
                    }
                }
                Text(
                    text = stringResource(clashHelp(clash)),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 8.dp),
                )
            }
            // folder tujuan yang diingat: Download berikutnya langsung ke sana; Ganti folder = tanya pemilih lagi
            var savedFolder by remember { mutableStateOf(Prefs.lastFolder(ctx)) }
            val shownFolder = savedFolder
            if (toFolder && !askFolder && shownFolder != null) {
                val folderName = remember(shownFolder) {
                    val n: String? = try {
                        DocumentFile.fromTreeUri(ctx, Uri.parse(shownFolder))?.name
                    } catch (_: Exception) {
                        null
                    }
                    n ?: shownFolder
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = stringResource(R.string.folder_saved_label, folderName),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f).padding(end = 12.dp),
                    )
                    TextButton(onClick = {
                        Prefs.setLastFolder(ctx, null)
                        savedFolder = null
                    }) { Text(stringResource(R.string.folder_change)) }
                }
            }
            // folder zip yang diingat (mode zip): Download berikutnya langsung membuat zip di sana
            if (!toFolder) {
                OptionRow(R.string.ask_zip_location, askZip) {
                    askZip = it
                    Prefs.setAskZipLocation(ctx, it)
                }
                var savedZip by remember { mutableStateOf(Prefs.zipFolder(ctx)) }
                val shownZip = savedZip
                if (!askZip && shownZip != null) {
                    val zipFolderName = remember(shownZip) {
                        val n: String? = try {
                            DocumentFile.fromTreeUri(ctx, Uri.parse(shownZip))?.name
                        } catch (_: Exception) {
                            null
                        }
                        n ?: shownZip
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = stringResource(R.string.zip_folder_label, zipFolderName),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f).padding(end = 12.dp),
                        )
                        TextButton(onClick = {
                            Prefs.setZipFolder(ctx, null)
                            savedZip = null
                        }) { Text(stringResource(R.string.folder_change)) }
                    }
                }
            }
            OptionRow(R.string.wifi_only, wifi) {
                wifi = it
                Prefs.setWifiOnly(ctx, it)
            }
            OptionRow(R.string.auto_delete_old, autoDelete) {
                autoDelete = it
                Prefs.setAutoDeleteOldZip(ctx, it)
            }
        }
    }
}

/** Satu baris opsi: seluruh baris bisa diketuk (bukan hanya saklarnya). */
@StringRes
private fun clashLabel(c: NameClash): Int = when (c) {
    NameClash.AUTO -> R.string.clash_auto
    NameClash.RENAME -> R.string.clash_rename
    NameClash.OVERWRITE -> R.string.clash_overwrite
    NameClash.SKIP -> R.string.clash_skip
    NameClash.ASK -> R.string.clash_ask
}

@StringRes
private fun clashHelp(c: NameClash): Int = when (c) {
    NameClash.AUTO -> R.string.clash_help_auto
    NameClash.RENAME -> R.string.clash_help_rename
    NameClash.OVERWRITE -> R.string.clash_help_overwrite
    NameClash.SKIP -> R.string.clash_help_skip
    NameClash.ASK -> R.string.clash_help_ask
}

@Composable
private fun OptionRow(@StringRes label: Int, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .toggleable(value = checked, role = Role.Switch, onValueChange = onChange),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = stringResource(label),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f).padding(end = 12.dp),
        )
        Switch(checked = checked, onCheckedChange = null)
    }
}

/** Tawaran memakai link (TeraBox, Google Drive, atau Pixeldrain) yang baru disalin. Tetap tampil sampai dipakai atau diabaikan. */
@Composable
private fun ClipOfferCard(link: String, onUse: () -> Unit, onDismiss: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f).padding(vertical = 8.dp)) {
                Text(
                    text = stringResource(R.string.clip_found, Sources.byId(Sources.idOf(link))?.label ?: "TeraBox"),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = link,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            TextButton(onClick = onUse) { Text(stringResource(R.string.clip_use)) }
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.clip_dismiss)) }
        }
    }
}

/** Link yang pernah berhasil di-Cek: ketuk untuk Cek lagi, tahan untuk hapus satu, atau Hapus semua. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun HistoryDialog(onDismiss: () -> Unit, onPick: (String) -> Unit) {
    val ctx = LocalContext.current
    var list by remember { mutableStateOf(History.load(ctx)) }
    var confirmClear by rememberSaveable { mutableStateOf(false) }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            text = { Text(stringResource(R.string.history_clear_confirm)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        History.clear(ctx)
                        list = emptyList()
                        confirmClear = false
                    },
                ) { Text(stringResource(R.string.history_clear)) }
            },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text(stringResource(R.string.btn_cancel)) } },
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.history_title)) },
        text = {
            if (list.isEmpty()) {
                Text(stringResource(R.string.history_empty))
            } else {
                LazyColumn(modifier = Modifier.heightIn(max = (androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp * 0.5f).coerceIn(120f, 360f).dp)) {
                    items(list, key = { it.link }) { h ->
                        val ago = remember(h.time) {
                            DateUtils.getRelativeTimeSpanString(h.time, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS)
                        }
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .combinedClickable(
                                    onClick = { onPick(h.link) },
                                    onLongClick = {
                                        History.remove(ctx, h.link)
                                        list = list.filter { it.link != h.link }
                                    },
                                )
                                .padding(vertical = 10.dp),
                        ) {
                            Text(
                                text = h.title.ifEmpty { h.link },
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = stringResource(R.string.history_meta, h.fileCount, formatSize(h.totalBytes), ago),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.btn_cancel)) } },
        dismissButton = if (list.isNotEmpty()) {
            { TextButton(onClick = { confirmClear = true }) { Text(stringResource(R.string.history_clear)) } }
        } else {
            null
        },
    )
}
