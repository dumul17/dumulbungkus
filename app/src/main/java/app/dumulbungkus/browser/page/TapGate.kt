package app.dumulbungkus.browser.page

/**
 * v0.36.143 (audit #1): penjaga murni (tanpa Android) untuk ketukan sintetis [AutoUnmute]. Batas "3 kali" dulu hanya ada di JS halaman,
 * jadi skrip dari origin `*.youtube.com` bisa mengirim koordinat apa pun sesering apa pun. Sekarang dua pemeriksaan ini diulang di Kotlin,
 * tempat halaman tidak bisa mengubahnya: [inBounds] menolak koordinat di luar view dan [allow] membatasi jumlah ketukan per jendela waktu.
 * Hanya untuk satu utas (utas utama, tempat listener pesan WebView dipanggil).
 */
class TapGate(private val max: Int = 3, private val windowMs: Long = 10_000L) {
    private val times = ArrayDeque<Long>()

    /** true = ketukan boleh lewat (dan dihitung); false = jatah [max] per [windowMs] sudah habis. Waktu yang mundur dianggap kedaluwarsa. */
    fun allow(now: Long): Boolean {
        while (times.isNotEmpty() && (now - times.first()) !in 0L until windowMs) times.removeFirst()
        if (times.size >= max) return false
        times.addLast(now)
        return true
    }

    companion object {
        /** Titik ([x],[y]) dalam piksel tampilan harus terbatas (bukan NaN/tak hingga) dan berada di dalam view selebar [w] x setinggi [h]. */
        fun inBounds(x: Float, y: Float, w: Int, h: Int): Boolean =
            x.isFinite() && y.isFinite() && w > 0 && h > 0 && x >= 0f && y >= 0f && x < w && y < h

        /** Skala piksel yang masuk akal (0,5..8); di luar itu atau bukan angka dianggap tidak sah (null). */
        fun sanePixelRatio(dpr: Double): Float? =
            if (dpr.isFinite() && dpr in 0.5..8.0) dpr.toFloat() else null
    }
}

/**
 * v0.36.144 (audit #1 putaran 2): pemegang izin ketuk untuk [AutoUnmute] yang hidup di luar activity. WebView dititipkan hidup dan
 * dipasang lagi ke activity BARU ([ParkedWeb.view]) tanpa listener dipasang ulang, jadi izin tidak boleh ditangkap activity
 * yang membuat WebView-nya. Activity yang sedang tampil memasang izinnya di [set]; saat hancur ia memanggil [clear] dengan izin yang
 * sama, jadi activity lama yang hancur belakangan tidak menghapus izin activity baru. Tanpa izin terpasang: tidak ada ketukan.
 */
class TapPermit {
    @Volatile private var current: (() -> Boolean)? = null

    fun set(p: () -> Boolean) {
        current = p
    }

    /** Lepas [p] hanya kalau masih izin yang terpasang (bukan milik activity yang lebih baru). */
    fun clear(p: () -> Boolean) {
        if (current === p) current = null
    }

    fun allowed(): Boolean = try { current?.invoke() == true } catch (_: Exception) { false }
}
