package app.dumulbungkus

import kotlinx.coroutines.Job

/**
 * v0.35.70 (Fase 5c-3): satu jalur unduhan di [DownloadService]. Semua status yang dulu tersebar sebagai properti
 * service dan hanya berlaku untuk "item yang sedang berjalan" dikumpulkan di sini: [slot] (keadaan untuk layar,
 * termasuk Jeda), [downloader] (koneksi yang bisa diputus), [itemJob], [currentItemId], [userCancelled], dan
 * [keepOnCancel]. Service masih memegang satu jalur untuk semua sumber, jadi perilakunya tidak berubah; 5c-5
 * akan membuat satu jalur per sumber.
 *
 * [DownloadService.run] dan pembantunya menerima jalur sebagai parameter, jadi dua jalur nanti tidak berbagi
 * status Batal, Jeda, atau item aktif. Pembuatan, wakelock, dan loop pengambil item masih dipegang service.
 */
class Lane(
    /** Keadaan unduhan yang dilihat layar untuk jalur ini; sekarang selalu [DownloadHub.MAIN]. */
    val slot: DownloadHub.Slot,
    /** Pengunduh milik jalur ini: [ZipDownloader.abortActive] hanya memutus koneksi jalur ini. */
    val downloader: ZipDownloader,
) {
    /** Item yang sedang berjalan; Batal hanya membatalkan ini (null = tidak ada). */
    @Volatile
    var itemJob: Job? = null

    /** Id item yang sedang berjalan (-1 = tidak ada). */
    @Volatile
    var currentItemId: Long = -1L

    /** User menekan Batal. Dipakai supaya hasil akhir selalu "Dibatalkan", apa pun yang dilempar koneksi yang diputus. */
    @Volatile
    var userCancelled: Boolean = false

    /** Pilihan user di dialog Batal untuk item ini: simpan progres (true) atau hapus (false). */
    @Volatile
    var keepOnCancel: Boolean = false

    /** Ada item yang sedang berjalan di jalur ini. */
    val isActive: Boolean get() = itemJob?.isActive == true

    /** Item baru mulai: status Batal item sebelumnya dibersihkan. */
    fun beginItem(id: Long) {
        currentItemId = id
        userCancelled = false
        keepOnCancel = false
    }

    /** Item berakhir (apa pun hasilnya): jalur tidak lagi menunjuk item itu. */
    fun endItem() {
        itemJob = null
        currentItemId = -1L
    }
}
