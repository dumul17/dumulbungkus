package app.dumulbungkus

import kotlinx.coroutines.Job

/**
 * v0.35.70 (Fase 5c-3): satu jalur unduhan di [DownloadService]. Semua status yang dulu tersebar sebagai properti
 * service dan hanya berlaku untuk "item yang sedang berjalan" dikumpulkan di sini: [slot] (keadaan untuk layar,
 * termasuk Jeda), [downloader] (koneksi yang bisa diputus), [itemJob], [currentItemId], [userCancelled], dan
 * [keepOnCancel].
 *
 * v0.35.73 (5c-5): service memegang satu jalur per sumber ([sourceId]); jalur-jalur itu tidak berbagi status Batal,
 * Jeda, atau item aktif. Pembuatan, wakelock, dan loop pengambil item per jalur dipegang service.
 */
class Lane(
    /** [LinkSource.id] sumber yang dilayani jalur ini. */
    val sourceId: String,
    /** Keadaan unduhan yang dilihat layar untuk jalur ini ([DownloadHub.slotFor] dari [sourceId]). */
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

    /** v0.36.127: jeda item ini dipasang oleh gerbang baterai (bukan user). Thread utama saja (tik pengawas). */
    var batteryAuto: Boolean = false

    /** v0.36.127: user menekan Lanjutkan selagi baterai rendah; tidak dijeda lagi sampai baterai pulih. */
    var batteryOverride: Boolean = false

    /** v0.36.128: jeda item ini dipasang oleh gerbang jadwal (di luar jendela), bukan user. Thread utama saja. */
    var schedAuto: Boolean = false

    /** v0.36.128: user menekan Lanjutkan selagi di luar jendela; tidak dijeda lagi sampai jendela berikutnya. */
    var schedOverride: Boolean = false

    /** Ada item yang sedang berjalan di jalur ini. */
    val isActive: Boolean get() = itemJob?.isActive == true

    /** Item baru mulai: status Batal item sebelumnya dibersihkan. */
    fun beginItem(id: Long) {
        currentItemId = id
        userCancelled = false
        keepOnCancel = false
        batteryAuto = false
        batteryOverride = false
        schedAuto = false
        schedOverride = false
    }

    /** Item berakhir (apa pun hasilnya): jalur tidak lagi menunjuk item itu. */
    fun endItem() {
        itemJob = null
        currentItemId = -1L
    }
}

/**
 * v0.36.120: jalur dengan paling sedikit item (aktif + menunggu) di antara [lanes]; seri dimenangkan yang lebih depan.
 * Murni (tanpa Android) supaya mudah diuji; [DirectLanes.pick] mengisinya dari [DownloadHub].
 */
fun leastBusyLane(lanes: List<String>, activeIds: Set<String>, queuedIds: List<String>): String? =
    lanes.minByOrNull { id -> (if (id in activeIds) 1 else 0) + queuedIds.count { it == id } }
