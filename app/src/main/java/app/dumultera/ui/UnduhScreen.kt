package app.dumultera.ui

import android.content.ClipboardManager
import android.content.Intent
import android.text.format.DateUtils
import android.widget.Toast
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.dumultera.CHECK_ALL
import app.dumultera.CHECK_SOME
import app.dumultera.CookieStore
import app.dumultera.DownloadHub
import app.dumultera.DownloadService
import app.dumultera.DownloadUi
import app.dumultera.FileKind
import app.dumultera.History
import app.dumultera.LinkFinder
import app.dumultera.LoginActivity
import app.dumultera.MainViewModel
import app.dumultera.Prefs
import app.dumultera.R
import app.dumultera.Row as TreeRow
import app.dumultera.TreeUi
import app.dumultera.formatSize
import app.dumultera.speedEtaText
import kotlinx.coroutines.delay
import coil.compose.AsyncImage

/**
 * Layar Unduh versi Compose (Fase 1): status login, kolom link, Tempel, Cek, galat, ringkasan hasil, dan daftar file
 * (folder di atas, bisa dibuka-tutup, file dengan thumbnail, checkbox tri-state, Pilih semua, jumlah dan ukuran terpilih),
 * kolom cari dan chip jenis (menempel di atas saat daftar digulir), tombol Download dengan Opsi (bottom sheet), serta
 * kartu progres dengan Jeda dan Batal selama unduhan berjalan, Riwayat link, dan tawaran link dari clipboard
 * (link dari menu Bagikan ditangani [ComposeHostActivity]), serta tombol Coba ulang di kartu hasil (langkah 6b;
 * penawaran hapus zip lama ada di [PendingDialogHost]), dan tombol Lanjutkan dari zip lama (langkah 6c; tanpa Cek
 * dan tanpa memilih file dulu, hanya di mode zip).
 * Memakai [MainViewModel] yang sama dengan UI lama (instance sendiri per Activity), jadi logikanya tidak diduplikasi.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun UnduhScreen(
    vm: MainViewModel,
    onLaunchWeb: (String) -> Unit,
    onDownload: () -> Unit,
    onRetry: () -> Unit,
    onResumeZip: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val ctx = LocalContext.current
    val chk by vm.check.collectAsStateWithLifecycle()
    val tree by vm.tree.collectAsStateWithLifecycle()
    // sengaja di-remember: fungsi yang sama tiap recompose + data baris yang stabil = baris tak berubah dilewati
    val onRowClick = remember(vm) { { row: TreeRow -> vm.onRowClick(row) } }
    val onRowCheck = remember(vm) { { row: TreeRow -> vm.onCheck(row) } }
    val dl by DownloadHub.state.collectAsStateWithLifecycle()
    val running = dl is DownloadUi.Running
    var emptyError by rememberSaveable { mutableStateOf(false) }
    var showOptions by rememberSaveable { mutableStateOf(false) }
    var showHistory by rememberSaveable { mutableStateOf(false) }
    // Lanjutkan dari zip lama hanya untuk mode zip; dibaca ulang tiap Opsi ditutup dan layar kembali terlihat
    var toFolder by remember { mutableStateOf(Prefs.toFolder(ctx)) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { toFolder = Prefs.toFolder(ctx) }

    // status login dibaca ulang tiap layar kembali terlihat (mis. setelah menutup layar Login)
    var loggedIn by remember { mutableStateOf(CookieStore.load(ctx).isNotEmpty()) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { loggedIn = CookieStore.load(ctx).isNotEmpty() }

    // sekali per hasil Cek yang butuh verifikasi: buka halaman web (penandanya di ViewModel, sama seperti UI lama)
    LaunchedEffect(chk) {
        if (vm.claimWebLaunch(chk)) {
            val raw = vm.currentLink.trim()
            onLaunchWeb(if (raw.startsWith("http", ignoreCase = true)) raw else "https://$raw")
        }
    }

    val doCheck: () -> Unit = {
        val url = vm.linkText.trim()
        if (url.isEmpty()) {
            emptyError = true
        } else {
            emptyError = false
            if (!DownloadHub.isRunning) DownloadHub.set(DownloadUi.Idle) // hapus pesan unduhan lama
            vm.check(url)
        }
    }
    val doPaste: () -> Unit = {
        val clip = ctx.getSystemService(ClipboardManager::class.java).primaryClip
        val text = clip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(ctx)?.toString()?.trim()
        if (text.isNullOrEmpty()) {
            Toast.makeText(ctx, R.string.paste_empty, Toast.LENGTH_SHORT).show()
        } else {
            vm.linkText = LinkFinder.find(text) ?: text
            emptyError = false
        }
    }

    // link dari Riwayat atau tawaran clipboard: isi kolom lalu langsung Cek
    val useLink: (String) -> Unit = { link ->
        if (vm.useLink(link)) {
            emptyError = false
        } else {
            Toast.makeText(
                ctx,
                if (DownloadHub.isRunning) R.string.busy_wait else R.string.busy_check,
                Toast.LENGTH_SHORT,
            ).show()
        }
    }
    // pesan "link kosong" hanya selama kolomnya memang masih kosong
    val showEmptyError = emptyError && vm.linkText.isBlank()

    Column(modifier = modifier) {
        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 16.dp),
        ) {
            item { Spacer(Modifier.height(16.dp)) }
            val offer = vm.clipOffer
            if (offer != null && offer != vm.linkText.trim() && !running && !chk.loading) {
                headerItem { ClipOfferCard(link = offer, onUse = { useLink(offer) }, onDismiss = { vm.clipOffer = null }) }
            }
            headerItem {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = stringResource(if (loggedIn) R.string.login_ok else R.string.login_no),
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (loggedIn) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedButton(
                        enabled = !running,
                        onClick = {
                            ctx.startActivity(
                                Intent(ctx, LoginActivity::class.java).putExtra("url", vm.linkText.trim()),
                            )
                        },
                    ) { Text(stringResource(R.string.btn_login)) }
                }
            }

            headerItem {
                OutlinedTextField(
                    value = vm.linkText,
                    onValueChange = {
                        vm.linkText = it
                        emptyError = false
                    },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !running,
                    singleLine = true,
                    label = { Text(stringResource(R.string.link_hint)) },
                    isError = showEmptyError,
                    supportingText = if (showEmptyError) {
                        { Text(stringResource(R.string.err_empty_link)) }
                    } else {
                        null
                    },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
                    keyboardActions = KeyboardActions(onGo = { doCheck() }),
                )
            }

            headerItem {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedButton(enabled = !running, onClick = doPaste) { Text(stringResource(R.string.btn_paste)) }
                    OutlinedButton(enabled = !running && !chk.loading, onClick = { showHistory = true }) {
                        Text(stringResource(R.string.btn_history))
                    }
                    Button(
                        enabled = !chk.loading && !running,
                        onClick = doCheck,
                        modifier = Modifier.weight(1f),
                    ) {
                        if (chk.loading) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary,
                            )
                            Spacer(Modifier.size(8.dp))
                        }
                        Text(stringResource(R.string.btn_check))
                    }
                }
            }

            if (!running && !chk.loading && !toFolder) {
                headerItem {
                    TextButton(onClick = onResumeZip) { Text(stringResource(R.string.btn_resume_zip)) }
                }
            }

            (dl as? DownloadUi.Running)?.let { r ->
                headerItem {
                    ProgressCard(
                        state = r,
                        onPause = { DownloadHub.requestPaused(!DownloadHub.paused) },
                        onCancel = {
                            ctx.startService(Intent(ctx, DownloadService::class.java).setAction(DownloadService.ACTION_CANCEL))
                        },
                    )
                }
            }

            // needsWeb: galat ditahan, halaman web sedang/akan dibuka; baru tampil kalau halaman web ditutup tanpa hasil
            val error = chk.error
            if (error != null && !chk.needsWeb) {
                headerItem { ErrorCard(message = error, detail = chk.detail) }
            } else if (dl is DownloadUi.Finished || dl is DownloadUi.Failed || dl is DownloadUi.Cancelled) {
                // hasil unduhan terakhir (sama dengan UI lama: galat Cek lebih diutamakan)
                headerItem { DownloadResult(dl, canRetry = !chk.loading, onRetry = onRetry) }
            }

            // ringkasan terpilih, Pilih semua, chip jenis, dan kolom cari menempel di atas saat daftar digulir;
            // daftar disembunyikan saat unduhan berjalan: pilihan tidak bisa diubah, ruang untuk progres
            if (chk.info != null && !running) {
                stickyHeader(key = "toolbar") { ResultHeader(vm = vm, tree = tree, title = chk.info?.title.orEmpty()) }
            }

            // daftar file: folder di atas, lalu file; ketuk folder untuk buka-tutup (urutan dari ViewModel, sama dengan UI lama)
            if (!running) {
                items(tree.rows, key = { it.id }, contentType = { if (it.isFolder) 0 else 1 }) { row ->
                    TreeRowItem(row = row, onClick = onRowClick, onCheck = onRowCheck)
                }
            }
            item { Spacer(Modifier.height(16.dp)) }
        }
        if (chk.info != null && !running) {
            DownloadBar(
                count = tree.selectedCount,
                bytes = tree.selectedBytes,
                enabled = !chk.loading && tree.selectedCount > 0,
                onOptions = { showOptions = true },
                onDownload = onDownload,
            )
        }
    }
    if (showOptions) {
        OptionsSheet(
            onDismiss = {
                showOptions = false
                toFolder = Prefs.toFolder(ctx)
            },
        )
    }
    if (showHistory) {
        HistoryDialog(
            onDismiss = { showHistory = false },
            onPick = { link ->
                showHistory = false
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
 * chip pilih-cepat per jenis (hanya jenis yang ada), dan kolom cari yang melipat jadi tombol 🔍.
 * Kolom cari terbuka otomatis kalau sudah ada kata kunci; menutupnya (✕) juga mengosongkan kata kunci,
 * supaya tidak ada penyaring tersembunyi.
 */
@Composable
private fun ResultHeader(vm: MainViewModel, tree: TreeUi, title: String) {
    val focus = LocalFocusManager.current
    var searchOpen by rememberSaveable { mutableStateOf(vm.searchText.isNotEmpty()) }
    var focusOnOpen by remember { mutableStateOf(false) } // fokus + keyboard hanya saat dibuka user, bukan saat layar dibuat ulang
    val requester = remember { FocusRequester() }
    LaunchedEffect(searchOpen, focusOnOpen) {
        if (searchOpen && focusOnOpen) {
            focusOnOpen = false
            delay(50) // tunggu kolomnya terpasang
            runCatching { requester.requestFocus() }
        }
    }
    val name = title.trim('/').substringAfterLast('/').ifEmpty { stringResource(R.string.untitled) }
    val summary = stringResource(
        R.string.selected_fmt,
        tree.selectedCount,
        tree.totalCount,
        formatSize(tree.selectedBytes),
        formatSize(tree.totalBytes),
    )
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
                    Text(
                        text = if (tree.searching) stringResource(R.string.summary_match, summary, tree.visibleCount) else summary,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                IconButton(
                    onClick = {
                        if (searchOpen) {
                            vm.onSearch("")
                            focus.clearFocus()
                            searchOpen = false
                        } else {
                            searchOpen = true
                            focusOnOpen = true
                        }
                    },
                ) {
                    Text(
                        text = if (searchOpen) "✕" else "🔍",
                        fontSize = 20.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            AnimatedVisibility(visible = searchOpen) {
                OutlinedTextField(
                    value = vm.searchText,
                    onValueChange = { vm.onSearch(it) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 12.dp, end = 12.dp, bottom = 4.dp)
                        .focusRequester(requester),
                    singleLine = true,
                    label = { Text(stringResource(R.string.search_hint)) },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
                )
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
                Row(
                    modifier = Modifier.weight(1f).horizontalScroll(rememberScrollState()),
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

/**
 * Baris folder (panah, checkbox, nama, jumlah dan ukuran) atau file (checkbox, thumbnail, nama, ukuran), menjorok sesuai
 * kedalamannya. Ketuk baris: folder buka-tutup, file dicentang. Ketuk checkbox: centang (folder = semua isinya).
 */
@Composable
private fun TreeRowItem(row: TreeRow, onClick: (TreeRow) -> Unit, onCheck: (TreeRow) -> Unit) {
    val size = remember(row.sizeBytes) { formatSize(row.sizeBytes) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .clickable { onClick(row) }
            .padding(start = (4 + row.depth * 18).dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = if (row.isFolder && !row.inSearch) (if (row.expanded) "▾" else "▸") else "",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.primary,
            textAlign = TextAlign.Center,
            modifier = Modifier.size(24.dp),
        )
        TriStateCheckbox(state = checkState(row.check), onClick = { onCheck(row) })
        if (!row.isFolder) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant),
            ) {
                if (row.thumb.isNotEmpty()) {
                    AsyncImage(
                        model = row.thumb,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.size(44.dp),
                    )
                }
            }
        }
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(start = 8.dp, top = 6.dp, bottom = 6.dp),
        ) {
            Text(
                text = row.name,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            val meta = if (row.isFolder) stringResource(R.string.folder_meta, row.fileCount, size) else size
            Text(
                text = if (row.sub.isNotEmpty()) row.sub + " · " + meta else meta,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** Pesan galat ramah; detail teknisnya (kalau ada) bisa dibuka-tutup. */
@Composable
private fun ErrorCard(message: String, detail: String?) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
    ) {
        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onErrorContainer,
            modifier = Modifier.padding(16.dp),
        )
        if (!detail.isNullOrEmpty()) {
            TextButton(onClick = { expanded = !expanded }, modifier = Modifier.padding(horizontal = 8.dp)) {
                Text(stringResource(if (expanded) R.string.compose_detail_hide else R.string.compose_detail_show))
            }
            if (expanded) {
                Text(
                    text = detail,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
                )
            }
        }
    }
}

/** Palang bawah: Opsi (bottom sheet) dan tombol Download dengan jumlah dan ukuran file terpilih. */
@Composable
private fun DownloadBar(count: Int, bytes: Long, enabled: Boolean, onOptions: () -> Unit, onDownload: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surface)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        OutlinedButton(onClick = onOptions) { Text(stringResource(R.string.compose_btn_options)) }
        Button(enabled = enabled, onClick = onDownload, modifier = Modifier.weight(1f)) {
            Text(
                text = if (count > 0) {
                    stringResource(R.string.compose_btn_download_sel, count, formatSize(bytes))
                } else {
                    stringResource(R.string.compose_btn_download_none)
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/**
 * Progres unduhan: judul, bilah, total, kecepatan + sisa waktu, file yang sedang jalan, dan Jeda / Batal.
 * Selama fase menyiapkan (index 0, mis. menyalin zip lama) bilah hanya bergerak kalau ukuran entry-nya diketahui,
 * dan Jeda belum ada (sama dengan UI lama).
 */
@Composable
private fun ProgressCard(state: DownloadUi.Running, onPause: () -> Unit, onCancel: () -> Unit) {
    val ctx = LocalContext.current
    val p = state.progress
    val preparing = p.index == 0
    val determinate = !preparing || p.fileTotal > 0
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = if (preparing) stringResource(R.string.progress_prepare) else stringResource(R.string.progress_title, p.index, p.total),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            if (determinate) {
                LinearProgressIndicator(progress = { p.overallPercent / 100f }, modifier = Modifier.fillMaxWidth())
                Text(
                    text = stringResource(R.string.progress_overall, p.overallPercent, formatSize(p.overallBytes), formatSize(p.overallTotal)),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
            } else {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
            val speed = if (preparing || state.paused) null else speedEtaText(ctx, p, state.speedBps)
            if (speed != null) {
                Text(text = speed, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (p.name.isNotEmpty()) {
                Text(
                    text = p.name,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (determinate) {
                Text(
                    text = stringResource(R.string.progress_file_detail, p.filePercent, formatSize(p.fileBytes), formatSize(p.fileTotal)),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 4.dp)) {
                if (!preparing) {
                    OutlinedButton(onClick = onPause, modifier = Modifier.weight(1f)) {
                        Text(stringResource(if (state.paused) R.string.btn_resume else R.string.btn_pause))
                    }
                }
                OutlinedButton(
                    onClick = onCancel,
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                ) { Text(stringResource(R.string.btn_cancel)) }
            }
        }
    }
}

/**
 * Hasil unduhan terakhir: selesai (dengan alasan file gagal, maksimal 5 baris, dan tombol Coba ulang kalau ada yang
 * gagal), dibatalkan, atau galat. [canRetry] false selama Cek berjalan.
 */
@Composable
private fun DownloadResult(d: DownloadUi, canRetry: Boolean, onRetry: () -> Unit) {
    when (d) {
        is DownloadUi.Failed -> ErrorCard(message = d.message, detail = d.detail)
        is DownloadUi.Finished -> {
            val message = if (d.failed == 0) {
                stringResource(
                    when {
                        d.toFolder -> R.string.msg_done_folder
                        d.merged -> R.string.msg_done_merged
                        else -> R.string.msg_done
                    },
                    d.total,
                )
            } else {
                stringResource(if (d.toFolder) R.string.msg_done_failed_folder else R.string.msg_done_failed, d.failed)
            }
            val why = d.retry?.failed?.take(5)?.joinToString("\n") { it.label() }
            val detail = if (why.isNullOrEmpty()) null else stringResource(R.string.detail_fmt, why)
            val retry = d.retry
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ResultCard(
                    message = message,
                    detail = detail,
                    color = if (d.failed == 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                )
                if (retry != null && canRetry) {
                    Button(onClick = onRetry, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.btn_retry, retry.failed.size))
                    }
                    // zip: digabung ke zip baru; folder: dilanjutkan ke folder yang sama
                    Text(
                        text = stringResource(if (retry.folder) R.string.retry_hint_folder else R.string.retry_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        is DownloadUi.Cancelled -> ResultCard(
            message = stringResource(if (d.toFolder) R.string.msg_cancelled_folder else R.string.msg_cancelled),
            detail = null,
            color = MaterialTheme.colorScheme.onSurface,
        )
        else -> Unit
    }
}

@Composable
private fun ResultCard(message: String, detail: String?, color: androidx.compose.ui.graphics.Color) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Text(text = message, style = MaterialTheme.typography.bodyMedium, color = color, modifier = Modifier.padding(16.dp))
        if (!detail.isNullOrEmpty()) {
            Text(
                text = detail,
                fontFamily = FontFamily.Monospace,
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
            )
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
    var toFolder by remember { mutableStateOf(Prefs.toFolder(ctx)) }
    var wifi by remember { mutableStateOf(Prefs.wifiOnly(ctx)) }
    var autoDelete by remember { mutableStateOf(Prefs.autoDeleteOldZip(ctx)) }
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = MaterialTheme.colorScheme.surface) {
        Column(modifier = Modifier.padding(horizontal = 16.dp).navigationBarsPadding().padding(bottom = 16.dp)) {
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
            OptionRow(R.string.to_folder, toFolder) {
                toFolder = it
                Prefs.setToFolder(ctx, it)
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

/** Tawaran memakai link TeraBox yang baru disalin. Tetap tampil sampai dipakai atau diabaikan. */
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
                    text = stringResource(R.string.clip_found),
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
                LazyColumn(modifier = Modifier.heightIn(max = 360.dp)) {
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
