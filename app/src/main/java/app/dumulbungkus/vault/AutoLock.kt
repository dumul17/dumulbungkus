package app.dumulbungkus.vault

/**
 * v0.36.395 (password manager, batch 2): logika kunci otomatis, murni dan bisa diuji dengan jam palsu. Dihitung dari aktivitas
 * terakhir; pindah ke latar dihitung aktivitas terakhir, jadi balik ke depan sesudah lebih lama dari batas = terkunci.
 * [clock] harus monoton dan ikut berjalan saat HP tidur (produksi: `SystemClock.elapsedRealtime`, dipasang di batch UI); bawaan di
 * sini `System.nanoTime` supaya modul ini bebas Android. Pewaktu yang benar-benar mengunci saat layar dibiarkan terbuka dipasang UI
 * lewat [remainingMs].
 */
class AutoLock(
    private val clock: () -> Long = { System.nanoTime() / 1_000_000L },
    minutes: Int = DEFAULT_MINUTES,
) {
    @Volatile var timeoutMs: Long = (if (minutes in OPTIONS_MINUTES) minutes else DEFAULT_MINUTES) * 60_000L
        private set

    // diubah dari thread UI (sentuhan) dan dibaca dari thread IO/pewaktu: @Volatile cukup (satu Long, tanpa baca-ubah-tulis)
    @Volatile private var last: Long = clock()

    /** Ganti batas; hanya nilai di [OPTIONS_MINUTES] diterima. */
    fun setMinutes(minutes: Int): Boolean {
        if (minutes !in OPTIONS_MINUTES) return false
        timeoutMs = minutes * 60_000L
        return true
    }

    fun touch() {
        last = clock()
    }

    fun expired(): Boolean = clock() - last >= timeoutMs

    fun remainingMs(): Long = maxOf(0L, timeoutMs - (clock() - last))

    fun onBackground() = touch()

    /** True = sudah lewat batas selama di latar, vault harus dikunci. */
    fun onForeground(): Boolean = expired()

    companion object {
        val OPTIONS_MINUTES = listOf(1, 5, 15)
        const val DEFAULT_MINUTES = 5
    }
}
