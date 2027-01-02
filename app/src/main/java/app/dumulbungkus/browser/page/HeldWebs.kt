package app.dumulbungkus.browser.page

import android.content.Context
import android.content.MutableContextWrapper
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebView
import android.webkit.WebViewClient
import app.dumulbungkus.browser.tab.BrowserStore
import app.dumulbungkus.core.CatatanDebug

/**
 * v0.36.678 (batch refactor 15): mode WebView latar dinyatakan eksplisit, harganya dicatat apa adanya.
 * [DITAHAN] tab pembuka hidup: navigasi halaman utama diawasi pemanggil (bajak latar), tapi permintaan
 * subresource TIDAK lewat intercept adblock selagi ditahan — klien pengaman tidak memasang
 * shouldInterceptRequest, dan memasangnya butuh konteks tab pemilik yang keputusan perilakunya
 * belum diambil Dumul. [PARKIR] titipan activity hancur: polos seluruhnya, tanpa vonis navigasi
 * maupun intercept, karena tidak ada tab pemilik yang bisa menilai. Mengubah salah satu mode
 * adalah ubah perilaku, bukan refactor; pagar PlaylistHeldBoundaryTest mengunci bentuk ini.
 */
internal enum class HeldMode { DITAHAN, PARKIR }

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
    class Held(val tab: BrowserStore.Tab, val web: WebView, val listTest: Boolean) {
        @Volatile var dead = false // proses render-nya mati saat ditahan: jangan dipakai lagi
        /** v0.36.740: halaman utama terakhir yang lolos vonis; dasar host halaman kini untuk hop berikutnya. */
        var urlLolos: String? = null
    }

    private val held = ArrayList<Held>()

    /** v0.36.635: WebView ditahan benar-benar dibuang (eviksi/dead/penyamaran): pemanggil memarkir pengawasan tab-nya. */
    var onDrop: ((Held) -> Unit)? = null

    /** Yang ditahan untuk tab [t], atau null. */
    fun of(t: BrowserStore.Tab): Held? = held.firstOrNull { it.tab === t }

    /** Yang ditahan milik tab penyamaran (salinan, aman dibuang satu per satu selagi dilewati). */
    fun incognito(): List<Held> = held.filter { it.tab.incognito }

    /** Lepas [h] dari daftar tanpa membuang WebView-nya (dipakai lagi oleh pemanggil). */
    fun release(h: Held) {
        held.remove(h)
    }

    /**
     * v0.36.98: titipkan [w] (milik tab [t], sudah dilepas dari layar) hidup-hidup; yang paling lama ditahan dibuang kalau lewat [MAX_HELD].
     * v0.36.527 (bajak tab latar): klien pengamannya tidak lagi polos seluruhnya. Tab pembuka popup justru ditahan di sini
     * (TabOps.newTab fromLink) selagi tab tujuan dipakai, dan bajakan popunder-nya berjalan di latar: lapangan 2026-12-22
     * sesudah 526, POPUP-TAB lalu hop satu situs getape tercatat ok, lalu tab asal mendarat di 711gp.net/index?up=exopopunder
     * tanpa satu pun catatan — lompatan terakhirnya terjadi sesudah tab dibekukan, saat kliennya sudah diganti polos, jadi
     * NavGuard/PageEvents tidak pernah melihatnya. [onNav] menilai navigasi halaman utama http(s) tab ditahan (true =
     * ditahan, jangan dimuat) dan [onStarted] menilai halaman utama yang mulai dimuat (jalur POST); keputusan bajakannya
     * milik pemanggil, kelas ini hanya meneruskan panggilan baliknya. Sisanya tetap polos: panggilan balik tab latar tidak
     * boleh menyentuh keadaan tab aktif.
     */
    fun hold(
        t: BrowserStore.Tab,
        w: WebView,
        listTest: Boolean,
        onNav: ((WebView?, String, Boolean, Boolean) -> Boolean)? = null,
        onStarted: ((WebView?, String?) -> Unit)? = null,
    ) {
        held.firstOrNull { it.tab === t }?.let { drop(it) }
        val h = Held(t, w, listTest)
        h.urlLolos = w.url
        w.webViewClient = safeClient(HeldMode.DITAHAN, { h.dead = true }, onNav, onStarted) // klien pengaman: tanpa ini proses render yang mati menjatuhkan seluruh app
        unhook(w)
        MediaHold.pause(w) // sebelum onPause: tab pembuka yang ditahan tidak boleh terus berbunyi
        w.onPause()
        (w.context as? MutableContextWrapper)?.baseContext = appContext() // tidak membocorkan activity
        held.add(h)
        while (held.size > MAX_HELD) drop(held[0])
    }

    fun drop(h: Held) {
        held.remove(h)
        onDrop?.invoke(h)
        destroyQuietly(h.web)
    }

    /**
     * v0.36.287: WebView milik activity yang hancur tapi sengaja dibiarkan hidup (diminimalkan) dititipkan lewat sini juga, jadi
     * klien pengaman dan pelepasan penunjuk ke layar hanya punya satu rumah. Penitipannya sendiri ([ParkedWeb]) tetap di Activity;
     * [onGone] dipanggil kalau proses render WebView titipan itu mati.
     */
    fun park(w: WebView, onGone: (WebView?) -> Unit) {
        w.webViewClient = safeClient(HeldMode.PARKIR, onGone)
        unhook(w)
        w.clearMatches()
        (w.context as? MutableContextWrapper)?.baseContext = appContext() // activity ini bisa dibuang
    }

    /** Lepas pendengar yang menunjuk ke layar lama. */
    private fun unhook(w: WebView) {
        w.webChromeClient = null
        w.setDownloadListener(null)
        w.setOnLongClickListener(null)
        w.setFindListener(null)
    }

    /**
     * WebViewClient polos membalas false di onRenderProcessGone = proses app dimatikan sistem; ini membalas true dan menyerahkan ke [onGone].
     * v0.36.527: [onNav]/[onStarted] hanya untuk tab ditahan ([hold]); titipan parkir ([park]) tetap polos karena activity-nya sudah hancur.
     * v0.36.678: [mode] wajib eksplisit di tiap pintu; mode parkir menolak callback navigasi walau pemanggil memberikannya.
     */
    private fun safeClient(
        mode: HeldMode,
        onGone: (WebView?) -> Unit,
        onNav: ((WebView?, String, Boolean, Boolean) -> Boolean)? = null,
        onStarted: ((WebView?, String?) -> Unit)? = null,
    ): WebViewClient = object : WebViewClient() {
        override fun onRenderProcessGone(view: WebView?, detail: RenderProcessGoneDetail?): Boolean {
            CatatanDebug.catat(CatatanDebug.Kategori.APP, "render_mati_latar")
            onGone(view)
            return true
        }

        override fun shouldOverrideUrlLoading(view: WebView?, request: android.webkit.WebResourceRequest?): Boolean {
            val u = request?.url?.toString().orEmpty()
            // v0.36.824: tab latar tidak boleh membuka skema luar (intent:, market:, dll.)
            if (!(u.startsWith("http://") || u.startsWith("https://"))) {
                return !(u.startsWith("about:") || u.startsWith("data:") || u.startsWith("blob:"))
            }
            if (mode != HeldMode.DITAHAN || onNav == null || request?.isForMainFrame != true) return false
            return onNav(view, u, request.hasGesture(), request.isRedirect)
        }

        override fun onPageStarted(view: WebView?, url: String?, favicon: android.graphics.Bitmap?) {
            if (mode == HeldMode.DITAHAN) onStarted?.invoke(view, url)
        }
    }

    fun dropAll() {
        while (held.isNotEmpty()) drop(held[0])
    }

    companion object {
        private const val MAX_HELD = 2

        fun destroyQuietly(w: WebView?) {
            try {
                w?.destroy()
            } catch (_: Exception) {
                // sudah rusak: tidak ada yang perlu dibersihkan lagi
            }
        }
    }
}
