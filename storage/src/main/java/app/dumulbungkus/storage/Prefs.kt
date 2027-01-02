package app.dumulbungkus.storage

import android.content.Context
import app.dumulbungkus.core.DownloadDns

/** Pengaturan kecil app, disimpan di SharedPreferences privat milik app. */
object Prefs {
    private const val KEY_WIFI_ONLY = "wifi_only"
    private const val KEY_KEEP_FOLDERS = "keep_folders"
    private const val KEY_SMALL_FIRST = "small_first"
    private const val KEY_AUTO_MP4 = "auto_mp4"
    private const val KEY_NAME_CLASH = "name_clash"
    private const val KEY_MP4_INFORMED = "mp4_informed"
    private const val KEY_TO_FOLDER = "to_folder"
    private const val KEY_AUTO_DELETE_OLD = "auto_delete_old_zip"
    private const val KEY_TEMA_JSON = "tema_json"
    private const val KEY_TEMA_NAMA = "tema_nama"
    private const val KEY_TEMA_MODE = "tema_mode"
    private const val KEY_LAST_FOLDER = "last_folder"
    private const val KEY_ZIP_FOLDER = "zip_folder"
    private const val KEY_ASK_ZIP = "ask_zip_location"
    private const val KEY_ASK_FOLDER = "ask_folder_location"
    private const val KEY_HOME_GRID = "home_grid"
    private const val KEY_HOME_SORT = "home_sort"
    private const val KEY_HOME_DESC = "home_desc"
    private const val KEY_UPDATE_AUTO = "update_auto"
    private const val KEY_UPDATE_ASKED = "update_asked"
    private const val KEY_UPDATE_BETA = "update_beta"
    private const val KEY_UPDATE_LAST = "update_last_check"
    private const val KEY_UPDATE_SKIP = "update_skip"
    private const val KEY_BELL_SEEN = "bell_seen"
    private const val KEY_PARALLEL = "parallel_conn"
    private const val KEY_PARALLEL_ON = "parallel_on"
    private const val KEY_TERA_PARALLEL = "tera_parallel"
    private const val KEY_PARALLEL_CHUNK = "parallel_chunk_mb"
    private const val KEY_PARALLEL_RATE = "parallel_rate_mb"
    private const val KEY_SPEED_LINK = "speedtest_link"
    private const val KEY_HLS_QUALITY = "hls_quality"
    private const val KEY_HLS_FALLBACK = "hls_fallback"
    private const val KEY_DIRECT_LANES = "direct_lanes"
    private const val KEY_BUBBLE_ON = "bubble_on"
    private const val KEY_BUBBLE_Y = "bubble_y"
    private const val KEY_BUBBLE_RIGHT = "bubble_right"
    private const val KEY_DL_TRUST = "dl_trust_sites"
    private const val KEY_LOW_BATT = "low_batt_pause"
    private const val KEY_LOW_BATT_PCT = "low_batt_pct"
    // v0.36.647: kunci token Google lama, hanya untuk dibuang sesudah OAuth/Drive API dicabut.
    private const val KEY_GOOGLE_REFRESH_OLD = "google_refresh"
    private const val KEY_GOOGLE_ACCOUNT_OLD = "google_account"
    private const val KEY_SCHED_ON = "sched_on"
    private const val KEY_SCHED_START = "sched_start"
    private const val KEY_SCHED_END = "sched_end"
    private const val KEY_DL_DNS = "download_dns"
    private const val KEY_DL_DNS_CUSTOM = "download_dns_custom"

    /** v0.36.647: buang refresh token Google lama; login Drive sekarang lewat cookie browser mini. */
    fun clearLegacyGoogleToken(ctx: Context) {
        val sp = AppPrefs.sp(ctx)
        if (sp.contains(KEY_GOOGLE_REFRESH_OLD) || sp.contains(KEY_GOOGLE_ACCOUNT_OLD)) {
            sp.edit().remove(KEY_GOOGLE_REFRESH_OLD).remove(KEY_GOOGLE_ACCOUNT_OLD).apply()
        }
    }

    /** v0.36.127: pilihan batas baterai (persen) untuk jeda otomatis. Bawaan 15. */
    val LOW_BATT_CHOICES: List<Int> = listOf(10, 15, 20, 30)

    /** Jeda unduhan otomatis saat baterai rendah dan tidak diisi daya; lanjut sendiri begitu dicas. Bawaan: mati. */
    fun lowBatteryPause(ctx: Context): Boolean =
        AppPrefs.sp(ctx).getBoolean(KEY_LOW_BATT, false)

    fun setLowBatteryPause(ctx: Context, value: Boolean) {
        AppPrefs.sp(ctx).edit().putBoolean(KEY_LOW_BATT, value).apply()
    }

    fun lowBatteryPercent(ctx: Context): Int =
        AppPrefs.sp(ctx).getInt(KEY_LOW_BATT_PCT, 15).let { if (it in LOW_BATT_CHOICES) it else 15 }

    fun setLowBatteryPercent(ctx: Context, value: Int) {
        AppPrefs.sp(ctx).edit().putInt(KEY_LOW_BATT_PCT, value).apply()
    }

    /** v0.36.128: jadwal unduh. Menyala = unduhan hanya jalan di jendela [scheduleStart] sampai [scheduleEnd] (menit sejak tengah malam). Bawaan: mati, 23:00 sampai 06:00. */
    fun scheduleOn(ctx: Context): Boolean =
        AppPrefs.sp(ctx).getBoolean(KEY_SCHED_ON, false)

    fun setScheduleOn(ctx: Context, value: Boolean) {
        AppPrefs.sp(ctx).edit().putBoolean(KEY_SCHED_ON, value).apply()
    }

    fun scheduleStart(ctx: Context): Int =
        AppPrefs.sp(ctx).getInt(KEY_SCHED_START, 23 * 60).coerceIn(0, 24 * 60 - 1)

    fun scheduleEnd(ctx: Context): Int =
        AppPrefs.sp(ctx).getInt(KEY_SCHED_END, 6 * 60).coerceIn(0, 24 * 60 - 1)

    fun setScheduleWindow(ctx: Context, start: Int, end: Int) {
        AppPrefs.sp(ctx).edit()
            .putInt(KEY_SCHED_START, start.coerceIn(0, 24 * 60 - 1)).putInt(KEY_SCHED_END, end.coerceIn(0, 24 * 60 - 1)).apply()
    }

    /** v0.35.108: resolusi (p) yang diminta untuk Streaming HLS. Akun gratis TeraBox biasanya hanya diberi 480. */
    val HLS_QUALITY_CHOICES: List<Int> = listOf(240, 360, 480, 720, 1080)

    fun hlsQuality(ctx: Context): Int =
        AppPrefs.sp(ctx).getInt(KEY_HLS_QUALITY, 480).let { if (it in HLS_QUALITY_CHOICES) it else 480 }

    fun setHlsQuality(ctx: Context, value: Int) {
        AppPrefs.sp(ctx).edit().putInt(KEY_HLS_QUALITY, value).apply()
    }

    /** Kalau resolusi diminta ditolak server: turun otomatis ke resolusi di bawahnya (bawaan: ya). Mati = mode ketat untuk mengetes. */
    fun hlsFallback(ctx: Context): Boolean =
        AppPrefs.sp(ctx).getBoolean(KEY_HLS_FALLBACK, true)

    fun setHlsFallback(ctx: Context, value: Boolean) {
        AppPrefs.sp(ctx).edit().putBoolean(KEY_HLS_FALLBACK, value).apply()
    }

    /** v0.35.93 (Paralel Drive, P4): pilihan ukuran potongan (MB) dan batas laju total (MB/s, 0 = tanpa batas). */
    val PARALLEL_CHUNK_CHOICES: List<Int> = listOf(4, 8, 16)
    val PARALLEL_RATE_CHOICES: List<Int> = listOf(0, 1, 2, 5, 10)

    /**
     * v0.36.5: berapa file dari browser mini yang diunduh bersamaan (bawaan 3). Tiap file memakai sebanyak koneksi Mode unduh,
     * jadi total koneksi = file bersamaan x koneksi per file. v0.36.223 (Fase 4, P4a): di sini cuma nilai tersimpan apa adanya;
     * batas bawah/atasnya kebijakan jalur unduhan, dibaca lewat pembaca di sana, bukan urusan penyimpanan.
     */
    fun lanesStored(ctx: Context): Int =
        AppPrefs.sp(ctx).getInt(KEY_DIRECT_LANES, 3)

    fun setLanesStored(ctx: Context, value: Int) {
        AppPrefs.sp(ctx).edit().putInt(KEY_DIRECT_LANES, value).apply()
    }

    /** v0.35.111: gelembung tempel link menyala? Bawaan mati (perlu izin "Tampil di atas app lain"). */
    fun bubbleOn(ctx: Context): Boolean =
        AppPrefs.sp(ctx).getBoolean(KEY_BUBBLE_ON, false)

    fun setBubbleOn(ctx: Context, value: Boolean) {
        AppPrefs.sp(ctx).edit().putBoolean(KEY_BUBBLE_ON, value).apply()
    }

    /** Tinggi gelembung (piksel dari atas layar); -1 = belum pernah digeser (bawaan sekitar 40% tinggi layar). */
    fun bubbleY(ctx: Context): Int =
        AppPrefs.sp(ctx).getInt(KEY_BUBBLE_Y, -1)

    fun setBubbleY(ctx: Context, value: Int) {
        AppPrefs.sp(ctx).edit().putInt(KEY_BUBBLE_Y, value).apply()
    }

    /** Gelembung menempel di tepi kanan (bawaan) atau kiri. */
    fun bubbleRight(ctx: Context): Boolean =
        AppPrefs.sp(ctx).getBoolean(KEY_BUBBLE_RIGHT, true)

    fun setBubbleRight(ctx: Context, value: Boolean) {
        AppPrefs.sp(ctx).edit().putBoolean(KEY_BUBBLE_RIGHT, value).apply()
    }

    fun wifiOnly(ctx: Context): Boolean =
        AppPrefs.sp(ctx).getBoolean(KEY_WIFI_ONLY, false)

    fun setWifiOnly(ctx: Context, value: Boolean) {
        AppPrefs.sp(ctx)
            .edit().putBoolean(KEY_WIFI_ONLY, value).apply()
    }

    /**
     * v0.35.93 (Paralel Drive, P4): mode paralel menyala? Bawaan mati (satu koneksi). Prefs v0.35.92 yang sudah diisi
     * `parallel_conn` > 1 lewat berkas dianggap menyala, supaya pengaturan lama tidak diam-diam mati.
     */
    fun parallelOn(ctx: Context): Boolean {
        val p = AppPrefs.sp(ctx)
        return p.getBoolean(KEY_PARALLEL_ON, p.getInt(KEY_PARALLEL, 1) > 1)
    }

    fun setParallelOn(ctx: Context, value: Boolean) {
        AppPrefs.sp(ctx)
            .edit().putBoolean(KEY_PARALLEL_ON, value).apply()
    }

    /** Jumlah koneksi pilihan user (2 sampai 32, bawaan 3); dipakai kalau mode paralel menyala. */
    fun parallelCount(ctx: Context): Int =
        AppPrefs.sp(ctx).getInt(KEY_PARALLEL, 3).coerceIn(2, 32)

    fun setParallelCount(ctx: Context, value: Int) {
        AppPrefs.sp(ctx)
            .edit().putInt(KEY_PARALLEL, value.coerceIn(2, 32)).apply()
    }

    /**
     * Koneksi per file yang diminta ke pengunduh: 1 kalau mode paralel mati, kalau menyala sebanyak [parallelCount].
     * Pengunduh masih membatasi lagi lewat Extractor.maxConnections tiap sumber (TeraBox 1 kecuali [teraParallel] menyala).
     */
    fun parallelConnections(ctx: Context): Int = if (parallelOn(ctx)) parallelCount(ctx) else 1

    /**
     * Opt-in eksperimental: izinkan paralel untuk TeraBox (akun premium). Bawaan mati. Tetap butuh [parallelOn]: ini hanya
     * mencabut batas satu koneksi milik TeraBox, jumlah koneksinya tetap [parallelCount].
     */
    fun teraParallel(ctx: Context): Boolean =
        AppPrefs.sp(ctx).getBoolean(KEY_TERA_PARALLEL, false)

    fun setTeraParallel(ctx: Context, value: Boolean) {
        AppPrefs.sp(ctx)
            .edit().putBoolean(KEY_TERA_PARALLEL, value).apply()
    }

    /** Ukuran potongan paralel dalam MB (4, 8, atau 16; bawaan 4). */
    fun parallelChunkMb(ctx: Context): Int =
        AppPrefs.sp(ctx).getInt(KEY_PARALLEL_CHUNK, 4)
            .let { if (it in PARALLEL_CHUNK_CHOICES) it else 4 }

    fun setParallelChunkMb(ctx: Context, value: Int) {
        AppPrefs.sp(ctx)
            .edit().putInt(KEY_PARALLEL_CHUNK, if (value in PARALLEL_CHUNK_CHOICES) value else 4).apply()
    }

    /** Batas laju total unduhan paralel dalam MB/s; 0 = tanpa batas (bawaan). */
    fun parallelRateMb(ctx: Context): Int =
        AppPrefs.sp(ctx).getInt(KEY_PARALLEL_RATE, 0)
            .let { if (it in PARALLEL_RATE_CHOICES) it else 0 }

    fun setParallelRateMb(ctx: Context, value: Int) {
        AppPrefs.sp(ctx)
            .edit().putInt(KEY_PARALLEL_RATE, if (value in PARALLEL_RATE_CHOICES) value else 0).apply()
    }

    /** v0.35.94 (P5): link file Drive yang terakhir dipakai di Tes laju, supaya tidak perlu ditempel ulang. */
    fun speedTestLink(ctx: Context): String =
        AppPrefs.sp(ctx).getString(KEY_SPEED_LINK, null).orEmpty()

    fun setSpeedTestLink(ctx: Context, value: String) {
        AppPrefs.sp(ctx).edit().putString(KEY_SPEED_LINK, value.trim()).apply()
    }

    /** Struktur folder dipertahankan di dalam zip (bawaan: ya). Kalau mati, semua file ditaruh rata. */
    fun keepFolders(ctx: Context): Boolean =
        AppPrefs.sp(ctx).getBoolean(KEY_KEEP_FOLDERS, true)

    fun setKeepFolders(ctx: Context, value: Boolean) {
        AppPrefs.sp(ctx)
            .edit().putBoolean(KEY_KEEP_FOLDERS, value).apply()
    }

    /** Dahulukan file TeraBox di bawah 50 MB (yang kena batas akun gratis diunduh belakangan). Bawaan: ya. */
    fun smallFirst(ctx: Context): Boolean =
        AppPrefs.sp(ctx).getBoolean(KEY_SMALL_FIRST, true)

    fun setSmallFirst(ctx: Context, value: Boolean) {
        AppPrefs.sp(ctx)
            .edit().putBoolean(KEY_SMALL_FIRST, value).apply()
    }

    /** v0.36.23: unduhan HLS mode folder yang berakhiran .ts langsung diubah ke MP4 begitu utuh, .ts dihapus kalau MP4 jadi. Bawaan: ya. */
    fun autoMp4(ctx: Context): Boolean =
        AppPrefs.sp(ctx).getBoolean(KEY_AUTO_MP4, true)

    fun setAutoMp4(ctx: Context, value: Boolean) {
        AppPrefs.sp(ctx)
            .edit().putBoolean(KEY_AUTO_MP4, value).apply()
    }

    /**
     * v0.36.124: pilihan untuk nama file yang sudah ada di mode folder (isinya beda). v0.36.223 (Fase 4, P4a): di sini cuma kunci
     * tersimpan apa adanya (null = belum pernah dipilih); arti kunci dan bawaannya milik pembaca setelan itu, bukan Prefs.
     */
    fun clashStored(ctx: Context): String? =
        AppPrefs.sp(ctx).getString(KEY_NAME_CLASH, null)

    fun setClashStored(ctx: Context, key: String) {
        AppPrefs.sp(ctx)
            .edit().putString(KEY_NAME_CLASH, key).apply()
    }

    /** v0.36.24: user sudah memilih Lanjut di dialog pemberitahuan "HLS jadi MP4" (tidak ditanya lagi). */
    fun mp4Informed(ctx: Context): Boolean =
        AppPrefs.sp(ctx).getBoolean(KEY_MP4_INFORMED, false)

    fun setMp4Informed(ctx: Context, value: Boolean) {
        AppPrefs.sp(ctx)
            .edit().putBoolean(KEY_MP4_INFORMED, value).apply()
    }

    /** Simpan langsung ke folder (tanpa zip). Bawaan: tidak, tetap zip. */
    fun toFolder(ctx: Context): Boolean =
        AppPrefs.sp(ctx).getBoolean(KEY_TO_FOLDER, false)

    fun setToFolder(ctx: Context, value: Boolean) {
        AppPrefs.sp(ctx)
            .edit().putBoolean(KEY_TO_FOLDER, value).apply()
    }

    /**
     * Folder tujuan terakhir mode folder (Uri tree sebagai teks), atau null kalau belum ada. Selama izin SAF-nya
     * masih berlaku, Download berikutnya langsung ke folder ini tanpa pemilih. Null lagi lewat Opsi (Ganti folder).
     */
    fun lastFolder(ctx: Context): String? =
        AppPrefs.sp(ctx).getString(KEY_LAST_FOLDER, null)?.takeIf { it.isNotEmpty() }

    fun setLastFolder(ctx: Context, value: String?) {
        val e = AppPrefs.sp(ctx).edit()
        if (value.isNullOrEmpty()) e.remove(KEY_LAST_FOLDER) else e.putString(KEY_LAST_FOLDER, value)
        e.apply()
    }

    /**
     * Folder tujuan zip (Uri tree sebagai teks), terpisah dari [lastFolder] (mode folder membuat subfolder sendiri).
     * Selama izin SAF-nya berlaku dan [askZipLocation] mati, zip dibuat di sini tanpa pemilih lokasi.
     */
    fun zipFolder(ctx: Context): String? =
        AppPrefs.sp(ctx).getString(KEY_ZIP_FOLDER, null)?.takeIf { it.isNotEmpty() }

    fun setZipFolder(ctx: Context, value: String?) {
        val e = AppPrefs.sp(ctx).edit()
        if (value.isNullOrEmpty()) e.remove(KEY_ZIP_FOLDER) else e.putString(KEY_ZIP_FOLDER, value)
        e.apply()
    }

    /** Tanya nama dan lokasi zip tiap unduhan (pemilih file seperti sebelum v0.31.0). Bawaan: tidak, pakai folder zip tersimpan. */
    fun askZipLocation(ctx: Context): Boolean =
        AppPrefs.sp(ctx).getBoolean(KEY_ASK_ZIP, false)

    fun setAskZipLocation(ctx: Context, value: Boolean) {
        AppPrefs.sp(ctx)
            .edit().putBoolean(KEY_ASK_ZIP, value).apply()
    }

    /**
     * v0.35.62: tanya folder tujuan tiap unduhan mode folder (pemilih folder selalu terbuka). Bawaan: tidak, pakai
     * [lastFolder] selama masih bisa dipakai. Pilihan terakhir tetap diingat ke [lastFolder].
     */
    fun askFolderLocation(ctx: Context): Boolean =
        AppPrefs.sp(ctx).getBoolean(KEY_ASK_FOLDER, false)

    fun setAskFolderLocation(ctx: Context, value: Boolean) {
        AppPrefs.sp(ctx)
            .edit().putBoolean(KEY_ASK_FOLDER, value).apply()
    }

    /** Tampilan daftar file Beranda (v0.35.10): grid (true) atau daftar (false, bawaan). Hanya tampilan, tidak ikut Cadangan. */
    fun homeGrid(ctx: Context): Boolean =
        AppPrefs.sp(ctx).getBoolean(KEY_HOME_GRID, false)

    fun setHomeGrid(ctx: Context, value: Boolean) {
        AppPrefs.sp(ctx)
            .edit().putBoolean(KEY_HOME_GRID, value).apply()
    }

    /** Urutan daftar file Beranda: nomor [HomeSort] (0 = Asli, bawaan) dan apakah menurun. */
    fun homeSort(ctx: Context): Int =
        AppPrefs.sp(ctx).getInt(KEY_HOME_SORT, 0)

    fun homeDesc(ctx: Context): Boolean =
        AppPrefs.sp(ctx).getBoolean(KEY_HOME_DESC, false)

    fun setHomeSort(ctx: Context, sort: Int, desc: Boolean) {
        AppPrefs.sp(ctx)
            .edit().putInt(KEY_HOME_SORT, sort).putBoolean(KEY_HOME_DESC, desc).apply()
    }

    /** Hapus zip lama otomatis setelah berhasil digabung ke zip baru. Bawaan: tidak, tetap ditanya dulu. */
    fun autoDeleteOldZip(ctx: Context): Boolean =
        AppPrefs.sp(ctx).getBoolean(KEY_AUTO_DELETE_OLD, false)

    fun setAutoDeleteOldZip(ctx: Context, value: Boolean) {
        AppPrefs.sp(ctx)
            .edit().putBoolean(KEY_AUTO_DELETE_OLD, value).apply()
    }

    /**
     * Cek pembaruan otomatis saat app dibuka (paling sering sekali per [Updater.AUTO_EVERY_MS]). Bawaan: TIDAK (opt-in, v0.36.448):
     * app tanpa server tidak menghubungi GitHub sebelum pengguna menyalakannya (saklar di Lainnya, atau jawaban "Nyalakan" di dialog tanya).
     */
    fun updateAuto(ctx: Context): Boolean =
        AppPrefs.sp(ctx).getBoolean(KEY_UPDATE_AUTO, false)

    fun setUpdateAuto(ctx: Context, value: Boolean) {
        AppPrefs.sp(ctx).edit().putBoolean(KEY_UPDATE_AUTO, value).apply()
    }

    /**
     * Dialog tanya "Cek pembaruan otomatis?" sudah dijawab. Juga dianggap sudah kalau pengguna pernah memutuskan lewat saklar
     * (kuncinya tersimpan), jadi pemasang lama yang sudah memilih tidak ditanya lagi.
     */
    fun updateAsked(ctx: Context): Boolean {
        val sp = AppPrefs.sp(ctx)
        return sp.getBoolean(KEY_UPDATE_ASKED, false) || sp.contains(KEY_UPDATE_AUTO)
    }

    fun setUpdateAsked(ctx: Context) {
        AppPrefs.sp(ctx).edit().putBoolean(KEY_UPDATE_ASKED, true).apply()
    }

    /** Tawarkan juga rilis pre-release (beta). Bawaan: ya, selama semua rilis masih beta. */
    fun updateBeta(ctx: Context): Boolean =
        AppPrefs.sp(ctx).getBoolean(KEY_UPDATE_BETA, true)

    fun setUpdateBeta(ctx: Context, value: Boolean) {
        AppPrefs.sp(ctx).edit().putBoolean(KEY_UPDATE_BETA, value).apply()
    }

    /** Waktu (ms) cek pembaruan otomatis terakhir yang berhasil menghubungi GitHub; 0 = belum pernah. */
    fun updateLastCheck(ctx: Context): Long =
        AppPrefs.sp(ctx).getLong(KEY_UPDATE_LAST, 0L)

    fun setUpdateLastCheck(ctx: Context, value: Long) {
        AppPrefs.sp(ctx).edit().putLong(KEY_UPDATE_LAST, value).apply()
    }

    /**
     * v0.36.475 (tema ekspor-impor, patch 2): tema aktif yang bukan bawaan, disimpan sebagai teks berkas tema (JSON, format
     * `core.ThemeJson`) plus namanya. Prefs hanya menyimpan teksnya; yang mem-parse dan mengisi palet aktif adalah [TemaStore].
     * Tidak ada kunci = tema bawaan.
     */
    fun temaJson(ctx: Context): String? = AppPrefs.sp(ctx).getString(KEY_TEMA_JSON, null)

    fun temaNama(ctx: Context): String = AppPrefs.sp(ctx).getString(KEY_TEMA_NAMA, null) ?: ""

    fun setTema(ctx: Context, json: String, nama: String) {
        AppPrefs.sp(ctx).edit().putString(KEY_TEMA_JSON, json).putString(KEY_TEMA_NAMA, nama).apply()
    }

    /** v0.36.477: mode tema bawaan (nama enum `core.TemaMode`); tidak ada kunci = SISTEM. Hanya lewat sini. */
    fun temaMode(ctx: Context): String? = AppPrefs.sp(ctx).getString(KEY_TEMA_MODE, null)

    fun setTemaMode(ctx: Context, mode: String) {
        AppPrefs.sp(ctx).edit().putString(KEY_TEMA_MODE, mode).apply()
    }

    /** Kembali ke tema bawaan: kedua kunci dihapus (mode tidak disentuh). */
    fun hapusTema(ctx: Context) {
        AppPrefs.sp(ctx).edit().remove(KEY_TEMA_JSON).remove(KEY_TEMA_NAMA).apply()
    }

    /** Versi yang dipilih "Lewati" (cek otomatis tidak menawarkannya lagi; cek manual tetap). */
    fun updateSkip(ctx: Context): String? =
        AppPrefs.sp(ctx).getString(KEY_UPDATE_SKIP, null)?.takeIf { it.isNotEmpty() }

    fun setUpdateSkip(ctx: Context, value: String?) {
        val e = AppPrefs.sp(ctx).edit()
        if (value.isNullOrEmpty()) e.remove(KEY_UPDATE_SKIP) else e.putString(KEY_UPDATE_SKIP, value)
        e.apply()
    }

    /** Versi rilis terbaru yang sudah dilihat di menu lonceng (titik penanda hilang); null = belum pernah membuka. */
    fun bellSeen(ctx: Context): String? =
        AppPrefs.sp(ctx).getString(KEY_BELL_SEEN, null)?.takeIf { it.isNotEmpty() }

    fun setBellSeen(ctx: Context, value: String) {
        AppPrefs.sp(ctx).edit().putString(KEY_BELL_SEEN, value).apply()
    }

    /** v0.36.101: situs (eTLD+1 halaman) yang diberi "Jangan tanya lagi" di dialog unduhan file. Tidak pernah diisi dari tab penyamaran. */
    fun dlTrusted(ctx: Context, site: String): Boolean =
        site.isNotEmpty() && AppPrefs.sp(ctx).getStringSet(KEY_DL_TRUST, null)?.contains(site) == true

    fun trustDownloads(ctx: Context, site: String) {
        if (site.isEmpty()) return
        val sp = AppPrefs.sp(ctx)
        val set = HashSet(sp.getStringSet(KEY_DL_TRUST, null) ?: emptySet())
        if (set.add(site)) sp.edit().putStringSet(KEY_DL_TRUST, set).apply()
    }

    fun dlTrustCount(ctx: Context): Int =
        AppPrefs.sp(ctx).getStringSet(KEY_DL_TRUST, null)?.size ?: 0

    fun clearDlTrust(ctx: Context) {
        AppPrefs.sp(ctx).edit().remove(KEY_DL_TRUST).apply()
    }

    // v0.36.834: DNS unduhan (DoH); membaca sekaligus menerapkan ke DownloadDns hidup.
    fun downloadDns(ctx: Context): String {
        val p = AppPrefs.sp(ctx)
        val id = p.getString(KEY_DL_DNS, "system") ?: "system"
        DownloadDns.choice = DownloadDns.Choice.of(id)
        DownloadDns.customUrl = p.getString(KEY_DL_DNS_CUSTOM, "") ?: ""
        return id
    }
    fun setDownloadDns(ctx: Context, id: String, custom: String = "") {
        AppPrefs.sp(ctx).edit().putString(KEY_DL_DNS, id).putString(KEY_DL_DNS_CUSTOM, custom.trim()).apply()
        DownloadDns.choice = DownloadDns.Choice.of(id)
        DownloadDns.customUrl = custom.trim()
    }
}
