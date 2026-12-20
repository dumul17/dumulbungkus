package app.dumulbungkus.browser.ads

import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import androidx.webkit.ServiceWorkerClientCompat
import androidx.webkit.ServiceWorkerControllerCompat
import androidx.webkit.WebViewFeature
import app.dumulbungkus.adblock.AdBlock
import app.dumulbungkus.browser.sniff.MediaSniffer
import app.dumulbungkus.browser.tools.HostWatch
import app.dumulbungkus.browser.tools.NetLog

/**
 * v0.36.85: permintaan yang dibuat Service Worker tidak lewat `shouldInterceptRequest` halaman, jadi iklan dan pelacak
 * dari sana lolos dan tidak tercatat. Pencegat ini memakai aturan [AdBlock.shouldBlock] yang sama dan mencatat ke [NetLog]
 * dengan awalan "SW". Satu kali per proses; tanpa dukungan WebView-nya tidak berbuat apa-apa. Dipindah verbatim v0.36.304.
 */
internal object AdServiceWorker {
    private var installed = false

    fun install() {
        if (installed) return
        installed = true
        try {
            if (!WebViewFeature.isFeatureSupported(WebViewFeature.SERVICE_WORKER_BASIC_USAGE) ||
                !WebViewFeature.isFeatureSupported(WebViewFeature.SERVICE_WORKER_SHOULD_INTERCEPT_REQUEST)
            ) return
            ServiceWorkerControllerCompat.getInstance().setServiceWorkerClient(object : ServiceWorkerClientCompat() {
                override fun shouldInterceptRequest(request: WebResourceRequest): WebResourceResponse? {
                    val u = request.url.toString()
                    val ref = request.requestHeaders?.get("Referer").orEmpty()
                    val ph = if (ref.isNotEmpty()) AdBlock.hostOf(ref) else ""
                    val method = request.method.orEmpty()
                    val block = AdBlock.shouldBlock(u, ph, MediaSniffer.classify(u) != null, sub = true, method = method) // v0.36.429: metode ikut vonis skor
                    val shadow = if (NetLog.off) -1 else AdBlock.shadowScore(u, "", ph, method) // v0.36.396: skor bayangan, hanya dicatat
                    val logged = NetLog.add("SW $method", u, false, block, shadow)
                    // v0.36.425: memori host lintas halaman (hanya diamati); pageHost dari Referer, kosong = tidak dicatat
                    if (logged != null && ph.isNotEmpty()) {
                        HostWatch.note(AdBlock.hostOf(u), ph, logged.type, method, block, if (shadow >= 0) AdBlock.shadowScoreOf(shadow) else -1)
                    }
                    return if (block) AdBlock.blockedResponse(u) else null
                }
            })
        } catch (_: Throwable) {
        }
    }
}
