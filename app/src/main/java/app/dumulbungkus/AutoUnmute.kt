package app.dumulbungkus

import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.webkit.WebView
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import org.json.JSONObject

/**
 * v0.36.142: YouTube seluler memulai video halaman tontonan dalam keadaan bisu dan menampilkan tombol "TAP TO UNMUTE" (log
 * Diagnosa: `muted=1` sudah di panggilan statistik pertama, jadi keputusan itu dibuat YouTube sendiri, bukan jaringan/adblock).
 * Mengubah `video.muted` lewat skrip (v0.36.141) tidak mempan: pemutar menganggapnya bukan perintah user dan tombolnya tetap ada.
 *
 * Cara sekarang: skrip awal-dokumen (hanya youtube.com, halaman /watch dan /shorts) mencari tombol itu, memastikan memang
 * terlihat dan tidak tertutup, lalu mengirim koordinatnya ke sini lewat WebMessageListener; di sini ketukan JARI SUNGGUHAN
 * ([MotionEvent] ke WebView) diteruskan di titik itu. Karena ketukan asli, pemutar dan kebijakan autoplay Chromium
 * memperlakukannya persis seperti ketukan user. Hasil tiap langkah dicatat ke Log jaringan sebagai baris "JS UNMUTE".
 */
object AutoUnmute {
    private const val NAME = "dumulUnmute"
    private val ORIGINS = setOf("https://*.youtube.com")

    private const val JS = """
(function () {
  if (window.__dumulUnmute) return;
  window.__dumulUnmute = 1;
  var P = window.dumulUnmute;
  if (!P || !P.postMessage) return;
  var sent = 0, lastHref = '', lastAt = 0;
  function log(s) { try { console.log('__dumul|UNMUTE|' + s); } catch (e) {} }
  function onWatch() { var p = location.pathname || ''; return p.indexOf('/watch') === 0 || p.indexOf('/shorts') === 0; }
  function findBtn() {
    var root = document.querySelector('#player-container-id') || document.body;
    if (!root) return null;
    var w = document.createTreeWalker(root, NodeFilter.SHOW_TEXT), n;
    while ((n = w.nextNode())) {
      if (/^\s*tap to unmute\s*$/i.test(n.nodeValue || '')) return n.parentElement;
    }
    return null;
  }
  function step() {
    try {
      if (!onWatch()) return;
      if (location.href !== lastHref) { lastHref = location.href; sent = 0; }
      if (sent >= 3 || Date.now() - lastAt < 1500) return;
      var b = findBtn();
      if (!b) return;
      var r = b.getBoundingClientRect();
      if (r.width < 4 || r.height < 4) return;
      var vv = window.visualViewport;
      if (vv && (Math.abs(vv.scale - 1) > 0.02 || Math.abs(vv.offsetLeft) > 1 || Math.abs(vv.offsetTop) > 1)) { log('halaman sedang di-zoom, dilewati'); return; }
      var cx = r.left + r.width / 2, cy = r.top + r.height / 2;
      var el = document.elementFromPoint(cx, cy);
      if (!el || !(b.contains(el) || el.contains(b))) { log('tombol tertutup oleh ' + (el ? el.tagName : 'null')); lastAt = Date.now(); return; }
      sent++;
      lastAt = Date.now();
      log('ketuk ke-' + sent + ' di ' + Math.round(cx) + ',' + Math.round(cy));
      P.postMessage(JSON.stringify({ x: cx, y: cy, dpr: window.devicePixelRatio || 1 }));
    } catch (e) { log('galat ' + e); }
  }
  setInterval(step, 800);
})();
"""

    fun install(w: WebView) {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT) ||
            !WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)
        ) return
        try {
            WebViewCompat.addWebMessageListener(w, NAME, ORIGINS) { view, message, _, isMainFrame, _ ->
                if (isMainFrame && view.isShown) {
                    val o = try { JSONObject(message.data.orEmpty()) } catch (_: Exception) { null }
                    if (o != null) {
                        val dpr = o.optDouble("dpr", 1.0).toFloat()
                        tap(view, o.optDouble("x").toFloat() * dpr, o.optDouble("y").toFloat() * dpr)
                    }
                }
            }
            WebViewCompat.addDocumentStartJavaScript(w, JS, ORIGINS)
        } catch (_: Exception) {
        }
    }

    /** Ketukan jari sungguhan (turun lalu naik 70 md kemudian) di titik [x],[y] (piksel tampilan WebView). */
    private fun tap(v: WebView, x: Float, y: Float) {
        val t = SystemClock.uptimeMillis()
        val down = MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, x, y, 0)
        down.source = InputDevice.SOURCE_TOUCHSCREEN
        v.dispatchTouchEvent(down)
        down.recycle()
        v.postDelayed({
            val t2 = SystemClock.uptimeMillis()
            val up = MotionEvent.obtain(t, t2, MotionEvent.ACTION_UP, x, y, 0)
            up.source = InputDevice.SOURCE_TOUCHSCREEN
            v.dispatchTouchEvent(up)
            up.recycle()
        }, 70)
    }
}
