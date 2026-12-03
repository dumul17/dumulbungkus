package app.dumultera

import android.content.Context

/** Pengaturan kecil app, disimpan di SharedPreferences privat milik app. */
object Prefs {
    private const val FILE = "dumultera_prefs"
    private const val KEY_WIFI_ONLY = "wifi_only"
    private const val KEY_KEEP_FOLDERS = "keep_folders"
    private const val KEY_TO_FOLDER = "to_folder"

    fun wifiOnly(ctx: Context): Boolean =
        ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE).getBoolean(KEY_WIFI_ONLY, false)

    fun setWifiOnly(ctx: Context, value: Boolean) {
        ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_WIFI_ONLY, value).apply()
    }

    /** Struktur folder dipertahankan di dalam zip (bawaan: ya). Kalau mati, semua file ditaruh rata. */
    fun keepFolders(ctx: Context): Boolean =
        ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE).getBoolean(KEY_KEEP_FOLDERS, true)

    fun setKeepFolders(ctx: Context, value: Boolean) {
        ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_KEEP_FOLDERS, value).apply()
    }

    /** Simpan langsung ke folder (tanpa zip). Bawaan: tidak, tetap zip. */
    fun toFolder(ctx: Context): Boolean =
        ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE).getBoolean(KEY_TO_FOLDER, false)

    fun setToFolder(ctx: Context, value: Boolean) {
        ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_TO_FOLDER, value).apply()
    }
}
