package app.dumulbungkus

import android.net.Uri
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.util.concurrent.ConcurrentHashMap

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
    val smallFirst: Boolean = false, // dahulukan file TeraBox < 50 MB (v0.35.13); tidak dipakai untuk coba ulang (items/merge)
)

/**
 * Jembatan sederhana antara layar dan service (keduanya satu proses).
 *
 * v0.35.12 (Fase 5a): keadaan satu unduhan dipindah ke [Slot]; hub memegang peta id -> [Slot]. Saat ini hanya ada satu
 * slot ([MAIN]) dan SEMUA anggota lama hub (`state`, `pending`, `paused`, `oldZip`, ...) meneruskan ke slot itu, jadi
 * pemanggil lama (layar, [DownloadService]) tidak berubah dan perilaku app sama persis. Fase 5c akan memakai slot per
 * sumber (TeraBox, Drive) dan memindahkan pemanggil ke `DownloadHub.slot(id)`.
 * Kalau proses mati, unduhan memang ikut berhenti dan state ini hilang; yang disimpan hanya penanda "terputus"
 * ([Sessions.markActive] / [Sessions.interrupted]) supaya Antrean menawarkan Lanjutkan.
 */
object DownloadHub {
    /** Id slot tunggal yang dipakai sekarang. */
    const val MAIN = "main"

    /** Keadaan satu unduhan: dulu semuanya global di [DownloadHub]. */
    class Slot {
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

    private val slots = ConcurrentHashMap<String, Slot>()

    /** Slot dengan id ini; dibuat kalau belum ada. */
    fun slot(id: String = MAIN): Slot = slots.getOrPut(id) { Slot() }

    private val main: Slot get() = slot(MAIN)

    // ---- Pintu lama: meneruskan ke slot MAIN (dihapus bertahap di Fase 5b/5c) ----

    val state: StateFlow<DownloadUi> get() = main.state

    var pending: PendingDownload?
        get() = main.pending
        set(v) { main.pending = v }

    var oldZip: Uri?
        get() = main.oldZip
        set(v) { main.oldZip = v }

    var finalZipName: String?
        get() = main.finalZipName
        set(v) { main.finalZipName = v }

    var newZip: Uri?
        get() = main.newZip
        set(v) { main.newZip = v }

    var paused: Boolean
        get() = main.paused
        set(v) { main.paused = v }

    var onPause: (() -> Unit)?
        get() = main.onPause
        set(v) { main.onPause = v }

    fun requestPaused(v: Boolean) = main.requestPaused(v)

    fun set(s: DownloadUi) = main.set(s)

    val isRunning: Boolean get() = main.isRunning
}
