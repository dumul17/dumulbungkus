package app.dumulbungkus.browser.page

import android.content.Context
import android.os.SystemClock
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import java.io.ByteArrayInputStream
import java.util.concurrent.atomic.AtomicReference

/**
 * v0.36.390: halaman galat custom (animasi pixel-art 16-bit, `assets/error_page.html`) pengganti halaman bawaan Android
 * ("Halaman web tidak tersedia"). Caranya: galat halaman utama ([failed]) menyimpan HTML-nya, lalu WebView di-reload; permintaan
 * utama berikutnya ke alamat yang sama dijawab HTML itu ([take], dipanggil [RequestTap]). Jadi alamat, riwayat, dan tombol muat
 * ulang tetap milik alamat aslinya, dan setiap muat ulang menjadi percobaan sungguhan. Kalau permintaan itu tidak pernah lewat
 * (mis. alamat tidak valid), [FALLBACK_MS] kemudian HTML dimuat langsung ([loadDataWithBaseURL]). Status HTTP dicatat dari
 * [httpFailed] untuk galat ERR_HTTP_RESPONSE_CODE_FAILURE (isi halaman kosong).
 */
internal class PageErrors(private val ctx: Context, private val host: Host) {
    interface Host {
        val web: WebView
        val isFinishing: Boolean
    }

    private class Pending(val url: String, val html: String)

    private val pending = AtomicReference<Pending?>(null)

    @Volatile private var http: Pair<String, Int>? = null

    @Volatile private var servedUrl = ""

    @Volatile private var servedAt = 0L

    private val template: String by lazy { ctx.assets.open(ASSET).bufferedReader(Charsets.UTF_8).use { it.readText() } }

    fun httpFailed(request: WebResourceRequest?, response: WebResourceResponse?) {
        if (request?.isForMainFrame != true || response == null) return
        http = request.url.toString() to response.statusCode
    }

    fun failed(view: WebView?, request: WebResourceRequest?, error: WebResourceError?) {
        val r = request ?: return
        val e = error ?: return
        if (view == null || !r.isForMainFrame || view !== host.web) return
        val url = r.url.toString()
        if (!url.startsWith("http")) return
        if (ErrorPageHtml.skip(e.errorCode)) return
        // rem anti-lingkaran: galat lagi segera sesudah halaman galat disajikan untuk alamat yang sama dibiarkan (halaman bawaan)
        if (url == servedUrl && SystemClock.elapsedRealtime() - servedAt < LOOP_MS) return
        val status = http?.takeIf { it.first == url }?.second ?: 0
        val html = try {
            ErrorPageHtml.render(template, url, e.errorCode, e.description?.toString().orEmpty(), status) { id -> ctx.getString(id, status) }
        } catch (e: Exception) {
            return // aset tidak terbaca: halaman bawaan tetap tampil
        }
        pending.set(Pending(url, html))
        view.post {
            if (host.isFinishing || view !== host.web || (view.url != url && view.originalUrl != url)) {
                pending.set(null) // user sudah pindah ke alamat lain
                return@post
            }
            view.reload()
            view.postDelayed({ fallback(view, url) }, FALLBACK_MS)
        }
    }

    /** Jawaban untuk permintaan halaman utama ke [url]; null kalau bukan alamat yang sedang menunggu. Jalan di utas WebView. */
    fun take(url: String): WebResourceResponse? {
        val p = pending.get() ?: return null
        if (p.url != url || !pending.compareAndSet(p, null)) return null
        served(url)
        return WebResourceResponse(
            "text/html", "UTF-8", 200, "OK",
            mapOf("Cache-Control" to "no-store", "Content-Security-Policy" to CSP),
            ByteArrayInputStream(p.html.toByteArray(Charsets.UTF_8)),
        )
    }

    private fun fallback(view: WebView, url: String) {
        val p = pending.get() ?: return
        if (p.url != url || !pending.compareAndSet(p, null)) return
        if (host.isFinishing || view !== host.web) return
        served(url)
        view.loadDataWithBaseURL(url, p.html, "text/html", "UTF-8", url)
    }

    private fun served(url: String) {
        servedUrl = url
        servedAt = SystemClock.elapsedRealtime()
    }

    companion object {
        const val ASSET = "error_page.html"
        const val LOOP_MS = 3_000L
        const val FALLBACK_MS = 1_500L
        const val CSP = "default-src 'none'; script-src 'unsafe-inline'; style-src 'unsafe-inline'; base-uri 'none'; form-action 'none'"
    }
}
