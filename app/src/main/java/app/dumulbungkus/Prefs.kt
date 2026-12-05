package app.dumulbungkus

import android.content.Context

/** Pengaturan kecil app, disimpan di SharedPreferences privat milik app. */
object Prefs {
    private const val FILE = "dumulbungkus_prefs"
    private const val KEY_WIFI_ONLY = "wifi_only"
    private const val KEY_KEEP_FOLDERS = "keep_folders"
    private const val KEY_TO_FOLDER = "to_folder"
    private const val KEY_AUTO_DELETE_OLD = "auto_delete_old_zip"
    private const val KEY_LAST_FOLDER = "last_folder"
    private const val KEY_ZIP_FOLDER = "zip_folder"
    private const val KEY_ASK_ZIP = "ask_zip_location"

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

    /**
     * Folder tujuan terakhir mode folder (Uri tree sebagai teks), atau null kalau belum ada. Selama izin SAF-nya
     * masih berlaku, Download berikutnya langsung ke folder ini tanpa pemilih. Null lagi lewat Opsi (Ganti folder).
     */
    fun lastFolder(ctx: Context): String? =
        ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE).getString(KEY_LAST_FOLDER, null)?.takeIf { it.isNotEmpty() }

    fun setLastFolder(ctx: Context, value: String?) {
        val e = ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit()
        if (value.isNullOrEmpty()) e.remove(KEY_LAST_FOLDER) else e.putString(KEY_LAST_FOLDER, value)
        e.apply()
    }

    /**
     * Folder tujuan zip (Uri tree sebagai teks), terpisah dari [lastFolder] (mode folder membuat subfolder sendiri).
     * Selama izin SAF-nya berlaku dan [askZipLocation] mati, zip dibuat di sini tanpa pemilih lokasi.
     */
    fun zipFolder(ctx: Context): String? =
        ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE).getString(KEY_ZIP_FOLDER, null)?.takeIf { it.isNotEmpty() }

    fun setZipFolder(ctx: Context, value: String?) {
        val e = ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit()
        if (value.isNullOrEmpty()) e.remove(KEY_ZIP_FOLDER) else e.putString(KEY_ZIP_FOLDER, value)
        e.apply()
    }

    /** Tanya nama dan lokasi zip tiap unduhan (pemilih file seperti sebelum v0.31.0). Bawaan: tidak, pakai folder zip tersimpan. */
    fun askZipLocation(ctx: Context): Boolean =
        ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE).getBoolean(KEY_ASK_ZIP, false)

    fun setAskZipLocation(ctx: Context, value: Boolean) {
        ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_ASK_ZIP, value).apply()
    }

    /** Hapus zip lama otomatis setelah berhasil digabung ke zip baru. Bawaan: tidak, tetap ditanya dulu. */
    fun autoDeleteOldZip(ctx: Context): Boolean =
        ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE).getBoolean(KEY_AUTO_DELETE_OLD, false)

    fun setAutoDeleteOldZip(ctx: Context, value: Boolean) {
        ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_AUTO_DELETE_OLD, value).apply()
    }
}
