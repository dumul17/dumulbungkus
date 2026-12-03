package app.dumultera.ui

import android.content.ClipboardManager
import android.content.Intent
import android.widget.Toast
import androidx.annotation.StringRes
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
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
import app.dumultera.DownloadUi
import app.dumultera.FileKind
import app.dumultera.LinkFinder
import app.dumultera.LoginActivity
import app.dumultera.MainViewModel
import app.dumultera.R
import app.dumultera.Row as TreeRow
import app.dumultera.TreeUi
import app.dumultera.formatSize
import coil.compose.AsyncImage

/**
 * Layar Unduh versi Compose (Fase 1): status login, kolom link, Tempel, Cek, galat, ringkasan hasil, dan daftar file
 * (folder di atas, bisa dibuka-tutup, file dengan thumbnail, checkbox tri-state, Pilih semua, jumlah dan ukuran terpilih),
 * kolom cari dan chip jenis (menempel di atas saat daftar digulir). Opsi dan kontrol unduhan menyusul di langkah
 * berikutnya; sementara itu mengunduh tetap lewat UI lama.
 * Memakai [MainViewModel] yang sama dengan UI lama (instance sendiri per Activity), jadi logikanya tidak diduplikasi.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun UnduhScreen(
    vm: MainViewModel,
    onLaunchWeb: (String) -> Unit,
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

    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(horizontal = 16.dp),
    ) {
        item { Spacer(Modifier.height(16.dp)) }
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
                isError = emptyError,
                supportingText = if (emptyError) {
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

        if (running) {
            headerItem {
                Text(
                    text = stringResource(R.string.compose_download_running),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        // needsWeb: galat ditahan, halaman web sedang/akan dibuka; baru tampil kalau halaman web ditutup tanpa hasil
        val error = chk.error
        if (error != null && !chk.needsWeb) {
            headerItem { ErrorCard(message = error, detail = chk.detail) }
        }

        chk.info?.let { info ->
            headerItem {
                val name = info.title.trim('/').substringAfterLast('/').ifEmpty { stringResource(R.string.untitled) }
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                ) {
                    Text(
                        text = name,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(start = 16.dp, top = 16.dp, end = 16.dp),
                    )
                    val summary = stringResource(
                        R.string.selected_fmt,
                        tree.selectedCount,
                        tree.totalCount,
                        formatSize(tree.selectedBytes),
                        formatSize(tree.totalBytes),
                    )
                    Text(
                        text = if (tree.searching) stringResource(R.string.summary_match, summary, tree.visibleCount) else summary,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(start = 16.dp, top = 4.dp, end = 16.dp),
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { vm.toggleAll() }
                            .padding(start = 8.dp, end = 16.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        TriStateCheckbox(state = checkState(tree.allState), onClick = { vm.toggleAll() })
                        Text(
                            text = stringResource(R.string.select_all),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            }
        }

        // kolom cari dan chip jenis menempel di atas saat daftar digulir
        if (chk.info != null) {
            stickyHeader(key = "toolbar") { SearchToolbar(vm = vm, tree = tree) }
        }

        // daftar file: folder di atas, lalu file; ketuk folder untuk buka-tutup (urutan dari ViewModel, sama dengan UI lama)
        items(tree.rows, key = { it.id }, contentType = { if (it.isFolder) 0 else 1 }) { row ->
            TreeRowItem(row = row, onClick = onRowClick, onCheck = onRowCheck)
        }
        item { Spacer(Modifier.height(16.dp)) }
    }
}

@StringRes
private fun kindLabel(kind: FileKind): Int = when (kind) {
    FileKind.VIDEO -> R.string.kind_video
    FileKind.PHOTO -> R.string.kind_photo
    FileKind.AUDIO -> R.string.kind_audio
    FileKind.DOC -> R.string.kind_doc
}

/** Kolom cari (nama file atau folder) dan chip pilih-cepat per jenis; chip hanya muncul untuk jenis yang ada. */
@Composable
private fun SearchToolbar(vm: MainViewModel, tree: TreeUi) {
    val focus = LocalFocusManager.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.background)
            .padding(bottom = 8.dp),
    ) {
        OutlinedTextField(
            value = vm.searchText,
            onValueChange = { vm.onSearch(it) },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            label = { Text(stringResource(R.string.search_hint)) },
            trailingIcon = if (vm.searchText.isNotEmpty()) {
                {
                    IconButton(onClick = { vm.onSearch("") }) {
                        Text("✕", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            } else {
                null
            },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 8.dp)
                .horizontalScroll(rememberScrollState()),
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
