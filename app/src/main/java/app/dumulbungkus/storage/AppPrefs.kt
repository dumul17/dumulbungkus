package app.dumulbungkus.storage

import android.content.Context
import android.content.SharedPreferences

/**
 * v0.36.229 (Fase 4, P4e): satu-satunya pembuka berkas SharedPreferences `dumulbungkus_prefs`. Dulu empat pemilik menyalin
 * nama berkasnya sendiri-sendiri; sekarang nama dan pembukaannya di sini saja (pasangan [BrowserPrefs] untuk berkas browser).
 *
 * Pemilik KUNCI tetap modul masing-masing: [Prefs] (setelan app), [History] (riwayat link), [Sessions] (catatan unduhan; penanda
 * aktifnya berkas lain, `dumulbungkus_active`), [DriveAuth] (token segar Google). Kunci baru harus unik di antara keempatnya;
 * dijaga `AppPrefsOwnerTest`. Nama berkas dan nama kunci tidak boleh berubah: itu format simpanan yang sudah ada di HP user.
 * Token/cookie belum dipindah ke penyimpanan khusus (butir Fase 4 yang terpisah, butuh migrasi).
 */
object AppPrefs {
    const val FILE = "dumulbungkus_prefs"

    fun sp(ctx: Context): SharedPreferences = ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE)
}
