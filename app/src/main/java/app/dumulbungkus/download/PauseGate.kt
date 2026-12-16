package app.dumulbungkus.download

/**
 * v0.36.136: keputusan jeda otomatis GABUNGAN untuk satu jalur (baterai rendah + jadwal unduh). Murni, tanpa Android, supaya
 * mudah diuji. Dulu kedua gerbang berbagi satu boolean `paused`: gerbang kedua tidak pernah memasang flag-nya karena sudah
 * dijeda, jadi saat gerbang pertama melanjutkan, unduhan jalan di luar jendela jadwal (atau sebaliknya), dan lanjutnya satu
 * gerbang bisa terbaca gerbang lain sebagai "user menekan Lanjutkan". Sekarang tiap gerbang punya penahan sendiri
 * ([Gates.batteryHold], [Gates.schedHold]) dan unduhan baru lanjut kalau KEDUANYA sudah lepas.
 *
 * Satu-satunya sinyal dari user adalah `paused`: user hanya bisa menekan Lanjutkan saat ada penahan (tombolnya Lanjutkan),
 * dan Jeda dari user hanya terjadi saat tidak ada penahan. Jeda manual tidak pernah dipasangi penahan, jadi tidak pernah
 * dilanjutkan sendiri oleh gerbang.
 */
object PauseGate {
    data class Gates(
        /** Jeda sekarang ditahan baterai rendah. */
        val batteryHold: Boolean = false,
        /** Jeda sekarang ditahan jadwal (di luar jendela unduh). */
        val schedHold: Boolean = false,
        /** User menekan Lanjutkan selagi baterai rendah: tidak ditahan lagi sampai baterai pulih. */
        val batteryOverride: Boolean = false,
        /** User menekan Lanjutkan selagi di luar jendela: tidak ditahan lagi sampai jendela berikutnya. */
        val schedOverride: Boolean = false,
    ) {
        val held: Boolean get() = batteryHold || schedHold
    }

    /** Yang harus dikerjakan service sesudah satu tik: PAUSE = mulai dijeda, REFRESH = jeda tetap tapi alasannya berubah, RESUME = lepas jeda. */
    enum class Move { NONE, PAUSE, REFRESH, RESUME }

    class Outcome(val gates: Gates, val move: Move)

    /**
     * Satu tik pengawas.
     * - [paused]: keadaan Jeda unduhan sekarang
     * - [batteryLow]: baterai rendah sekarang; false juga kalau saklarnya mati; null = tidak terbaca (keadaan baterai dibiarkan)
     * - [schedClosed]: jadwal menyala, tidak dilewati, dan sekarang di luar jendela
     * - [canPause]: unduhan sedang benar-benar mentransfer file (bukan menyiapkan atau mengubah ke MP4)
     */
    fun step(g: Gates, paused: Boolean, batteryLow: Boolean?, schedClosed: Boolean, canPause: Boolean): Outcome {
        var bh = g.batteryHold
        var sh = g.schedHold
        var bo = g.batteryOverride
        var so = g.schedOverride
        val wasHeld = g.held

        // Ada penahan tapi unduhan sudah jalan = user menekan Lanjutkan. Itu mengalahkan SEMUA kondisi yang sedang buruk
        // (bukan hanya yang menahan), supaya gerbang lain tidak menjeda lagi sedetik kemudian.
        val userResumed = wasHeld && !paused
        if (userResumed) {
            bh = false
            sh = false
            if (batteryLow == true) bo = true
            if (schedClosed) so = true
        }
        if (batteryLow == false) {
            bo = false
            bh = false
        }
        if (!schedClosed) {
            so = false
            sh = false
        }

        // jeda dari user (paused tanpa penahan) tidak pernah dipasangi penahan
        if (canPause && (!paused || wasHeld)) {
            if (batteryLow == true && !bo) bh = true
            if (schedClosed && !so) sh = true
        }

        val ng = Gates(bh, sh, bo, so)
        val move = when {
            userResumed -> Move.NONE
            !wasHeld && ng.held -> Move.PAUSE
            wasHeld && !ng.held -> Move.RESUME
            wasHeld && (ng.batteryHold != g.batteryHold || ng.schedHold != g.schedHold) -> Move.REFRESH
            else -> Move.NONE
        }
        return Outcome(ng, move)
    }
}
