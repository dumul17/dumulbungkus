package app.dumulbungkus

import android.webkit.WebView
import androidx.webkit.ScriptHandler
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import java.util.WeakHashMap

/**
 * v0.36.129: zoom halaman dengan gestur cubit (pinch) di browser mini.
 *
 * Dua bagian: (1) setelan WebView (`setSupportZoom` + `builtInZoomControls`, tombol +/- bawaannya disembunyikan) dipasang di
 * BrowserActivity.newWebView; (2) skrip awal dokumen di sini, yang membuang `user-scalable=no` / `maximum-scale` dari meta
 * viewport (seperti "Paksa zoom" di Chrome), karena banyak situs seluler mengunci zoom lewat meta itu. Hanya frame paling atas
 * yang disentuh. Zoom cubit (skala halaman) berdiri sendiri dari panel Zoom halaman (ukuran teks per situs, [BrowserStore.zoomFor]).
 */
object PinchZoom {
    private val scripts = WeakHashMap<WebView, ScriptHandler>()

    /** Pasang skrip awal dokumen di [w]. Aman dipanggil berulang. Tidak ada efek kalau WebView sistem tidak mendukungnya. */
    fun install(w: WebView) {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) return
        if (scripts.containsKey(w)) return
        try {
            scripts[w] = WebViewCompat.addDocumentStartJavaScript(w, JS, setOf("*"))
        } catch (_: Exception) {
        }
    }

    /**
     * Tulis ulang isi meta viewport: buang user-scalable, minimum-scale, maximum-scale (pemisah koma atau titik koma), lalu pasang
     * user-scalable=yes dan maximum-scale=10. Hasil yang sudah beres tidak ditulis lagi (mencegah putaran tanpa akhir di pengamat).
     * Salinan Kotlin dari fungsi `rewrite` di [JS], supaya bisa diuji unit.
     */
    fun rewriteViewport(content: String): String {
        val keep = content.split(',', ';').map { it.trim() }.filter { part ->
            part.isNotEmpty() && part.substringBefore('=').trim().lowercase() !in LOCKS
        }
        return (keep + listOf("user-scalable=yes", "maximum-scale=10")).joinToString(",")
    }

    // v0.36.171: internal (bukan private) supaya PinchZoomScriptTest bisa mencocokkannya dengan daftar kunci di dalam [JS]
    internal val LOCKS = setOf("user-scalable", "minimum-scale", "maximum-scale")

    internal const val JS = """
(function () {
  if (window.top !== window) return;
  var LOCKS = { 'user-scalable': 1, 'minimum-scale': 1, 'maximum-scale': 1 };
  function rewrite(c) {
    var keep = [];
    c.split(/[,;]/).forEach(function (p) {
      p = p.trim();
      if (p && !LOCKS[p.split('=')[0].trim().toLowerCase()]) keep.push(p);
    });
    keep.push('user-scalable=yes', 'maximum-scale=10');
    return keep.join(',');
  }
  function fix() {
    try {
      var m = document.querySelector('meta[name=viewport i]');
      if (!m) return;
      var c = m.getAttribute('content') || '';
      var n = rewrite(c);
      if (n !== c) m.setAttribute('content', n);
    } catch (e) {}
  }
  function late() {
    var h = document.head;
    if (!h) return;
    new MutationObserver(fix).observe(h, { childList: true, subtree: true, attributes: true, attributeFilter: ['content', 'name'] });
  }
  var early = new MutationObserver(function () {
    fix();
    if (document.body) { early.disconnect(); late(); }
  });
  early.observe(document, { childList: true, subtree: true });
  fix();
})();
"""
}
