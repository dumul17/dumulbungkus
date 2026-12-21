package app.dumulbungkus.core

/**
 * v0.36.474 (tema ekspor-impor, patch 1): SATU sumber warna tema, di daun `core` supaya ui, browser, dan extract membacanya tanpa saling
 * mengimpor (itu sebabnya toast kaca sempat jadi tiga kembar). Murni: warna adalah ARGB `Long` (0xAARRGGBB), tanpa Compose `Color` dan
 * tanpa android.graphics, jadi bisa dites di JVM.
 *
 * Nilai bawaan = hijau daun + ungu jantung pisang persis seperti sebelum patch ini ([Bawaan]); [ThemePaletteTest] mengunci tiap nilainya
 * terhadap hex lama. Patch ini TIDAK mengubah tampilan: `Cyber`, skema Material, `Modifier.glass`, tiga toast kaca, dan `BrowserGlass`
 * hanya mengganti literal dengan bacaan dari [ActivePalette].
 *
 * Kenapa 41 token, bukan ±18: tiap literal warna yang tadinya berdiri sendiri (mis. `tertiaryContainer 0xFF7A3F10`) tidak punya rumus
 * dari token lain yang menghasilkan hex persis itu, jadi jadi token sendiri supaya bawaan tetap persis. Berkas tema tulisan tangan boleh
 * memuat sebagian saja: kunci yang hilang jatuh ke [Bawaan] per kunci ([ThemeJson.parse]). Peran turunan yang memang sama persis dengan
 * token lain (surfaceDim = surfaceLowest, surfaceTint = primary, dst) tidak jadi token, lihat pemetaannya di `ui/DumulBungkusTheme.kt`.
 */
data class ThemePalette(
    /** Latar: tiga warna gradien vertikal (atas, tengah, bawah). Teks terang >= 4,5:1 di ketiganya. */
    val backgroundTop: Long = 0xFF2A7A35,
    val background: Long = 0xFF28733A,
    val backgroundBottom: Long = 0xFF1F5E2C,

    /** Permukaan hijau tua tembus pandang ala kaca (kartu, sheet, dialog, menu). */
    val surface: Long = 0xF01A4A2C,
    val surfaceVariant: Long = 0xB8123F24,
    val surfaceHigh: Long = 0xF2205232,
    val surfaceHighest: Long = 0xF22A6140,
    val surfaceLowest: Long = 0xFF0F2E1B,

    val primary: Long = 0xFFF2CC60,
    val onPrimary: Long = 0xFF2B1D00,
    val primaryContainer: Long = 0xFFF0883E,
    val onPrimaryContainer: Long = 0xFF2B1000,

    val secondary: Long = 0xFFD6EFA6,
    val onSecondary: Long = 0xFF12300F,
    val secondaryContainer: Long = 0xFF1F5E2C,
    val onSecondaryContainer: Long = 0xFFE6F7BF,

    val tertiary: Long = 0xFFF0883E,
    val onTertiary: Long = 0xFF2B1000,
    val tertiaryContainer: Long = 0xFF7A3F10,
    val onTertiaryContainer: Long = 0xFFFFD9BF,

    val error: Long = 0xFFFF8F8A,
    val onError: Long = 0xFF3A0010,
    val errorContainer: Long = 0xFF7A2430,
    val onErrorContainer: Long = 0xFFFFE1E3,

    val onBackground: Long = 0xFFF4FBEA,
    val onSurface: Long = 0xFFFBEFF8,
    val onSurfaceVariant: Long = 0xFFE3F0D2,
    /** Garis batas komponen (kontras >= 3:1 terhadap latar dan kartu). */
    val outline: Long = 0xFFCFE6B0,
    /** Hanya untuk pemisah dekoratif, bukan batas komponen. */
    val outlineVariant: Long = 0xFF5E9A5F,

    /** Aksen hangat (kuning, jingga): gradien tombol, rim kaca, ikon nav terpilih. */
    val accentA: Long = 0xFFF2CC60,
    val accentB: Long = 0xFFF0883E,
    /** Gradien merek "Bungkus": [brandSoft], [accentA], [brandEnd]. */
    val brandSoft: Long = 0xFFE6F7BF,
    val brandEnd: Long = 0xFFFFA352,

    /** Kaca: dasar tembus pandang dan semburat di bawah kilau putih. */
    val glassBase: Long = 0x590B2E16,
    val glassSheen: Long = 0x8CA23FA8,
    /** Toast kaca: ujung atas dan bawah gradien (tengahnya diambil dari [surface]). */
    val toastTop: Long = 0xF2255E39,
    val toastBottom: Long = 0xF26B3470,
    /** Dasar buram bar bawah browser (berdiri di atas halaman web, jadi tidak boleh tembus pandang). */
    val barBase: Long = 0xFF143D24,

    /** Status: berhasil, perlu perhatian, gagal. */
    val ok: Long = 0xFF7DDB8A,
    val warn: Long = 0xFFE3B341,
    val fail: Long = 0xFFFF8F8A,
) {
    /** Bagian bergantung palet untuk View (toast, kaca browser): ARGB `Int`, dihitung dari token. */
    val toastGradient: IntArray get() = intArrayOf(toastTop.toInt(), withAlpha(surface, 0xF2).toInt(), toastBottom.toInt())

    /** Garis tepi toast dan rim bawah kaca: [accentA] pada alpha 0x66. */
    val rimBottomInt: Int get() = withAlpha(accentA, 0x66).toInt()

    /** Dasar kapsul kolom alamat browser: warna [glassBase] dengan alpha 0x99. */
    val pillBaseInt: Int get() = withAlpha(glassBase, 0x99).toInt()

    /** Semua token sebagai peta nama -> ARGB, urutan tetap (dipakai ekspor dan pagar kelengkapan). */
    fun toMap(): Map<String, Long> = linkedMapOf(
        "backgroundTop" to backgroundTop, "background" to background, "backgroundBottom" to backgroundBottom,
        "surface" to surface, "surfaceVariant" to surfaceVariant, "surfaceHigh" to surfaceHigh,
        "surfaceHighest" to surfaceHighest, "surfaceLowest" to surfaceLowest,
        "primary" to primary, "onPrimary" to onPrimary, "primaryContainer" to primaryContainer, "onPrimaryContainer" to onPrimaryContainer,
        "secondary" to secondary, "onSecondary" to onSecondary, "secondaryContainer" to secondaryContainer, "onSecondaryContainer" to onSecondaryContainer,
        "tertiary" to tertiary, "onTertiary" to onTertiary, "tertiaryContainer" to tertiaryContainer, "onTertiaryContainer" to onTertiaryContainer,
        "error" to error, "onError" to onError, "errorContainer" to errorContainer, "onErrorContainer" to onErrorContainer,
        "onBackground" to onBackground, "onSurface" to onSurface, "onSurfaceVariant" to onSurfaceVariant,
        "outline" to outline, "outlineVariant" to outlineVariant,
        "accentA" to accentA, "accentB" to accentB, "brandSoft" to brandSoft, "brandEnd" to brandEnd,
        "glassBase" to glassBase, "glassSheen" to glassSheen, "toastTop" to toastTop, "toastBottom" to toastBottom, "barBase" to barBase,
        "ok" to ok, "warn" to warn, "fail" to fail,
    )

    companion object {
        /** Hijau daun + ungu jantung pisang, sama persis dengan nilai sebelum v0.36.474. */
        val Bawaan = ThemePalette()

        /**
         * v0.36.477: pasangan siang hijau daun — latar hijau sangat muda, kartu putih kehijauan tembus pandang, teks hijau tua,
         * aksen kuning-jingga digelapkan supaya kontras di atas terang. 41 token yang sama; [ThemeContrast.peringatan] wajib kosong
         * (dikunci `ThemeContrastTest`, sama seperti [Bawaan]).
         */
        val Terang = ThemePalette(
            backgroundTop = 0xFFEAF5D6, background = 0xFFE2F0CB, backgroundBottom = 0xFFD6EAB8,
            surface = 0xF2FFFFFF, surfaceVariant = 0xB8E3F0D8, surfaceHigh = 0xF2F4FAEC,
            surfaceHighest = 0xF2FFFFFF, surfaceLowest = 0xFFDCECCB,
            primary = 0xFF7A5200, onPrimary = 0xFFFFFFFF,
            primaryContainer = 0xFFF2CC60, onPrimaryContainer = 0xFF2B1D00,
            secondary = 0xFF356B27, onSecondary = 0xFFFFFFFF,
            secondaryContainer = 0xFFD6EFA6, onSecondaryContainer = 0xFF12300F,
            tertiary = 0xFFA64A00, onTertiary = 0xFFFFFFFF,
            tertiaryContainer = 0xFFFFDCBE, onTertiaryContainer = 0xFF4A2400,
            error = 0xFFB3261E, onError = 0xFFFFFFFF,
            errorContainer = 0xFFF9DEDC, onErrorContainer = 0xFF410E0B,
            onBackground = 0xFF173A1E, onSurface = 0xFF1B2A1D, onSurfaceVariant = 0xFF3D5238,
            outline = 0xFF55704C, outlineVariant = 0xFFA8C29A,
            accentA = 0xFF9A6200, accentB = 0xFFB34A00,
            brandSoft = 0xFF2E6B24, brandEnd = 0xFFC25E00,
            glassBase = 0x66FFFFFF, glassSheen = 0x4DB07CC6,
            toastTop = 0xF2EEF7E2, toastBottom = 0xF2EADFF2, barBase = 0xFFEAF4DE,
            ok = 0xFF1E6B2E, warn = 0xFF8A5A00, fail = 0xFFB3261E,
        )

        /** Bangun dari peta nama -> ARGB; kunci yang tidak ada jatuh ke [Bawaan] per kunci, kunci tak dikenal diabaikan. */
        fun fromMap(m: Map<String, Long>): ThemePalette {
            val d = Bawaan
            return ThemePalette(
                backgroundTop = m["backgroundTop"] ?: d.backgroundTop, background = m["background"] ?: d.background,
                backgroundBottom = m["backgroundBottom"] ?: d.backgroundBottom,
                surface = m["surface"] ?: d.surface, surfaceVariant = m["surfaceVariant"] ?: d.surfaceVariant,
                surfaceHigh = m["surfaceHigh"] ?: d.surfaceHigh, surfaceHighest = m["surfaceHighest"] ?: d.surfaceHighest,
                surfaceLowest = m["surfaceLowest"] ?: d.surfaceLowest,
                primary = m["primary"] ?: d.primary, onPrimary = m["onPrimary"] ?: d.onPrimary,
                primaryContainer = m["primaryContainer"] ?: d.primaryContainer, onPrimaryContainer = m["onPrimaryContainer"] ?: d.onPrimaryContainer,
                secondary = m["secondary"] ?: d.secondary, onSecondary = m["onSecondary"] ?: d.onSecondary,
                secondaryContainer = m["secondaryContainer"] ?: d.secondaryContainer,
                onSecondaryContainer = m["onSecondaryContainer"] ?: d.onSecondaryContainer,
                tertiary = m["tertiary"] ?: d.tertiary, onTertiary = m["onTertiary"] ?: d.onTertiary,
                tertiaryContainer = m["tertiaryContainer"] ?: d.tertiaryContainer,
                onTertiaryContainer = m["onTertiaryContainer"] ?: d.onTertiaryContainer,
                error = m["error"] ?: d.error, onError = m["onError"] ?: d.onError,
                errorContainer = m["errorContainer"] ?: d.errorContainer, onErrorContainer = m["onErrorContainer"] ?: d.onErrorContainer,
                onBackground = m["onBackground"] ?: d.onBackground, onSurface = m["onSurface"] ?: d.onSurface,
                onSurfaceVariant = m["onSurfaceVariant"] ?: d.onSurfaceVariant,
                outline = m["outline"] ?: d.outline, outlineVariant = m["outlineVariant"] ?: d.outlineVariant,
                accentA = m["accentA"] ?: d.accentA, accentB = m["accentB"] ?: d.accentB,
                brandSoft = m["brandSoft"] ?: d.brandSoft, brandEnd = m["brandEnd"] ?: d.brandEnd,
                glassBase = m["glassBase"] ?: d.glassBase, glassSheen = m["glassSheen"] ?: d.glassSheen,
                toastTop = m["toastTop"] ?: d.toastTop, toastBottom = m["toastBottom"] ?: d.toastBottom, barBase = m["barBase"] ?: d.barBase,
                ok = m["ok"] ?: d.ok, warn = m["warn"] ?: d.warn, fail = m["fail"] ?: d.fail,
            )
        }

        /** Ganti alpha (0..255) sebuah ARGB, RGB tetap. */
        fun withAlpha(argb: Long, alpha: Int): Long = (argb and 0x00FFFFFFL) or ((alpha.toLong() and 0xFF) shl 24)
    }
}

/**
 * Palet yang sedang dipakai oleh sisi View (toast kaca, `BrowserGlass`, `LoginActivity`). Satu-satunya penulis adalah `storage.TemaStore`
 * (v0.36.476), yang mengisinya dari penyimpanan saat proses mulai dan tiap tema diganti; sisi Compose membaca state `TemaAktif.palet`.
 */
/**
 * v0.36.477: pilihan mode tema bawaan. Mode hanya menentukan palet bawaan mana yang dipakai; tema kustom hasil impor tetap menang.
 * Murni di core supaya resolusinya dites JVM.
 */
enum class TemaMode { SISTEM, TERANG, GELAP }

/** Palet bawaan untuk [mode]; [sistemGelap] hanya dipakai saat [TemaMode.SISTEM]. */
fun paletBawaan(mode: TemaMode, sistemGelap: Boolean): ThemePalette = when (mode) {
    TemaMode.TERANG -> ThemePalette.Terang
    TemaMode.GELAP -> ThemePalette.Bawaan
    TemaMode.SISTEM -> if (sistemGelap) ThemePalette.Bawaan else ThemePalette.Terang
}

object ActivePalette {
    @Volatile
    var current: ThemePalette = ThemePalette.Bawaan
}
