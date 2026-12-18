package app.dumulbungkus.browser.sniff

/**
 * v0.36.115: penggabung penjadwalan murni (tanpa Android): [allow] bilang boleh-tidaknya menjadwalkan pekerjaan berat yang hasilnya
 * sama untuk semua pemanggil dalam satu jendela waktu. Dipakai [BrowserActivity] supaya puluhan temuan video yang datang
 * berdekatan tidak masing-masing menjadwalkan pemindaian DOM penuh. Generasi halaman yang berganti selalu membuka jendela baru.
 * Hanya untuk satu utas (utas utama).
 */
class ScanGate(private val windowMs: Long) {
    private var armed = false
    private var lastAt = 0L
    private var lastGen = 0

    /** true = jadwalkan sekarang (dan jendela baru dimulai dari [now]); false = sudah ada jadwal yang cukup baru untuk [gen] yang sama. */
    fun allow(now: Long, gen: Int): Boolean {
        if (armed && gen == lastGen) {
            val age = now - lastAt
            if (age in 0L until windowMs) return false
        }
        armed = true
        lastGen = gen
        lastAt = now
        return true
    }
}
