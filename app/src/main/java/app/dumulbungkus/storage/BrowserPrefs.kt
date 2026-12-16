package app.dumulbungkus.storage

import android.content.Context
import android.content.SharedPreferences

/**
 * v0.36.228 (Fase 4, P4d): satu-satunya pembuka berkas SharedPreferences `dumulbungkus_browser`. Dulu lima pemilik membuka dan
 * menamai berkas ini sendiri-sendiri (`PREF` disalin di tiap berkas); sekarang nama dan pembukaannya di sini saja.
 *
 * Pemilik KUNCI tetap modul masing-masing (tiap modul hanya menyentuh kuncinya sendiri): [BrowserStore] (riwayat, bookmark, tab,
 * pintasan, susunan menu/bar, mesin pencari, mode malam, zoom per situs), [AdBlock] (saklar adblock), [Privacy] (saklar privasi),
 * [AdRules] (penanda lama `adrules_user`), [FrameRef] (`hide_av1`). Kunci baru harus unik di antara kelima pemilik; dijaga
 * `BrowserPrefsOwnerTest`. Nama berkas dan nama kunci tidak boleh berubah: itu format simpanan yang sudah ada di HP user.
 */
object BrowserPrefs {
    const val FILE = "dumulbungkus_browser"

    /** Pakai `applicationContext`: instance SharedPreferences per nama berkas satu per proses, jadi aman dari konteks mana pun. */
    fun sp(ctx: Context): SharedPreferences = ctx.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)
}
