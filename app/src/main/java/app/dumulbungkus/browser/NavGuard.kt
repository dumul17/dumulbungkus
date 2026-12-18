package app.dumulbungkus.browser

import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.widget.Toast
import app.dumulbungkus.adblock.AdBlock
import app.dumulbungkus.adblock.Privacy

/**
 * v0.36.283: keputusan navigasi halaman utama ([WebViewClient.shouldOverrideUrlLoading]) dipindah dari [BrowserActivity.Client];
 * isinya tidak berubah. `true` = navigasi ditolak/ditahan di sini. Yang ditahan dititipkan ke [Host.held] (spanduk Buka).
 */
internal class NavGuard(private val host: Host) {
    interface Host {
        val pageHost: String

        /** Navigasi ke [url] ditahan ([AdBlock.shouldHoldNav]): simpan sebagai popup terakhir dan tampilkan spanduk Buka. */
        fun held(url: String)
    }

    fun shouldOverride(view: WebView?, request: WebResourceRequest?): Boolean {
        // skema selain http(s) (intent:, market:, dll.) tidak dibuka: situs tidak boleh melempar user keluar ke app lain
        // v0.36.365: kecuali link Telegram yang diketuk user ([AppLink])
        if (!isWebScheme(request?.url?.scheme)) {
            val raw = request?.url?.toString().orEmpty()
            val gesture = request?.hasGesture() == true
            val app = if (gesture && view != null) AppLink.parse(raw) else null
            var label = "SKEMA-TOLAK" // v0.36.88: dicatat ke Diagnosa (dulu ditolak diam-diam)
            if (view != null && app != null) {
                if (AppLink.open(view.context, app)) {
                    label = "APP"
                } else {
                    label = "APP-GAGAL"
                    val back = app.fallback
                    if (back != null && !AdBlock.shouldBlock(back, host.pageHost)) {
                        view.loadUrl(back)
                    } else {
                        Toast.makeText(view.context, "Aplikasi Telegram tidak ditemukan", Toast.LENGTH_SHORT).show()
                    }
                }
            }
            AdBlock.noteNav(raw, gesture, request?.isRedirect == true, false, label)
            return true
        }
        // v0.36.17: halaman melempar ke host iklan (redirect, popunder): ditahan. Alamat dari kolom alamat (loadUrl) tidak lewat sini
        if (request != null && request.isForMainFrame) {
            val u = request.url.toString()
            if (AdBlock.shouldBlock(u, host.pageHost)) {
                AdBlock.noteNav(u, request.hasGesture(), request.isRedirect, false, "BLOK")
                AdBlock.blockedOnPage.incrementAndGet()
                return true
            }
            // v0.36.82: buang parameter pelacak (utm_*, fbclid, ...) dari tautan sebelum dimuat; bukan untuk situs yang diizinkan
            if (request.method == "GET" && !AdBlock.isAllowed(AdBlock.hostOf(u))) {
                val clean = Privacy.strip(u)
                if (clean != null) {
                    view?.loadUrl(clean)
                    return true
                }
            }
            // v0.36.50: ketukan pada video/halaman yang membuat skrip mengganti halaman utama ke situs lain ([AdBlock.shouldHoldNav])
            val hit = view?.hitTestResult
            val onLink = hit != null && TapTarget.onHttpLink(hit.type, hit.extra)
            val hold = AdBlock.shouldHoldNav(u, host.pageHost, onLink, request.hasGesture(), request.isRedirect)
            AdBlock.noteNav(u, request.hasGesture(), request.isRedirect, onLink, if (hold) "TAHAN" else "ok")
            if (hold) {
                AdBlock.blockedOnPage.incrementAndGet()
                // v0.36.47: tanpa toast (tiap ketukan di video memunculkannya); yang ditahan tetap bisa dibuka dari Menu > Adblock
                // v0.36.80: plus spanduk Buka (hilang sendiri; X mendiamkan host itu di halaman ini)
                host.held(u)
                return true
            }
        }
        return false
    }

    companion object {
        /** Hanya http(s) yang boleh dimuat; intent:, market:, dll. tidak (situs tidak boleh melempar user ke app lain). */
        fun isWebScheme(scheme: String?): Boolean {
            val s = scheme?.lowercase()
            return s == "http" || s == "https"
        }
    }
}
