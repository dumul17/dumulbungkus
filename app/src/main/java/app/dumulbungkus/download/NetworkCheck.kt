package app.dumulbungkus.download

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.SystemClock
import app.dumulbungkus.R

object NetworkCheck {
    /**
     * Untuk opsi "hanya Wi-Fi": true kalau koneksi aktif BUKAN Wi-Fi atau Ethernet (data seluler, atau tidak ada
     * koneksi sama sekali). Wi-Fi selalu boleh, walau Android menandainya berbayar (mis. hotspot dari HP lain),
     * karena yang dipilih user adalah jenis koneksinya, bukan status tagihannya. Kalau jenisnya tidak bisa
     * dibaca (mis. VPN tanpa info), ikuti status berbayar dari sistem. Kalau status tidak bisa dibaca sama sekali,
     * dianggap boleh supaya unduhan tidak tertahan tanpa alasan.
     */
    fun notOnWifi(ctx: Context): Boolean = try {
        val cm = ctx.applicationContext.getSystemService(ConnectivityManager::class.java)
        val caps = cm?.getNetworkCapabilities(cm.activeNetwork)
        when {
            caps == null -> true
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> false
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> true
            else -> cm?.isActiveNetworkMetered ?: false
        }
    } catch (_: Exception) {
        false
    }
}

/**
 * true kalau sistem melaporkan tidak ada koneksi internet sama sekali (mode pesawat, tanpa sinyal).
 * Kalau status tidak bisa dibaca, dianggap ada supaya unduhan tidak dihentikan tanpa alasan.
 */
fun noNetwork(ctx: Context): Boolean = try {
    val cm = ctx.applicationContext.getSystemService(ConnectivityManager::class.java)
    if (cm == null) {
        false
    } else {
        val caps = cm.getNetworkCapabilities(cm.activeNetwork)
        caps == null || !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }
} catch (_: Exception) {
    false
}

/** Penjelasan singkat untuk dialog Wi-Fi: koneksi aktif apa yang terdeteksi, dan kenapa dianggap bukan Wi-Fi. */
fun describeNetwork(ctx: Context): Int = try {
    val cm = ctx.applicationContext.getSystemService(ConnectivityManager::class.java)
    val caps = cm?.getNetworkCapabilities(cm.activeNetwork)
    when {
        caps == null -> R.string.net_none
        caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> R.string.net_cellular
        else -> R.string.net_other_metered
    }
} catch (_: Exception) {
    R.string.net_other_metered
}

/**
 * Penjaga unduhan: kalau [enabled] (opsi "hanya Wi-Fi") dan koneksi aktif bukan Wi-Fi,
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
            lastAllowed = !NetworkCheck.notOnWifi(ctx)
        }
        return lastAllowed
    }
}
