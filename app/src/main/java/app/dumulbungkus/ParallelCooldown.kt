package app.dumulbungkus

import java.util.concurrent.ConcurrentHashMap

/**
 * Sumber yang paralelnya opt-in ([Extractor.stickyFallback], mis. TeraBox): begitu satu file turun ke satu koneksi karena
 * potongan gagal, file-file berikutnya tidak mencoba paralel lagi selama [MS]. Tanpa ini tiap file mengulang percobaan yang
 * sama dan menambah beban ke sumber yang sedang menolak. Disimpan di memori: proses baru mulai bersih.
 */
internal object ParallelCooldown {
    const val MS = 15L * 60 * 1000

    private val until = ConcurrentHashMap<String, Long>()

    fun mark(sourceId: String, now: Long = System.currentTimeMillis()) {
        until[sourceId] = now + MS
    }

    fun active(sourceId: String, now: Long = System.currentTimeMillis()): Boolean = (until[sourceId] ?: 0L) > now

    fun clear(sourceId: String) {
        until.remove(sourceId)
    }
}
