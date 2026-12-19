package app.dumulbungkus.vault

/**
 * v0.36.395 (password manager, batch 2): logika kunci otomatis, murni dan bisa diuji dengan jam palsu. Dihitung dari aktivitas
 * terakhir; pindah ke latar dihitung aktivitas terakhir, jadi balik ke depan sesudah lebih lama dari batas = terkunci.
 * v0.36.407: opsi [NEVER_MINUTES] ("Tidak") = tanpa batas waktu selama app di depan; tetap kedaluwarsa kalau app di latar
 * (termasuk layar mati, jam monoton ikut jalan) lebih lama dari [BACKGROUND_LIMIT_MS]. Bawaan tetap [DEFAULT_MINUTES] menit.
 * [clock] harus monoton dan ikut berjalan saat HP tidur (produksi: `SystemClock.elapsedRealtime`, dipasang di batch UI); bawaan di
 * sini `System.nanoTime` supaya modul ini bebas Android. Pewaktu yang benar-benar mengunci saat layar dibiarkan terbuka dipasang UI
 * lewat [remainingMs].
 */
class AutoLock(
    private val clock: () -> Long = { System.nanoTime() / 1_000_000L },
    minutes: Int = DEFAULT_MINUTES,
) {
    @Volatile var timeoutMs: Long = timeoutFor(if (minutes in OPTIONS_MINUTES) minutes else DEFAULT_MINUTES)
        private set

    /** True = opsi "Tidak": tidak ada batas waktu selama app di depan. */
    val never: Boolean get() = timeoutMs == Long.MAX_VALUE

    // diubah dari thread UI (sentuhan) dan dibaca dari thread IO/pewaktu: @Volatile cukup (satu Long, tanpa baca-ubah-tulis)
    @Volatile private var last: Long = clock()

    // kapan app masuk latar (null = di depan); batas latar berlaku juga untuk opsi "Tidak"
    @Volatile private var backgroundSince: Long? = null

    /** Ganti batas; hanya nilai di [OPTIONS_MINUTES] diterima. */
    fun setMinutes(minutes: Int): Boolean {
        if (minutes !in OPTIONS_MINUTES) return false
        timeoutMs = timeoutFor(minutes)
        return true
    }

    fun touch() {
        last = clock()
    }

    fun expired(): Boolean {
        val bg = backgroundSince
        if (bg != null && clock() - bg >= BACKGROUND_LIMIT_MS) return true
        return !never && clock() - last >= timeoutMs
    }

    fun remainingMs(): Long = if (never) Long.MAX_VALUE else maxOf(0L, timeoutMs - (clock() - last))

    fun onBackground() {
        backgroundSince = clock()
        touch()
    }

    /**
     * Balik ke depan. True = sudah lewat batas (waktu/latar), vault harus dikunci pemanggil. Belum lewat: catatan latar
     * dibersihkan supaya batas latar tidak menembak belakangan selagi app di depan.
     */
    fun onForeground(): Boolean {
        if (expired()) return true
        backgroundSince = null
        return false
    }

    companion object {
        /** Opsi "Tidak": tanpa kunci otomatis berbasis waktu selama app dibuka di depan. */
        const val NEVER_MINUTES = 0

        /** Batas di latar untuk semua opsi, termasuk "Tidak": lewat ini vault kedaluwarsa. */
        const val BACKGROUND_LIMIT_MS = 5 * 60_000L

        val OPTIONS_MINUTES = listOf(1, 5, 15, NEVER_MINUTES)
        const val DEFAULT_MINUTES = 5

        private fun timeoutFor(minutes: Int): Long =
            if (minutes == NEVER_MINUTES) Long.MAX_VALUE else minutes * 60_000L
    }
}
