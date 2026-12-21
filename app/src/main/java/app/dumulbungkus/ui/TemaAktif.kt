package app.dumulbungkus.ui

import android.content.Context
import android.view.Window
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.core.view.WindowCompat
import app.dumulbungkus.core.ActivePalette
import app.dumulbungkus.core.ThemeJson
import app.dumulbungkus.core.ThemePalette
import app.dumulbungkus.storage.Prefs

/**
 * v0.36.475 (tema ekspor-impor, patch 2): tema yang sedang dipakai, dari penyimpanan sampai layar.
 *
 * - [palet] dan [nama] adalah state Compose: `Cyber.*`, skema Material, dan `Modifier.glass` membacanya lewat sini, jadi mengganti tema
 *   menyusun ulang layar Compose tanpa restart. Tulisan selalu ikut menyalin palet ke [ActivePalette] (core), yang dibaca sisi View
 *   (toast kaca, `BrowserGlass`, `LoginActivity`) yang tidak boleh mengimpor ui.
 * - Disimpan di `Prefs` sebagai teks berkas tema (format `core.ThemeJson`) + nama. Tidak ada kunci = bawaan ([ThemePalette.Bawaan]).
 * - [muat] dipanggil sekali per proses dari `ComposeHostActivity.onCreate`. Tema tersimpan yang rusak (tidak lolos [ThemeJson.parse])
 *   dibuang dan app jatuh ke bawaan; app tidak pernah gagal start karena tema.
 *
 * Patch ini belum punya jalan masuk tema selain bawaan (impor berkas menyusul di 476), jadi [terapkan] belum dipanggil siapa pun.
 */
object TemaAktif {
    private var paletState by mutableStateOf(ThemePalette.Bawaan)
    private var namaState by mutableStateOf("")

    @Volatile
    private var dimuat = false

    val palet: ThemePalette get() = paletState

    /** Nama tema aktif; kosong = bawaan. */
    val nama: String get() = namaState

    val bawaan: Boolean get() = paletState === ThemePalette.Bawaan

    fun muat(ctx: Context) {
        if (dimuat) return
        dimuat = true
        val json = Prefs.temaJson(ctx) ?: return
        when (val h = ThemeJson.parse(json)) {
            is ThemeJson.Hasil.Ok -> pasang(h.nama.ifEmpty { Prefs.temaNama(ctx) }, h.palet)
            is ThemeJson.Hasil.Gagal -> Prefs.hapusTema(ctx)
        }
    }

    /** Pakai [palet] bernama [nama] dan simpan. Dipakai impor berkas (patch 476). */
    fun terapkan(ctx: Context, nama: String, palet: ThemePalette) {
        val bersih = ThemeJson.bersihkanNama(nama)
        Prefs.setTema(ctx, ThemeJson.serialize(bersih, palet), bersih)
        pasang(bersih, palet)
    }

    fun kembaliKeBawaan(ctx: Context) {
        Prefs.hapusTema(ctx)
        pasang("", ThemePalette.Bawaan)
    }

    private fun pasang(nama: String, palet: ThemePalette) {
        ActivePalette.current = palet
        paletState = palet
        namaState = nama
    }
}

/**
 * Bilah status dan navigasi mengikuti gradien latar ([ThemePalette.backgroundTop] dan [ThemePalette.backgroundBottom]), menggantikan
 * `dt_top`/`dt_bottom` statis di XML (yang tetap jadi warna awal sebelum Compose jalan). Ikon bilah gelap hanya kalau latarnya terang.
 * Dengan palet bawaan hasilnya sama persis dengan sebelumnya (warna yang sama, ikon terang).
 */
@Composable
internal fun BilahSistemMengikutiTema(window: Window) {
    val p = TemaAktif.palet
    SideEffect {
        window.statusBarColor = p.backgroundTop.toInt()
        window.navigationBarColor = p.backgroundBottom.toInt()
        val c = WindowCompat.getInsetsController(window, window.decorView)
        c.isAppearanceLightStatusBars = Color(p.backgroundTop).luminance() > 0.5f
        c.isAppearanceLightNavigationBars = Color(p.backgroundBottom).luminance() > 0.5f
    }
}
