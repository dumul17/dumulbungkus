package app.dumulbungkus

import android.content.Context

/** Pengaturan kecil app, disimpan di SharedPreferences privat milik app. */
object Prefs {
    private const val FILE = "dumulbungkus_prefs"
    private const val KEY_WIFI_ONLY = "wifi_only"
    private const val KEY_KEEP_FOLDERS = "keep_folders"
    private const val KEY_SMALL_FIRST = "small_first"
    private const val KEY_TO_FOLDER = "to_folder"
    private const val KEY_AUTO_DELETE_OLD = "auto_delete_old_zip"
    private const val KEY_LAST_FOLDER = "last_folder"
    private const val KEY_ZIP_FOLDER = "zip_folder"
    private const val KEY_ASK_ZIP = "ask_zip_location"
    private const val KEY_ASK_FOLDER = "ask_folder_location"
    private const val KEY_HOME_GRID = "home_grid"
    private const val KEY_HOME_SORT = "home_sort"
    private const val KEY_HOME_DESC = "home_desc"
    private const val KEY_UPDATE_AUTO = "update_auto"
    private const val KEY_UPDATE_BETA = "update_beta"
    private const val KEY_UPDATE_LAST = "update_last_check"
    private const val KEY_UPDATE_SKIP = "update_skip"
    private const val KEY_PARALLEL = "parallel_conn"

    fun wifiOnly(ctx: Context): Boolean =
        ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE).getBoolean(KEY_WIFI_ONLY, false)

    fun setWifiOnly(ctx: Context, value: Boolean) {
        ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_WIFI_ONLY, value).apply()
    }

    /**
     * v0.35.92 (Paralel Drive, P3): koneksi per file untuk sumber yang mengizinkan (Drive). 1 = satu koneksi (bawaan).
     * Layar pengaturannya menyusul di P4; sementara nilainya diubah lewat berkas prefs (kunci `parallel_conn`, int).
     */
    fun parallelConnections(ctx: Context): Int =
        ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE).getInt(KEY_PARALLEL, 1).coerceIn(1, 6)

    fun setParallelConnections(ctx: Context, value: Int) {
        ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE)
            .edit().putInt(KEY_PARALLEL, value.coerceIn(1, 6)).apply()
    }

    /** Struktur folder dipertahankan di dalam zip (bawaan: ya). Kalau mati, semua file ditaruh rata. */
    fun keepFolders(ctx: Context): Boolean =
        ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE).getBoolean(KEY_KEEP_FOLDERS, true)

    fun setKeepFolders(ctx: Context, value: Boolean) {
        ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_KEEP_FOLDERS, value).apply()
    }

    /** Dahulukan file TeraBox di bawah 50 MB (yang kena batas akun gratis diunduh belakangan). Bawaan: ya. */
    fun smallFirst(ctx: Context): Boolean =
        ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE).getBoolean(KEY_SMALL_FIRST, true)

    fun setSmallFirst(ctx: Context, value: Boolean) {
        ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_SMALL_FIRST, value).apply()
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

    /**
     * v0.35.62: tanya folder tujuan tiap unduhan mode folder (pemilih folder selalu terbuka). Bawaan: tidak, pakai
     * [lastFolder] selama masih bisa dipakai. Pilihan terakhir tetap diingat ke [lastFolder].
     */
    fun askFolderLocation(ctx: Context): Boolean =
        ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE).getBoolean(KEY_ASK_FOLDER, false)

    fun setAskFolderLocation(ctx: Context, value: Boolean) {
        ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_ASK_FOLDER, value).apply()
    }

    /** Tampilan daftar file Beranda (v0.35.10): grid (true) atau daftar (false, bawaan). Hanya tampilan, tidak ikut Cadangan. */
    fun homeGrid(ctx: Context): Boolean =
        ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE).getBoolean(KEY_HOME_GRID, false)

    fun setHomeGrid(ctx: Context, value: Boolean) {
        ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_HOME_GRID, value).apply()
    }

    /** Urutan daftar file Beranda: nomor [HomeSort] (0 = Asli, bawaan) dan apakah menurun. */
    fun homeSort(ctx: Context): Int =
        ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE).getInt(KEY_HOME_SORT, 0)

    fun homeDesc(ctx: Context): Boolean =
        ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE).getBoolean(KEY_HOME_DESC, false)

    fun setHomeSort(ctx: Context, sort: Int, desc: Boolean) {
        ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE)
            .edit().putInt(KEY_HOME_SORT, sort).putBoolean(KEY_HOME_DESC, desc).apply()
    }

    /** Hapus zip lama otomatis setelah berhasil digabung ke zip baru. Bawaan: tidak, tetap ditanya dulu. */
    fun autoDeleteOldZip(ctx: Context): Boolean =
        ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE).getBoolean(KEY_AUTO_DELETE_OLD, false)

    fun setAutoDeleteOldZip(ctx: Context, value: Boolean) {
        ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_AUTO_DELETE_OLD, value).apply()
    }

    /** Cek pembaruan otomatis saat app dibuka (paling sering sekali per [Updater.AUTO_EVERY_MS]). Bawaan: ya. */
    fun updateAuto(ctx: Context): Boolean =
        ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE).getBoolean(KEY_UPDATE_AUTO, true)

    fun setUpdateAuto(ctx: Context, value: Boolean) {
        ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putBoolean(KEY_UPDATE_AUTO, value).apply()
    }

    /** Tawarkan juga rilis pre-release (beta). Bawaan: ya, selama semua rilis masih beta. */
    fun updateBeta(ctx: Context): Boolean =
        ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE).getBoolean(KEY_UPDATE_BETA, true)

    fun setUpdateBeta(ctx: Context, value: Boolean) {
        ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putBoolean(KEY_UPDATE_BETA, value).apply()
    }

    /** Waktu (ms) cek pembaruan otomatis terakhir yang berhasil menghubungi GitHub; 0 = belum pernah. */
    fun updateLastCheck(ctx: Context): Long =
        ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE).getLong(KEY_UPDATE_LAST, 0L)

    fun setUpdateLastCheck(ctx: Context, value: Long) {
        ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putLong(KEY_UPDATE_LAST, value).apply()
    }

    /** Versi yang dipilih "Lewati" (cek otomatis tidak menawarkannya lagi; cek manual tetap). */
    fun updateSkip(ctx: Context): String? =
        ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE).getString(KEY_UPDATE_SKIP, null)?.takeIf { it.isNotEmpty() }

    fun setUpdateSkip(ctx: Context, value: String?) {
        val e = ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit()
        if (value.isNullOrEmpty()) e.remove(KEY_UPDATE_SKIP) else e.putString(KEY_UPDATE_SKIP, value)
        e.apply()
    }
}
