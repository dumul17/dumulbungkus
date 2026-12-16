package app.dumulbungkus.ui

/**
 * v0.36.156 (audit #8): antrean dialog yang datang belakangan. Murni (tanpa Compose), jadi bisa diuji; [MainViewModel] memegang
 * satu dan mengisi [MainViewModel.pendingDialog] dari hasilnya.
 */
class DialogQueue<T : Any> {
    private val waiting = ArrayDeque<T>()

    /** Jumlah dialog yang menunggu giliran. */
    val size: Int get() = waiting.size

    /** [current] kosong: [d] langsung tampil (dikembalikan). Ada dialog terbuka: [d] menunggu, dikembalikan null (tidak menimpa). */
    fun offer(current: T?, d: T): T? {
        if (current == null && waiting.isEmpty()) return d
        waiting.addLast(d)
        return null
    }

    /** Tidak ada dialog terbuka ([current] kosong): dialog antrean berikutnya (urut datang), atau null. */
    fun next(current: T?): T? = if (current != null) null else waiting.removeFirstOrNull()
}
