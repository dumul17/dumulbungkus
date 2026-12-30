package app.dumulbungkus.core

/**
 * v0.36.474 (tema ekspor-impor, patch 1): SATU sumber warna tema, di daun `core` supaya ui, browser, dan extract membacanya tanpa saling
 * mengimpor (itu sebabnya toast kaca sempat jadi tiga kembar). Murni: warna adalah ARGB `Long` (0xAARRGGBB), tanpa Compose `Color` dan
 * tanpa android.graphics, jadi bisa dites di JVM.
 *
 * v0.36.478: bawaan sekarang NETRAL — [Bawaan] gelap netral, [Terang] terang netral, mengikuti mode sistem (477). Hijau daun +
 * ungu jantung pisang yang dulu jadi bawaan tidak hilang: jadi stok tema bonus [HijauDaun]/[HijauDaunTerang] yang bisa dipilih sekali
 * ketuk di kartu Tema dan berlaku seperti tema kustom. [ThemePaletteTest] mengunci hex stok itu terhadap nilai lama persis.
 *
 * Kenapa 41 token, bukan ±18: tiap literal warna yang tadinya berdiri sendiri (mis. `tertiaryContainer 0xFF7A3F10`) tidak punya rumus
 * dari token lain yang menghasilkan hex persis itu, jadi jadi token sendiri supaya bawaan tetap persis. Berkas tema tulisan tangan boleh
 * memuat sebagian saja: kunci yang hilang jatuh ke [Bawaan] per kunci ([ThemeJson.parse]). Peran turunan yang memang sama persis dengan
 * token lain (surfaceDim = surfaceLowest, surfaceTint = primary, dst) tidak jadi token, lihat pemetaannya di `ui/DumulBungkusTheme.kt`.
 */
data class ThemePalette(
    /** Latar: tiga warna gradien vertikal (atas, tengah, bawah). Teks >= 4,5:1 di ketiganya. */
    val backgroundTop: Long = 0xFF1B1E23,
    val background: Long = 0xFF17191C,
    val backgroundBottom: Long = 0xFF121417,

    /** Permukaan netral gelap tembus pandang ala kaca (kartu, sheet, dialog, menu). */
    val surface: Long = 0xF022252B,
    val surfaceVariant: Long = 0xB81D2026,
    val surfaceHigh: Long = 0xF2282C33,
    val surfaceHighest: Long = 0xF232363E,
    val surfaceLowest: Long = 0xFF0E1013,

    val primary: Long = 0xFFA8C7FA,
    val onPrimary: Long = 0xFF0B1D33,
    val primaryContainer: Long = 0xFF2B4A73,
    val onPrimaryContainer: Long = 0xFFD6E4FF,

    val secondary: Long = 0xFFC4C7C5,
    val onSecondary: Long = 0xFF2E3130,
    val secondaryContainer: Long = 0xFF444746,
    val onSecondaryContainer: Long = 0xFFE2E3E1,

    val tertiary: Long = 0xFFC7C2DC,
    val onTertiary: Long = 0xFF2A2438,
    val tertiaryContainer: Long = 0xFF4A4458,
    val onTertiaryContainer: Long = 0xFFE6E0F2,

    val error: Long = 0xFFFFB4AB,
    val onError: Long = 0xFF690005,
    val errorContainer: Long = 0xFF93000A,
    val onErrorContainer: Long = 0xFFFFDAD6,

    val onBackground: Long = 0xFFE3E3E3,
    val onSurface: Long = 0xFFE8EAED,
    val onSurfaceVariant: Long = 0xFFC4C7C5,
    /** Garis batas komponen (kontras >= 3:1 terhadap latar dan kartu). */
    val outline: Long = 0xFF8E918F,
    /** Hanya untuk pemisah dekoratif, bukan batas komponen. */
    val outlineVariant: Long = 0xFF444746,

    /** Aksen: gradien tombol, rim kaca, ikon nav terpilih. */
    val accentA: Long = 0xFFA8C7FA,
    val accentB: Long = 0xFF8AB4F8,
    /** Gradien merek "Bungkus": [brandSoft], [accentA], [brandEnd]. */
    val brandSoft: Long = 0xFFE8EAED,
    val brandEnd: Long = 0xFFA8C7FA,

    /** Kaca: dasar tembus pandang dan semburat di bawah kilau. */
    val glassBase: Long = 0x5921242B,
    val glassSheen: Long = 0x4D5F6368,
    /** Toast kaca: ujung atas dan bawah gradien (tengahnya diambil dari [surface]). */
    val toastTop: Long = 0xF2282C33,
    val toastBottom: Long = 0xF21D2026,
    /** Dasar buram bar bawah browser (berdiri di atas halaman web, jadi tidak boleh tembus pandang). */
    val barBase: Long = 0xFF1D2026,

    /** Status: berhasil, perlu perhatian, gagal. */
    val ok: Long = 0xFF81C995,
    val warn: Long = 0xFFFDD663,
    val fail: Long = 0xFFF28B82,
) {
    /** Bagian bergantung palet untuk View (toast, kaca browser): ARGB `Int`, dihitung dari token. */
    val toastGradient: IntArray get() = intArrayOf(toastTop.toInt(), withAlpha(surface, 0xF2).toInt(), toastBottom.toInt())

    /** Garis tepi toast dan rim bawah kaca: [accentA] pada alpha 0x66. */
    val rimBottomInt: Int get() = withAlpha(accentA, 0x66).toInt()

    /** Palet terang? (kecerahan relatif latar > 0,5, sama dengan pilihan skema Compose). Dipakai menyelaraskan uiMode View (v0.36.478). */
    val terang: Boolean get() {
        fun lin(c: Long): Double { val v = c / 255.0; return if (v <= 0.03928) v / 12.92 else Math.pow((v + 0.055) / 1.055, 2.4) }
        val r = (background shr 16) and 0xFF; val g = (background shr 8) and 0xFF; val b = background and 0xFF
        return 0.2126 * lin(r) + 0.7152 * lin(g) + 0.0722 * lin(b) > 0.5
    }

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
        /** v0.36.478: bawaan gelap NETRAL (mode malam). Pengguna tanpa tema kustom pindah ke sini; hijau daun ada di stok bonus. */
        val Bawaan = ThemePalette()

        /**
         * v0.36.478: bawaan terang NETRAL (mode siang) — latar abu sangat muda, kartu putih tembus pandang, teks abu tua,
         * aksen biru digelapkan supaya kontras di atas terang. 41 token yang sama; [ThemeContrast.peringatan] wajib kosong
         * (dikunci `ThemeContrastTest`, sama seperti [Bawaan]).
         */
        val Terang = ThemePalette(
            backgroundTop = 0xFFF8F9FA, background = 0xFFF1F3F4, backgroundBottom = 0xFFE8EAED,
            surface = 0xF2FFFFFF, surfaceVariant = 0xB8E8EAED, surfaceHigh = 0xF2F8F9FA,
            surfaceHighest = 0xF2FFFFFF, surfaceLowest = 0xFFDADCE0,
            primary = 0xFF0B57D0, onPrimary = 0xFFFFFFFF,
            primaryContainer = 0xFFD3E3FD, onPrimaryContainer = 0xFF041E49,
            secondary = 0xFF444746, onSecondary = 0xFFFFFFFF,
            secondaryContainer = 0xFFE2E3E1, onSecondaryContainer = 0xFF1F2020,
            tertiary = 0xFF5B5470, onTertiary = 0xFFFFFFFF,
            tertiaryContainer = 0xFFE6E0F2, onTertiaryContainer = 0xFF211B33,
            error = 0xFFB3261E, onError = 0xFFFFFFFF,
            errorContainer = 0xFFF9DEDC, onErrorContainer = 0xFF410E0B,
            onBackground = 0xFF1F2020, onSurface = 0xFF1F2020, onSurfaceVariant = 0xFF444746,
            outline = 0xFF747775, outlineVariant = 0xFFC4C7C5,
            accentA = 0xFF0B57D0, accentB = 0xFF185ABC,
            brandSoft = 0xFF444746, brandEnd = 0xFF0B57D0,
            glassBase = 0x66FFFFFF, glassSheen = 0x4D9AA0A6,
            toastTop = 0xF2FFFFFF, toastBottom = 0xF2E8EAED, barBase = 0xFFF1F3F4,
            ok = 0xFF137333, warn = 0xFF8A5A00, fail = 0xFFB3261E,
        )

        /**
         * v0.36.478: stok tema bonus "Hijau Daun" — palet gelap hijau daun + ungu jantung pisang yang jadi bawaan sampai 477,
         * persis hex lamanya (dikunci `ThemePaletteTest`). Dipilih dari kartu Tema, berlaku seperti tema kustom (menang atas mode,
         * bisa diekspor, kembali ke bawaan balik ke netral sesuai mode).
         */
        val HijauDaun = ThemePalette(
            backgroundTop = 0xFF2A7A35, background = 0xFF28733A, backgroundBottom = 0xFF1F5E2C, surface = 0xF01A4A2C, surfaceVariant = 0xB8123F24, surfaceHigh = 0xF2205232, surfaceHighest = 0xF22A6140, surfaceLowest = 0xFF0F2E1B, primary = 0xFFF2CC60, onPrimary = 0xFF2B1D00, primaryContainer = 0xFFF0883E, onPrimaryContainer = 0xFF2B1000, secondary = 0xFFD6EFA6, onSecondary = 0xFF12300F, secondaryContainer = 0xFF1F5E2C, onSecondaryContainer = 0xFFE6F7BF, tertiary = 0xFFF0883E, onTertiary = 0xFF2B1000, tertiaryContainer = 0xFF7A3F10, onTertiaryContainer = 0xFFFFD9BF, error = 0xFFFF8F8A, onError = 0xFF3A0010, errorContainer = 0xFF7A2430, onErrorContainer = 0xFFFFE1E3, onBackground = 0xFFF4FBEA, onSurface = 0xFFFBEFF8, onSurfaceVariant = 0xFFE3F0D2, outline = 0xFFCFE6B0, outlineVariant = 0xFF5E9A5F, accentA = 0xFFF2CC60, accentB = 0xFFF0883E, brandSoft = 0xFFE6F7BF, brandEnd = 0xFFFFA352, glassBase = 0x590B2E16, glassSheen = 0x8CA23FA8, toastTop = 0xF2255E39, toastBottom = 0xF26B3470, barBase = 0xFF143D24, ok = 0xFF7DDB8A, warn = 0xFFE3B341, fail = 0xFFFF8F8A,
        )

        /** Stok bonus pasangan siangnya (palet terang 477, persis). */
        val HijauDaunTerang = ThemePalette(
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

        /**
         * v0.36.751: stok tema "OG 447" — gelap ala GitHub yang jadi bawaan sampai sebelum hijau daun:
         * latar biru-hitam #0D1117 pekat, permukaan #151B23, aksen hijau #3FB950, tombol #238636.
         * Token yang dulu tidak ada (tertiary, kaca, gradien merek) dipetakan dari warna OG terdekat.
         */
        val Og447 = ThemePalette(
            backgroundTop = 0xFF0D1117, background = 0xFF0D1117, backgroundBottom = 0xFF0D1117,
            surface = 0xFF151B23, surfaceVariant = 0xFF212830, surfaceHigh = 0xFF262D37,
            surfaceHighest = 0xFF2D3541, surfaceLowest = 0xFF010409,
            primary = 0xFF3FB950, onPrimary = 0xFF04260F,
            primaryContainer = 0xFF238636, onPrimaryContainer = 0xFFFFFFFF,
            secondary = 0xFF56D364, onSecondary = 0xFF04260F,
            secondaryContainer = 0xFF1B4721, onSecondaryContainer = 0xFFAFF5B4,
            tertiary = 0xFFE3B341, onTertiary = 0xFF2B1D00,
            tertiaryContainer = 0xFF4D3800, onTertiaryContainer = 0xFFFFE1A8,
            error = 0xFFF85149, onError = 0xFF3A0010,
            errorContainer = 0xFF5C1A26, onErrorContainer = 0xFFFFD9DE,
            onBackground = 0xFFE6EDF3, onSurface = 0xFFE6EDF3, onSurfaceVariant = 0xFF9198A1,
            outline = 0xFF6E7681, outlineVariant = 0xFF3D444D,
            accentA = 0xFF3FB950, accentB = 0xFF238636,
            brandSoft = 0xFF56D364, brandEnd = 0xFF3FB950,
            glassBase = 0xFF151B23, glassSheen = 0x00000000,
            toastTop = 0xFF151B23, toastBottom = 0xFF0D1117, barBase = 0xFF151B23,
            ok = 0xFF3FB950, warn = 0xFFE3B341, fail = 0xFFF85149,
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
