package app.dumultera.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import android.system.Os
import androidx.activity.ComponentActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import app.dumultera.DlSession
import app.dumultera.DownloadHub
import app.dumultera.DownloadService
import app.dumultera.DownloadUi
import app.dumultera.FailedFile
import app.dumultera.MainViewModel
import app.dumultera.NetworkCheck
import app.dumultera.PendingDialog
import app.dumultera.PendingDownload
import app.dumultera.Prefs
import app.dumultera.RetryPlan
import app.dumultera.Sessions
import app.dumultera.ShareInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Alur memulai unduhan untuk layar Compose: izin notifikasi, cek ruang kosong, dialog Wi-Fi, mencatat sesi, lalu
 * menyerahkan pesanan ke [DownloadService]. Dialog yang menunggu keputusan disimpan di [MainViewModel.pendingDialog]
 * (selamat dari recreate Activity); tampilannya ada di [PendingDialogHost].
 *
 * Isinya sengaja mengikuti MainActivity lama (yang masih punya salinannya). Salinan lama dihapus saat UI lama dicopot.
 * Parameter [retry] dan [items] sudah ada supaya Coba ulang / Lanjutkan dari zip lama (Fase 1 langkah 6) tinggal memakai.
 */
class DownloadFlow(private val activity: ComponentActivity, private val vm: MainViewModel) {

    private val resolver get() = activity.contentResolver

    fun needsNotificationPermission(): Boolean =
        Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(activity, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED

    /** Pemilih zip selesai: cek ruang kosong di lokasi itu, lalu mulai (atau tanya dulu kalau ruangnya kurang). */
    fun startZip(uri: Uri) {
        val info = vm.selectedInfo() ?: return
        activity.lifecycleScope.launch {
            // + sedikit ruang untuk struktur zip
            val needed = info.files.sumOf { it.size } + 64L * 1024
            val free = withContext(Dispatchers.IO) { freeBytesAt(uri) }
            if (free == null || free >= needed) {
                begin(uri, info)
            } else {
                vm.pendingDialog = PendingDialog.Space(uri, info, null, needed, free)
            }
        }
    }

    /** Pemilih folder selesai (mode tanpa zip): file yang sudah ada dengan ukuran sama dilewati. */
    fun startFolder(tree: Uri) {
        val info = vm.selectedInfo() ?: return
        begin(tree, info, toFolder = true)
    }

    /** Opsi "hanya Wi-Fi" aktif tapi sedang di data seluler: tanya dulu. Selain itu langsung jalan. */
    private fun begin(
        uri: Uri,
        info: ShareInfo,
        retry: RetryPlan? = null,
        toFolder: Boolean = false,
        items: List<FailedFile>? = null,
    ) {
        val wifiOnly = Prefs.wifiOnly(activity)
        if (!wifiOnly || !NetworkCheck.isMetered(activity)) {
            launch(uri, info, wifiOnly, retry, toFolder, items)
            return
        }
        vm.pendingDialog = PendingDialog.Wifi(uri, info, retry, toFolder, items)
    }

    // ---------- keputusan dari dialog ----------

    fun spaceContinue(d: PendingDialog.Space) {
        vm.pendingDialog = null
        begin(d.uri, d.info, d.retry)
    }

    fun spaceCancel(d: PendingDialog.Space) {
        vm.pendingDialog = null
        discardEmptyZip(d.uri)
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

    /** Pemilih lokasi sudah membuat file zip kosong; hapus kalau user batal. */
    private fun discardEmptyZip(uri: Uri) {
        try {
            DocumentsContract.deleteDocument(resolver, uri)
        } catch (_: Exception) {
            // gagal dihapus tidak masalah, file kosong saja
        }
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
