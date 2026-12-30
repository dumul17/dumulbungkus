package app.dumulbungkus.ui

import android.content.Context
import android.net.Uri
import android.widget.Toast
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import app.dumulbungkus.R
import app.dumulbungkus.download.DownloadHub
import app.dumulbungkus.download.ZipProgress
import app.dumulbungkus.download.PartNames
import app.dumulbungkus.storage.Sessions
import app.dumulbungkus.core.formatSize
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/*
 * v0.36.337 (bedah BerkasScreen batch 14, penutup): dialog konfirmasi hapus (satu item, satu `.part`, sisa, banyak) dan
 * handler Ganti nama / Buat baru dipindah dari BerkasScreen.kt. Isinya sama; yang tadinya menulis state layar (`hits`,
 * `rev`, `sisaOnly`, `picked`) sekarang lewat callback yang dipasang layar dengan isi yang sama dan urutan yang sama
 * (state ditulis dulu, baru toast). Pekerjaan tetap jalan di `scope` layar (rememberCoroutineScope), jadi batal bersama
 * layar seperti dulu. Penyusunan ulang `hits` dipisah jadi fungsi murni ([hitsAfterDelete], [hitsAfterRename],
 * [hitsAfterDeleteMany]) supaya bisa dites. [writingNow] dan [partToast] di BerkasScreen.kt jadi `internal` (satu-satunya
 * ubahan di sana selain pemanggilnya).
 */

/** Daftar hasil cari rekursif sesudah [e] terhapus. */
internal fun hitsAfterDelete(hits: List<Entry>, e: Entry): List<Entry> = hits.filter { it.docId != e.docId }

/** Daftar hasil cari rekursif sesudah [e] diganti nama jadi [n]; [newId] null = dokumen lama hilang tanpa id baru, dibuang dari daftar. */
internal fun hitsAfterRename(hits: List<Entry>, e: Entry, n: String, newId: String?): List<Entry> =
    if (newId != null) {
        hits.map {
            if (it.docId == e.docId) {
                Entry(newId, n, e.mime, e.size, e.modified, e.flags).also { x ->
                    x.parentPath = e.parentPath
                    x.parentId = e.parentId
                }
            } else {
                it
            }
        }
    } else {
        hits.filter { it.docId != e.docId }
    }

/** Daftar hasil cari rekursif sesudah hapus banyak: yang terhapus dan isi folder yang terhapus ikut hilang. */
internal fun hitsAfterDeleteMany(hits: List<Entry>, list: List<Entry>, okIds: Set<String>): List<Entry> {
    val goneDirs = list.filter { it.isDir && it.docId in okIds }
    return hits.filter { h -> h.docId !in okIds && goneDirs.none { d -> under(h, d) } }
}

/** Konfirmasi hapus satu file atau folder; [onDeleted] dipanggil di layar (daftar dibaca ulang) sebelum toast "terhapus". */
@Composable
internal fun ConfirmDeleteDialog(
    ctx: Context,
    t: Uri,
    scope: CoroutineScope,
    e: Entry,
    onDismiss: () -> Unit,
    onDeleted: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.berkas_delete_title)) },
        text = {
            Text(stringResource(if (e.isDir) R.string.berkas_delete_folder_msg else R.string.berkas_delete_msg, e.name))
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onDismiss()
                    scope.launch {
                        when (withContext(Dispatchers.IO) { deleteEntry(ctx, t, e) }) {
                            OpResult.OK -> {
                                onDeleted()
                                GlassToast.makeText(ctx, R.string.berkas_deleted, Toast.LENGTH_SHORT).show()
                            }
                            OpResult.NO_PERMISSION ->
                                GlassToast.makeText(ctx, R.string.berkas_no_write, Toast.LENGTH_LONG).show()
                            OpResult.FAILED ->
                                GlassToast.makeText(ctx, R.string.berkas_delete_fail, Toast.LENGTH_SHORT).show()
                        }
                    }
                },
            ) { Text(stringResource(R.string.berkas_delete)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.btn_cancel)) } },
    )
}

/** Konfirmasi hapus satu `.part` (tahan lama); dicek lagi saat dikonfirmasi apakah unduhan mulai menulisnya. */
@Composable
internal fun PartDeleteDialog(
    ctx: Context,
    t: Uri,
    scope: CoroutineScope,
    e: Entry,
    busy: Boolean,
    active: () -> List<ZipProgress>,
    onDismiss: () -> Unit,
    onDeleted: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.berkas_part_del_title)) },
        text = { Text(stringResource(R.string.berkas_part_del_msg, e.name, formatSize(e.size.coerceAtLeast(0L)))) },
        confirmButton = {
            TextButton(
                onClick = {
                    onDismiss()
                    scope.launch {
                        // dicek lagi: unduhan bisa saja mulai menulis `.part` ini selagi dialog terbuka
                        val writing = writingNow(e, active())
                        if (writing != null) {
                            partToast(ctx, e, busy, writing)
                            return@launch
                        }
                        val res = withContext(Dispatchers.IO) {
                            deleteEntry(ctx, t, e).also { r0 ->
                                if (r0 == OpResult.OK) forgetPartIdentity(ctx, t, e, Sessions.load(ctx))
                            }
                        }
                        when (res) {
                            OpResult.OK -> {
                                onDeleted()
                                GlassToast.makeText(ctx, R.string.berkas_deleted, Toast.LENGTH_SHORT).show()
                            }
                            OpResult.NO_PERMISSION ->
                                GlassToast.makeText(ctx, R.string.berkas_no_write, Toast.LENGTH_LONG).show()
                            OpResult.FAILED ->
                                GlassToast.makeText(ctx, R.string.berkas_delete_fail, Toast.LENGTH_SHORT).show()
                        }
                    }
                },
            ) { Text(stringResource(R.string.berkas_delete)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.btn_cancel)) } },
    )
}

/**
 * v0.36.590: teks dialog Hapus sisa mengikuti isi daftarnya: cuma `.part` tidak menyebut zip, cuma zip tidak
 * menyebut `.part`, campuran menyebut dua-duanya. Daftar kosong tidak pernah membuka dialog; jatuh ke teks campuran.
 */
internal fun sisaMsgRes(hasZip: Boolean, hasPart: Boolean): Int = when {
    hasZip && !hasPart -> R.string.berkas_sisa_msg_zip
    hasPart && !hasZip -> R.string.berkas_sisa_msg_part
    else -> R.string.berkas_sisa_msg
}

/**
 * Konfirmasi Hapus sisa (zip sisa + `.part` sisa). [entries] dibaca saat dikonfirmasi (bukan saat dialog dibuat), sama seperti
 * dulu; [onDone] (layar: `sisaOnly = false; rev++`) dipanggil sesudah semua penghapusan, sebelum toast ringkasan.
 */
@Composable
internal fun SisaDeleteDialog(
    ctx: Context,
    t: Uri,
    scope: CoroutineScope,
    sisa: List<SisaHit>,
    sisaPart: List<PartSisa>,
    entries: () -> List<Entry>?,
    curId: String?,
    onDismiss: () -> Unit,
    onDone: () -> Unit,
) {
    val nama = sisa.map { it.e.name } + sisaPart.map { it.e.name }
    // v0.36.590 r2: yang boleh dihapus hanya yang ditampilkan dialog ini; hitung ulang saat konfirmasi hanya
    // membuktikan yang ditampilkan masih sisa sekarang, bukan menambah sisa jenis lain yang tidak disebut teksnya
    val sisaIds = sisa.mapTo(HashSet()) { it.e.docId }
    val sisaPartIds = sisaPart.mapTo(HashSet()) { it.e.docId }
    val totalSisa = sisa.sumOf { it.e.size.coerceAtLeast(0L) } + sisaPart.sumOf { it.e.size.coerceAtLeast(0L) }
    val daftar = nama.take(8).joinToString("\n") { "\u2022 $it" } + if (nama.size > 8) "\n\u2026" else ""
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.berkas_sisa_title, nama.size)) },
        text = { Text(stringResource(sisaMsgRes(sisa.isNotEmpty(), sisaPart.isNotEmpty()), formatSize(totalSisa), daftar)) },
        confirmButton = {
            TextButton(
                onClick = {
                    onDismiss()
                    scope.launch {
                        // dihitung ulang dari catatan dan zip saat ini: yang dihapus hanya yang masih sisa sekarang
                        val fresh = findSisa(
                            ctx,
                            t,
                            entries().orEmpty(),
                            withContext(Dispatchers.IO) { Sessions.load(ctx) },
                            DownloadHub.busyZips(),
                        ).filter { it.e.docId in sisaIds }
                        // `.part` dibandingkan ulang byte demi byte dari daftar folder yang baru dibaca
                        val freshPart = findSisaPart(
                            ctx,
                            t,
                            withContext(Dispatchers.IO) { curId?.let { listDir(ctx, t, it) } }.orEmpty(),
                            DownloadHub.inFlight().any { it.toFolder },
                            false,
                        ).filter { it.e.docId in sisaPartIds }
                        var ok = 0
                        var failed = 0
                        var denied = false
                        for (h in fresh) {
                            if (denied) {
                                failed++
                            } else {
                                val res = withContext(Dispatchers.IO) {
                                    deleteEntry(ctx, t, h.e).also { r0 ->
                                        if (r0 == OpResult.OK) Sessions.removeSession(ctx, h.rec)
                                    }
                                }
                                when (res) {
                                    OpResult.OK -> ok++
                                    OpResult.NO_PERMISSION -> {
                                        denied = true
                                        failed++
                                    }
                                    OpResult.FAILED -> failed++
                                }
                            }
                        }
                        for (h in freshPart) {
                            // unduhan folder yang mulai di tengah penghapusan: `.part` tidak disentuh lagi
                            if (denied || DownloadHub.inFlight().any { it.toFolder }) {
                                failed++
                                continue
                            }
                            val res = withContext(Dispatchers.IO) {
                                deleteEntry(ctx, t, h.e).also { r0 ->
                                    if (r0 == OpResult.OK) forgetPartIdentity(ctx, t, h.e, Sessions.load(ctx))
                                }
                            }
                            when (res) {
                                OpResult.OK -> ok++
                                OpResult.NO_PERMISSION -> {
                                    denied = true
                                    failed++
                                }
                                OpResult.FAILED -> failed++
                            }
                        }
                        onDone()
                        val msg = when {
                            fresh.isEmpty() && freshPart.isEmpty() -> ctx.getString(R.string.berkas_sisa_none)
                            denied && ok == 0 -> ctx.getString(R.string.berkas_no_write)
                            ok == 0 -> ctx.getString(R.string.berkas_delete_fail)
                            failed == 0 -> ctx.getString(R.string.berkas_deleted_many, ok)
                            else -> ctx.getString(R.string.berkas_deleted_some, ok, failed)
                        }
                        GlassToast.makeText(ctx, msg, if (denied && ok == 0) Toast.LENGTH_LONG else Toast.LENGTH_SHORT).show()
                    }
                },
            ) { Text(stringResource(R.string.berkas_sisa_delete)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.btn_cancel)) } },
    )
}

/** Konfirmasi hapus banyak ([list] sudah lewat [pruneNested]); [onDeleted] menerima hasilnya sebelum toast ringkasan (layar: susun ulang `hits`, keluar mode pilih, `rev++`). */
@Composable
internal fun ConfirmManyDialog(
    ctx: Context,
    t: Uri,
    scope: CoroutineScope,
    list: List<Entry>,
    onDismiss: () -> Unit,
    onDeleted: (BatchResult) -> Unit,
) {
    val dirCount = list.count { it.isDir }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.berkas_delete_title)) },
        text = {
            Text(
                if (dirCount > 0) {
                    stringResource(R.string.berkas_delete_many_dirs_msg, list.size, dirCount)
                } else {
                    stringResource(R.string.berkas_delete_many_msg, list.size)
                },
            )
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onDismiss()
                    scope.launch {
                        val r = withContext(Dispatchers.IO) { deleteMany(ctx, t, list) }
                        onDeleted(r)
                        val denied = r.ok == 0 && r.noPermission
                        val msg = when {
                            denied -> ctx.getString(R.string.berkas_no_write)
                            r.ok == 0 -> ctx.getString(R.string.berkas_delete_fail)
                            r.failed == 0 -> ctx.getString(R.string.berkas_deleted_many, r.ok)
                            else -> ctx.getString(R.string.berkas_deleted_some, r.ok, r.failed)
                        }
                        GlassToast.makeText(ctx, msg, if (denied) Toast.LENGTH_LONG else Toast.LENGTH_SHORT).show()
                    }
                },
            ) { Text(stringResource(R.string.berkas_delete)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.btn_cancel)) } },
    )
}

/** [n] sudah dipakai saudara selain [selfId] (sisa `.part` ikut dihitung); null = isi folder induk tidak terbaca. */
internal fun namaTerpakai(siblings: List<Entry>?, selfId: String, n: String): Boolean? =
    siblings?.let { list -> PartNames.dipakai(n, list.filter { it.docId != selfId }.mapTo(HashSet()) { it.name.lowercase() }) }

/**
 * Ganti nama [e] jadi [n] (dialognya sudah ditutup layar): `.part` ditolak, selebihnya di [scope]. Nama kembar diperiksa ke
 * folder induk [e] yang sebenarnya (juga untuk hasil cari rekursif); induk tidak terbaca = tidak diganti nama.
 * [onRenamed] menerima id dokumen baru (null = tak ada).
 */
internal fun launchRename(
    ctx: Context,
    t: Uri,
    scope: CoroutineScope,
    e: Entry,
    n: String,
    onRenamed: (String?) -> Unit,
) {
    when {
        PartNames.isPart(n) ->
            GlassToast.makeText(ctx, R.string.berkas_name_part, Toast.LENGTH_SHORT).show()
        else -> scope.launch {
            var taken: Boolean? = null
            val done = withContext(Dispatchers.IO) {
                val siblings = if (e.parentId.isEmpty()) null else listDir(ctx, t, e.parentId)
                taken = namaTerpakai(siblings, e.docId, n)
                if (taken == false) renameEntry(ctx, t, e, n) else null
            }
            if (done == null) {
                val msg = if (taken == true) R.string.berkas_name_exists else R.string.berkas_rename_fail
                GlassToast.makeText(ctx, msg, Toast.LENGTH_SHORT).show()
                return@launch
            }
            val (res, newId) = done
            when (res) {
                OpResult.OK -> onRenamed(newId)
                OpResult.NO_PERMISSION ->
                    GlassToast.makeText(ctx, R.string.berkas_no_write, Toast.LENGTH_LONG).show()
                OpResult.FAILED ->
                    GlassToast.makeText(ctx, R.string.berkas_rename_fail, Toast.LENGTH_SHORT).show()
            }
        }
    }
}

/** Buat file atau folder [n] di [parent] (dialognya sudah ditutup layar); [parent] null = tidak melakukan apa-apa. Aturan `.part` dan nama kembar sama dengan [launchRename]. */
internal fun launchCreate(
    ctx: Context,
    t: Uri,
    scope: CoroutineScope,
    parent: String?,
    n: String,
    folder: Boolean,
    entries: List<Entry>?,
    onCreated: () -> Unit,
) {
    when {
        parent == null -> {}
        PartNames.isPart(n) ->
            GlassToast.makeText(ctx, R.string.berkas_name_part, Toast.LENGTH_SHORT).show()
        entries?.any { it.name.equals(n, ignoreCase = true) } == true ->
            GlassToast.makeText(ctx, R.string.berkas_name_exists, Toast.LENGTH_SHORT).show()
        else -> scope.launch {
            when (withContext(Dispatchers.IO) { createEntry(ctx, t, parent, n, folder) }) {
                OpResult.OK -> {
                    onCreated()
                    GlassToast.makeText(ctx, R.string.berkas_created, Toast.LENGTH_SHORT).show()
                }
                OpResult.NO_PERMISSION ->
                    GlassToast.makeText(ctx, R.string.berkas_no_write, Toast.LENGTH_LONG).show()
                OpResult.FAILED ->
                    GlassToast.makeText(ctx, R.string.berkas_create_fail, Toast.LENGTH_SHORT).show()
            }
        }
    }
}
