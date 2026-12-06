package app.dumulbungkus

import android.net.Uri
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Keadaan unduhan yang dilihat layar. Ditulis oleh [DownloadService], dibaca oleh layar Compose. */
sealed interface DownloadUi {
    object Idle : DownloadUi
    data class Running(
        val progress: ZipProgress,
        val speedBps: Long = 0L,
        val paused: Boolean = false,
        val slow: Bandwidth.Slow = Bandwidth.Slow.NONE, // penjelasan kenapa lambat (v0.31.2)
    ) : DownloadUi
    /** [retry]: bahan tombol Coba ulang (null kalau semua sukses); [merged]: zip ini hasil gabungan coba ulang. */
    data class Finished(
        val total: Int,
        val failed: Int,
        val retry: RetryPlan? = null,
        val merged: Boolean = false,
        val toFolder: Boolean = false, // hasilnya file di folder, bukan zip
    ) : DownloadUi
    /** [toFolder]: mode folder, jadi file yang belum selesai disimpan (.part) dan bisa dilanjutkan. */
    data class Cancelled(val toFolder: Boolean = false) : DownloadUi
    data class Failed(val message: String, val detail: String?) : DownloadUi
}

/**
 * Bahan coba ulang: tujuan yang barusan jadi ([source]: zip, atau folder kalau [folder]) dan file yang gagal / terpotong.
 * Mode zip: digabung ke zip baru. Mode folder: diunduh ulang ke folder yang sama.
 * [full]: zip lama dipilih user (mis. setelah app ditutup paksa), jadi [failed] berisi seluruh rencana unduhan dan
 * yang sudah utuh di zip lama cukup disalin; zip lama sudah tercakup di zip baru, jadi tidak dihitung dua kali untuk ruang.
 */
class RetryPlan(val source: Uri, val failed: List<FailedFile>, val folder: Boolean = false, val full: Boolean = false)

/** Pesanan unduhan dari layar ke service: daftar file + lokasi zip yang dipilih user. */
class PendingDownload(
    val info: ShareInfo,
    val uri: Uri,
    val wifiOnly: Boolean = false,
    val keepFolders: Boolean = true,
    val merge: RetryPlan? = null, // kalau ada: gabungkan zip lama ini + unduh ulang yang gagal
    val toFolder: Boolean = false, // [uri] adalah folder (tree) tujuan, bukan file zip
    val items: List<FailedFile>? = null, // mode folder: daftar file beserta namanya (coba ulang); null = hitung dari [info]
    val finalName: String? = null, // zip gabungan di folder zip tersimpan: nama akhirnya setelah zip lama diganti
)

/**
 * Jembatan sederhana antara layar dan service (keduanya satu proses).
 * FASE 5 (antrean): ini satu job, satu state, dan [oldZip]/[newZip] global, jadi harus dibongkar jadi per-job
 * (mis. antrean berisi pesanan + keadaannya masing-masing) sebelum bisa mengantri beberapa unduhan.
 * Kalau proses mati, unduhan memang ikut berhenti dan state ini hilang; yang disimpan hanya penanda "terputus"
 * ([Sessions.markActive] / [Sessions.interrupted]) supaya Antrean menawarkan Lanjutkan.
 */
object DownloadHub {
    private val _state = MutableStateFlow<DownloadUi>(DownloadUi.Idle)
    val state: StateFlow<DownloadUi> = _state

    @Volatile
    var pending: PendingDownload? = null

    /** Zip lama yang sudah tercakup di zip gabungan; layar menawarkan menghapusnya sekali, lalu mengosongkan ini. */
    @Volatile
    var oldZip: Uri? = null

    /** Nama akhir zip gabungan kalau zip lama harus diganti (folder zip tersimpan); null = alur lama (tanya hapus zip lama). */
    @Volatile
    var finalZipName: String? = null

    /** Zip gabungan yang barusan jadi; dipakai layar untuk memastikan ukurannya masuk akal sebelum zip lama dihapus otomatis. */
    @Volatile
    var newZip: Uri? = null

    /** User menekan Jeda: unduhan berhenti sementara dan menunggu [requestPaused] (false) untuk lanjut. */
    @Volatile
    var paused: Boolean = false

    /** Diisi service selama unduhan jalan: memutus koneksi yang sedang berjalan supaya Jeda langsung berlaku. */
    @Volatile
    var onPause: (() -> Unit)? = null

    fun requestPaused(v: Boolean) {
        paused = v
        if (v) onPause?.invoke()
        val s = _state.value
        if (s is DownloadUi.Running) _state.value = s.copy(paused = v) // tombol langsung berubah, tanpa menunggu progres berikutnya
    }

    fun set(s: DownloadUi) {
        _state.value = s
    }

    val isRunning: Boolean get() = _state.value is DownloadUi.Running
}
