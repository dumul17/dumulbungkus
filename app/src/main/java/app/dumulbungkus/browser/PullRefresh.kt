package app.dumulbungkus.browser

import android.graphics.Color
import android.view.ViewGroup
import android.webkit.WebView
import android.widget.FrameLayout
import androidx.appcompat.app.AppCompatActivity
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import com.google.android.material.color.MaterialColors

/**
 * v0.36.294: keputusan "halaman masih bisa digulir ke atas, jadi tarik-ke-bawah jangan memuat ulang". Murni, tanpa Android, supaya
 * perilakunya bisa dikunci test. Dipindah apa adanya dari callback `setOnChildScrollUpCallback` di [BrowserActivity]: empat sebab,
 * salah satunya benar = gestur tarik dibiarkan ke halaman, bukan ke SwipeRefreshLayout.
 *
 * Catatan yang DIKUNCI, bukan diperbaiki: yang terlihat di sini hanya [webCanScroll] (`WebView.canScrollVertically(-1)`), layar
 * penuh, cubit, dan rute feed vertikal. Kontainer gulir DALAM halaman (panel komentar YouTube, dicatat 2026-12-16) tidak
 * kelihatan oleh keempatnya, jadi gesturnya dicuri refresh. Perbaikannya patch perilaku terpisah, jangan dicampur ke sini.
 */
object PullGate {
    fun canScrollUp(webCanScroll: Boolean, fullscreen: Boolean, pinching: Boolean, verticalFeed: Boolean): Boolean =
        webCanScroll || fullscreen || pinching || verticalFeed
}

/**
 * v0.36.294: pembungkus tarik-ke-bawah per WebView ([wrap]) dan pelepasannya ([unmount]), dipindah apa adanya dari
 * [BrowserActivity] (pecah BrowserActivity). Utas utama saja.
 */
internal class PullRefresh(private val activity: AppCompatActivity, private val host: Host) {
    interface Host {
        /** Wadah halaman milik Activity (WebView di indeks 0). Dibaca saat dipakai, bukan saat dibuat. */
        fun content(): FrameLayout

        /** Video layar penuh sedang tampil. */
        fun fullscreenActive(): Boolean

        /** Dua jari (atau lebih) sedang di halaman. */
        fun pinchActive(): Boolean

        /** Muat ulang [w] (jalur yang sama dengan Muat ulang di menu). */
        fun reload(w: WebView)
    }

    /**
     * v0.36.11: tiap WebView dibungkus [SwipeRefreshLayout] sendiri: tarik ke bawah dari paling atas halaman = muat ulang.
     * Pembungkus mengingat targetnya sekali saja, jadi WebView baru (tab lain) selalu dapat pembungkus baru, dan pembungkus lama
     * dibuang bersama WebView-nya ([unmount]). Halaman yang isinya menggulir sendiri (bukan WebView-nya) tetap dibaca "di paling atas".
     */
    fun wrap(w: WebView): SwipeRefreshLayout = SwipeRefreshLayout(activity).apply {
        setDistanceToTriggerSync((96 * resources.displayMetrics.density).toInt())
        setProgressBackgroundColorSchemeColor(
            MaterialColors.getColor(activity, com.google.android.material.R.attr.colorSurfaceVariant, Color.DKGRAY),
        )
        setColorSchemeColors(MaterialColors.getColor(activity, com.google.android.material.R.attr.colorPrimary, Color.BLUE))
        setOnChildScrollUpCallback { _, _ ->
            PullGate.canScrollUp(w.canScrollVertically(-1), host.fullscreenActive(), host.pinchActive(), UrlSuggest.isVerticalFeed(w.url))
        } // v0.36.238/v0.36.239: feed vertikal menggulir di kontainer internal, tarik-ke-bawah mencuri gesturnya
        setOnRefreshListener {
            host.reload(w) // v0.36.98
            postDelayed({ isRefreshing = false }, 12_000) // jaring pengaman kalau halaman tidak pernah melapor selesai
        }
        addView(w, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    }

    /** Lepas [w] dari layar bersama pembungkus tarik-ke-bawahnya. */
    fun unmount(w: WebView) {
        val p = w.parent as? ViewGroup ?: return
        p.removeView(w)
        if (p is SwipeRefreshLayout) host.content().removeView(p)
    }
}
