package app.dumulbungkus

import android.webkit.WebView
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature

/**
 * v0.36.141: YouTube seluler memulai video halaman tontonan dalam keadaan bisu dan menampilkan "Ketuk untuk bunyikan" kalau menurut
 * pemutarnya suara belum boleh. Skrip awal-dokumen ini (hanya di youtube.com) membunyikan video yang BARU mulai diputar di halaman
 * /watch atau /shorts, sekali per elemen video. Pratinjau bisu di beranda/daftar tidak disentuh (bukan halaman tontonan), dan kalau
 * user sendiri membisukan lagi sesudahnya, tidak dibunyikan ulang.
 */
object AutoUnmute {
    private const val JS = """
(function () {
  if (window.__dumulUnmute) return;
  window.__dumulUnmute = 1;
  var done = new WeakSet();
  function onWatch() { var p = location.pathname || ''; return p.indexOf('/watch') === 0 || p.indexOf('/shorts') === 0; }
  document.addEventListener('playing', function (ev) {
    try {
      var v = ev.target;
      if (!v || v.tagName !== 'VIDEO' || !v.muted || done.has(v) || !onWatch()) return;
      done.add(v);
      setTimeout(function () {
        try {
          if (!v.muted) return;
          v.muted = false;
          if (v.volume === 0) v.volume = 1;
        } catch (e) {}
        setTimeout(function () {
          try {
            if (!v.muted) return;
            var b = document.querySelector('.ytp-unmute, button[aria-label*="nmute" i]');
            if (b) b.click();
          } catch (e) {}
        }, 400);
      }, 150);
    } catch (e) {}
  }, true);
})();
"""

    fun install(w: WebView) {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) return
        try {
            WebViewCompat.addDocumentStartJavaScript(w, JS, setOf("https://*.youtube.com"))
        } catch (_: Exception) {
        }
    }
}
