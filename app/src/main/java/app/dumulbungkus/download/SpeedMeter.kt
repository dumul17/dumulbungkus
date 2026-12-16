package app.dumulbungkus.download

/** Menghitung kecepatan rata-rata yang dihaluskan (EMA), diperbarui sekitar tiap 1 detik. */
class SpeedMeter {
    private var lastBytes = 0L
    private var lastTime = 0L
    private var ema = 0.0

    /** @return kecepatan dalam byte/detik; 0 selama belum ada cukup data. */
    fun update(bytes: Long, nowMs: Long): Long {
        if (lastTime == 0L) {
            lastTime = nowMs
            lastBytes = bytes
            return 0L
        }
        val dt = nowMs - lastTime
        if (dt < 1000) return ema.toLong()
        val instant = (bytes - lastBytes) * 1000.0 / dt
        ema = if (ema == 0.0) instant else ema * 0.7 + instant * 0.3
        lastTime = nowMs
        lastBytes = bytes
        return ema.toLong()
    }
}
