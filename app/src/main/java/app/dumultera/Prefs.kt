package app.dumultera

import android.content.Context

/** Pengaturan kecil app, disimpan di SharedPreferences privat milik app. */
object Prefs {
    private const val FILE = "dumultera_prefs"
    private const val KEY_WIFI_ONLY = "wifi_only"

    fun wifiOnly(ctx: Context): Boolean =
        ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE).getBoolean(KEY_WIFI_ONLY, false)

    fun setWifiOnly(ctx: Context, value: Boolean) {
        ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_WIFI_ONLY, value).apply()
    }
}
