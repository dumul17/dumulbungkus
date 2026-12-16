package app.dumulbungkus.download

/**
 * v0.36.112: pelindung unduhan yang berjalan lama ([DownloadService]). Murni (tanpa Android), jadi gampang diuji.
 */

/**
 * Batas stall. readTimeout OkHttp berlaku per baca: server yang menetes 1 byte tiap 59 detik tidak pernah kena timeout dan
 * menahan jalur + wakelock tanpa batas. [check] dipanggil berkala dengan hitungan byte kumulatif; kalau dalam [windowMs]
 * kemajuannya kurang dari [minBytes] selagi unduhan [aktif], hasilnya true (pemanggil memutus koneksi, dan pengunduh menyambung
 * ulang lewat jalur percobaan ulang biasa). Fase tanpa transfer (jeda, offline, remux, menyiapkan) tidak dihitung.
 */
class StallGuard(private val windowMs: Long, private val minBytes: Long) {
    private var markAt = -1L
    private var markBytes = 0L

    fun check(now: Long, bytes: Long, active: Boolean): Boolean {
        if (!active) {
            markAt = -1L // jendela mulai lagi dari nol begitu transfer kembali
            return false
        }
        if (markAt < 0L || bytes < markBytes) { // mulai, atau hitungan turun (item baru): tanda baru
            markAt = now
            markBytes = bytes
            return false
        }
        if (bytes - markBytes >= minBytes) {
            markAt = now
            markBytes = bytes
            return false
        }
        if (now - markAt >= windowMs) {
            markAt = now // satu pemutusan per jendela, bukan tiap tik
            markBytes = bytes
            return true
        }
        return false
    }
}

/** Kapan wakelock berbatas waktu ([timeoutMs]) perlu diperpanjang: separuh batas sudah lewat sejak terakhir diambil. */
object WakePolicy {
    fun renewDue(now: Long, lastAcquire: Long, timeoutMs: Long): Boolean = now - lastAcquire >= timeoutMs / 2
}
