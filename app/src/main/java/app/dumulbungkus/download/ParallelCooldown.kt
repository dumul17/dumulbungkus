package app.dumulbungkus.download

import java.util.concurrent.ConcurrentHashMap

/**
 * Sumber yang paralelnya opt-in ([Extractor.stickyFallback], mis. TeraBox): begitu sumbernya menolak potongan paralel
 * ([isSignal]), file-file berikutnya tidak mencoba paralel lagi selama [MS]. Tanpa ini tiap file mengulang percobaan yang
 * sama dan menambah beban ke sumber yang sedang menolak. Putus jaringan biasa tidak memicu cooldown (file itu saja yang turun). Disimpan di memori: proses baru mulai bersih.
 */
internal object ParallelCooldown {
    const val MS = 15L * 60 * 1000

    private val until = ConcurrentHashMap<String, Long>()

    fun mark(sourceId: String, now: Long = System.currentTimeMillis()) {
        until[sourceId] = now + MS
    }

    fun active(sourceId: String, now: Long = System.currentTimeMillis()): Boolean = (until[sourceId] ?: 0L) > now

    /**
     * [why] (penyebab gagalnya potongan paralel) = sumber yang menolak, bukan jaringan yang putus? [ChunkFatal] dilempar untuk balasan
     * yang salah (bukan 206, halaman verifikasi, Content-Range tidak cocok); [java.io.IOException] biasa berarti putus atau habis waktu.
     */
    fun isSignal(why: Throwable?): Boolean = why is ChunkFatal

    fun clear(sourceId: String) {
        until.remove(sourceId)
    }
}
