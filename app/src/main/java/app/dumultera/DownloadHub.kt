package app.dumultera

import android.net.Uri
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Keadaan unduhan yang dilihat layar. Ditulis oleh [DownloadService], dibaca oleh MainActivity. */
sealed interface DownloadUi {
    object Idle : DownloadUi
    data class Running(val progress: ZipProgress, val speedBps: Long = 0L) : DownloadUi
    /** [retry]: share berisi file yang gagal saja (null kalau semua sukses), untuk tombol Coba ulang. */
    data class Finished(val total: Int, val failed: Int, val retry: ShareInfo? = null) : DownloadUi
    object Cancelled : DownloadUi
    data class Failed(val message: String, val detail: String?) : DownloadUi
}

/** Pesanan unduhan dari layar ke service: daftar file + lokasi zip yang dipilih user. */
class PendingDownload(
    val info: ShareInfo,
    val uri: Uri,
    val wifiOnly: Boolean = false,
    val keepFolders: Boolean = true,
)

/**
 * Jembatan sederhana antara layar dan service (keduanya satu proses).
 * Kalau proses mati, unduhan memang ikut berhenti, jadi tidak perlu disimpan permanen.
 */
object DownloadHub {
    private val _state = MutableStateFlow<DownloadUi>(DownloadUi.Idle)
    val state: StateFlow<DownloadUi> = _state

    @Volatile
    var pending: PendingDownload? = null

    fun set(s: DownloadUi) {
        _state.value = s
    }

    val isRunning: Boolean get() = _state.value is DownloadUi.Running
}
