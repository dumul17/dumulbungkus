package app.dumultera

import android.content.Context
import android.net.ConnectivityManager
import android.os.SystemClock

object NetworkCheck {
    /**
     * true kalau koneksi aktif berbayar (data seluler, atau Wi-Fi yang ditandai berbayar)
     * atau tidak ada koneksi sama sekali. Kalau status tidak bisa dibaca, dianggap tidak berbayar
     * supaya unduhan tidak tertahan tanpa alasan.
     */
    fun isMetered(ctx: Context): Boolean = try {
        val cm = ctx.applicationContext.getSystemService(ConnectivityManager::class.java)
        cm?.isActiveNetworkMetered ?: false
    } catch (_: Exception) {
        false
    }
}

/**
 * Penjaga unduhan: kalau [enabled] (opsi "hanya Wi-Fi") dan koneksi sedang berbayar,
 * [allowed] mengembalikan false. Hasilnya disimpan 1 detik supaya tidak memanggil sistem
 * tiap potongan data.
 */
class WifiGate(private val ctx: Context, private val enabled: Boolean) {
    private var lastCheck = 0L
    private var lastAllowed = true

    fun allowed(): Boolean {
        if (!enabled) return true
        val now = SystemClock.elapsedRealtime()
        if (now - lastCheck >= 1000L) {
            lastCheck = now
            lastAllowed = !NetworkCheck.isMetered(ctx)
        }
        return lastAllowed
    }
}
