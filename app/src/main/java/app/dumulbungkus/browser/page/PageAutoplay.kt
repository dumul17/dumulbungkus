package app.dumulbungkus.browser.page

import android.webkit.WebView
import app.dumulbungkus.adblock.AdBlock

/**
 * v0.36.295: pemasangan kebijakan autoplay ke WebView (trio `applyAutoplay`/`applyAutoplayForHistory`/`applyAutoplayForCurrent`),
 * dipindah apa adanya dari [BrowserActivity]. Keputusannya tetap di [MediaPolicy.requiresGesture]; di sini hanya menempelkannya ke
 * `settings.mediaPlaybackRequiresUserGesture` dan memilih alamat yang dinilai. Tanpa state Activity. Utas utama saja.
 */
internal object PageAutoplay {
    /**
     * Nilai `mediaPlaybackRequiresUserGesture` untuk [url]. [hostOf] disuntik supaya bisa dites tanpa Android (bawaan: [AdBlock.hostOf]).
     * Alamat kosong/null = host kosong = butuh ketukan.
     */
    fun need(url: String?, hostOf: (String) -> String = AdBlock::hostOf): Boolean =
        MediaPolicy.requiresGesture(hostOf(url.orEmpty()), url)

    /** v0.36.158/v0.36.239: autoplay hanya di host YouTube dan rute feed vertikal ([MediaPolicy]). */
    fun apply(w: WebView, url: String?) {
        val gesture = need(url)
        if (w.settings.mediaPlaybackRequiresUserGesture != gesture) w.settings.mediaPlaybackRequiresUserGesture = gesture
    }

    /**
     * v0.36.169 (audit #10): Kembali/Maju memuat alamat dari riwayat tanpa lewat `go`, jadi kebijakan autoplay harus dihitung dari
     * alamat tujuan ([delta] -1 = Kembali, +1 = Maju), bukan dari halaman yang sedang ditinggalkan.
     */
    fun forHistory(w: WebView, delta: Int) {
        val l = w.copyBackForwardList()
        apply(w, l.getItemAtIndex(l.currentIndex + delta)?.url)
    }

    /** v0.36.169 (audit #10): sesudah `restoreState`, kebijakan autoplay mengikuti halaman aktif yang dipulihkan. */
    fun forCurrent(w: WebView) {
        apply(w, w.copyBackForwardList().currentItem?.url ?: w.url)
    }
}
