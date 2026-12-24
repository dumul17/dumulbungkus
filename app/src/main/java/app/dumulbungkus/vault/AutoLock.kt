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

    // v0.36.569: semua metode @Synchronized — sessionStarted jalan di thread IO (PBKDF2) lawan lifecycle di main;
    // baca inBackground lalu tulis backgroundSince tanpa kunci bisa menghapus catatan latar yang baru lahir
    // (opsi "Tidak" terbuka tanpa batas di latar) atau memasang catatan basi selagi di depan.
    @Volatile private var last: Long = clock()

    // kapan app masuk latar (null = di depan); batas latar berlaku juga untuk opsi "Tidak"
    @Volatile private var backgroundSince: Long? = null

    // status latar terpisah dari catatan waktunya: sesi bisa lahir selagi app di latar (PBKDF2 masih jalan)
    @Volatile private var inBackground = false

    /** Ganti batas; hanya nilai di [OPTIONS_MINUTES] diterima. */
    @Synchronized fun setMinutes(minutes: Int): Boolean {
        if (minutes !in OPTIONS_MINUTES) return false
        timeoutMs = timeoutFor(minutes)
        return true
    }

    @Synchronized fun touch() {
        last = clock()
    }

    /**
     * v0.36.561 (H1): sesi baru dimulai (unlock/create sukses) = aktivitas user sekarang, catatan latar lama
     * dibuang. Tanpa ini unlock sesudah latar > batas langsung kedaluwarsa lagi oleh [backgroundSince] basi
     * (onForeground sengaja tidak membersihkannya saat sudah lewat, supaya pemanggil mengunci), jadi user
     * terkunci dari vault-nya sendiri dalam loop. Batas latar berikutnya tetap berlaku dari onBackground baru.
     */
    @Synchronized fun sessionStarted() {
        backgroundSince = if (inBackground) clock() else null
        touch()
    }

    @Synchronized fun expired(): Boolean {
        val bg = backgroundSince
        if (bg != null && clock() - bg >= BACKGROUND_LIMIT_MS) return true
        return !never && clock() - last >= timeoutMs
    }

    @Synchronized fun remainingMs(): Long = if (never) Long.MAX_VALUE else maxOf(0L, timeoutMs - (clock() - last))

    @Synchronized fun onBackground() {
        inBackground = true
        backgroundSince = clock()
        touch()
    }

    /**
     * Balik ke depan. True = sudah lewat batas (waktu/latar), vault harus dikunci pemanggil. Belum lewat: catatan latar
     * dibersihkan supaya batas latar tidak menembak belakangan selagi app di depan.
     */
    @Synchronized fun onForeground(): Boolean {
        inBackground = false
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
