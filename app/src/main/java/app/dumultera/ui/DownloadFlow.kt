package app.dumultera.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import android.system.Os
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.core.content.ContextCompat
import androidx.documentfile.provider.DocumentFile
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewModelScope
import app.dumultera.DlSession
import app.dumultera.DownloadHub
import app.dumultera.DownloadService
import app.dumultera.DownloadUi
import app.dumultera.FailedFile
import app.dumultera.FolderSink
import app.dumultera.MainViewModel
import app.dumultera.NetworkCheck
import app.dumultera.PendingDialog
import app.dumultera.PendingDownload
import app.dumultera.Prefs
import app.dumultera.R
import app.dumultera.RetryPlan
import app.dumultera.Sessions
import app.dumultera.ShareInfo
import app.dumultera.ZipDownloader
import app.dumultera.formatSize
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Alur memulai unduhan untuk layar Compose: izin notifikasi, cek ruang kosong, dialog Wi-Fi, mencatat sesi, lalu
 * menyerahkan pesanan ke [DownloadService]. Dialog yang menunggu keputusan disimpan di [MainViewModel.pendingDialog]
 * (selamat dari recreate Activity); tampilannya ada di [PendingDialogHost].
 *
 * Isinya sengaja mengikuti MainActivity lama (yang masih punya salinannya). Salinan lama dihapus saat UI lama dicopot.
 * Coba ulang (zip dan folder) dan penawaran hapus zip lama ada di sini (langkah 6b); Lanjutkan dari zip lama menyusul (6c).
 */
class DownloadFlow(private val activity: ComponentActivity, private val vm: MainViewModel) {

    private val resolver get() = activity.contentResolver

    fun needsNotificationPermission(): Boolean =
        Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(activity, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED

    /**
     * Pemilih zip selesai: cek ruang kosong di lokasi itu, lalu mulai (atau tanya dulu kalau ruangnya kurang).
     * Kalau ada [MainViewModel.retryInfo] ini coba ulang: zip lama + file gagal digabung ke zip baru ini.
     */
    fun startZip(uri: Uri) {
        val retry = vm.retryInfo
        vm.retryInfo = null
        val info = if (retry != null) ShareInfo(title = "", files = retry.failed.map { it.file }) else vm.selectedInfo() ?: return
        activity.lifecycleScope.launch {
            // + sedikit ruang untuk struktur zip; zip gabungan memuat isi zip lama + file gagal (bagian terpotong ikut
            // dihitung penuh, jadi sedikit berlebih). [full]: zip lama sudah tercakup di rencana, tidak ditambahkan lagi
            val needed = info.files.sumOf { it.size } + 64L * 1024 +
                (if (retry != null && !retry.full) withContext(Dispatchers.IO) { sizeOf(retry.source) } else 0L)
            val free = withContext(Dispatchers.IO) { freeBytesAt(uri) }
            if (free == null || free >= needed) {
                begin(uri, info, retry)
            } else {
                vm.pendingDialog = PendingDialog.Space(uri, info, retry, needed, free)
            }
        }
    }

    /** Coba ulang mode folder: unduh lagi file yang gagal ke folder yang sama (folder sudah dikenal, tanpa pemilih). */
    fun startFolderRetry(plan: RetryPlan) {
        val info = ShareInfo(title = "", files = plan.failed.map { it.file })
        begin(plan.source, info, toFolder = true, items = plan.failed)
    }

    /** Nama usulan zip gabungan: nama zip lama + " (lengkap)". Nama bisa diubah user di pemilih lokasi. */
    fun retryZipName(source: Uri): String {
        val base = (displayNameOf(source) ?: "terabox.zip").removeSuffix(".zip").removeSuffix(" (lengkap)")
        return "$base (lengkap).zip"
    }

    /**
     * Pemilih folder selesai (mode tanpa zip): cek ruang kosong di folder itu, lalu mulai. File yang sudah ada dengan
     * ukuran sama dilewati, jadi kalau jumlah penuhnya melebihi ruang, yang sudah utuh di folder dikurangkan dulu
     * sebelum menanyakan.
     */
    fun startFolder(tree: Uri) {
        val info = vm.selectedInfo() ?: return
        activity.lifecycleScope.launch {
            val total = info.files.sumOf { it.size } + 64L * 1024
            val free = withContext(Dispatchers.IO) { freeBytesAtFolder(tree) }
            if (free == null || free >= total) {
                begin(tree, info, toFolder = true)
                return@launch
            }
            val needed = withContext(Dispatchers.IO) { remainingBytes(tree, info) } ?: total
            if (free >= needed) {
                begin(tree, info, toFolder = true)
            } else {
                vm.pendingDialog = PendingDialog.Space(tree, info, null, needed, free, toFolder = true)
            }
        }
    }

    /** Ruang yang masih dibutuhkan di folder [tree]: file yang sudah utuh di sana tidak dihitung. Null kalau tidak terbaca. */
    private fun remainingBytes(tree: Uri, info: ShareInfo): Long? = try {
        val sink = FolderSink(activity, tree)
        ZipDownloader().plan(info, Prefs.keepFolders(activity))
            .filter { !sink.has(it.name, it.file.size) }
            .sumOf { it.file.size } + 64L * 1024
    } catch (_: Exception) {
        null
    }

    /** Opsi "hanya Wi-Fi" aktif tapi koneksi aktif bukan Wi-Fi (data seluler): tanya dulu. Selain itu langsung jalan. */
    private fun begin(
        uri: Uri,
        info: ShareInfo,
        retry: RetryPlan? = null,
        toFolder: Boolean = false,
        items: List<FailedFile>? = null,
    ) {
        val wifiOnly = Prefs.wifiOnly(activity)
        if (!wifiOnly || !NetworkCheck.notOnWifi(activity)) {
            launch(uri, info, wifiOnly, retry, toFolder, items)
            return
        }
        vm.pendingDialog = PendingDialog.Wifi(uri, info, retry, toFolder, items)
    }

    // ---------- keputusan dari dialog ----------

    fun spaceContinue(d: PendingDialog.Space) {
        vm.pendingDialog = null
        begin(d.uri, d.info, d.retry, d.toFolder)
    }

    fun spaceCancel(d: PendingDialog.Space) {
        vm.pendingDialog = null
        // folder pilihan user jangan pernah dihapus; hanya zip kosong buatan pemilih lokasi yang dibuang
        if (!d.toFolder) discardEmptyZip(d.uri)
    }

    /** [wifiOnly] true = tunggu Wi-Fi; false = pakai data seluler untuk unduhan ini saja. */
    fun wifiChoose(d: PendingDialog.Wifi, wifiOnly: Boolean) {
        vm.pendingDialog = null
        launch(d.uri, d.info, wifiOnly, d.retry, d.toFolder, d.items)
    }

    fun wifiCancel(d: PendingDialog.Wifi) {
        vm.pendingDialog = null
        // folder pilihan user jangan pernah dihapus; hanya zip kosong buatan pemilih lokasi yang dibuang
        if (!d.toFolder) discardEmptyZip(d.uri)
    }

    // ---------- zip lama setelah coba ulang ----------

    /**
     * Dipanggil layar tiap unduhan selesai. Kalau zip gabungan baru jadi, zip lama tinggal makan ruang: dihapus
     * otomatis kalau user memilih begitu dan zip baru ukurannya masuk akal (tidak lebih kecil dari zip lama),
     * selain itu ditanya dulu. Sekali per unduhan: [DownloadHub.oldZip] dikosongkan dulu supaya tidak ada dialog dobel.
     */
    fun onFinished() {
        val old = DownloadHub.oldZip ?: return
        DownloadHub.oldZip = null
        val fresh = DownloadHub.newZip
        DownloadHub.newZip = null
        vm.viewModelScope.launch {
            val oldSize = withContext(Dispatchers.IO) { sizeOf(old) }
            val freshSize = withContext(Dispatchers.IO) { fresh?.let { sizeOf(it) } ?: 0L }
            val safe = fresh != null && freshSize > 0 && freshSize + 64L * 1024 >= oldSize
            if (Prefs.autoDeleteOldZip(activity) && safe) {
                deleteOldZip(old)
            } else {
                // nama dan ukuran supaya jelas apa yang dihapus
                val name = withContext(Dispatchers.IO) { displayNameOf(old) } ?: activity.getString(R.string.old_zip_unnamed)
                val label = if (oldSize > 0) "$name (${formatSize(oldSize)})" else name
                vm.pendingDialog = PendingDialog.OldZip(old, label)
            }
        }
    }

    fun oldZipDelete(d: PendingDialog.OldZip) {
        vm.pendingDialog = null
        deleteOldZip(d.old)
    }

    /** Hapus sekarang dan nyalakan opsi hapus zip lama otomatis (sama dengan checkbox di Opsi). */
    fun oldZipAlways(d: PendingDialog.OldZip) {
        vm.pendingDialog = null
        Prefs.setAutoDeleteOldZip(activity, true)
        deleteOldZip(d.old)
    }

    fun oldZipKeep() {
        vm.pendingDialog = null
    }

    private fun deleteOldZip(old: Uri) {
        val ok = try {
            DocumentsContract.deleteDocument(resolver, old)
        } catch (_: Exception) {
            false
        }
        if (ok) Sessions.remove(activity, old.toString())
        Toast.makeText(activity, if (ok) R.string.old_zip_deleted else R.string.old_zip_fail, Toast.LENGTH_LONG).show()
    }

    // ---------- mulai unduhan ----------

    private fun launch(
        uri: Uri,
        info: ShareInfo,
        wifiOnly: Boolean,
        retry: RetryPlan? = null,
        toFolder: Boolean = false,
        items: List<FailedFile>? = null,
    ) {
        try {
            resolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
            )
        } catch (_: Exception) {
            // tidak semua penyedia dokumen mendukung izin permanen; izin sementara sudah cukup
        }
        if (!toFolder) recordSession(uri, info, retry)
        DownloadHub.pending = PendingDownload(info, uri, wifiOnly, Prefs.keepFolders(activity), retry, toFolder, items)
        DownloadHub.set(DownloadUi.Idle)
        ContextCompat.startForegroundService(activity, Intent(activity, DownloadService::class.java))
    }

    /** Catat daftar unduhan zip ini supaya "Lanjutkan dari zip lama" mengenalinya tanpa Cek dan memilih file lagi. */
    private fun recordSession(uri: Uri, info: ShareInfo, retry: RetryPlan?) {
        // coba ulang biasa hanya membawa file yang gagal: daftar lengkapnya diwarisi dari catatan zip lama
        val prev = retry?.let { Sessions.find(activity, it.source.toString(), null) }
        val full = retry == null || retry.full
        val paths = if (full || prev == null) info.files.map { it.path } else prev.paths
        val link = if (full) vm.currentLink else prev?.link ?: vm.currentLink
        val keep = if (full) Prefs.keepFolders(activity) else prev?.keepFolders ?: Prefs.keepFolders(activity)
        val title = when {
            retry == null -> info.title
            retry.full -> vm.check.value.info?.title.orEmpty()
            else -> prev?.title.orEmpty()
        }
        runCatching {
            Sessions.add(
                activity,
                DlSession(uri.toString(), displayNameOf(uri).orEmpty(), link, title, paths, keep, System.currentTimeMillis()),
            )
        }
    }

    // ---------- bantuan ----------

    /** Sisa ruang di penyimpanan tempat [uri] berada (bisa kartu SD), atau null kalau tidak bisa dicek. */
    private fun freeBytesAt(uri: Uri): Long? = try {
        resolver.openFileDescriptor(uri, "w")?.use { pfd ->
            val st = Os.fstatvfs(pfd.fileDescriptor)
            st.f_bavail * st.f_frsize
        }
    } catch (_: Exception) {
        null
    }

    /**
     * Sisa ruang di penyimpanan tempat folder [tree] berada. Folder tidak bisa ditanya langsung, jadi dibuat file
     * kecil sementara di dalamnya, ditanyakan, lalu dihapus. Null kalau tidak bisa (folder tidak bisa ditulis, dll.).
     */
    private fun freeBytesAtFolder(tree: Uri): Long? {
        var probe: DocumentFile? = null
        return try {
            probe = DocumentFile.fromTreeUri(activity, tree)?.createFile("application/octet-stream", ".dumultera-probe")
            probe?.let { freeBytesAt(it.uri) }
        } catch (_: Exception) {
            null
        } finally {
            try {
                probe?.delete()
            } catch (_: Exception) {
                // file sementara tertinggal tidak masalah (kosong)
            }
        }
    }

    /** Pemilih lokasi sudah membuat file zip kosong; hapus kalau user batal. */
    private fun discardEmptyZip(uri: Uri) {
        try {
            DocumentsContract.deleteDocument(resolver, uri)
        } catch (_: Exception) {
            // gagal dihapus tidak masalah, file kosong saja
        }
    }

    /** Ukuran file [uri] dalam byte; 0 kalau tidak terbaca. */
    private fun sizeOf(uri: Uri): Long = try {
        resolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)
            ?.use { if (it.moveToFirst() && !it.isNull(0)) it.getLong(0) else 0L } ?: 0L
    } catch (_: Exception) {
        0L
    }

    private fun displayNameOf(uri: Uri): String? = try {
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { if (it.moveToFirst()) it.getString(0) else null }
    } catch (_: Exception) {
        null
    }

    companion object {
        /**
         * Nama share untuk nama zip. Kadang "title" dari TeraBox ternyata nama salah satu file (mis. "002.mp4" untuk
         * share berisi 184 file); kalau begitu pakai nama folder teratas, bukan nama file itu.
         */
        private fun shareName(info: ShareInfo): String {
            val t = info.title.trim('/').substringAfterLast('/')
            val titleIsAFile = t.isNotEmpty() && info.files.size > 1 && info.files.any { it.name == t }
            if (t.isNotEmpty() && !titleIsAFile) return t
            val tops = info.files
                .map { it.path.replace('\\', '/').trim('/') }
                .filter { it.contains('/') }
                .map { it.substringBefore('/') }
                .toSet()
            val allInFolders = info.files.all { it.path.replace('\\', '/').trim('/').contains('/') }
            return if (tops.size == 1 && allInFolders) tops.first() else ""
        }

        /** Nama usulan file zip di pemilih lokasi; [info] hasil Cek penuh (bukan hanya yang dicentang). */
        fun zipFileName(info: ShareInfo): String {
            val base = shareName(info)
                .replace(Regex("[\\\\/:*?\"<>|\\r\\n]+"), "_")
                .trim()
                .ifEmpty { "terabox" }
            return "$base.zip"
        }
    }
}
