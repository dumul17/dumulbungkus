package app.dumulbungkus.browser.page

import android.view.View
import android.view.ViewGroup
import android.webkit.WebChromeClient
import android.widget.FrameLayout
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat

/**
 * v0.36.280: video layar penuh dari halaman (onShowCustomView / onHideCustomView WebChromeClient). Dipindah apa adanya dari
 * [BrowserActivity] (pecah BrowserActivity), bersama dua keadaannya (tampilan dan callback). Utas utama saja.
 */
internal class FullscreenVideo(private val activity: AppCompatActivity) {
    private var customView: View? = null
    private var customCallback: WebChromeClient.CustomViewCallback? = null

    /** true selagi video layar penuh tampil. */
    val active: Boolean get() = customView != null

    fun show(view: View?, callback: WebChromeClient.CustomViewCallback?) {
        if (view == null || customView != null) {
            callback?.onCustomViewHidden()
            return
        }
        customView = view
        customCallback = callback
        (activity.window.decorView as FrameLayout).addView(
            view,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT),
        )
        WindowInsetsControllerCompat(activity.window, activity.window.decorView).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.systemBars())
        }
    }

    /** Tutup video layar penuh (tombol Kembali, atau tab ditinggalkan) dan tampilkan lagi bilah sistem. */
    fun exit() {
        val v = customView ?: return
        (v.parent as? ViewGroup)?.removeView(v)
        customView = null
        val cb = customCallback
        customCallback = null
        cb?.onCustomViewHidden()
        WindowInsetsControllerCompat(activity.window, activity.window.decorView).show(WindowInsetsCompat.Type.systemBars())
    }
}
