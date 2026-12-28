package app.dumulbungkus.extract

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import app.dumulbungkus.core.ShareInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.io.IOException
import java.util.UUID
import kotlin.coroutines.resume

/** Gagal ambil daftar file lewat WebView tanpa jendela. [reason] untuk detail teknis. */
class HeadlessFailed(val reason: String, val noSession: Boolean = false) : IOException(reason)

/**
 * v0.35.66: daftar file terbaca tapi TeraBox tidak memberi link unduhan (sesi login hilang, kedaluwarsa, atau dibuat di
 * jaringan lain). Layar web tidak akan memberi hasil beda, jadi jalan keluarnya Login ulang, bukan layar web.
 */
class NoSessionException(message: String) : IOException(message)

/**
 * v0.35.64: Cek link tanpa membuka layar web. Dipakai hanya saat OkHttp kena [VerifyException]: WebView tanpa jendela
 * membuka link, lalu [SCRIPT] yang sama dengan [WebFetchActivity] mengambil daftar file dari dalam halaman. Batas
 * [TIMEOUT_MS], bisa dibatalkan, WebView selalu di-destroy. Cookie hasilnya disimpan seperti layar web.
 */
object HeadlessFetch {
    const val TIMEOUT_MS = 25_000L
    private const val SETTLE_MS = 1500L // sama dengan layar web: tunggu redirect dan skrip halaman selesai

    /** @throws HeadlessFailed kalau gagal atau lewat batas waktu. */
    suspend fun fetch(ctx: Context, url: String): ShareInfo {
        val app = ctx.applicationContext
        val out = withContext(Dispatchers.Main) {
            withTimeoutOrNull(TIMEOUT_MS) { load(app, url) }
        } ?: throw HeadlessFailed("lewat batas waktu ${TIMEOUT_MS / 1000} dtk")
        return out.info ?: throw HeadlessFailed(out.reason, out.noSession)
    }

    private class Outcome(val info: ShareInfo?, val reason: String, val noSession: Boolean = false)

    private val NO_DLINK = Regex("tanpa dlink=(\\d+)")

    @SuppressLint("SetJavaScriptEnabled")
    private suspend fun load(ctx: Context, url: String): Outcome = suspendCancellableCoroutine { cont ->
        val nonce = UUID.randomUUID().toString()
        val handler = Handler(Looper.getMainLooper())
        var web: WebView? = null
        var closed = false

        fun teardown() {
            if (closed) return
            closed = true
            handler.removeCallbacksAndMessages(null)
            web?.let {
                runCatching { it.removeJavascriptInterface("Android") }
                runCatching { it.stopLoading() }
                runCatching { it.destroy() }
            }
            web = null
        }

        fun done(o: Outcome) {
            val alive = !closed
            // galat di sini (mis. penyimpanan cookie) dulu melempar dari Runnable utas utama = app crash dan coroutine menggantung
            if (alive && o.info != null) runCatching { saveWebCookies(ctx, web?.url) }
            teardown()
            if (alive && cont.isActive) cont.resume(o)
        }

        fun handle(json: String) {
            if (closed) return
            val o = try {
                JSONObject(json)
            } catch (e: Exception) {
                done(Outcome(null, "balasan tidak terbaca: ${e.message}"))
                return
            }
            if (o.optBoolean("ok")) {
                val files = parseWebFiles(o)
                if (files.isEmpty()) {
                    done(Outcome(null, "tidak ada file"))
                } else {
                    done(Outcome(ShareInfo(o.optString("title"), files, "[via web tanpa jendela, file=${files.size}]", warnings = parseWebWarnings(o)), ""))
                }
                return
            }
            val resp = o.optString("resp").take(120)
            val noDl = o.optString("error") == "nofiles" &&
                (NO_DLINK.find(o.optString("stats"))?.groupValues?.get(1)?.toIntOrNull() ?: 0) > 0
            done(
                Outcome(
                    null,
                    "error=${o.optString("error")}${if (resp.isNotEmpty()) " resp=$resp" else ""}${if (noDl) " (tanpa link unduhan)" else ""}",
                    noDl,
                ),
            )
        }

        cont.invokeOnCancellation { handler.post { teardown() } }

        try {
            val w = WebView(ctx)
            web = w
            w.settings.javaScriptEnabled = true
            w.settings.domStorageEnabled = true
            w.settings.saveFormData = false // v0.36.397
            w.settings.userAgentString = WebFetchActivity.DESKTOP_UA
            w.settings.allowFileAccess = false
            w.settings.allowContentAccess = false
            w.settings.useWideViewPort = true
            w.settings.loadWithOverviewMode = true
            w.addJavascriptInterface(object {
                @JavascriptInterface
                fun onResult(token: String, json: String) {
                    if (token == nonce) handler.post { handle(json) }
                }
            }, "Android")
            var started = false
            w.webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                    if (request?.isForMainFrame == true && !isFetchHost(request.url.toString())) {
                        val host = request.url.host.orEmpty()
                        handler.post { done(Outcome(null, "dialihkan ke luar TeraBox ($host), dibatalkan")) } // jangan destroy di dalam callback WebView
                        return true
                    }
                    return false
                }

                override fun onReceivedError(view: WebView?, request: WebResourceRequest?, error: WebResourceError?) {
                    if (request?.isForMainFrame == true) {
                        val why = error?.description ?: "galat jaringan"
                        handler.post { done(Outcome(null, "halaman gagal dimuat: $why")) }
                    }
                }

                override fun onRenderProcessGone(view: WebView?, detail: RenderProcessGoneDetail?): Boolean {
                    // tanpa ini sistem mematikan proses app; di sini cukup gagal dan lepaskan WebView-nya
                    handler.post { done(Outcome(null, "proses render WebView berhenti")) }
                    return true
                }

                override fun onPageFinished(view: WebView?, url: String?) {
                    if (started) return
                    if (!isFetchHost(url)) {
                        handler.post { done(Outcome(null, "halaman akhir bukan TeraBox")) }
                        return
                    }
                    started = true
                    handler.postDelayed({
                        // dicek lagi saat skrip akan jalan: halaman bisa sudah pindah dalam jeda tunggu
                        if (!closed && isFetchHost(web?.url)) web?.evaluateJavascript(SCRIPT.replace("__NONCE__", nonce), null)
                        else if (!closed) done(Outcome(null, "halaman pindah ke luar TeraBox"))
                    }, SETTLE_MS)
                }
            }
            val cm = CookieManager.getInstance()
            cm.setAcceptCookie(true)
            cm.setAcceptThirdPartyCookies(w, true)
            CookieStore.restoreToWebView(ctx)
            if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
                WebViewCompat.addDocumentStartJavaScript(w, HOOK, setOf("*"))
            }
            w.loadUrl(url)
        } catch (e: Exception) {
            done(Outcome(null, "WebView gagal dibuat: ${e.message}"))
        }
    }
}
