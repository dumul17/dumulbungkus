package app.dumulbungkus.browser

import android.content.Context
import android.content.MutableContextWrapper
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebView
import android.webkit.WebViewClient

/**
 * v0.36.281: WebView tab pembuka yang ditahan hidup, dipindah apa adanya dari [BrowserActivity] (pecah BrowserActivity):
 * kelas [Held], daftarnya, batas [MAX_HELD], dan titip/buang. [appContext] berupa lambda karena Activity membuatnya di
 * inisialisasi field, sebelum `applicationContext` ada. Pemakaiannya (kapan menahan, kapan memakai lagi, kapan
 * membuang) tetap diputuskan Activity. Utas utama saja.
 *
 * v0.36.98: WebView tab pembuka yang ditahan hidup (tidak dibuang) selagi tab dari link-nya dipakai. Dulu tiap pindah tab
 * WebView lama dibuang lalu dipulihkan dari [WebView.saveState]; untuk Facebook (halaman satu-layar dengan banyak entri riwayat)
 * hasilnya sering halaman putih kosong yang tidak mau dimuat ulang. Ditahan, tab pembuka kembali persis seperti ditinggalkan.
 * Paling banyak [MAX_HELD]; yang lebih tua dibuang, dan semuanya dibuang kalau memori sempit atau activity hancur.
 */
internal class HeldWebs(private val appContext: () -> Context) {
    class Held(val tab: BrowserStore.Tab, val web: WebView) {
        @Volatile var dead = false // proses render-nya mati saat ditahan: jangan dipakai lagi
    }

    private val held = ArrayList<Held>()

    /** Yang ditahan untuk tab [t], atau null. */
    fun of(t: BrowserStore.Tab): Held? = held.firstOrNull { it.tab === t }

    /** Yang ditahan milik tab penyamaran (salinan, aman dibuang satu per satu selagi dilewati). */
    fun incognito(): List<Held> = held.filter { it.tab.incognito }

    /** Lepas [h] dari daftar tanpa membuang WebView-nya (dipakai lagi oleh pemanggil). */
    fun release(h: Held) {
        held.remove(h)
    }

    /** v0.36.98: titipkan [w] (milik tab [t], sudah dilepas dari layar) hidup-hidup; yang paling lama ditahan dibuang kalau lewat [MAX_HELD]. */
    fun hold(t: BrowserStore.Tab, w: WebView) {
        held.firstOrNull { it.tab === t }?.let { drop(it) }
        val h = Held(t, w)
        // klien pengaman: tanpa ini proses render yang mati (memori sempit) menjatuhkan seluruh app lewat WebViewClient bawaan
        w.webViewClient = object : WebViewClient() {
            override fun onRenderProcessGone(view: WebView?, detail: RenderProcessGoneDetail?): Boolean {
                h.dead = true
                return true
            }
        }
        w.webChromeClient = null
        w.setDownloadListener(null)
        w.setOnLongClickListener(null)
        w.setFindListener(null)
        MediaHold.pause(w) // sebelum onPause: tab pembuka yang ditahan tidak boleh terus berbunyi
        w.onPause()
        (w.context as? MutableContextWrapper)?.baseContext = appContext() // tidak membocorkan activity
        held.add(h)
        while (held.size > MAX_HELD) drop(held[0])
    }

    fun drop(h: Held) {
        held.remove(h)
        try {
            h.web.destroy()
        } catch (_: Exception) {
            // sudah rusak: tidak ada yang perlu dibersihkan lagi
        }
    }

    fun dropAll() {
        while (held.isNotEmpty()) drop(held[0])
    }

    private companion object {
        const val MAX_HELD = 2
    }
}
