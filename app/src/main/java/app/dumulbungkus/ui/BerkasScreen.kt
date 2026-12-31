package app.dumulbungkus.ui

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Point
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.DocumentsContract
import android.util.Log
import android.util.LruCache
import android.webkit.MimeTypeMap
import java.io.DataInputStream
import java.io.FileInputStream
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.dumulbungkus.storage.DlSession
import app.dumulbungkus.storage.SafPerms
import app.dumulbungkus.download.DownloadHub
import app.dumulbungkus.R
import app.dumulbungkus.storage.Sessions
import app.dumulbungkus.download.ZipProgress
import app.dumulbungkus.download.PartNames
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/*
 * Tab Berkas (Fase 6, versi pertama; sebelumnya Activity sendiri): pilih satu folder (misalnya folder tujuan mode
 * folder), telusuri subfolder, cari nama (sampai ke subfolder), saring per kategori (video, audio, foto, dokumen), urutkan, tampilan grid 3
 * kolom dengan gambar mini atau daftar. Bilah atas ala ZArchiver: panah naik, judul folder + jalur induk (ketuk untuk
 * melompat), ikon cari, ikon jenis tampilan (popup: Daftar, Grid, saklar Subfolder, urutan Nama/Ukuran/Tanggal + Menurun),
 * dan menu titik tiga (Pilih-Banyak, Ganti folder); mode cari menampilkan kolom dan chip kategori. Saklar Subfolder
 * (global, diingat) = daftar datar semua file di folder ini dan semua subfolder. Ketuk video, audio, atau foto memunculkan lembar aksi singkat (Buka, Buka dengan); app tidak punya pemutar
 * atau penampil sendiri, jadi dibuka lewat app luar. File lain dibuka lewat dialog "Buka dengan". Tahan lama pada file:
 * lembar aksi lengkap (Buka, Buka dengan, Informasi, Bagikan, Ganti nama, Hapus); pada folder: Ganti nama dan Hapus.
 *
 * Hapus dan ganti nama satu per satu (v0.35.0), dengan konfirmasi untuk hapus. Pilih-Banyak (v0.35.2, ⋮): centang beberapa
 * file/folder lalu hapus sekaligus (satu konfirmasi, hasil "N terhapus, M gagal"; ganti nama tetap satu per satu). File `.part` tidak ikut Pilih-Banyak
 * supaya tidak mengganggu unduhan yang menulis di folder yang sama; satu `.part` yang tidak sedang ditulis bisa dihapus dengan tahan lama + konfirmasi.
 *
 * v0.35.107: (1) ketuk gambar mini = tandai (masuk mode Pilih-Banyak), ketuk teks nama = buka seperti biasa; (2) video
 * punya gambar mini (satu frame lewat MediaMetadataRetriever kalau penyedia dokumen tidak memberi); (3) Buat folder/file
 * (⋮ → Buat baru), Salin dan Potong (bilah Pilih-Banyak atau lembar aksi), Tempel (bilah Tempel di atas daftar, tujuannya
 * folder yang sedang terbuka). Papan klip ([BerkasClip]) hidup selama proses hidup, tidak ikut hilang saat pindah folder.
 *
 * Penanda zip dan Lanjutkan (v0.35.4): zip yang kelihatan di layar dibaca ujungnya ([ZipDirectory], maksimal ±64 KB untuk
 * penutupnya, hasilnya di-cache) lalu diberi penanda Utuh, Belum lengkap (x dari y file), Terpotong, atau Tidak bisa dicek;
 * jumlah file dibandingkan dengan catatan unduhan. Ketuk `.part`, atau zip yang terpotong atau belum lengkap, membuka lembar
 * aksi dengan baris Lanjutkan unduhan kalau ada catatan yang cocok; barisnya memanggil [BerkasScreen]'s `onResumeSession`
 * (alur Lanjutkan yang sama dengan Lainnya dan Antrean).
 * Sifat berdiri sendiri berubah di sini: folder dan pengaturan penelusuran tetap milik layar ini (`BerkasStore`), dan
 * tidak membaca `Prefs`, `FolderSink`, atau `DownloadHub`, tapi catatan unduhan ([Sessions]) dibaca (baca saja), dan
 * status "ada unduhan berjalan" masuk lewat parameter `busy`.
 */

internal fun sizeText(b: Long): String = when {
    b < 0L -> ""
    b < 1024L -> "$b B"
    b < 1024L * 1024 -> String.format("%.0f KB", b / 1024.0)
    b < 1024L * 1024 * 1024 -> String.format("%.1f MB", b / (1024.0 * 1024))
    else -> String.format("%.2f GB", b / (1024.0 * 1024 * 1024))
}

/**
 * Ketuk: folder dibuka, video/audio/foto memunculkan lembar aksi lewat [onMedia] (pemutarnya app luar). [resume] = catatan
 * unduhan yang cocok dengan `.part` atau zip yang belum utuh: lembar aksi dengan Lanjutkan unduhan; `.part` tanpa catatan
 * ditolak dengan toast, sisanya langsung lewat Buka dengan.
 */
private fun tap(
    ctx: Context,
    tree: Uri,
    e: Entry,
    resume: DlSession?,
    busy: Boolean,
    active: () -> List<ZipProgress>,
    onEnter: (Entry) -> Unit,
    onMedia: (Entry, DlSession?) -> Unit,
    onPart: (Entry) -> Unit,
) {
    when {
        e.isDir -> onEnter(e)
        e.opensSheet -> onMedia(e, null)
        e.isPart -> if (resume != null) onMedia(e, resume) else onPart(e)
        e.isZip && resume != null -> onMedia(e, resume) // zip terpotong atau belum lengkap yang dikenal catatan: Lanjutkan + Buka dengan
        else -> openWith(ctx, tree, e)
    }
}

/** Progres jalur yang sedang menulis `.part` ini (nama cocok), atau null kalau tidak ada yang menulisnya (v0.35.72). */
internal fun writingNow(e: Entry, active: List<ZipProgress>): ZipProgress? {
    if (!e.isPart) return null
    val bases = PartNames.baseCandidates(e.name)
    return active.firstOrNull { p -> bases.any { it.equals(p.name.substringAfterLast('/'), ignoreCase = true) } }
}

/**
 * Toast untuk `.part` yang tidak bisa dilanjutkan dari sini. Sedang diunduh (nama cocok dengan file aktif) = bilang begitu
 * dengan persennya; ada unduhan lain berjalan = tunggu dulu (Download memang terkunci); selain itu petunjuk lama.
 */
internal fun partToast(ctx: Context, e: Entry, busy: Boolean, active: ZipProgress?) {
    val msg = when {
        active != null ->
            ctx.getString(R.string.berkas_part_active, active.filePercent)
        busy -> ctx.getString(R.string.berkas_part_wait)
        else -> ctx.getString(R.string.berkas_part)
    }
    GlassToast.makeText(ctx, msg, Toast.LENGTH_SHORT).show()
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BerkasScreen(
    busy: Boolean = false, // ada unduhan berjalan (v0.35.31: zip yang tidak dipakai unduhan itu tetap dinilai dan boleh dilanjutkan; yang dipakai ada di DownloadHub.busyZips)
    active: () -> List<ZipProgress> = { emptyList() }, // file yang sedang diunduh di tiap jalur (dibaca saat diketuk, bukan tiap progres), untuk toast .part
    onResumeSession: (DlSession) -> Unit = {},
    sessionsRev: Int = 0, // v0.35.32: naik tiap catatan atau zip diubah aplikasi (mis. ganti nama zip gabungan): daftar dibaca ulang
    modifier: Modifier = Modifier,
) {
    val ctx = LocalContext.current
    val stack = BerkasNav.stack
    var tree by remember { mutableStateOf(BerkasStore.load(ctx)) }
    var rev by remember { mutableIntStateOf(0) }
    // v0.35.31: zip yang sedang ditulis atau akan diganti unduhan aktif/antre (daftar yang sama dengan penjaga Download dan chip
    // Beranda). Hanya zip ini yang dianggap sibuk; zip lain tetap dinilai (label) dan boleh dilanjutkan
    val activeItems by DownloadHub.activeItems.collectAsStateWithLifecycle()
    val queuedItems by DownloadHub.queue.collectAsStateWithLifecycle()
    val busyZips = remember(activeItems, queuedItems) { DownloadHub.busyZips() }
    var loading by remember { mutableStateOf(false) }
    var pulled by remember { mutableStateOf(false) } // v0.35.49: bacaan ulang ini dipicu tarik-ke-bawah (spinner tarik tampil sampai daftar selesai dibaca)
    var entries by remember { mutableStateOf<List<Entry>?>(emptyList()) } // null = folder gagal dibaca
    var sessions by remember { mutableStateOf<List<DlSession>>(emptyList()) } // catatan unduhan (baca saja), dimuat bersama daftar
    var sort by remember { mutableStateOf(BerkasStore.sort(ctx)) }
    var desc by remember { mutableStateOf(BerkasStore.desc(ctx)) }
    var grid by remember { mutableStateOf(BerkasStore.grid(ctx)) }
    var flat by remember { mutableStateOf(BerkasStore.flat(ctx)) } // saklar Subfolder (global, diingat)
    var sheet by remember { mutableStateOf<SheetReq?>(null) } // lembar aksi yang sedang terbuka
    var partPick by remember { mutableStateOf<PartPick?>(null) } // v0.35.44: dialog pilih link untuk `.part` tanpa identitas
    var info by remember { mutableStateOf<Entry?>(null) } // file yang informasinya sedang tampil
    var verifying by remember { mutableStateOf<Entry?>(null) } // v0.36.123: file yang sedang diverifikasi (CRC zip + SHA-256)
    var confirmDel by remember { mutableStateOf<Entry?>(null) } // item yang menunggu konfirmasi hapus
    var partDel by remember { mutableStateOf<Entry?>(null) } // `.part` yang menunggu konfirmasi hapus (tahan lama)
    var renaming by remember { mutableStateOf<Entry?>(null) } // item yang sedang diganti namanya
    var selecting by remember { mutableStateOf(false) } // mode Pilih-Banyak
    val picked = remember { mutableStateMapOf<String, Entry>() } // docId -> item yang dicentang
    var confirmMany by remember { mutableStateOf(false) } // konfirmasi hapus banyak
    var creating by remember { mutableStateOf(false) } // dialog Buat baru
    var sisa by remember { mutableStateOf<List<SisaHit>>(emptyList()) } // v0.35.46: zip sisa di folder yang terbuka
    var sisaOnly by remember { mutableStateOf(false) } // filter chip Sisa
    var confirmSisa by remember { mutableStateOf(false) } // konfirmasi Hapus sisa
    var sorot by remember { mutableStateOf<String?>(null) } // v0.36.795: docId file tujuan lompatan dari Antrean
    val gridState = rememberLazyGridState()
    val listState = rememberLazyListState()
    val exitSelect: () -> Unit = {
        selecting = false
        picked.clear()
    }
    val scope = rememberCoroutineScope()
    // daftar rekursif (searchTree): aktif kalau saklar Subfolder menyala, atau di mode cari dengan kata cari minimal
    // MIN_SEARCH huruf; hasilnya menggantikan isi folder. Saklar menyala + kata cari kosong = semua file.
    var hits by remember { mutableStateOf<List<Entry>>(emptyList()) }
    var searching by remember { mutableStateOf(false) }
    var hitsCapped by remember { mutableStateOf(false) }
    val q = BerkasNav.query.trim()
    val scanQ = if (BerkasNav.searchOn && q.length >= MIN_SEARCH) q else ""
    val deep = flat || scanQ.isNotEmpty()

    val t = tree
    val rootId = t?.let { DocumentsContract.getTreeDocumentId(it) }
    val curId = if (t == null || rootId == null) null else (stack.lastOrNull()?.first ?: rootId)

    // v0.36.795: lompat ke file tujuan kartu Antrean/Riwayat; tree tujuan dipakai sesi ini saja,
    // folder Berkas tersimpan tidak ditimpa. Segmen yang belum ada berhenti di leluhur terdalam.
    LaunchedEffect(BerkasNav.tujuanRev) {
        val revTujuan = BerkasNav.tujuanRev
        if (revTujuan == 0 || revTujuan == BerkasNav.tujuanSelesaiRev) return@LaunchedEffect
        BerkasNav.tujuanSelesaiRev = revTujuan
        val tujuan = BerkasNav.tujuan ?: return@LaunchedEffect
        BerkasNav.tujuan = null
        val hasil = withContext(Dispatchers.IO) {
            val akar = runCatching { DocumentsContract.getTreeDocumentId(tujuan.tree) }.getOrNull()
            if (akar == null) {
                null
            } else {
                var id = akar
                var isi = listDir(ctx, tujuan.tree, id)
                val jejak = ArrayList<Pair<String, String>>()
                var namaSorot = tujuan.sorot
                if (isi != null) {
                    for (seg in tujuan.segmen) {
                        val daftar = isi ?: break
                        val dir = daftar.firstOrNull { it.isDir && it.name == seg }
                            ?: daftar.firstOrNull { it.isDir && it.name.equals(seg, ignoreCase = true) }
                        if (dir == null) {
                            namaSorot = seg
                            break
                        }
                        jejak.add(dir.docId to dir.name)
                        id = dir.docId
                        isi = listDir(ctx, tujuan.tree, id)
                        if (isi == null) break
                    }
                }
                val daftarAkhir = isi
                if (daftarAkhir == null) {
                    null
                } else {
                    val kandidat = listOf(namaSorot, "$namaSorot.part", "$namaSorot.ppart")
                    val kena = kandidat.firstNotNullOfOrNull { n -> daftarAkhir.firstOrNull { it.name == n } }
                        ?: kandidat.firstNotNullOfOrNull { n -> daftarAkhir.firstOrNull { it.name.equals(n, ignoreCase = true) } }
                    Triple(jejak, daftarAkhir, kena?.docId)
                }
            }
        }
        if (hasil == null) {
            GlassToast.makeText(ctx, R.string.destination_gone, Toast.LENGTH_SHORT).show()
            return@LaunchedEffect
        }
        BerkasNav.closeSearch()
        flat = false // tampilan folder tujuan, bukan daftar datar; setelan tersimpan tidak diubah
        sisaOnly = false
        selecting = false
        picked.clear()
        stack.clear()
        stack.addAll(hasil.first)
        BerkasNav.stackTree = tujuan.tree.toString()
        entries = hasil.second
        sorot = hasil.third
        tree = tujuan.tree
        rev++
    }
    // stack hanya berlaku untuk tree pemiliknya (mis. komposisi dibuat ulang sesudah lompat tujuan)
    LaunchedEffect(t) {
        val pemilik = BerkasNav.stackTree
        if (t != null && pemilik != null && pemilik != t.toString() && BerkasNav.tujuan == null) {
            stack.clear()
            BerkasNav.stackTree = t.toString()
        }
    }

    LaunchedEffect(t, curId, rev) {
        if (t == null || curId == null) return@LaunchedEffect
        loading = true
        entries = withContext(Dispatchers.IO) { listDir(ctx, t, curId) }
        sessions = withContext(Dispatchers.IO) { Sessions.load(ctx) }
        loading = false
        pulled = false
    }
    // v0.35.46: zip sisa dihitung ulang tiap daftar, catatan, atau zip yang dipakai unduhan berubah
    LaunchedEffect(entries, sessions, busyZips, t) {
        val list = entries
        sisa = if (t == null || list == null) emptyList() else findSisa(ctx, t, list, sessions, busyZips)
    }
    // v0.35.51: `.part` sisa dihitung terpisah (membaca isi file, bisa lama untuk file besar)
    val folderBusy = remember(activeItems, queuedItems) { DownloadHub.inFlight().any { it.toFolder } }
    var partFound by remember { mutableStateOf<List<PartSisa>>(emptyList()) }
    LaunchedEffect(entries, folderBusy, t) {
        val list = entries
        partFound = if (t == null || list == null) emptyList() else findSisaPart(ctx, t, list, folderBusy, true)
    }
    // hasil folder sebelumnya atau sebelum unduhan mulai tidak ikut terhitung
    val sisaPart = remember(partFound, entries, folderBusy) {
        val here = entries.orEmpty().mapTo(HashSet()) { it.docId }
        if (folderBusy) emptyList() else partFound.filter { it.e.docId in here }
    }
    val sisaCount = sisa.size + sisaPart.size
    val sisaIds = remember(sisa, sisaPart) { (sisa.map { it.e.docId } + sisaPart.map { it.e.docId }).toSet() }
    val sisaOn = sisaOnly && sisaCount > 0
    LaunchedEffect(t, curId, scanQ, deep) {
        hits = emptyList()
        hitsCapped = false
        if (t == null || curId == null || !deep) {
            searching = false
            return@LaunchedEffect
        }
        if (scanQ.isNotEmpty()) delay(350L) // tunggu jeda ketik; kata cari berubah = pencarian lama dibatalkan
        searching = true
        // kalau dibatalkan, baris di bawah tidak jalan; pencarian berikutnya yang mengatur `searching`
        hitsCapped = withContext(Dispatchers.IO) { searchTree(ctx, t, curId, scanQ) { hits = it } }
        searching = false
    }
    // daftar dibaca ulang tiap layar kembali terlihat (mis. setelah Buka dengan, atau unduhan menambah file)
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { rev++ }
    // Unduhan baru selesai (busy true -> false): muat ulang daftar supaya ukuran dan tanggal ubah zip tidak basi (v0.35.28)
    var wasBusy by remember { mutableStateOf(busy) }
    LaunchedEffect(busy) {
        if (wasBusy && !busy) rev++
        wasBusy = busy
    }
    // v0.35.32: ganti nama zip gabungan terjadi sesudah bacaan ulang saat unduhan selesai; tanpa ini nama sementaranya tampil basi
    var seenSessionsRev by remember { mutableIntStateOf(sessionsRev) }
    LaunchedEffect(sessionsRev) {
        if (sessionsRev != seenSessionsRev) {
            seenSessionsRev = sessionsRev
            rev++
        }
    }
    BackHandler(enabled = stack.isNotEmpty()) { stack.removeAt(stack.lastIndex) }
    BackHandler(enabled = BerkasNav.searchOn) { BerkasNav.closeSearch() } // didaftarkan belakangan: menang atas naik folder
    BackHandler(enabled = selecting) { exitSelect() } // paling akhir: Kembali keluar dari mode pilih lebih dulu
    // pindah folder atau ganti folder utama = pilihan lama tidak berlaku
    LaunchedEffect(t, curId) {
        selecting = false
        picked.clear()
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            // baca + tulis (hapus dan ganti nama); kalau penyedia menolak tulis, simpan baca saja.
            // v0.36.629: SafPerms (kuota izin persisten); antrean berjalan tidak boleh ikut terlepas
            val keep = DownloadHub.keepUris()
            if (!SafPerms.take(ctx, uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION, keep)) {
                SafPerms.take(ctx, uri, Intent.FLAG_GRANT_READ_URI_PERMISSION, keep)
            }
            BerkasStore.save(ctx, uri)
            if (BerkasClip.treeKey != uri.toString()) BerkasClip.clear() // id dokumen papan klip hanya berlaku di folder utama yang sama
            BerkasNav.reset()
            BerkasNav.stackTree = uri.toString()
            sorot = null
            tree = uri
        }
    }

    Surface(
        modifier = modifier.fillMaxSize(),
        color = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onBackground,
    ) {
        if (t == null || rootId == null) {
            Column(
                modifier = Modifier.fillMaxSize().padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_folder_open),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(56.dp),
                )
                Text(
                    text = stringResource(R.string.berkas_desc),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(vertical = 16.dp),
                )
                Button(onClick = { picker.launch(null) }) { Text(stringResource(R.string.berkas_pick)) }
            }
        } else {
            val raw = if (deep) hits else entries
            val shownAll = remember(raw, BerkasNav.cat, sort, desc, BerkasNav.query, scanQ) {
                // kata cari yang dipakai searchTree sudah menyaring nama; kata cari lain (0-1 huruf) disaring di sini
                raw?.let { arrange(it, BerkasNav.cat, sort, desc, if (scanQ.isNotEmpty()) "" else BerkasNav.query) }
            }
            val shown = if (sisaOn && !deep) shownAll?.filter { it.docId in sisaIds } else shownAll
            LaunchedEffect(sorot, shown, grid) {
                val id = sorot ?: return@LaunchedEffect
                val idx = shown?.indexOfFirst { it.docId == id } ?: -1
                if (idx < 0) return@LaunchedEffect
                val pos = idx + if (stack.isNotEmpty() && !deep && !selecting) 1 else 0
                if (grid) gridState.animateScrollToItem(pos) else listState.animateScrollToItem(pos)
            }
            val rootName = rootId.substringAfterLast(':').substringAfterLast('/').ifEmpty { rootId }
            val names = listOf(rootName) + stack.map { it.second } // folder utama sampai folder yang terbuka
            val showUp = stack.isNotEmpty() && !deep
            val goUp: () -> Unit = { sorot = null; if (stack.isNotEmpty()) stack.removeAt(stack.lastIndex) }
            val onEnter: (Entry) -> Unit = { d ->
                sorot = null
                BerkasNav.stackTree = t.toString()
                stack.add(d.docId to d.name)
                BerkasNav.closeSearch()
            }
            // catatan untuk Lanjutkan unduhan: `.part` di dalam folder tujuan sebuah catatan, atau zip yang terpotong atau
            // belum lengkap (hasil cek sudah ada) dan dikenal catatan; tidak ada catatan atau ada unduhan berjalan = null
            val resumeOf: (Entry) -> DlSession? = { m ->
                if (m.isPart) {
                    // v0.35.15: `.part` lain boleh masuk antrean saat ada unduhan; yang sedang ditulis unduhan aktif tidak
                    val writing = writingNow(m, active())
                    if (writing != null) null else partRecById(ctx, t, m, sessions)
                } else if (m.isZip) {
                    recFor(t, m, sessions)?.takeIf { r ->
                        val k = ZipMarks.peek(zipKey(t, m, r))?.kind
                        r.replacedBy.isEmpty() && m.docId !in sisaIds && r.zipUri !in busyZips && (k == Mark.INCOMPLETE || k == Mark.TRUNCATED)
                    }
                } else {
                    null
                }
            }
            val onMedia: (Entry, DlSession?) -> Unit = { m, r -> sheet = SheetReq(m, false, r) }
            // v0.35.44: `.part` yang identitasnya tidak dikenal: tanya link asalnya (tidak menebak); tanpa kandidat = toast
            val onPartNoRec: (Entry) -> Unit = { m ->
                val writing = writingNow(m, active())
                val cands = if (writing != null) emptyList() else partCandidates(ctx, t, m, sessions)
                if (cands.isEmpty()) partToast(ctx, m, busy, writing) else partPick = PartPick(m, cands)
            }
            // tahan lama pada `.part`: konfirmasi hapus (satu-satunya jalan untuk sisa yang catatannya sudah hilang, mis. HLS yatim);
            // yang sedang ditulis unduhan aktif tidak boleh dihapus
            val onMenu: (Entry) -> Unit = { m ->
                if (!m.isPart) {
                    sheet = SheetReq(m, true, resumeOf(m))
                } else {
                    val writing = writingNow(m, active())
                    if (writing != null) partToast(ctx, m, busy, writing) else partDel = m
                }
            }
            // mode Pilih-Banyak: ketuk (atau tahan) = centang atau batal centang; `.part` tidak bisa dipilih
            val toggle: (Entry) -> Unit = { m ->
                if (m.isPart) {
                    partToast(ctx, m, busy, writingNow(m, active()))
                } else if (picked.containsKey(m.docId)) {
                    picked.remove(m.docId)
                } else {
                    picked[m.docId] = m
                }
            }
            val selectable = shown?.filter { !it.isPart }.orEmpty()
            val allPicked = selectable.isNotEmpty() && selectable.all { picked.containsKey(it.docId) }
            // v0.35.107: ketuk gambar mini = tandai (masuk mode Pilih-Banyak kalau belum); `.part` tetap tidak bisa dipilih
            val onMarkEntry: (Entry) -> Unit = { m ->
                if (!m.isPart) selecting = true
                toggle(m)
            }
            // Salin / Potong: isi papan klip (tanpa `.part`, tanpa zip yang sedang dipakai unduhan, tanpa item di dalam folder yang ikut terpilih)
            val startClip: (List<Entry>, ClipOp) -> Unit = { list, op ->
                val usable = pruneNested(list).filter { m ->
                    !m.isPart && !(m.isZip && recFor(t, m, sessions)?.zipUri?.let { u -> u in busyZips } == true)
                }
                if (usable.isEmpty()) {
                    GlassToast.makeText(ctx, R.string.berkas_clip_busy, Toast.LENGTH_SHORT).show()
                } else {
                    BerkasClip.set(op, t.toString(), usable.map { ClipItem(it.docId, it.parentId.ifEmpty { curId.orEmpty() }, it.name, it.mime) })
                    val msg = if (op == ClipOp.CUT) R.string.berkas_clip_cut_done else R.string.berkas_clip_copy_done
                    GlassToast.makeText(ctx, ctx.getString(msg, usable.size), Toast.LENGTH_SHORT).show()
                }
            }
            // v0.36.9 / v0.36.132: .ts -> .mp4 dan ambil suara jadi .m4a; badannya di BerkasConvert.kt (launchRemux/launchAudio, tetap di BerkasRemux.scope)
            val startRemux: (Entry) -> Unit = { m -> launchRemux(ctx, t, m) { rev++ } }
            val startAudio: (Entry) -> Unit = { m -> launchAudio(ctx, t, m) { rev++ } }
            val clipOn = BerkasClip.items.isNotEmpty() && BerkasClip.treeKey == t.toString()
            val doPaste: () -> Unit = paste@{
                val dest = curId ?: return@paste
                launchPaste(ctx, t, dest, stack) { rev++ }
            }

            Column(modifier = Modifier.fillMaxSize()) {
                if (selecting) {
                    SelectBar(
                        count = picked.size,
                        allPicked = allPicked,
                        onExit = exitSelect,
                        onAll = {
                            if (allPicked) {
                                picked.clear()
                            } else {
                                selectable.forEach { picked[it.docId] = it }
                            }
                        },
                        canShare = shareableEntries(picked.values).isNotEmpty(),
                        // shareMany memberi toast folder/batas; mode pilih hanya keluar kalau chooser terbuka
                        onShare = { if (shareMany(ctx, t, picked.values)) exitSelect() },
                        onCopy = {
                            startClip(picked.values.toList(), ClipOp.COPY)
                            exitSelect()
                        },
                        onCut = {
                            startClip(picked.values.toList(), ClipOp.CUT)
                            exitSelect()
                        },
                        onDelete = { if (picked.isNotEmpty()) confirmMany = true },
                    )
                } else if (BerkasNav.searchOn) {
                    SearchBar(
                        query = BerkasNav.query,
                        cat = BerkasNav.cat,
                        onQuery = { BerkasNav.query = it },
                        onCat = { BerkasNav.cat = it },
                        onClose = { BerkasNav.closeSearch() },
                    )
                } else {
                    BerkasBar(
                        title = names.last(),
                        parents = names.dropLast(1),
                        grid = grid,
                        flat = flat,
                        sort = sort,
                        desc = desc,
                        onUp = goUp,
                        onJump = { n -> while (stack.size > n) stack.removeAt(stack.lastIndex) },
                        onSearch = { BerkasNav.searchOn = true },
                        onGrid = { g ->
                            grid = g
                            BerkasStore.saveGrid(ctx, g)
                        },
                        onFlat = {
                            flat = !flat
                            BerkasStore.saveFlat(ctx, flat)
                        },
                        onSort = { o ->
                            sort = o
                            BerkasStore.saveSort(ctx, sort, desc)
                        },
                        onDesc = {
                            desc = !desc
                            BerkasStore.saveSort(ctx, sort, desc)
                        },
                        onChangeFolder = { picker.launch(null) },
                        onSelect = { selecting = true },
                        canCreate = !deep && curId != null,
                        onCreate = { creating = true },
                    )
                }
                if (sisaCount > 0 && !selecting && !BerkasNav.searchOn && !deep) {
                    SisaBar(
                        count = sisaCount,
                        on = sisaOn,
                        onToggle = { sisaOnly = !sisaOnly },
                        onDelete = { confirmSisa = true },
                    )
                }
                if (clipOn && !selecting) {
                    PasteBar(
                        cut = BerkasClip.op == ClipOp.CUT,
                        count = BerkasClip.items.size,
                        canPaste = !deep && !BerkasClip.pasting,
                        onPaste = doPaste,
                        onClear = { BerkasClip.clear() },
                    )
                }
                // v0.35.49: tarik ke bawah = kosongkan cache label zip dan baca ulang daftar (isi di bawah tidak digeser/di-indent)
                PullToRefreshBox(
                    isRefreshing = pulled,
                    onRefresh = {
                        Log.i("ZipMarks", "tarik-ke-bawah: cache label dikosongkan, daftar dibaca ulang")
                        pulled = true
                        ZipMarks.clear()
                        partPrefixCache.evictAll()
                        rev++
                    },
                    modifier = Modifier.fillMaxWidth().weight(1f),
                ) {
                Column(modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
                    if (deep) {
                        Text(
                            text = stringResource(R.string.berkas_count, shown?.size ?: 0) + when {
                                searching -> " \u2026"
                                hitsCapped -> " " + stringResource(R.string.berkas_search_capped)
                                else -> ""
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 6.dp),
                        )
                    }
                    when {
                        shown == null -> Text(
                            text = stringResource(R.string.berkas_fail),
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(top = 12.dp),
                        )
                        shown.isEmpty() -> Column {
                            if (showUp) UpRow(goUp)
                            EmptyState(
                                showIcon = !(loading || (deep && searching)),
                                text = stringResource(
                                    when {
                                        deep && searching -> R.string.berkas_searching
                                        deep && raw.isNullOrEmpty() ->
                                            if (scanQ.isEmpty()) R.string.berkas_flat_none else R.string.berkas_search_none
                                        loading -> R.string.berkas_loading
                                        !raw.isNullOrEmpty() -> R.string.berkas_cat_empty
                                        else -> R.string.berkas_empty
                                    },
                                ),
                            )
                        }
                        grid -> LazyVerticalGrid(
                            state = gridState,
                            columns = GridCells.Fixed(gridColumns()),
                            modifier = Modifier.fillMaxWidth().weight(1f),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp),
                            contentPadding = PaddingValues(top = 8.dp, bottom = 16.dp),
                        ) {
                            if (showUp && !selecting) item(key = "..") { UpCell(goUp) }
                            items(shown, key = { it.docId }) { e ->
                                val mark = if (e.isZip) {
                                    val m0 = recFor(t, e, sessions).let { r -> rememberZipMark(t, e, r, r != null && r.zipUri in busyZips) }
                                    if (e.docId in sisaIds) ZipMark(Mark.SISA, 0, 0) else m0
                                } else if (e.isPart && e.docId in sisaIds) {
                                    ZipMark(Mark.SISA_PART, 0, 0)
                                } else {
                                    null
                                }
                                GridCell(
                                    tree = t,
                                    e = e,
                                    onClick = { if (selecting) toggle(e) else tap(ctx, t, e, resumeOf(e), busy, active, onEnter, onMedia, onPartNoRec) },
                                    onMark = { onMarkEntry(e) },
                                    onLongClick = { if (selecting) toggle(e) else onMenu(e) },
                                    selecting = selecting,
                                    checked = picked.containsKey(e.docId),
                                    mark = mark,
                                    sorot = e.docId == sorot,
                                )
                            }
                        }
                        else -> LazyColumn(state = listState, modifier = Modifier.fillMaxWidth().weight(1f)) {
                            if (showUp && !selecting) item(key = "..") { UpRow(goUp) }
                            items(shown, key = { it.docId }) { e ->
                                val mark = if (e.isZip) {
                                    val m0 = recFor(t, e, sessions).let { r -> rememberZipMark(t, e, r, r != null && r.zipUri in busyZips) }
                                    if (e.docId in sisaIds) ZipMark(Mark.SISA, 0, 0) else m0
                                } else if (e.isPart && e.docId in sisaIds) {
                                    ZipMark(Mark.SISA_PART, 0, 0)
                                } else {
                                    null
                                }
                                ListRow(
                                    tree = t,
                                    e = e,
                                    onClick = { if (selecting) toggle(e) else tap(ctx, t, e, resumeOf(e), busy, active, onEnter, onMedia, onPartNoRec) },
                                    onMark = { onMarkEntry(e) },
                                    onLongClick = { if (selecting) toggle(e) else onMenu(e) },
                                    selecting = selecting,
                                    checked = picked.containsKey(e.docId),
                                    mark = mark,
                                    sorot = e.docId == sorot,
                                )
                            }
                        }
                    }
                }
                }
            }
            sheet?.let { r ->
                FileSheet(
                    req = r,
                    onDismiss = { sheet = null },
                    onOpen = { openDefault(ctx, t, r.e) },
                    onOpenWith = { openWith(ctx, t, r.e) },
                    onInfo = { info = r.e },
                    onVerify = { verifying = r.e },
                    onShare = { share(ctx, t, r.e) },
                    onCopy = { startClip(listOf(r.e), ClipOp.COPY) },
                    onCut = { startClip(listOf(r.e), ClipOp.CUT) },
                    onRename = { renaming = r.e },
                    onDelete = { confirmDel = r.e },
                    onResume = { r.resume?.let(onResumeSession) },
                    onRemux = { startRemux(r.e) },
                    onAudio = { startAudio(r.e) },
                )
            }
            partPick?.let { pk ->
                PartPickDialog(
                    pk = pk,
                    onDismiss = { partPick = null },
                    onPick = { c ->
                        partPick = null
                        sheet = SheetReq(pk.e, false, c)
                    },
                )
            }
            confirmDel?.let { e ->
                ConfirmDeleteDialog(ctx, t, scope, e, onDismiss = { confirmDel = null }) {
                    hits = hitsAfterDelete(hits, e)
                    rev++
                }
            }
            partDel?.let { e ->
                PartDeleteDialog(ctx, t, scope, e, busy, active, onDismiss = { partDel = null }) {
                    hits = hitsAfterDelete(hits, e)
                    rev++
                }
            }
            if (confirmSisa) {
                SisaDeleteDialog(
                    ctx = ctx,
                    t = t,
                    scope = scope,
                    sisa = sisa,
                    sisaPart = sisaPart,
                    entries = { entries },
                    curId = curId,
                    onDismiss = { confirmSisa = false },
                    onDone = {
                        sisaOnly = false
                        rev++
                    },
                )
            }
            renaming?.let { e ->
                RenameDialog(
                    e = e,
                    onDismiss = { renaming = null },
                    onConfirm = { n ->
                        renaming = null
                        launchRename(ctx, t, scope, e, n) { newId ->
                            hits = hitsAfterRename(hits, e, n, newId)
                            rev++
                        }
                    },
                )
            }
            if (confirmMany) {
                val list = pruneNested(picked.values)
                ConfirmManyDialog(ctx, t, scope, list, onDismiss = { confirmMany = false }) { r ->
                    hits = hitsAfterDeleteMany(hits, list, r.okIds)
                    exitSelect()
                    rev++
                }
            }
            if (creating) {
                CreateDialog(
                    onDismiss = { creating = false },
                    onConfirm = { n, folder ->
                        creating = false
                        launchCreate(ctx, t, scope, curId, n, folder, entries) { rev++ }
                    },
                )
            }
            BerkasRemux.name?.let { n ->
                RemuxProgressDialog(n)
            }
            BerkasRemux.spaceAlert?.let { s ->
                RemuxSpaceDialog(s.first, s.second) { BerkasRemux.spaceAlert = null }
            }
            // v0.36.457: kegagalan yang terjadi selagi layar ini belum tampil (unduhan folder di Service) diambil begitu tampil
            androidx.compose.runtime.LaunchedEffect(Unit) {
                app.dumulbungkus.media.RemuxLog.takePending()?.let { BerkasRemux.failAlert = it }
            }
            BerkasRemux.failAlert?.let { f ->
                RemuxFailDialog(f.name, f.reason, onSend = { sendRemuxLog(ctx, f) }, onDismiss = { BerkasRemux.failAlert = null })
            }
            if (BerkasClip.pasting) {
                PastingDialog()
            }
            info?.let { e ->
                InfoDialog(
                    e = e,
                    where = (names + listOfNotNull(e.parentPath.ifEmpty { null })).joinToString(" / "),
                    onDismiss = { info = null },
                )
            }
            verifying?.let { e ->
                VerifyDialog(
                    uri = docUri(t, e),
                    name = e.name,
                    size = e.size,
                    isZip = e.isZip,
                    onDismiss = { verifying = null },
                )
            }
        }
    }
}
