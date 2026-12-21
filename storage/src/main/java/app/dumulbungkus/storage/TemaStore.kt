package app.dumulbungkus.storage

import android.content.Context
import app.dumulbungkus.core.ActivePalette
import app.dumulbungkus.core.ThemeJson
import app.dumulbungkus.core.ThemePalette

/**
 * v0.36.476 (tema ekspor-impor, patch 3): satu-satunya penulis [ActivePalette.current] dan pemilik tema tersimpan. Dulu (475) ini milik
 * `ui.TemaAktif`, tapi browser dan layar login (arah package: tidak boleh memanggil ui) juga harus membaca tema tersimpan kalau merekalah
 * layar pertama yang dibuka di proses baru. Storage boleh dipanggil dari semua (ui, browser, extract) dan sudah memegang [Prefs].
 *
 * - [muat]: baca sekali per proses (idempoten, murah, aman dipanggil dari tiap pintu masuk). Tema tersimpan yang rusak dibuang dan app
 *   jatuh ke bawaan; app tidak pernah gagal start karena tema.
 * - [terapkan] / [kembaliKeBawaan]: simpan ke [Prefs] lalu isi [ActivePalette]. `ui.TemaAktif` membungkusnya jadi state Compose.
 */
object TemaStore {
    private var dimuat = false

    @Volatile
    var nama: String = ""
        private set

    @Synchronized
    fun muat(ctx: Context) {
        if (dimuat) return
        dimuat = true
        val json = Prefs.temaJson(ctx) ?: return
        when (val h = ThemeJson.parse(json)) {
            is ThemeJson.Hasil.Ok -> pasang(h.nama.ifEmpty { Prefs.temaNama(ctx) }, h.palet)
            is ThemeJson.Hasil.Gagal -> Prefs.hapusTema(ctx)
        }
    }

    /** Pakai [palet] bernama [nama] (dibersihkan) dan simpan. */
    @Synchronized
    fun terapkan(ctx: Context, nama: String, palet: ThemePalette) {
        dimuat = true
        val bersih = ThemeJson.bersihkanNama(nama)
        Prefs.setTema(ctx, ThemeJson.serialize(bersih, palet), bersih)
        pasang(bersih, palet)
    }

    @Synchronized
    fun kembaliKeBawaan(ctx: Context) {
        dimuat = true
        Prefs.hapusTema(ctx)
        pasang("", ThemePalette.Bawaan)
    }

    private fun pasang(nama: String, palet: ThemePalette) {
        this.nama = nama
        ActivePalette.current = palet
    }
}
