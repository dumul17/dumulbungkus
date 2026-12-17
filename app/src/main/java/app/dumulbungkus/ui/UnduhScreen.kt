package app.dumulbungkus.ui

import android.content.ClipboardManager
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedIconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TriStateCheckbox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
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
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.dumulbungkus.ui.CHECK_ALL
import app.dumulbungkus.ui.CHECK_SOME
import app.dumulbungkus.download.DownloadHub
import app.dumulbungkus.media.FileKind
import app.dumulbungkus.media.PlayMode
import app.dumulbungkus.download.FileState
import app.dumulbungkus.extract.LinkFinder
import app.dumulbungkus.ui.MainViewModel
import app.dumulbungkus.storage.Prefs
import app.dumulbungkus.R
import app.dumulbungkus.download.ScanUi
import app.dumulbungkus.ui.Row as TreeRow
import app.dumulbungkus.ui.formatSizePartial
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

/** Satu item di bagian atas daftar, dengan jarak 12dp ke bawah (baris file sendiri dibuat rapat). */
private fun LazyListScope.headerItem(content: @Composable () -> Unit) {
    item { Box(Modifier.padding(bottom = 12.dp)) { content() } }
}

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
