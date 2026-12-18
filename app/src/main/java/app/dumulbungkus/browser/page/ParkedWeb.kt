package app.dumulbungkus.browser.page

import android.webkit.WebView

/**
 * v0.36.226 (Fase 4, P4c langkah 1): WebView browser yang dititipkan hidup saat browser diminimalkan ([BrowserActivity.onDestroy]),
 * dipakai sekali oleh browser berikutnya ([BrowserActivity.onCreate]). Dulu `ParkedWeb.view`; dipisah supaya `BrowserStore`
 * (ingatan: riwayat, bookmark, daftar tab, setelan) tidak lagi memegang `WebView`. Hanya [BrowserActivity] yang menyentuhnya.
 * Di memori proses saja; hilang kalau app dimatikan sistem atau browser ditutup lewat X. Utas utama saja.
 */
object ParkedWeb {
    var view: WebView? = null
}
