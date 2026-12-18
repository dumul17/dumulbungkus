package app.dumulbungkus.browser.page

import android.graphics.Color
import android.view.MotionEvent
import android.view.ViewGroup
import android.webkit.WebView
import android.widget.FrameLayout
import androidx.appcompat.app.AppCompatActivity
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import app.dumulbungkus.browser.shell.UrlSuggest
import app.dumulbungkus.script.BridgeEntry
import app.dumulbungkus.script.ScriptEntry
import app.dumulbungkus.script.ScriptRegistry
import com.google.android.material.color.MaterialColors
import java.util.WeakHashMap

/**
 * v0.36.294: keputusan "halaman masih bisa digulir ke atas, jadi tarik-ke-bawah jangan memuat ulang". Murni, tanpa Android, supaya
 * perilakunya bisa dikunci test. Dipindah dari callback `setOnChildScrollUpCallback` di [BrowserActivity]: lima sebab,
 * salah satunya benar = gestur tarik dibiarkan ke halaman, bukan ke SwipeRefreshLayout.
 *
 * v0.36.340: sebab kelima [innerScroller]: sentuhan dimulai di kontainer gulir DALAM halaman (panel komentar YouTube dan sejenisnya),
 * dilaporkan halaman lewat [InnerScroll].
 */
object PullGate {
    fun canScrollUp(
        webCanScroll: Boolean,
        fullscreen: Boolean,
        pinching: Boolean,
        verticalFeed: Boolean,
        innerScroller: Boolean = false,
    ): Boolean = webCanScroll || fullscreen || pinching || verticalFeed || innerScroller
}

/**
 * v0.36.340: WebView tidak tahu kontainer mana di dalam halaman yang sedang disentuh, jadi halaman yang melapor: tiap `touchstart`
 * mengirim "1" (area gulir dalam, panel bawah, dialog, atau `overscroll-behavior` dimatikan) atau "0". Semua origin dan frame,
 * karena kolom komentar ada di banyak situs dan kadang di iframe. Pesan palsu paling buruk hanya mematikan tarik-untuk-muat-ulang.
 *
 * Aturan "1": (a) kontainer gulir dalam, kecuali yang hampir setinggi layar DAN sedang di paling atas (situs yang seluruh halamannya
 * satu kontainer tetap bisa ditarik); (b) elemen dialog, panel bawah, atau `position: fixed` setinggi 40-85% layar (gagang panel
 * komentar); (c) `touch-action: none` atau `overscroll-behavior-y` contain/none. Utas utama saja.
 */
object InnerScroll {
    private const val NAME = "dumulScroll"

    private val JS = """
        (function () {
          if (window.__dumulScroll) return;
          window.__dumulScroll = 1;
          function stops(v) { return v === 'contain' || v === 'none'; }
          function held(path) {
            var vh = window.innerHeight || 0;
            var root = document.documentElement, body = document.body;
            for (var i = 0; i < path.length; i++) {
              var n = path[i];
              if (!n || n.nodeType !== 1 || n === root || n === body) continue;
              if (/ENGAGEMENT-PANEL|BOTTOM-SHEET/i.test(n.tagName)) return true;
              if (n.getAttribute('role') === 'dialog' || n.getAttribute('aria-modal') === 'true') return true;
              var s = getComputedStyle(n);
              if (s.touchAction === 'none') return true;
              if (s.position === 'fixed' && n.offsetHeight > vh * 0.4 && n.offsetHeight < vh * 0.85) return true;
              if ((s.overflowY === 'auto' || s.overflowY === 'scroll') && n.scrollHeight > n.clientHeight + 1) {
                if (n.scrollTop > 0 || n.clientHeight < vh * 0.85 || stops(s.overscrollBehaviorY)) return true;
              }
            }
            return !!((root && stops(getComputedStyle(root).overscrollBehaviorY)) ||
              (body && stops(getComputedStyle(body).overscrollBehaviorY)));
          }
          window.addEventListener('touchstart', function (e) {
            try {
              var path = e.composedPath ? e.composedPath() : [];
              window.$NAME.postMessage(held(path) ? '1' : '0');
            } catch (x) {}
          }, { capture: true, passive: true });
        })();
    """.trimIndent()

    internal val BRIDGE = BridgeEntry(NAME, setOf("*"))
    internal val ENTRY = ScriptEntry("inner-scroll", JS, setOf("*"))

    private val held = WeakHashMap<WebView, Boolean>()

    /** Aman dipanggil berulang (registry mengabaikan yang sudah terpasang); diam kalau WebView tidak mendukung. */
    fun install(w: WebView) {
        if (!ScriptRegistry.bridgeSupported() || !ScriptRegistry.supported()) return
        try {
            ScriptRegistry.installBridge(w, BRIDGE) { view, message, _, _, _ -> held[view] = message.data == "1" }
            if (!ScriptRegistry.hasBridge(w, NAME)) return
            ScriptRegistry.install(w, ENTRY)
        } catch (_: Exception) {
        }
    }

    /** Jari baru turun: lupakan laporan sentuhan sebelumnya. */
    fun reset(w: WebView) { held.remove(w) }

    fun held(w: WebView): Boolean = held[w] == true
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
    fun wrap(w: WebView): SwipeRefreshLayout = object : SwipeRefreshLayout(activity) {
        override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
            if (ev.actionMasked == MotionEvent.ACTION_DOWN) InnerScroll.reset(w)
            return super.dispatchTouchEvent(ev)
        }
    }.apply {
        InnerScroll.install(w)
        setDistanceToTriggerSync((96 * resources.displayMetrics.density).toInt())
        setProgressBackgroundColorSchemeColor(
            MaterialColors.getColor(activity, com.google.android.material.R.attr.colorSurfaceVariant, Color.DKGRAY),
        )
        setColorSchemeColors(MaterialColors.getColor(activity, com.google.android.material.R.attr.colorPrimary, Color.BLUE))
        setOnChildScrollUpCallback { _, _ ->
            PullGate.canScrollUp(w.canScrollVertically(-1), host.fullscreenActive(), host.pinchActive(), UrlSuggest.isVerticalFeed(w.url), InnerScroll.held(w))
        } // v0.36.238/v0.36.239: feed vertikal menggulir di kontainer internal, tarik-ke-bawah mencuri gesturnya
        setOnRefreshListener {
            // v0.36.340: laporan halaman bisa tiba sesudah gestur terlanjur diambil (halaman sibuk): batalkan di sini
            if (InnerScroll.held(w)) {
                isRefreshing = false
            } else {
                host.reload(w) // v0.36.98
                postDelayed({ isRefreshing = false }, 12_000) // jaring pengaman kalau halaman tidak pernah melapor selesai
            }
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
