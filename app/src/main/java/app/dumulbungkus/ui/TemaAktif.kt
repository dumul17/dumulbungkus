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
import app.dumulbungkus.core.TemaMode
import app.dumulbungkus.core.ThemePalette
import app.dumulbungkus.storage.TemaStore

/**
 * v0.36.475 (tema ekspor-impor, patch 2): tema yang sedang dipakai, sisi Compose.
 *
 * - [palet] dan [nama] adalah state Compose: `Cyber.*`, skema Material, dan `Modifier.glass` membacanya lewat sini, jadi mengganti tema
 *   menyusun ulang layar Compose tanpa restart.
 * - v0.36.476: penyimpanan dan [ActivePalette] (sisi View: toast kaca, `BrowserGlass`, `LoginActivity`) dipegang `storage.TemaStore`,
 *   supaya layar non-Compose yang jadi pintu pertama proses juga memuat tema tersimpan. Objek ini hanya menyalin hasilnya ke state.
 * - [muat] dipanggil dari `ComposeHostActivity.onCreate`; tema tersimpan yang rusak dibuang di [TemaStore.muat] (bawaan).
 */
object TemaAktif {
    private var paletState by mutableStateOf(ThemePalette.Bawaan)
    private var namaState by mutableStateOf("")
    private var modeState by mutableStateOf(TemaMode.SISTEM)
    private var kustomState by mutableStateOf(false)

    val palet: ThemePalette get() = paletState

    /** Nama tema aktif; kosong = bawaan. */
    val nama: String get() = namaState

    /** v0.36.477: tidak ada tema kustom (paletnya bawaan mode terpilih, terang atau gelap). */
    val bawaan: Boolean get() = !kustomState

    val mode: TemaMode get() = modeState

    fun muat(ctx: Context) {
        TemaStore.muat(ctx)
        salin()
    }

    /** Pakai [palet] bernama [nama] dan simpan (impor berkas tema). */
    fun terapkan(ctx: Context, nama: String, palet: ThemePalette) {
        TemaStore.terapkan(ctx, nama, palet)
        salin()
    }

    fun kembaliKeBawaan(ctx: Context) {
        TemaStore.kembaliKeBawaan(ctx)
        salin()
    }

    /** Ganti mode bawaan; tema kustom tetap menang sampai kembali ke bawaan. */
    fun setMode(ctx: Context, mode: TemaMode) {
        TemaStore.setMode(ctx, mode)
        salin()
    }

    private fun salin() {
        paletState = ActivePalette.current
        namaState = TemaStore.nama
        modeState = TemaStore.mode
        kustomState = TemaStore.adaKustom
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
