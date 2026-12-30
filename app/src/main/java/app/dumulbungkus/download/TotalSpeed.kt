package app.dumulbungkus.download

/** v0.36.758: jumlah semua unduhan yang sedang benar-benar menerima data. [total] 0 = ada yang ukurannya belum pasti. */
data class TotalSpeed(val jobs: Int, val speedBps: Long, val bytes: Long, val total: Long) {
    /** Perkiraan detik sampai semuanya selesai dengan laju gabungan sekarang; null kalau belum bisa dihitung. */
    val etaSeconds: Long?
        get() = if (speedBps > 0 && total > 0) (total - bytes).coerceAtLeast(0L) / speedBps else null
}

/** Yang dijeda, masih menyiapkan, atau sedang mengubah ke MP4 tidak dihitung: angka lajunya basi. */
fun totalSpeed(states: List<DownloadUi>): TotalSpeed {
    val live = states.filterIsInstance<DownloadUi.Running>()
        .filter { !it.paused && it.progress.index > 0 && it.progress.remuxPercent < 0 }
    val sized = live.all { it.progress.shownTotal > 0 }
    return TotalSpeed(
        jobs = live.size,
        speedBps = live.sumOf { it.speedBps.coerceAtLeast(0L) },
        bytes = live.sumOf { it.progress.shownBytes },
        total = if (sized) live.sumOf { it.progress.shownTotal } else 0L,
    )
}
