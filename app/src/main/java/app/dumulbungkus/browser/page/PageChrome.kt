package app.dumulbungkus.browser.page

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.os.Message
import android.view.View
import android.webkit.ConsoleMessage
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.widget.ProgressBar
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import app.dumulbungkus.browser.tools.NetLog

/** v0.36.85: baris "__dumul|jenis|isi|tambahan" dari skrip halaman, untuk log jaringan. Murni supaya bisa dites. */
internal object JsConsole {
    class Line(val method: String, val text: String)

    /** Pesan milik app (ditelan, tidak diteruskan ke konsol biasa). */
    fun ours(message: String): Boolean = message.startsWith("__dumul|")

    /** Null = pesan app tanpa isi yang bisa dicatat. */
    fun parse(message: String): Line? {
        val parts = message.split('|', limit = 4)
        if (parts.size < 3) return null
        return Line("JS " + parts[1], parts[2] + (if (parts.size == 4) "  [" + parts[3] + "]" else ""))
    }
}

/**
 * v0.36.292: [WebChromeClient] browser (poster kosong, konsol, kemajuan, layar penuh, pilih file, jendela baru) dipindah dari
 * [BrowserActivity.attachWeb]. Pemilih file yang menggantung dipegang di sini; peluncur hasil tetap milik Activity lewat [Host].
 */
internal class PageChrome(private val host: Host) {
    interface Host {
        val loadBar: ProgressBar

        fun showFullscreen(view: View?, callback: WebChromeClient.CustomViewCallback?)

        fun exitFullscreen()

        fun launchFilePicker(intent: Intent)

        fun createWindow(view: WebView?, isUserGesture: Boolean, resultMsg: Message?): Boolean
    }

    private var filePicker: ValueCallback<Array<Uri>>? = null

    /**
     * v0.36.137: poster pengganti untuk <video> tanpa atribut poster (player MSE/blob seperti YouTube). Tanpa ini WebView memakai
     * ikon bawaannya (ic_media_video_poster) yang direntangkan ke seluruh kotak video, jadi muncul oval "play" raksasa.
     */
    private val blankPoster: Bitmap by lazy {
        Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888).also { it.eraseColor(Color.BLACK) }
    }

    /** Hasil pemilih file dari Activity; batal = null. */
    fun picked(resultCode: Int, data: Intent?) {
        val cb = filePicker
        filePicker = null
        cb?.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(resultCode, data))
    }

    /** Pilihan yang masih menggantung dibatalkan. */
    fun cancelPick() {
        filePicker?.onReceiveValue(null)
        filePicker = null
    }

    /** Satu klien baru per WebView yang dipasang. */
    fun client(): WebChromeClient = object : WebChromeClient() {
        override fun getDefaultVideoPoster(): Bitmap? = blankPoster

        // v0.36.85: pencatat panggilan JS ([AdBlock.diagNet]) menulis lewat console; dipindah ke log jaringan sebagai baris "JS ..."
        override fun onConsoleMessage(cm: ConsoleMessage?): Boolean {
            val m = cm?.message().orEmpty()
            if (!JsConsole.ours(m)) return super.onConsoleMessage(cm)
            JsConsole.parse(m)?.let { NetLog.add(it.method, it.text, false, false) }
            return true
        }

        override fun onProgressChanged(view: WebView?, newProgress: Int) {
            host.loadBar.progress = newProgress
            host.loadBar.visibility = if (newProgress in 1..99) View.VISIBLE else View.GONE
            if (newProgress >= 100) (view?.parent as? SwipeRefreshLayout)?.isRefreshing = false
        }

        override fun onShowCustomView(view: View?, callback: CustomViewCallback?) {
            host.showFullscreen(view, callback)
        }

        override fun onHideCustomView() = host.exitFullscreen()

        override fun onShowFileChooser(
            webView: WebView?,
            cb: ValueCallback<Array<Uri>>?,
            params: FileChooserParams?,
        ): Boolean {
            val intent = try {
                params?.createIntent()
            } catch (_: Exception) {
                null
            }
            if (cb == null || intent == null) return false
            filePicker?.onReceiveValue(null) // pilihan sebelumnya yang masih menggantung dibatalkan
            filePicker = cb
            try {
                host.launchFilePicker(intent)
            } catch (_: Exception) {
                filePicker = null
                cb.onReceiveValue(null)
            }
            return true
        }

        override fun onCreateWindow(view: WebView?, isDialog: Boolean, isUserGesture: Boolean, resultMsg: Message?): Boolean =
            host.createWindow(view, isUserGesture, resultMsg)
    }
}
